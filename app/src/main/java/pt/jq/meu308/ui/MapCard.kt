package pt.jq.meu308.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import android.graphics.Color as AColor

/** Mapa do OpenStreetMap a cores, só um pouco menos brilhante para não encandear no tema escuro. */
private val SoftFilter = ColorMatrixColorFilter(ColorMatrix().apply { setScale(0.9f, 0.9f, 0.92f, 1f) })

private fun dot(ctx: Context, fill: Int, ring: Int, sizeDp: Int): BitmapDrawable {
    val px = (sizeDp * ctx.resources.displayMetrics.density).toInt()
    val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val c = Canvas(b)
    val p = Paint(Paint.ANTI_ALIAS_FLAG)
    p.color = ring; c.drawCircle(px / 2f, px / 2f, px / 2f, p)
    p.color = fill; c.drawCircle(px / 2f, px / 2f, px / 2f * 0.62f, p)
    return BitmapDrawable(ctx.resources, b)
}

/**
 * Mostra um ou dois pontos. Com dois, desenha uma linha tracejada entre eles
 * (o carro só envia início e fim, não o percurso).
 */
@Composable
fun TripMap(end: Geo, modifier: Modifier = Modifier, start: Geo? = null, interactive: Boolean = false, onClick: (() -> Unit)? = null) {
    if (hasGoogleMaps) GoogleTripMap(end, modifier, start, interactive, onClick)
    else OsmTripMap(end, modifier, start, interactive, onClick)
}

/** Abre o Google Maps com o percurso de carro entre a partida e a chegada. */
fun openRouteInMaps(ctx: Context, start: Geo?, end: Geo) {
    if (start == null || (start.lat == end.lat && start.lon == end.lon)) { openInMaps(ctx, end, "Chegada"); return }
    val uri = android.net.Uri.parse(
        "https://www.google.com/maps/dir/?api=1&origin=${start.lat},${start.lon}&destination=${end.lat},${end.lon}&travelmode=driving"
    )
    val google = android.content.Intent(android.content.Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps")
    try { ctx.startActivity(google) } catch (_: Exception) {
        try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) } catch (_: Exception) {}
    }
}

/** Há chave da Google configurada na compilação? */
val hasGoogleMaps get() = pt.jq.meu308.BuildConfig.MAPS_API_KEY.isNotBlank()

/** Abre o Google Maps (ou outra app de mapas) com um alfinete no ponto. */
fun openInMaps(ctx: Context, p: Geo, label: String = "O meu carro") {
    val uri = android.net.Uri.parse("geo:${p.lat},${p.lon}?q=${p.lat},${p.lon}(" + android.net.Uri.encode(label) + ")")
    val google = android.content.Intent(android.content.Intent.ACTION_VIEW, uri).setPackage("com.google.android.apps.maps")
    try { ctx.startActivity(google) } catch (_: Exception) {
        try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) } catch (_: Exception) {}
    }
}

@Composable
private fun OsmTripMap(end: Geo, modifier: Modifier, start: Geo?, interactive: Boolean, onClick: (() -> Unit)?) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val map = remember {
        Configuration.getInstance().apply {
            userAgentValue = "Meu308/1.0 (Android; uso pessoal)"
            osmdroidBasePath = ctx.filesDir
            osmdroidTileCache = java.io.File(ctx.cacheDir, "tiles")
        }
        MapView(ctx).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            overlayManager.tilesOverlay.setColorFilter(SoftFilter)
            overlayManager.tilesOverlay.loadingBackgroundColor = AColor.rgb(30, 41, 53)
            overlayManager.tilesOverlay.loadingLineColor = AColor.rgb(30, 41, 53)
            setMultiTouchControls(interactive)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            isTilesScaledToDpi = true
            if (!interactive) setOnTouchListener { _, _ -> true }
        }
    }
    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_RESUME -> map.onResume()
                Lifecycle.Event.ON_PAUSE -> map.onPause()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        map.onResume()
        onDispose { lifecycle.removeObserver(obs); map.onPause(); map.onDetach() }
    }
    AndroidView(factory = { map }, modifier = modifier.clipToBounds(), update = { m ->
        m.overlays.clear()
        if (onClick != null) m.overlays.add(org.osmdroid.views.overlay.MapEventsOverlay(object : org.osmdroid.events.MapEventsReceiver {
            override fun singleTapConfirmedHelper(p: GeoPoint?): Boolean { onClick(); return true }
            override fun longPressHelper(p: GeoPoint?): Boolean = false
        }))
        val endP = GeoPoint(end.lat, end.lon)
        if (start != null) {
            val s = GeoPoint(start.lat, start.lon)
            m.overlays.add(Polyline(m).apply {
                setPoints(listOf(s, endP))
                outlinePaint.color = AColor.argb(200, 244, 167, 59)
                outlinePaint.strokeWidth = 5f * ctx.resources.displayMetrics.density
                outlinePaint.pathEffect = DashPathEffect(floatArrayOf(18f, 14f), 0f)
                outlinePaint.strokeCap = Paint.Cap.ROUND
            })
            m.overlays.add(Marker(m).apply {
                position = s; setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = dot(ctx, AColor.rgb(238, 242, 245), AColor.rgb(20, 28, 38), 16)
                setInfoWindow(null)
            })
        }
        m.overlays.add(Marker(m).apply {
            position = endP; setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = dot(ctx, AColor.rgb(244, 167, 59), AColor.argb(110, 244, 167, 59), 26)
            setInfoWindow(null)
        })
        if (start != null && (start.lat != end.lat || start.lon != end.lon)) {
            val box = BoundingBox.fromGeoPoints(listOf(GeoPoint(start.lat, start.lon), endP))
            m.post { m.zoomToBoundingBox(box.increaseByScale(1.6f), false) }
        } else {
            m.controller.setZoom(16.5)
            m.controller.setCenter(endP)
        }
        m.invalidate()
    })
}
