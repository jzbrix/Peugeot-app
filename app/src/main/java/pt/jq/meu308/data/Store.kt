package pt.jq.meu308.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import pt.jq.meu308.protocol.Trip
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Estado da ligação ao carro (mostrado na UI). */
data class CarStatus(
    val serviceRunning: Boolean = false,
    val connected: Boolean = false,
    val headUnit: String? = null,
    val activated: Boolean? = null,
    val pendingTrips: Boolean? = null,
    val lastContact: Long? = null,
    val lastError: String? = null,
)

/** Preço do combustível a partir de uma data (segundos). */
data class FuelPrice(val since: Long, val eurPerLiter: Double)

/** Abastecimento detetado pela subida do nível de combustível entre viagens. */
data class Refuel(val date: Long, val fromPct: Int, val toPct: Int, val liters: Double, val price: Double? = null)

/** Litros gastos numa viagem (o carro envia microlitros). */
val Trip.liters: Double get() = consumption / 1_000_000.0

/** Guarda viagens, registo e definições no armazenamento interno da app. */
object Store {
    private lateinit var dir: File
    private lateinit var appCtx: Context

    private val _trips = MutableStateFlow<List<Trip>>(emptyList())
    val trips: StateFlow<List<Trip>> = _trips

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    val status = MutableStateFlow(CarStatus())

    private val _prices = MutableStateFlow<List<FuelPrice>>(emptyList())
    val prices: StateFlow<List<FuelPrice>> = _prices

    private val _refuels = MutableStateFlow<List<Refuel>>(emptyList())
    val refuels: StateFlow<List<Refuel>> = _refuels

