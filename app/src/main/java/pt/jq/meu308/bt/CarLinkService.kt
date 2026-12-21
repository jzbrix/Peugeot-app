package pt.jq.meu308.bt

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.bluetooth.BluetoothDevice
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import android.provider.Settings
import pt.jq.meu308.CarModeActivity
import pt.jq.meu308.MainActivity
import pt.jq.meu308.ui.Nav
import pt.jq.meu308.R
import pt.jq.meu308.data.Store
import pt.jq.meu308.protocol.ActivationAck
import pt.jq.meu308.protocol.Altran
import pt.jq.meu308.protocol.AltranMessage
import pt.jq.meu308.protocol.AuthRequest
import pt.jq.meu308.protocol.FrameAssembler
import pt.jq.meu308.protocol.MsgType
import pt.jq.meu308.protocol.Trip
import pt.jq.meu308.protocol.toHex
import java.io.IOException
import java.io.OutputStream
import java.util.Locale

/**
 * Serviço em primeiro plano que publica o serviço Bluetooth "SmartApp".
 * O rádio do carro liga-se a ele depois de o telemóvel emparelhar,
 * autentica-se e envia as viagens guardadas.
 */
class CarLinkService : Service() {

    @Volatile private var running = false
    @Volatile private var server: BluetoothServerSocket? = null
    @Volatile private var socket: BluetoothSocket? = null
    private var worker: Thread? = null
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var idleSince = System.currentTimeMillis()
    @Volatile private var sessionActive = false

