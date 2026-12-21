package pt.jq.meu308.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import pt.jq.meu308.R

/** Paleta "painel de instrumentos à noite". */
object Palette {
    val Asfalto = Color(0xFF141C26)   // fundo
    val Painel = Color(0xFF1E2935)    // superfícies
    val PainelAlto = Color(0xFF283645) // superfícies elevadas / divisórias
    val Nevoa = Color(0xFF8EA0B2)     // texto secundário
    val Giz = Color(0xFFEEF2F5)       // texto principal
    val Ambar = Color(0xFFF4A73B)     // iluminação dos mostradores: combustível, ações
    val Travao = Color(0xFFE0533F)    // avisos
    val Verde = Color(0xFF5CC8A1)     // ligado
}

val Barlow = FontFamily(
    Font(R.font.barlow_regular, FontWeight.Normal),
    Font(R.font.barlow_medium, FontWeight.Medium),
    Font(R.font.barlow_semibold, FontWeight.SemiBold),
)

/** Condensada, para números e títulos (lembra a sinalética das estradas). */
val BarlowCondensed = FontFamily(
    Font(R.font.barlow_sc_light, FontWeight.Light),
    Font(R.font.barlow_sc_medium, FontWeight.Medium),
    Font(R.font.barlow_sc_semibold, FontWeight.SemiBold),
)

private val typography = Typography(
    displayLarge = TextStyle(fontFamily = BarlowCondensed, fontWeight = FontWeight.Light, fontSize = 64.sp, lineHeight = 64.sp, letterSpacing = (-1).sp),
    headlineMedium = TextStyle(fontFamily = BarlowCondensed, fontWeight = FontWeight.Medium, fontSize = 28.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = BarlowCondensed, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = Barlow, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp),
)

/** Números grandes dos mostradores. */
val Readout = TextStyle(fontFamily = BarlowCondensed, fontWeight = FontWeight.Medium, fontSize = 30.sp, lineHeight = 32.sp)

@Composable
fun Meu308Theme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Palette.Ambar,
        onPrimary = Palette.Asfalto,
        secondary = Palette.Nevoa,
        background = Palette.Asfalto,
        onBackground = Palette.Giz,
        surface = Palette.Painel,
        onSurface = Palette.Giz,
        surfaceVariant = Palette.PainelAlto,
        onSurfaceVariant = Palette.Nevoa,
        surfaceContainer = Palette.Painel,
        surfaceContainerHigh = Palette.PainelAlto,
        surfaceContainerHighest = Palette.PainelAlto,
        outline = Palette.PainelAlto,
        error = Palette.Travao,
    )
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}
