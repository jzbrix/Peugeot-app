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

/** Guarda viagens, registo e definições no armazenamento interno da app. */
object Store {
    private lateinit var dir: File
    private lateinit var appCtx: Context

    private val _trips = MutableStateFlow<List<Trip>>(emptyList())
    val trips: StateFlow<List<Trip>> = _trips

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    val status = MutableStateFlow(CarStatus())

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        appCtx = ctx.applicationContext
        dir = appCtx.filesDir
        _trips.value = loadTrips()
        val lf = File(dir, "registo.txt")
        if (lf.exists()) _log.value = lf.readLines().takeLast(500)
    }

    // ---------- definições ----------
    private val prefs get() = appCtx.getSharedPreferences("meu308", Context.MODE_PRIVATE)

    var vin: String
        get() = prefs.getString("vin", "") ?: ""
        set(v) = prefs.edit().putString("vin", v.trim().uppercase()).apply()

    /** Diferença (em dias) entre o relógio do carro e o do telemóvel. */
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

    fun exportJson(): String = JSONArray().also { a -> _trips.value.forEach { a.put(it.toJson()) } }.toString(2)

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
