package vn.rosesalon.member.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

val RoseBg = Color(0xFFFFF8FA)
val RoseSurface = Color(0xFFFFFFFF)
val RoseGlass = Color(0xE8FFFFFF)
val RoseSoft = Color(0xFFFFF1F5)
val RoseChip = Color(0xFFFFE4EC)
val RoseBorder = Color(0xFFF3D7E2)
val RoseGlassBorder = Color(0xFFFFFFFF)
val RosePrimary = Color(0xFFE11D68)
val RosePrimaryDark = Color(0xFFBE123C)
val RoseCoral = Color(0xFFFB7185)
val RoseGold = Color(0xFFF59E0B)
val RoseGoldSoft = Color(0xFFFFFBEB)
val RoseText = Color(0xFF1F141E)
val RoseTextSub = Color(0xFF655264)
val RoseOk = Color(0xFF0F9D58)
val RoseOkSoft = Color(0xFFECFDF5)
val RoseWarn = Color(0xFFD97706)
val RoseWarnSoft = Color(0xFFFFFBEB)
val RoseDanger = Color(0xFFDC2626)
val RoseDangerSoft = Color(0xFFFEF2F2)

private val RoseColorScheme = lightColorScheme(
    primary = RosePrimary,
    onPrimary = Color.White,
    primaryContainer = RoseChip,
    onPrimaryContainer = RosePrimaryDark,
    secondary = RosePrimaryDark,
    onSecondary = Color.White,
    background = RoseBg,
    onBackground = RoseText,
    surface = RoseSurface,
    onSurface = RoseText,
    surfaceVariant = RoseSoft,
    onSurfaceVariant = RoseTextSub,
    outline = RoseBorder,
    error = RoseDanger,
    onError = Color.White
)

@Composable
fun RoseSalonTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = RoseColorScheme,
        content = content
    )
}

/** Light Liquid Glass ambient backdrop matching the Rosé Hair Salon logo palette. */
@Composable
fun LiquidGlassBackdrop(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFFFFF5F8), Color(0xFFFFFBF4), Color(0xFFFDF2F8)),
                    start = Offset(0f, 0f),
                    end = Offset(1100f, 1800f)
                )
            )
    ) {
        content()
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    radius: Dp = 20.dp,
    containerColor: Color = RoseGlass,
    borderColor: Color = RoseBorder.copy(alpha = 0.78f),
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(radius),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        content = content
    )
}