    /** Sem a opção "sempre à escuta", para o serviço quando o carro não está ligado há algum tempo. */
    private val idleCheck = object : Runnable {
        override fun run() {
            if (!running) return
            val idle = System.currentTimeMillis() - idleSince
            if (!Store.alwaysOn && !sessionActive && idle > IDLE_TIMEOUT_MS) {
                Store.log("Carro não ligado — serviço em pausa até nova ligação Bluetooth")
                stopEverything()
                ServiceCompat.stopForeground(this@CarLinkService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            } else {
                handler.postDelayed(this, 15_000)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        createChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopEverything()
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SIMULATE_END) { endSimulation(); return START_STICKY }
        if (!hasBtPermission()) {
            Store.log("Sem permissão Bluetooth — abra a app e conceda a permissão.")
            stopSelf()
            return START_NOT_STICKY
        }
        idleSince = System.currentTimeMillis()
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification("À espera do carro…"), type)
        if (!running) {
            running = true
            isRunning = true
            Store.status.value = Store.status.value.copy(serviceRunning = true)
            worker = Thread({ serverLoop() }, "SmartAppServer").also { it.start() }
            Store.log("Serviço iniciado")
            handler.removeCallbacks(idleCheck)
            handler.postDelayed(idleCheck, 15_000)
        }
        if (intent?.action == ACTION_SIMULATE) startSimulation()
        return START_STICKY
    }

    override fun onDestroy() {
        stopEverything()
        super.onDestroy()
    }

    private fun stopEverything() {
        handler.removeCallbacks(idleCheck)
        if (!running) return
        running = false
        isRunning = false
        try { socket?.close() } catch (_: IOException) {}
        try { server?.close() } catch (_: IOException) {}
        worker?.interrupt()
        Store.status.value = Store.status.value.copy(serviceRunning = false, connected = false)
        Store.log("Serviço parado")
    }

    private fun hasBtPermission() = Build.VERSION.SDK_INT < 31 ||
        ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun serverLoop() {
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
        var waitingLogged = false
        while (running) {
            try {
                if (adapter == null || !adapter.isEnabled) {
                    if (!waitingLogged) { Store.log("Bluetooth desligado — à espera…"); waitingLogged = true }
                    Thread.sleep(5000)
                    continue
                }
                waitingLogged = false
                val ss = adapter.listenUsingRfcommWithServiceRecord(Altran.SERVICE_NAME, Altran.SERVICE_UUID)
                server = ss
                Store.log("À escuta (SmartApp). O carro liga-se quando o telemóvel se emparelhar.")
                val s = ss.accept()
                try { ss.close() } catch (_: IOException) {}
                server = null
                socket = s
                handleSession(s)
            } catch (e: InterruptedException) {
                break
            } catch (e: Exception) {
                if (running) {
                    Store.log("Erro: ${e.javaClass.simpleName}: ${e.message}")
                    Store.status.value = Store.status.value.copy(lastError = e.message)
                    try { Thread.sleep(3000) } catch (_: InterruptedException) { break }
                }
            } finally {
                try { socket?.close() } catch (_: IOException) {}
                socket = null
                Store.status.value = Store.status.value.copy(connected = false)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleSession(s: BluetoothSocket) {
        val name = try { s.remoteDevice.name } catch (_: Exception) { null } ?: s.remoteDevice.address
        Store.log("Carro ligado: $name")
        sessionActive = true
        try { if (Store.carAddress.isEmpty()) Store.carAddress = s.remoteDevice.address } catch (_: Exception) {}
        Store.status.value = Store.status.value.copy(connected = true, lastContact = System.currentTimeMillis(), lastError = null)
        updateNotification("Ligado a $name")
        handler.post { onCarConnected() }

        val vin = Store.vin
        if (vin.length != 17) {
            Store.log("ATENÇÃO: VIN não configurado (Definições). Só vou registar os dados em bruto.")
        }
        val key = if (vin.length == 17) Altran.messageKey(vin) else null
        val input = s.inputStream
        val out = s.outputStream
        val asm = FrameAssembler()
        val buf = ByteArray(20480)
        var received = 0

        while (running) {
            val n = try { input.read(buf) } catch (e: IOException) { -1 }
            if (n < 0) break
            for (frame in asm.feed(buf, n)) {
                Store.status.value = Store.status.value.copy(lastContact = System.currentTimeMillis())
                if (key == null) { Store.log("← ${frame.toHex()}"); continue }
                val msg = try {
                    AltranMessage.decrypt(frame, key)
                } catch (e: IllegalArgumentException) {
                    Store.log("Trama inválida (${e.message}): ${frame.toHex()}")
                    continue
                }
                when (msg.type) {
                    MsgType.AUTH_REQUEST -> {
                        val r = AuthRequest.parse(msg.payload)
                        Store.log("← Autenticação: rádio ${r.headUnit}, ativado=${r.activated}, viagens pendentes=${r.pendingTrips}, posição=${r.recordingPosition}")
                        Store.status.value = Store.status.value.copy(headUnit = r.headUnit, activated = r.activated, pendingTrips = r.pendingTrips)
                        send(out, AltranMessage.authResponse(msg, vin), key, "Resposta de autenticação")
                        Thread.sleep(1500)
                        // Ativar registo de viagens e posição, SEM apagar viagens.
                        send(out, AltranMessage.activation(msg.version, activate = true, recordPosition = true, clearTrips = false), key, "Ativação (sem apagar viagens)")
                    }
                    MsgType.ACTIVATION_ACK -> {
                        val a = ActivationAck.parse(msg.payload)
                        Store.log("← Ativação confirmada: ativado=${a.activated}, viagens no carro=${a.tripCount}")
                        Store.status.value = Store.status.value.copy(activated = a.activated)
                    }
                    MsgType.TRIP -> {
                        val t = try { Trip.parse(msg.payload) } catch (e: Exception) { null }
                        if (t == null) {
                            Store.log("← Viagem ilegível: ${msg.payload.toHex()}")
                            send(out, AltranMessage.tripAck(msg, 1), key, "ACK viagem (erro de validação)")
                        } else {
                            // Viagem recebida no momento em que acaba: aprende o erro de dias do relógio do carro.
                            val diff = System.currentTimeMillis() / 1000 - t.endDate
                            val days = Math.round(diff / 86400.0).toInt()
                            if (Math.abs(diff - days * 86400L) < 900) Store.learnDayOffset(days)
                            val off = Store.dayOffset * 86400L
                            val isNew = Store.addTrip(t.copy(startDate = t.startDate + off, endDate = t.endDate + off))
                            received++
                            Store.log("← Viagem #${t.number}: ${"%.1f".format(Locale.US, t.distanceKm)} km, ${t.endKm} km totais" + if (isNew) "" else " (repetida)")
                            Store.log("   consumo=${t.consumption} combustível=${t.fuelLevel}% autonomia=${t.fuelAutonomy} revisão=${t.maintenanceKm}km/${t.maintenanceDays}d fim=${t.endLat},${t.endLon} morada=${t.endAddress}")
                            Store.log("   bruto=${t.rawHex}")
                            send(out, AltranMessage.tripAck(msg, 0), key, "ACK viagem #${t.number}")
                            if (isNew) notifyTrip(t)
                            if (isNew) Store.lastDetectedRefuel?.let { notifyRefuel(it.liters) }
                        }
                    }
                    MsgType.ERROR_RESPONSE -> Store.log("← ERRO do carro: código ${msg.payload.toHex()}")
                    else -> Store.log("← Mensagem ${msg.type} (v${msg.version}, seq ${msg.sequence}): ${msg.payload.toHex()}")
                }
            }
        }
        Store.log("Carro desligado ($received viagens recebidas nesta ligação)")
        sessionActive = false
        // Dá uns segundos para o carro voltar a ligar (pode reconectar); depois o idleCheck para o serviço.
        idleSince = System.currentTimeMillis() - IDLE_TIMEOUT_MS + 20_000
        updateNotification("À espera do carro…")
    }

    // ---------- modo carro ----------
    /** O telemóvel ligou-se ao carro: abre o Modo carro e, se pedido, a navegação. */
    private fun onCarConnected() {
        if (Store.carModeAuto) {
            val i = Intent(this, CarModeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            // O Android só deixa abrir ecrãs a partir de segundo plano com a permissão "sobrepor a outras apps";
            // em qualquer caso fica uma notificação para abrir com um toque.
            if (canOpenFromBackground()) try { startActivity(i) } catch (_: Exception) {}
            notifyCarMode()
        }
        if (Store.navAuto && canOpenFromBackground()) {
            handler.postDelayed({ Nav.openNavApp(this) }, if (Store.carModeAuto) 1500 else 0)
        }
    }

    private fun canOpenFromBackground() = Build.VERSION.SDK_INT < 29 || Settings.canDrawOverlays(this)

    private fun notifyCarMode() {
        try {
            val i = Intent(this, CarModeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val pi = PendingIntent.getActivity(this, 4, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = NotificationCompat.Builder(this, CH_CAR)
                .setSmallIcon(R.drawable.ic_car)
                .setContentTitle("Ligado ao 308")
                .setContentText("Toque para abrir o Modo carro")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setTimeoutAfter(10 * 60_000L)
                .setContentIntent(pi)
                .build()
            getSystemService(NotificationManager::class.java).notify(4, n)
        } catch (_: SecurityException) {}
    }

    private val simEnd = Runnable { endSimulation() }

    /** Finge que o carro se ligou (para testar o Modo carro em casa). */
    private fun startSimulation() {
        if (sessionActive && Store.status.value.headUnit != "Simulação") return // carro verdadeiro ligado
        Store.log("Simulação: o carro liga-se daqui a 5 segundos")
        handler.removeCallbacks(simEnd)
        handler.postDelayed({
            sessionActive = true
            Store.status.value = Store.status.value.copy(connected = true, headUnit = "Simulação", lastContact = System.currentTimeMillis())
            updateNotification("Ligado ao 308 (simulação)")
            Store.log("Simulação: carro ligado")
            onCarConnected()
            handler.postDelayed(simEnd, 3 * 60_000L)
        }, 5000)
    }

    private fun endSimulation() {
        handler.removeCallbacks(simEnd)
        if (Store.status.value.headUnit != "Simulação") return
        sessionActive = false
        idleSince = System.currentTimeMillis() - IDLE_TIMEOUT_MS + 20_000
        Store.status.value = Store.status.value.copy(connected = false, headUnit = null)
        try { getSystemService(NotificationManager::class.java).cancel(4) } catch (_: Exception) {}
        updateNotification("À espera do carro…")
        Store.log("Simulação: carro desligado")
    }

    private fun send(out: OutputStream, m: AltranMessage, key: ByteArray, label: String) {
        val bytes = m.encrypt(key)
        out.write(bytes)
        out.flush()
        Store.log("→ $label")
    }

    // ---------- notificações ----------
    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CH_SERVICE, "Ligação ao carro", NotificationManager.IMPORTANCE_MIN))
            nm.createNotificationChannel(NotificationChannel(CH_TRIPS, "Novas viagens", NotificationManager.IMPORTANCE_DEFAULT))
            nm.createNotificationChannel(NotificationChannel(CH_CAR, "Modo carro", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    private fun openAppIntent() = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
    )

    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(this, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_car)
            .setContentTitle("Meu 308")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(openAppIntent())
            .build()

    private fun updateNotification(text: String) {
        try {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification(text))
        } catch (_: SecurityException) {}
    }

    private fun notifyTrip(t: Trip) {
        try {
            val n = NotificationCompat.Builder(this, CH_TRIPS)
                .setSmallIcon(R.drawable.ic_car)
                .setContentTitle("Nova viagem: ${"%.1f".format(Locale.getDefault(), t.distanceKm)} km")
                .setContentText("Quilometragem: ${"%.0f".format(Locale.getDefault(), t.endKm)} km")
                .setAutoCancel(true)
                .setContentIntent(openAppIntent())
                .build()
            getSystemService(NotificationManager::class.java).notify(1000 + (t.number and 0xfff), n)
        } catch (_: SecurityException) {}
    }

    private fun notifyRefuel(liters: Double) {
        try {
            val i = Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_TAB, "fuel")
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pi = PendingIntent.getActivity(this, 2, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = NotificationCompat.Builder(this, CH_TRIPS)
                .setSmallIcon(R.drawable.ic_fuel)
                .setContentTitle("Abasteceu cerca de ${"%.0f".format(Locale.getDefault(), liters)} L")
                .setContentText("Toque para atualizar o preço do gasóleo.")
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            getSystemService(NotificationManager::class.java).notify(3, n)
        } catch (_: SecurityException) {}
    }

    companion object {
        @Volatile var isRunning = false
        const val ACTION_STOP = "pt.jq.meu308.STOP"
        private const val NOTIF_ID = 1
        private const val IDLE_TIMEOUT_MS = 120_000L
        private const val CH_SERVICE = "servico"
        private const val CH_TRIPS = "viagens"
        private const val CH_CAR = "modo_carro"
        const val ACTION_SIMULATE = "pt.jq.meu308.SIMULATE"
        const val ACTION_SIMULATE_END = "pt.jq.meu308.SIMULATE_END"

        fun simulate(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, CarLinkService::class.java).setAction(ACTION_SIMULATE))
        }

        fun endSimulation(ctx: Context) {
            if (isRunning) ctx.startService(Intent(ctx, CarLinkService::class.java).setAction(ACTION_SIMULATE_END))
        }

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, CarLinkService::class.java))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, CarLinkService::class.java).setAction(ACTION_STOP))
        }
    }
}

/** Arranca o serviço quando o Bluetooth liga ou o telemóvel se liga a um dispositivo (o carro). */
class BluetoothConnectReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (CarLinkService.isRunning) return
        Store.init(context)
        if (!Store.alwaysOn) {
            // Só arranca quando liga um dispositivo Bluetooth — e, se já conhecemos o carro, só o carro.
            if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
            @Suppress("DEPRECATION")
            val dev: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            val known = Store.carAddress
            if (known.isNotEmpty() && dev != null && !dev.address.equals(known, ignoreCase = true)) return
        }
        try { CarLinkService.start(context) } catch (_: Exception) {}
    }
}

/** Arranca o serviço quando o telemóvel liga. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Store.init(context)
            if (!Store.alwaysOn) return
            try { CarLinkService.start(context) } catch (_: Exception) {}
        }
    }
}
