package pt.jq.meu308.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pt.jq.meu308.R
import pt.jq.meu308.data.Store

/** O carro: a foto do utilizador, se existir, senão a silhueta. */
@Composable
fun CarHero(modifier: Modifier = Modifier, compact: Boolean = false) {
    val version by Store.carPhotoVersion.collectAsState()
    val bitmap = remember(version) {
        val f = Store.carPhotoFile()
        if (f.exists()) BitmapFactory.decodeFile(f.absolutePath)?.asImageBitmap() else null
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap, contentDescription = "O meu carro",
            contentScale = ContentScale.Crop,
            modifier = (if (compact) modifier else modifier.fillMaxWidth()).aspectRatio(if (compact) 4f / 3f else 16f / 9f).clip(RoundedCornerShape(if (compact) 18.dp else 24.dp)),
        )
    } else {
        Box(
            if (compact) modifier else modifier.fillMaxWidth().background(
                Brush.verticalGradient(0f to Palette.Asfalto, 0.75f to Palette.Asfalto, 1f to Palette.Painel)
            ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Image(
                painter = painterResource(R.drawable.car_side),
                contentDescription = "Silhueta do 308 SW",
                modifier = Modifier.fillMaxWidth().aspectRatio(2.5f).padding(horizontal = if (compact) 0.dp else 8.dp),
            )
        }
    }
}

/** Mostrador de combustível em arco (como no painel). */
@Composable
fun FuelGauge(percent: Int, size: Dp = 92.dp) {
    val p = percent.coerceIn(0, 100) / 100f
    val low = percent in 0..15
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val stroke = 7.dp.toPx()
            val inset = stroke / 2
            val arcSize = Size(this.size.width - stroke, this.size.height - stroke)
            drawArc(Palette.PainelAlto, 135f, 270f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
            drawArc(if (low) Palette.Travao else Palette.Ambar, 135f, 270f * p, false, Offset(inset, inset), arcSize,
                style = Stroke(stroke, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("$percent", style = Readout)
            Text("%", style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa)
        }
    }
}

/** Número grande com legenda por baixo. */
@Composable
fun Stat(value: String, label: String, modifier: Modifier = Modifier, unit: String? = null, accent: Boolean = false, align: Alignment.Horizontal = Alignment.Start) {
    Column(modifier, horizontalAlignment = align) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(value, style = Readout, color = if (accent) Palette.Ambar else Palette.Giz)
            if (unit != null) Text(" $unit", style = MaterialTheme.typography.bodyMedium, color = Palette.Nevoa,
                modifier = Modifier.padding(bottom = 4.dp))
        }
        Text(label, style = MaterialTheme.typography.bodySmall, color = Palette.Nevoa,
            textAlign = if (align == Alignment.CenterHorizontally) TextAlign.Center else TextAlign.Start)
    }
}

/** Estado da ligação ao carro, em forma de pastilha. */
@Composable
fun StatusPill(connected: Boolean, running: Boolean) {
    val (color, text) = when {
        !running -> Palette.Travao to "Desligado"
        connected -> Palette.Verde to "Ligado ao carro"
        else -> Palette.Nevoa to "À espera do carro"
    }
    Row(
        Modifier.clip(CircleShape).background(Palette.Painel).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(text, style = MaterialTheme.typography.labelMedium, color = Palette.Giz)
    }
}

@Composable
fun VDivider(height: Dp) = Box(Modifier.width(1.dp).size(1.dp, height).background(Palette.PainelAlto))

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier)
