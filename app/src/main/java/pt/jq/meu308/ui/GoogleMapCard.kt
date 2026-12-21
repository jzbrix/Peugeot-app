package pt.jq.meu308.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.Dash
import com.google.android.gms.maps.model.Gap
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState

/** Estilo noturno do Google Maps, com as cores do tema da app. */
private const val NIGHT_STYLE = """[
 {"elementType":"geometry","stylers":[{"color":"#1d2c3a"}]},
 {"elementType":"labels.text.fill","stylers":[{"color":"#a9b6c3"}]},
 {"elementType":"labels.text.stroke","stylers":[{"color":"#141c26"}]},
 {"featureType":"poi","elementType":"geometry","stylers":[{"color":"#22313f"}]},
 {"featureType":"poi.park","elementType":"geometry","stylers":[{"color":"#1f3b36"}]},
 {"featureType":"poi.park","elementType":"labels.text.fill","stylers":[{"color":"#6fb39a"}]},
 {"featureType":"road","elementType":"geometry","stylers":[{"color":"#34485c"}]},
 {"featureType":"road","elementType":"geometry.stroke","stylers":[{"color":"#1a2633"}]},
 {"featureType":"road.highway","elementType":"geometry","stylers":[{"color":"#5a6f86"}]},
 {"featureType":"road.highway","elementType":"labels.text.fill","stylers":[{"color":"#e3e9ef"}]},
 {"featureType":"transit","elementType":"geometry","stylers":[{"color":"#2a3a4a"}]},
 {"featureType":"water","elementType":"geometry","stylers":[{"color":"#0e1a26"}]},
 {"featureType":"water","elementType":"labels.text.fill","stylers":[{"color":"#5d7a96"}]}
]"""

@Composable
fun GoogleTripMap(end: Geo, modifier: Modifier, start: Geo?, interactive: Boolean, onClick: (() -> Unit)? = null) {
    val endLL = LatLng(end.lat, end.lon)
    val startLL = start?.let { LatLng(it.lat, it.lon) }
    val camera = rememberCameraPositionState(key = "${end.lat},${end.lon},${start?.lat}") {
        position = CameraPosition.fromLatLngZoom(endLL, 16f)
    }
    val style = remember { MapStyleOptions(NIGHT_STYLE) }
    GoogleMap(
        modifier = modifier,
        cameraPositionState = camera,
        onMapClick = { onClick?.invoke() },
        onMapLoaded = {
            if (startLL != null && startLL != endLL) {
                val b = LatLngBounds.builder().include(startLL).include(endLL).build()
                camera.move(CameraUpdateFactory.newLatLngBounds(b, 120))
            }
        },
        properties = MapProperties(mapStyleOptions = style),
        uiSettings = MapUiSettings(
            zoomControlsEnabled = false, mapToolbarEnabled = false, myLocationButtonEnabled = false,
            compassEnabled = false, scrollGesturesEnabled = interactive, zoomGesturesEnabled = interactive,
            rotationGesturesEnabled = false, tiltGesturesEnabled = false,
        ),
    ) {
        if (startLL != null && startLL != endLL) {
            Polyline(
                points = listOf(startLL, endLL), color = Color(0xCCF4A73B), width = 14f,
                pattern = listOf(Dash(36f), Gap(26f)),
            )
            Marker(state = MarkerState(startLL), icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_AZURE),
                title = "Partida", onClick = { onClick?.invoke(); onClick != null }, anchor = androidx.compose.ui.geometry.Offset(0.5f, 1f))
        }
        Marker(state = MarkerState(endLL), icon = BitmapDescriptorFactory.defaultMarker(BitmapDescriptorFactory.HUE_ORANGE), title = "Chegada", onClick = { onClick?.invoke(); onClick != null })
    }
}
