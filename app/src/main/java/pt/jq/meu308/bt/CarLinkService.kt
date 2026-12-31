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
import android.annotation.SuppressLint as SL
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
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
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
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
    internal val handler = Handler(Looper.getMainLooper())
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

    private val scope = kotlinx.coroutines.MainScope()

    override fun onCreate() {
        super.onCreate()
        instance = this
        scope.launch { pt.jq.meu308.msg.Messages.conversations.collect { updateBadge(it) } }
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
        if (intent == null) Store.log("Serviço reiniciado pelo Android")
        return if (Store.alwaysOn) START_STICKY else START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        hideBubble()
        watchCalls(false)
        instance = null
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
                            if (isNew && Store.tripNotifications) notifyTrip(t)
                            if (isNew) Store.lastDetectedRefuel?.let { notifyRefuel(it.liters) }
                        }
                    }
                    MsgType.ERROR_RESPONSE -> Store.log("← ERRO do carro: código ${msg.payload.toHex()}")
                    else -> Store.log("← Mensagem ${msg.type} (v${msg.version}, seq ${msg.sequence}): ${msg.payload.toHex()}")
                }
            }
        }
        Store.log("Carro desligado ($received viagens recebidas nesta ligação)")
        handler.post { hideBubble(); watchCalls(false); scheduleClose() }
        sessionActive = false
        // Dá uns segundos para o carro voltar a ligar (pode reconectar); depois o idleCheck para o serviço.
        idleSince = System.currentTimeMillis() - IDLE_TIMEOUT_MS + 20_000
        updateNotification("À espera do carro…")
    }

    // ---------- modo carro ----------
    /** O telemóvel ligou-se ao carro: abre o Modo carro e, se pedido, a navegação. */
    private val closeRunnable = Runnable {
        if (Store.status.value.connected) return@Runnable
        Store.log("Carro desligado: a fechar a app e o Modo carro")
        pt.jq.meu308.msg.Speaker.stop()
        Store.closeEvent.value = System.currentTimeMillis()
    }

    /** O carro desligou-se: fecha a app e o Modo carro se não voltar a ligar em 15 s. */
    private fun scheduleClose() {
        pt.jq.meu308.msg.Speaker.stop()
        if (!Store.closeOnDisconnect) return
        handler.removeCallbacks(closeRunnable)
        handler.postDelayed(closeRunnable, 15_000)
    }

    private fun onCarConnected() {
        handler.removeCallbacks(closeRunnable)
        bubbleDismissed = false
        Store.connectedAt = System.currentTimeMillis()
        Nav.navUsed = false
        watchCalls(true)
        showBubble()
        // Telemóvel no bolso (bloqueado ou ecrã apagado): não abre nada sozinho, fica só o botão e a notificação.
        val inUse = phoneInUse()
        if (!inUse && Store.onlyWhenUnlocked) Store.log("Telemóvel bloqueado: o Modo carro e o ${Nav.appName} não abrem sozinhos")
        val autoOpen = inUse || !Store.onlyWhenUnlocked
        if (Store.carModeAuto) {
            val i = Intent(this, CarModeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            // O Android só deixa abrir ecrãs a partir de segundo plano com a permissão "sobrepor a outras apps";
            // em qualquer caso fica uma notificação para abrir com um toque.
            if (autoOpen && canOpenFromBackground()) try { startActivity(i) } catch (_: Exception) {}
            notifyCarMode()
        }
        if (autoOpen && Store.navAuto && canOpenFromBackground()) {
            handler.postDelayed({ Nav.openNavApp(this) }, if (Store.carModeAuto) 1500 else 0)
        }
    }

    /** O telemóvel está a ser usado (ecrã ligado e desbloqueado)? */
    private fun phoneInUse(): Boolean {
        val pm = getSystemService(android.os.PowerManager::class.java)
        val km = getSystemService(android.app.KeyguardManager::class.java)
        return pm.isInteractive && !km.isKeyguardLocked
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

    // ---------- chamadas ----------
    private var callCb: Any? = null
    private var lastCallState = android.telephony.TelephonyManager.CALL_STATE_IDLE

    private fun onCallState(state: Int) {
        val tm = android.telephony.TelephonyManager.CALL_STATE_IDLE
        inCall = state != tm
        if (inCall) pt.jq.meu308.msg.Speaker.stop()
        if (state == tm && lastCallState != tm) {
            Store.log("Chamada terminada")
            if (Store.returnToNav && Nav.navUsed && Store.status.value.connected && canOpenFromBackground()) {
                handler.postDelayed({ Nav.openNavApp(this) }, 1500)
            }
        }
        lastCallState = state
    }

    /** Segue o estado das chamadas enquanto está ligado ao carro (precisa da permissão "Telefone"). */
    @Suppress("DEPRECATION")
    internal fun watchCalls(on: Boolean) {
        val tm = getSystemService(android.telephony.TelephonyManager::class.java) ?: return
        try {
            if (on) {
                if (callCb != null) return
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return
                lastCallState = android.telephony.TelephonyManager.CALL_STATE_IDLE
                if (Build.VERSION.SDK_INT >= 31) {
                    val cb = object : android.telephony.TelephonyCallback(), android.telephony.TelephonyCallback.CallStateListener {
                        override fun onCallStateChanged(state: Int) { handler.post { onCallState(state) } }
                    }
                    tm.registerTelephonyCallback(mainExecutor, cb)
                    callCb = cb
                } else {
                    val l = object : android.telephony.PhoneStateListener() {
                        override fun onCallStateChanged(state: Int, phoneNumber: String?) { onCallState(state) }
                    }
                    tm.listen(l, android.telephony.PhoneStateListener.LISTEN_CALL_STATE)
                    callCb = l
                }
            } else {
                val cb = callCb ?: return
                if (Build.VERSION.SDK_INT >= 31 && cb is android.telephony.TelephonyCallback) tm.unregisterTelephonyCallback(cb)
                else if (cb is android.telephony.PhoneStateListener) tm.listen(cb, android.telephony.PhoneStateListener.LISTEN_NONE)
                callCb = null
                inCall = false
            }
        } catch (e: Exception) {
            Store.log("Chamadas: ${e.message}")
        }
    }

    // ---------- botão flutuante ----------
    private var bubble: View? = null
    private var bubbleLp: WindowManager.LayoutParams? = null

    /** Botão redondo por cima do Waze (e de qualquer app) que abre o Modo carro. Pode ser arrastado. */
    @SL("ClickableViewAccessibility")
    /** Escondido pelo utilizador até à próxima ligação ao carro. */
    @Volatile var bubbleDismissed = false

    fun showBubble() {
        if (bubble != null || bubbleDismissed || !Store.bubble || !Settings.canDrawOverlays(this)) return
        val wm = getSystemService(WindowManager::class.java)
        val d = resources.displayMetrics.density
        // Do tamanho do botão "+" do Waze.
        val w = (70 * d).toInt(); val topH = (70 * d).toInt(); val botH = (56 * d).toInt(); val h = topH + botH
        val r = 22 * d
        // Retângulo de cantos arredondados: em cima o carro, em baixo as mensagens novas.
        val car = ImageView(this).apply {
            setImageResource(R.drawable.ic_car)
            setColorFilter(0xFF141C26.toInt())
            background = GradientDrawable().apply {
                setColor(0xFFF4A73B.toInt()); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            val pad = (17 * d).toInt(); setPadding(pad, pad, pad, pad)
        }
        val chat = ImageView(this).apply {
            setImageResource(R.drawable.ic_chat)
            val pad = (3 * d).toInt(); setPadding(pad, pad, pad, pad)
        }
        val count = android.widget.TextView(this).apply {
            textSize = 21f; setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding((5 * d).toInt(), 0, 0, 0)
        }
        val msgs = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0xFF1E2733.toInt()); cornerRadii = floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r)
            }
            addView(chat, android.widget.LinearLayout.LayoutParams((28 * d).toInt(), (28 * d).toInt()))
            addView(count)
        }
        val v = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = r; setColor(0xFF1E2733.toInt()); setStroke((2 * d).toInt(), 0xFF141C26.toInt()) }
            clipToOutline = true
            elevation = 8 * d
            addView(car, android.widget.LinearLayout.LayoutParams(w, topH))
            addView(msgs, android.widget.LinearLayout.LayoutParams(w, botH))
            contentDescription = "Modo carro e mensagens novas"
        }
        bubbleChat = chat; bubbleCount = count; bubbleMsgs = msgs
        val dm = resources.displayMetrics
        val lp = WindowManager.LayoutParams(
            w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = Store.bubbleX.takeIf { it >= 0 } ?: (dm.widthPixels - w - (8 * d).toInt())
            y = (Store.bubbleY.takeIf { it >= 0 } ?: (dm.heightPixels * 0.35f).toInt()).coerceIn(0, dm.heightPixels - h)
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false; var downAt = 0L
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false; downAt = System.currentTimeMillis(); true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (Math.abs(dx) > 10 * d || Math.abs(dy) > 10 * d) moved = true
                    if (moved) {
                        lp.x = (startX + dx).toInt().coerceIn(0, dm.widthPixels - w)
                        lp.y = (startY + dy).toInt().coerceIn(0, dm.heightPixels - h)
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved && System.currentTimeMillis() - downAt > 600) {
                        // Toque longo: esconde até à próxima ligação ao carro.
                        dismissBubble()
                        android.widget.Toast.makeText(this, "Botão escondido até à próxima ligação ao carro", android.widget.Toast.LENGTH_SHORT).show()
                    } else if (moved) {
                        // Encosta ao lado mais próximo.
                        lp.x = if (lp.x + w / 2 < dm.widthPixels / 2) (8 * d).toInt() else dm.widthPixels - w - (8 * d).toInt()
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                        Store.bubbleX = lp.x; Store.bubbleY = lp.y
                    } else if (e.y < topH) {
                        try {
                            // Carro: painel pequeno com os atalhos; o Waze continua visível.
                            startActivity(Intent(this, pt.jq.meu308.QuickPanelActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                        } catch (_: Exception) {}
                    } else openNewestMessage()
                    true
                }
                else -> false
            }
        }
        try { wm.addView(v, lp); bubble = v; bubbleLp = lp; updateBadge(pt.jq.meu308.msg.Messages.conversations.value) } catch (e: Exception) { Store.log("Botão flutuante: ${e.message}") }
    }

    private fun newConversations(list: List<pt.jq.meu308.msg.Conversation>): List<pt.jq.meu308.msg.Conversation> {
        val now = System.currentTimeMillis()
        // Só as mensagens que chegaram depois de ligar ao carro.
        return list.filter { it.unread && it.updated >= Store.connectedAt && now - it.updated < 3 * 3600_000L }
    }

    /** Parte de baixo do botão: vai logo para a mensagem mais recente ("Tem uma mensagem de… Quer ouvir?"). */
    private fun openNewestMessage() {
        val c = newConversations(pt.jq.meu308.msg.Messages.conversations.value).maxByOrNull { it.updated }
        if (c == null) {
            android.widget.Toast.makeText(this, "Sem mensagens novas", android.widget.Toast.LENGTH_SHORT).show(); return
        }
        hideCard()
        try {
            startActivity(Intent(this, pt.jq.meu308.VoiceActivity::class.java).putExtra(CarModeActivity.EXTRA_CONV, c.key)
                .putExtra(CarModeActivity.EXTRA_ACTION, "voice")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        } catch (_: Exception) {}
    }

    fun refreshBadge() = updateBadge(pt.jq.meu308.msg.Messages.conversations.value)

    fun hideBubble() {
        bubble?.let { try { getSystemService(WindowManager::class.java).removeView(it) } catch (_: Exception) {} }
        bubble = null; bubbleChat = null; bubbleCount = null; bubbleMsgs = null
        hideCard()
    }

    private var bubbleChat: ImageView? = null
    private var bubbleCount: android.widget.TextView? = null
    private var bubbleMsgs: View? = null

    /** Número de conversas novas na parte de baixo do botão; fica verde quando há mensagens. */
    private fun updateBadge(list: List<pt.jq.meu308.msg.Conversation>) {
        val n = newConversations(list).size
        val on = n > 0
        bubbleCount?.apply {
            text = if (n > 9) "9+" else "$n"; visibility = if (on) View.VISIBLE else View.GONE
            setTextColor(0xFF141C26.toInt())
        }
        bubbleChat?.setColorFilter(if (on) 0xFF141C26.toInt() else 0xFF6B7785.toInt())
        (bubbleMsgs?.background as? GradientDrawable)?.setColor(if (on) 0xFF5CC8A1.toInt() else 0xFF1E2733.toInt())
        if (n == 0) try { getSystemService(NotificationManager::class.java).cancel(5) } catch (_: Exception) {}
    }

    // ---------- aviso de mensagem por cima do Waze ----------
    private var card: View? = null
    private val hideCardRunnable = Runnable { hideCard() }

    fun hideCard() {
        handler.removeCallbacks(hideCardRunnable)
        card?.let { try { getSystemService(WindowManager::class.java).removeView(it) } catch (_: Exception) {} }
        card = null
    }

    /** Cartão grande no topo do ecrã: quem enviou, o texto e os botões Ouvir / Responder / Fechar. */
    fun showMessageCard(c: pt.jq.meu308.msg.Conversation) {
        if (!Settings.canDrawOverlays(this)) { notifyMessage(c); return }
        hideCard()
        val d = resources.displayMetrics.density
        fun px(v: Int) = (v * d).toInt()
        fun rounded(color: Int, stroke: Int? = null) = GradientDrawable().apply {
            cornerRadius = 18 * d; setColor(color); stroke?.let { setStroke(px(2), it) }
        }
        fun label(text: String, size: Float, color: Int, bold: Boolean = false, lines: Int = 1) = android.widget.TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color); maxLines = lines
            ellipsize = android.text.TextUtils.TruncateAt.END
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val panel = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = rounded(0xFF1E2935.toInt(), 0xFFF4A73B.toInt())
            setPadding(px(16), px(14), px(16), px(14))
            elevation = 12 * d
        }
        panel.addView(label(c.title, 21f, 0xFFEEF2F5.toInt(), bold = true))
        panel.addView(label("Mensagem nova no ${c.app}", 14f, 0xFF8EA0B2.toInt()))
        val preview = c.messages.lastOrNull { !it.mine }?.let { if (c.isGroup) "${it.sender}: ${it.text}" else it.text } ?: ""
        panel.addView(label(preview, 18f, 0xFFEEF2F5.toInt(), lines = 3).apply { setPadding(0, px(8), 0, px(12)) })

        val row = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        fun button(text: String, bg: Int, fg: Int, onClick: (android.widget.TextView) -> Unit) =
            label(text, 18f, fg, bold = true).apply {
                gravity = Gravity.CENTER; background = rounded(bg)
                setOnClickListener { onClick(this) }
                row.addView(this, android.widget.LinearLayout.LayoutParams(0, px(64), 1f).apply { marginEnd = px(8) })
            }
        fun openVoice() {
            hideCard()
            try {
                // Painel pequeno no fundo; o Waze continua visível.
                startActivity(Intent(this, pt.jq.meu308.VoiceActivity::class.java).putExtra(CarModeActivity.EXTRA_CONV, c.key)
                    .putExtra(CarModeActivity.EXTRA_ACTION, "voice")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            } catch (_: Exception) {}
        }
        button("Abrir", 0xFFF4A73B.toInt(), 0xFF141C26.toInt()) { openVoice() }
        panel.setOnClickListener { openVoice() }
        button("Fechar", 0xFF283645.toInt(), 0xFFEEF2F5.toInt()) { hideCard(); pt.jq.meu308.msg.Speaker.stop() }
        panel.addView(row)

        val wrap = android.widget.FrameLayout(this).apply {
            setPadding(px(10), px(36), px(10), 0)
            addView(panel)
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP }
        try {
            getSystemService(WindowManager::class.java).addView(wrap, lp)
            card = wrap
            handler.postDelayed(hideCardRunnable, 45_000)
        } catch (e: Exception) {
            Store.log("Aviso de mensagem: ${e.message}"); notifyMessage(c)
        }
    }

    /** Aviso por cima do Waze quando chega uma mensagem com o telemóvel ligado ao carro. */
    fun notifyMessage(c: pt.jq.meu308.msg.Conversation) {
        try {
            fun open(req: Int, action: String) = PendingIntent.getActivity(
                this, req,
                Intent(this, CarModeActivity::class.java).putExtra(CarModeActivity.EXTRA_CONV, c.key)
                    .putExtra(CarModeActivity.EXTRA_ACTION, action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val last = c.messages.lastOrNull { !it.mine }?.text ?: ""
            val b = NotificationCompat.Builder(this, CH_CAR)
                .setSmallIcon(R.drawable.ic_car)
                .setContentTitle("${c.title} (${c.app})")
                .setContentText(last)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setAutoCancel(true)
                .setTimeoutAfter(5 * 60_000L)
                .setContentIntent(open(10, "open"))
                .addAction(0, "Ouvir", open(11, "read"))
            if (c.reply != null) b.addAction(0, "Responder", open(12, "reply"))
            getSystemService(NotificationManager::class.java).notify(5, b.build())
        } catch (_: SecurityException) {}
    }

    /** Esconde o botão enquanto o Modo carro está à frente. */
    fun setBubbleHidden(hidden: Boolean) {
        if (!hidden && bubble == null && !bubbleDismissed && Store.status.value.connected) showBubble()
        bubble?.visibility = if (hidden) View.GONE else View.VISIBLE
    }

    fun dismissBubble() { bubbleDismissed = true; hideBubble() }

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
        hideBubble()
        watchCalls(false)
        try { getSystemService(NotificationManager::class.java).cancel(4) } catch (_: Exception) {}
        updateNotification("À espera do carro…")
        Store.log("Simulação: carro desligado")
        scheduleClose()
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
            nm.createNotificationChannel(NotificationChannel(CH_FUEL, "Abastecimentos", NotificationManager.IMPORTANCE_HIGH))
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
            val n = NotificationCompat.Builder(this, CH_FUEL)
                .setSmallIcon(R.drawable.ic_fuel)
                .setContentTitle("Abasteceu cerca de ${"%.0f".format(Locale.getDefault(), liters)} L")
                .setContentText("Que preço pagou por litro? Toque para indicar.")
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            getSystemService(NotificationManager::class.java).notify(6, n)
            Store.log("Aviso de abastecimento mostrado")
        } catch (_: SecurityException) { Store.log("Aviso de abastecimento: sem permissão de notificações") }
    }

    companion object {
        @Volatile var isRunning = false
        @Volatile var instance: CarLinkService? = null
        @Volatile var inCall = false

        /** Nova mensagem com o carro ligado: aviso e contador no botão. */
        fun newMessage(c: pt.jq.meu308.msg.Conversation) {
            val s = instance ?: return
            // Por defeito só o contador no botão; o aviso grande só se for escolhido nas Definições.
            s.handler.post { if (Store.messageCard || s.bubble == null) s.showMessageCard(c) else s.refreshBadge() }
        }

        /** Chamado depois de a permissão "Telefone" ser dada, para começar a seguir as chamadas. */
        fun refreshCalls() { instance?.let { s -> s.handler.post { if (Store.status.value.connected) s.watchCalls(true) } } }

        /** Mostra/esconde o botão flutuante (chamado pela UI, na thread principal). */
        fun bubbleHidden(hidden: Boolean) { instance?.setBubbleHidden(hidden) }
        fun dismissBubble() { instance?.dismissBubble() }
        fun refreshBubble() {
            val s = instance ?: return
            if (Store.bubble && Store.status.value.connected) s.showBubble() else s.hideBubble()
        }
        const val ACTION_STOP = "pt.jq.meu308.STOP"
        private const val NOTIF_ID = 1
        private const val IDLE_TIMEOUT_MS = 120_000L
        private const val CH_SERVICE = "servico"
        private const val CH_TRIPS = "viagens"
        private const val CH_FUEL = "abastecimentos"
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
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        Store.init(context)
        if (intent.action == BluetoothDevice.ACTION_ACL_CONNECTED) {
            @Suppress("DEPRECATION")
            val d: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            val nm = try { d?.name } catch (_: Exception) { null } ?: "?"
            val isCar = d != null && (if (Store.carAddress.isNotEmpty()) d.address.equals(Store.carAddress, ignoreCase = true) else looksLikeCar(d, nm))
            if (isCar) setSpeakerVolume(context)
        }
        if (intent.action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
            @Suppress("DEPRECATION")
            val d: BluetoothDevice? = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            val isCar = d != null && Store.carAddress.isNotEmpty() && d.address.equals(Store.carAddress, ignoreCase = true)
            if (isCar) lowerSpeakerVolume(context)
            return
        }
        if (CarLinkService.isRunning) return
        if (!Store.alwaysOn) {
            // Só arranca quando liga um dispositivo Bluetooth — e, se já conhecemos o carro, só o carro.
            if (intent.action != BluetoothDevice.ACTION_ACL_CONNECTED) return
            @Suppress("DEPRECATION")
            val dev: BluetoothDevice = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE) ?: return
            val name = try { dev.name } catch (_: Exception) { null } ?: "?"
            val known = Store.carAddress
            if (known.isNotEmpty()) {
                if (!dev.address.equals(known, ignoreCase = true)) return
            } else if (!looksLikeCar(dev, name)) {
                Store.log("Bluetooth: $name ligou-se, não parece o carro — ignorado")
                return
            }
            Store.log("Bluetooth: $name ligou-se — a acordar a app")
        }
        try { CarLinkService.start(context) } catch (_: Exception) {}
    }

    /**
     * O Bluetooth do carro liga-se um pouco antes de o som passar para o carro. Nesse instante a saída
     * ativa ainda é a coluna do telemóvel: ajusta-se o volume dela (usado pelo Waze "pela coluna do telemóvel").
     */
    private fun setSpeakerVolume(ctx: Context) {
        val pct = Store.speakerVolume
        if (pct <= 0) return
        try {
            val am = ctx.getSystemService(android.media.AudioManager::class.java)
            @Suppress("DEPRECATION")
            if (am.isBluetoothA2dpOn) { Store.log("Volume da coluna: o som já estava no carro, não alterado"); return }
            val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            val target = (max * pct / 100.0).toInt().coerceIn(1, max)
            if (am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) < target) {
                am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0)
                Store.log("Volume da coluna do telemóvel posto a $pct%")
            }
        } catch (e: Exception) {
            Store.log("Volume da coluna: ${e.message}")
        }
    }

    /** Saiu do carro: o som volta à coluna do telemóvel; baixa-a para o volume escolhido (ex.: 20%). */
    private fun lowerSpeakerVolume(ctx: Context) {
        val pct = Store.speakerVolumeOff
        if (pct <= 0) return
        val pending = goAsync()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try {
                val am = ctx.getSystemService(android.media.AudioManager::class.java)
                @Suppress("DEPRECATION")
                if (!am.isBluetoothA2dpOn) {
                    val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                    val target = (max * pct / 100.0).toInt().coerceIn(1, max)
                    if (am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) > target) {
                        am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, target, 0)
                        Store.log("Saiu do carro: volume da coluna do telemóvel baixado para $pct%")
                    }
                }
            } catch (e: Exception) {
                Store.log("Volume da coluna: ${e.message}")
            } finally { pending.finish() }
        }, 2500)
    }

    /** Antes de conhecer o carro: só rádios de carro / mãos-livres, ou nomes como "Peugeot". */
    @SuppressLint("MissingPermission")
    private fun looksLikeCar(dev: BluetoothDevice, name: String): Boolean {
        val n = name.lowercase()
        if (listOf("peugeot", "308", "smeg", "psa", "my car", "mycar").any { it in n }) return true
        val cls = try { dev.bluetoothClass } catch (_: Exception) { null } ?: return false
        return cls.deviceClass == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO ||
            cls.deviceClass == android.bluetooth.BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE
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
