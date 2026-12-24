package pt.jq.meu308.ui

import pt.jq.meu308.protocol.Trip
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

val PT: Locale = Locale("pt", "PT")

fun fmtNum(v: Double, decimals: Int = 0): String =
    NumberFormat.getNumberInstance(PT).apply { minimumFractionDigits = decimals; maximumFractionDigits = decimals }.format(v)

fun fmtKm(v: Double) = fmtNum(v, if (v < 100) 1 else 0) + " km"
fun fmtEur(v: Double) = fmtNum(v, 2) + " €"

fun fmtTime(sec: Long): String = if (sec <= 0) "—" else SimpleDateFormat("HH:mm", PT).format(Date(sec * 1000))
fun fmtDateLong(sec: Long): String = SimpleDateFormat("EEEE, d 'de' MMMM", PT).format(Date(sec * 1000)).replaceFirstChar { it.uppercase() }
fun fmtDateShort(sec: Long): String = SimpleDateFormat("d MMM yyyy, HH:mm", PT).format(Date(sec * 1000))
fun fmtDay(sec: Long): String = SimpleDateFormat("d MMM", PT).format(Date(sec * 1000))
fun fmtMonthShort(sec: Long): String = SimpleDateFormat("MMMM", PT).format(Date(sec * 1000))
fun fmtMonth(sec: Long): String = SimpleDateFormat("MMMM yyyy", PT).format(Date(sec * 1000)).replaceFirstChar { it.uppercase() }

fun fmtDur(sec: Long): String {
    if (sec <= 0) return "—"
    val h = sec / 3600; val m = (sec % 3600) / 60
    return if (h > 0) "$h h ${"%02d".format(m)}" else "$m min"
}

/** "Hoje", "Ontem" ou a data por extenso. */
fun dayLabel(sec: Long): String {
    val c = Calendar.getInstance()
    val today = c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    c.timeInMillis = sec * 1000
    val d = c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    return when (today - d) { 0 -> "Hoje"; 1 -> "Ontem"; else -> fmtDateLong(sec) }
}

fun dayKey(sec: Long): Int {
    val c = Calendar.getInstance(); c.timeInMillis = sec * 1000
    return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
}

fun monthKey(sec: Long): Int {
    val c = Calendar.getInstance(); c.timeInMillis = sec * 1000
    return c.get(Calendar.YEAR) * 100 + c.get(Calendar.MONTH)
}

fun timeAgo(ms: Long): String {
    val m = (System.currentTimeMillis() - ms) / 60000
    return when {
        m < 1 -> "agora mesmo"
        m < 60 -> "há $m min"
        m < 60 * 24 -> "há ${m / 60} h"
        else -> "há ${m / 1440} dias"
    }
}

/** Ponto geográfico. */
data class Geo(val lat: Double, val lon: Double)

private fun plausible(lat: Double?, lon: Double?): Geo? =
    if (lat == null || lon == null || (lat == 0.0 && lon == 0.0) || lat !in -90.0..90.0 || lon !in -180.0..180.0) null else Geo(lat, lon)

/** Byte de qualidade da posição (o carro envia 9 quando a posição é boa). */
private fun Trip.quality(offset: Int): Int = rawHex.takeIf { it.length >= (offset + 1) * 2 }
    ?.substring(offset * 2, offset * 2 + 2)?.toInt(16) ?: -1

val Trip.endPoint: Geo? get() = plausible(endLat, endLon)

/** Morada de partida: onde terminou a viagem anterior (o carro só envia a morada do fim). */
fun Trip.startAddress(all: List<Trip>): String? =
    all.filter { it.endDate <= startDate && it != this }.maxByOrNull { it.endDate }?.endAddress?.let { prettyAddress(it) }

/** Morada aproximada a partir de coordenadas (serviço de moradas do Android). Chamar fora da thread principal. */
@Suppress("DEPRECATION")
fun reverseGeocode(ctx: android.content.Context, g: Geo): String? = try {
    android.location.Geocoder(ctx, PT).getFromLocation(g.lat, g.lon, 1)?.firstOrNull()?.let { a ->
        listOfNotNull(a.thoroughfare?.let { t -> listOfNotNull(t, a.subThoroughfare).joinToString(" ") }, a.locality ?: a.subAdminArea)
            .joinToString(", ").ifBlank { null }
    }
} catch (_: Exception) { null }

/** Início: usa o fim da viagem anterior; o início enviado pelo carro só se tiver boa qualidade. */
fun Trip.startPoint(all: List<Trip>): Geo? {
    val prev = all.filter { it.endDate <= startDate && it != this }.maxByOrNull { it.endDate }
    return prev?.endPoint ?: if (quality(16) == 9) plausible(startLat, startLon) else null
}

/** Morada sem os parênteses colados (o rádio envia "RUA X(OVAR)"). */
fun prettyAddress(a: String?): String? = a?.replace("(", ", ")?.replace(")", "")?.lowercase(PT)
    ?.split(" ")?.joinToString(" ") { w ->
        if (w in setOf("de", "da", "do", "das", "dos", "e")) w else w.replaceFirstChar { it.uppercase() }
    }
    ?.replace(Regex("^[\\s.,;:-]+"), "")?.replace(Regex("\\s*,(\\s*,)+"), ",")?.trim()
    ?.takeIf { it.any(Char::isLetter) }
