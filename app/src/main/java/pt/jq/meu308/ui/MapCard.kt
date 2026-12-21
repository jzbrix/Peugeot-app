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

/**
 * Mapa do OpenStreetMap (sem chave) escurecido para combinar com o tema:
 * converte para luminância, inverte e tinge de azul-asfalto.
 * Terra fica escura, água um pouco mais clara, nomes das ruas claros.
 */
private val DarkFilter = run {
    fun row(gain: Float, base: Float) = floatArrayOf(
        -gain * 0.299f, -gain * 0.587f, -gain * 0.114f, 0f, base + gain * 255f,
    )
    ColorMatrixColorFilter(ColorMatrix(
        row(0.80f, 20f) + row(0.90f, 28f) + row(1.0f, 38f) + floatArrayOf(0f, 0f, 0f, 1f, 0f)
    ))
}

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
fun TripMap(end: Geo, modifier: Modifier = Modifier, start: Geo? = null, interactive: Boolean = false) {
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
            overlayManager.tilesOverlay.setColorFilter(DarkFilter)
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