    /** Muda quando a foto do carro é alterada (para a UI recarregar). */
    val carPhotoVersion = MutableStateFlow(0)

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        appCtx = ctx.applicationContext
        dir = appCtx.filesDir
        _trips.value = loadTrips()
        _prices.value = loadArray("precos.json") { FuelPrice(it.getLong("since"), it.getDouble("eur")) }.sortedBy { it.since }
        _refuels.value = loadArray("abastecimentos.json") {
            Refuel(it.getLong("date"), it.getInt("from"), it.getInt("to"), it.getDouble("liters"),
                if (it.has("price")) it.getDouble("price") else null)
        }.sortedByDescending { it.date }
        _lastBackup.value = prefs.getLong("lastBackup", 0L)
        val lf = File(dir, "registo.txt")
        if (lf.exists()) _log.value = lf.readLines().takeLast(500)
    }

    // ---------- definições ----------
    private val prefs get() = appCtx.getSharedPreferences("meu308", Context.MODE_PRIVATE)

    var vin: String
        get() = prefs.getString("vin", "") ?: ""
        set(v) = prefs.edit().putString("vin", v.trim().uppercase()).apply()

    var tankLiters: Int
        get() = prefs.getInt("tank", 53)
        set(v) = prefs.edit().putInt("tank", v).apply()

    // ---------- combustível ----------
    fun priceAt(sec: Long): Double? =
        _prices.value.lastOrNull { it.since <= sec }?.eurPerLiter ?: _prices.value.firstOrNull()?.eurPerLiter

    /**
     * Custo por litro do gasóleo que está no depósito num dado momento.
     * Em cada abastecimento mistura o que lá estava com o que entrou, ao preço pago:
     * ex.: 14% a 1,90 € + 86% a 2,00 € → 1,986 €/L até ao abastecimento seguinte.
     */
    fun tankPriceAt(sec: Long): Double? {
        var cur = _prices.value.firstOrNull()?.eurPerLiter ?: return null
        val before = _refuels.value.filter { it.date <= sec }.sortedBy { it.date }
        if (before.isEmpty()) return priceAt(sec)
        for (r in before) {
            val paid = r.price ?: priceAt(r.date) ?: cur
            // Mistura o que havia no depósito com os litros que entraram (estimados ou corrigidos à mão).
            val had = r.fromPct / 100.0 * tankLiters
            cur = if (had + r.liters > 0) (had * cur + r.liters * paid) / (had + r.liters) else paid
        }
        return cur
    }

    fun costOf(t: Trip): Double? = tankPriceAt(t.startDate)?.let { it * t.liters }

    /** Preço pago num abastecimento (o indicado, ou o que estava em vigor). */
    fun paidAt(r: Refuel): Double? = r.price ?: priceAt(r.date)

    /** Litros estimados pelo nível do depósito (antes de qualquer correção). */
    fun estimatedLiters(r: Refuel) = (r.toPct - r.fromPct) / 100.0 * tankLiters

    @Synchronized
    fun setRefuel(r: Refuel, liters: Double, eur: Double) {
        val list = _refuels.value.map { if (it.date == r.date) it.copy(liters = liters, price = eur) else it }
        _refuels.value = list
        saveRefuels(list)
        // Passa a ser o preço em vigor a partir desse abastecimento (até haver outro).
        setPrice(eur, r.date)
    }

    @Synchronized
    fun setPrice(eur: Double, since: Long = System.currentTimeMillis() / 1000) {
        val list = (_prices.value.filter { it.since != since } + FuelPrice(since, eur)).sortedBy { it.since }
        _prices.value = list
        saveArray("precos.json", list) { JSONObject().put("since", it.since).put("eur", it.eurPerLiter) }
        scheduleBackup()
        log("Preço do combustível: %.3f €/L".format(Locale.US, eur))
    }

    @Synchronized
    fun deleteRefuel(r: Refuel) {
        val list = _refuels.value - r
        _refuels.value = list
        saveRefuels(list)
    }

    private fun saveRefuels(list: List<Refuel>) {
        saveArray("abastecimentos.json", list) { it.toJson() }
        scheduleBackup()
    }

    private fun Refuel.toJson() = JSONObject().put("date", date).put("from", fromPct).put("to", toPct).put("liters", liters)
        .apply { price?.let { p -> put("price", p) } }
    private fun refuelFromJson(o: JSONObject) = Refuel(o.getLong("date"), o.getInt("from"), o.getInt("to"), o.getDouble("liters"),
        if (o.has("price")) o.getDouble("price") else null)

    /** Se o nível subiu em relação à viagem anterior, regista um abastecimento. */
    private fun detectRefuel(list: List<Trip>, t: Trip): Refuel? {
        val prev = list.filter { it.endDate <= t.startDate && it !== t }.maxByOrNull { it.endDate } ?: return null
        val rise = t.fuelLevel - prev.fuelLevel
        if (rise < 8 || t.fuelLevel > 100) return null
        if (_refuels.value.any { it.date in prev.endDate..t.startDate }) return null
        val r = Refuel(t.startDate, prev.fuelLevel, t.fuelLevel, rise / 100.0 * tankLiters)
        val l = (_refuels.value + r).sortedByDescending { it.date }
        _refuels.value = l
        saveRefuels(l)
        log("Abastecimento detetado: ${prev.fuelLevel}% → ${t.fuelLevel}% (~%.0f L)".format(Locale.US, r.liters))
        return r
    }

    /** Último abastecimento detetado nesta sessão (para notificar). */
    var lastDetectedRefuel: Refuel? = null
        private set

    // ---------- foto do carro ----------
    fun carPhotoFile() = File(dir, "carro.jpg")

    fun setCarPhoto(bytes: ByteArray?) {
        if (bytes == null) carPhotoFile().delete() else carPhotoFile().writeBytes(bytes)
        carPhotoVersion.value++
    }

    private fun <T> loadArray(name: String, f: (JSONObject) -> T): List<T> = try {
        val file = File(dir, name)
        if (!file.exists()) emptyList() else JSONArray(file.readText()).let { a -> (0 until a.length()).map { f(a.getJSONObject(it)) } }
    } catch (e: Exception) { emptyList() }

    private fun <T> saveArray(name: String, list: List<T>, f: (T) -> JSONObject) {
        val a = JSONArray(); list.forEach { a.put(f(it)) }
        val tmp = File(dir, "$name.tmp"); tmp.writeText(a.toString()); tmp.renameTo(File(dir, name))
    }

    /** Diferença (em dias) entre o relógio do carro e o do telemóvel. */
    /** Endereço Bluetooth do rádio do carro (aprendido na primeira ligação). */
    var carAddress: String
        get() = prefs.getString("carAddress", "") ?: ""
        set(v) = prefs.edit().putString("carAddress", v).apply()

    /** Manter o serviço sempre à escuta (notificação permanente). */
    var alwaysOn: Boolean
        get() = prefs.getBoolean("alwaysOn", false)
        set(v) = prefs.edit().putBoolean("alwaysOn", v).apply()

    /** App de navegação: "waze" ou "google". */
    var navApp: String
        get() = prefs.getString("navApp", "waze") ?: "waze"
        set(v) = prefs.edit().putString("navApp", v).apply()

    /** Abrir o Modo carro quando o telemóvel se liga ao carro. */
    var carModeAuto: Boolean
        get() = prefs.getBoolean("carModeAuto", true)
        set(v) = prefs.edit().putBoolean("carModeAuto", v).apply()

    /** Abrir também a app de navegação quando se liga ao carro. */
    var navAuto: Boolean
        get() = prefs.getBoolean("navAuto", false)
        set(v) = prefs.edit().putBoolean("navAuto", v).apply()

    /** Casa (latitude,longitude) ou vazio. */
    var home: String
        get() = prefs.getString("home", "") ?: ""
        set(v) = prefs.edit().putString("home", v).apply()

    /** Ler mensagens novas em voz alta quando ligado ao carro. */
    var readAloud: Boolean
        get() = prefs.getBoolean("readAloud2", false)
        set(v) = prefs.edit().putBoolean("readAloud2", v).apply()

    /** Botão flutuante do Modo carro por cima das outras apps. */
    var bubble: Boolean
        get() = prefs.getBoolean("bubble", true)
        set(v) = prefs.edit().putBoolean("bubble", v).apply()

    var bubbleX: Int
        get() = prefs.getInt("bubbleX", -1)
        set(v) = prefs.edit().putInt("bubbleX", v).apply()

    var bubbleY: Int
        get() = prefs.getInt("bubbleY", -1)
        set(v) = prefs.edit().putInt("bubbleY", v).apply()

    /** Voltar à navegação quando termina uma chamada. */
    var returnToNav: Boolean
        get() = prefs.getBoolean("returnToNav", true)
        set(v) = prefs.edit().putBoolean("returnToNav", v).apply()

    /** Volume da coluna do telemóvel a aplicar ao ligar ao carro (0 = não mexer). Para o Waze pela coluna do telemóvel. */
    var speakerVolume: Int
        get() = prefs.getInt("speakerVolume", 80)
        set(v) = prefs.edit().putInt("speakerVolume", v).apply()

    /** Saída da voz: "call" (canal de chamada do carro), "phone" (coluna do telemóvel) ou "media" (Bluetooth música). */
    var voiceOutput: String
        get() = prefs.getString("voiceOutput", "call") ?: "call"
        set(v) = prefs.edit().putString("voiceOutput", v).apply()

    /** Notificação no fim de cada viagem. */
    var tripNotifications: Boolean
        get() = prefs.getBoolean("tripNotifications", false)
        set(v) = prefs.edit().putBoolean("tripNotifications", v).apply()

    /** Fechar a app e o Modo carro quando o carro se desliga. */
    var closeOnDisconnect: Boolean
        get() = prefs.getBoolean("closeOnDisconnect", true)
        set(v) = prefs.edit().putBoolean("closeOnDisconnect", v).apply()

    /** Muda quando as janelas da app devem fechar (o carro desligou-se). */
    val closeEvent = MutableStateFlow(0L)

    /** Só abrir o Modo carro / navegação sozinhos se o telemóvel estiver desbloqueado (não no bolso). */
    var onlyWhenUnlocked: Boolean
        get() = prefs.getBoolean("onlyWhenUnlocked", true)
        set(v) = prefs.edit().putBoolean("onlyWhenUnlocked", v).apply()

    /** Volume da coluna do telemóvel ao desligar do carro (0 = não mexer). Só baixa. */
    var speakerVolumeOff: Int
        get() = prefs.getInt("speakerVolumeOff", 20)
        set(v) = prefs.edit().putInt("speakerVolumeOff", v).apply()

    /** Quando o telemóvel se ligou ao carro (para só contar mensagens novas). */
    @Volatile var connectedAt: Long = 0L

    /** Aviso grande por cima do Waze quando chega uma mensagem (senão só o contador no botão). */
    var messageCard: Boolean
        get() = prefs.getBoolean("messageCard", false)
        set(v) = prefs.edit().putBoolean("messageCard", v).apply()

    var dayOffset: Int
        get() = prefs.getInt("dayOffset", 0)
        set(v) = prefs.edit().putInt("dayOffset", v).apply()

    /** Aprende a diferença de dias e corrige as viagens já guardadas. */
    @Synchronized
    fun learnDayOffset(days: Int) {
        val old = dayOffset
        if (days == old) return
        dayOffset = days
        val delta = (days - old) * 86400L
        val list = _trips.value.map { it.copy(startDate = it.startDate + delta, endDate = it.endDate + delta) }
        _trips.value = list
        saveTrips(list)
        log("Relógio do carro com $days dia(s) de diferença — datas corrigidas")
    }

    // ---------- viagens ----------
    @Synchronized
    fun addTrip(t: Trip): Boolean {
        val cur = _trips.value
        val exists = cur.any { it.number == t.number && it.startDate == t.startDate }
        if (exists) return false
        val list = (cur + t).sortedByDescending { it.startDate }
        _trips.value = list
        saveTrips(list)
        lastDetectedRefuel = detectRefuel(list, t)
        return true
    }

    /** Move as datas de todas as viagens guardadas (correção manual). */
    @Synchronized
    fun shiftAllTrips(days: Int) {
        val delta = days * 86400L
        val list = _trips.value.map { it.copy(startDate = it.startDate + delta, endDate = it.endDate + delta) }
        _trips.value = list
        saveTrips(list)
        log("Datas das viagens movidas ${if (days > 0) "+" else ""}$days dia(s)")
    }

    @Synchronized
    fun deleteTrip(t: Trip) {
        val list = _trips.value.filterNot { it.number == t.number && it.startDate == t.startDate }
        _trips.value = list
        saveTrips(list)
    }

    @Synchronized
    fun deleteAllTrips() {
        _trips.value = emptyList()
        saveTrips(emptyList())
    }

    private fun tripsFile() = File(dir, "viagens.json")

    private fun saveTrips(list: List<Trip>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        val tmp = File(dir, "viagens.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(tripsFile())
        scheduleBackup()
    }

    private fun loadTrips(): List<Trip> = try {
        val f = tripsFile()
        if (!f.exists()) emptyList() else {
            val arr = JSONArray(f.readText())
            (0 until arr.length()).map { tripFromJson(arr.getJSONObject(it)) }.sortedByDescending { it.startDate }
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun exportJson(): String = exportAll()

    // ---------- cópia de segurança ----------
    private val noBackupKeys = setOf("backupUri", "lastBackup", "lastBackupError")

    /** Todos os dados num só ficheiro: viagens, abastecimentos, preços e definições. */
    fun exportAll(): String {
        val settings = JSONObject()
        prefs.all.forEach { (k, v) ->
            if (k in noBackupKeys || v == null) return@forEach
            settings.put(k, JSONObject().put("t", when (v) { is Boolean -> "b"; is Int -> "i"; is Long -> "l"; is Float -> "f"; else -> "s" })
                .put("v", if (v is Set<*>) JSONArray(v.toList()) else v))
        }
        return JSONObject()
            .put("app", "Meu 308").put("formato", 1).put("exportado", System.currentTimeMillis() / 1000)
            .put("viagens", JSONArray().also { a -> _trips.value.forEach { a.put(it.toJson()) } })
            .put("abastecimentos", JSONArray().also { a -> _refuels.value.forEach { a.put(it.toJson()) } })
            .put("precos", JSONArray().also { a -> _prices.value.forEach { a.put(JSONObject().put("since", it.since).put("eur", it.eurPerLiter)) } })
            .put("definicoes", settings)
            .toString(1)
    }

    /** Junta os dados de uma cópia aos que já existem (nada é apagado). Devolve um resumo. */
    @Synchronized
    fun importAll(text: String): String {
        val o = JSONObject(text)
        // Também aceita o formato antigo (só uma lista de viagens).
        val tripsArr = if (o.has("viagens")) o.getJSONArray("viagens") else JSONArray(text)
        val incoming = (0 until tripsArr.length()).map { tripFromJson(tripsArr.getJSONObject(it)) }
        val cur = _trips.value
        val newTrips = incoming.filter { t -> cur.none { it.number == t.number && it.startDate == t.startDate } }
        val trips = (cur + newTrips).sortedByDescending { it.startDate }
        _trips.value = trips; saveTrips(trips)
        var nRef = 0
        if (o.has("abastecimentos")) {
            val a = o.getJSONArray("abastecimentos")
            val inc = (0 until a.length()).map { refuelFromJson(a.getJSONObject(it)) }
            val have = _refuels.value.associateBy { it.date }.toMutableMap()
            inc.forEach { r -> val old = have[r.date]; if (old == null || (old.price == null && r.price != null)) { if (old == null) nRef++; have[r.date] = r } }
            val l = have.values.sortedByDescending { it.date }
            _refuels.value = l; saveRefuels(l)
        }
        if (o.has("precos")) {
            val a = o.getJSONArray("precos")
            val inc = (0 until a.length()).map { a.getJSONObject(it).let { p -> FuelPrice(p.getLong("since"), p.getDouble("eur")) } }
            val l = (_prices.value.filter { p -> inc.none { it.since == p.since } } + inc).sortedBy { it.since }
            _prices.value = l
            saveArray("precos.json", l) { JSONObject().put("since", it.since).put("eur", it.eurPerLiter) }
        }
        if (o.has("definicoes")) {
            val d = o.getJSONObject("definicoes"); val e = prefs.edit()
            d.keys().forEach { k ->
                if (k in noBackupKeys) return@forEach
                val x = d.getJSONObject(k)
                when (x.getString("t")) {
                    "b" -> e.putBoolean(k, x.getBoolean("v")); "i" -> e.putInt(k, x.getInt("v"))
                    "l" -> e.putLong(k, x.getLong("v")); "f" -> e.putFloat(k, x.getDouble("v").toFloat())
                    else -> if (x.get("v") is String) e.putString(k, x.getString("v"))
                }
            }
            e.apply()
        }
        val msg = "Importado: ${newTrips.size} viagens novas, $nRef abastecimentos novos"
        log(msg)
        return msg
    }

    /** Ficheiro no Google Drive (ou noutro sítio) onde a cópia automática é escrita. */
    var backupUri: String
        get() = prefs.getString("backupUri", "") ?: ""
        set(v) = prefs.edit().putString("backupUri", v).apply()
    private val _lastBackup = MutableStateFlow(0L)
    val lastBackup: StateFlow<Long> = _lastBackup

    private val backupHandler by lazy { android.os.Handler(android.os.HandlerThread("copia").apply { start() }.looper) }
    private val backupRunnable = Runnable { backupNow() }

    /** Faz a cópia uns segundos depois da última alteração (junta várias viagens seguidas numa só cópia). */
    fun scheduleBackup() {
        if (!::appCtx.isInitialized || backupUri.isEmpty()) return
        backupHandler.removeCallbacks(backupRunnable)
        backupHandler.postDelayed(backupRunnable, 20_000)
    }

    /** Escreve a cópia agora. Devolve true se correu bem. */
    fun backupNow(): Boolean {
        val u = backupUri.ifEmpty { return false }
        return try {
            appCtx.contentResolver.openOutputStream(android.net.Uri.parse(u), "wt")!!.use { it.write(exportAll().toByteArray()) }
            val now = System.currentTimeMillis() / 1000
            prefs.edit().putLong("lastBackup", now).remove("lastBackupError").apply()
            _lastBackup.value = now
            log("Cópia de segurança guardada")
            true
        } catch (e: Exception) {
            prefs.edit().putString("lastBackupError", e.message ?: "erro").apply()
            log("Cópia de segurança falhou: ${e.message}")
            false
        }
    }
    val lastBackupError: String? get() = prefs.getString("lastBackupError", null)

    // ---------- registo ----------
    private val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.getDefault())

    @Synchronized
    fun log(msg: String) {
        val line = "${fmt.format(Date())}  $msg"
        _log.value = (_log.value + line).takeLast(500)
        try {
            val f = File(dir, "registo.txt")
            f.appendText(line + "\n")
            if (f.length() > 512 * 1024) f.writeText(_log.value.joinToString("\n") + "\n")
        } catch (_: Exception) {}
    }

    @Synchronized
    fun clearLog() {
        _log.value = emptyList()
        File(dir, "registo.txt").delete()
    }
}

private fun Double?.orNull(): Any = this ?: JSONObject.NULL

fun Trip.toJson(): JSONObject = JSONObject().apply {
    put("number", number); put("startDate", startDate); put("startKm", startKm)
    put("startLat", startLat.orNull()); put("startLon", startLon.orNull())
    put("endDate", endDate); put("endKm", endKm)
    put("endLat", endLat.orNull()); put("endLon", endLon.orNull())
    put("destLat", destLat.orNull()); put("destLon", destLon.orNull())
    put("consumption", consumption); put("maintenanceKm", maintenanceKm)
    put("maintenanceDays", maintenanceDays); put("maintenancePassed", maintenancePassed)
    put("fuelLevel", fuelLevel); put("fuelAutonomy", fuelAutonomy)
    put("otherEnergyType", otherEnergyType); put("otherEnergyLevel", otherEnergyLevel)
    put("otherEnergyAutonomy", otherEnergyAutonomy)
    put("endAddress", endAddress ?: JSONObject.NULL); put("destAddress", destAddress ?: JSONObject.NULL)
    put("raw", rawHex)
}

private fun JSONObject.optD(k: String): Double? = if (isNull(k)) null else optDouble(k)
private fun JSONObject.optS(k: String): String? = if (isNull(k)) null else optString(k)

fun tripFromJson(o: JSONObject) = Trip(
    number = o.getInt("number"), startDate = o.getLong("startDate"), startKm = o.getDouble("startKm"),
    startLat = o.optD("startLat"), startLon = o.optD("startLon"),
    endDate = o.getLong("endDate"), endKm = o.getDouble("endKm"),
    endLat = o.optD("endLat"), endLon = o.optD("endLon"),
    destLat = o.optD("destLat"), destLon = o.optD("destLon"),
    consumption = o.optLong("consumption"), maintenanceKm = o.optLong("maintenanceKm"),
    maintenanceDays = o.optInt("maintenanceDays"), maintenancePassed = o.optBoolean("maintenancePassed"),
    fuelLevel = o.optInt("fuelLevel"), fuelAutonomy = o.optInt("fuelAutonomy"),
    otherEnergyType = o.optInt("otherEnergyType"), otherEnergyLevel = o.optInt("otherEnergyLevel"),
    otherEnergyAutonomy = o.optInt("otherEnergyAutonomy"),
    endAddress = o.optS("endAddress"), destAddress = o.optS("destAddress"),
    rawHex = o.optString("raw"),
)
