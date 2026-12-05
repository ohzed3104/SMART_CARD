package vn.rosesalon.member.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val RoseBg = Color(0xFFFFF9FB)
val RoseSurface = Color(0xFFFFFFFF)
val RoseSoft = Color(0xFFFFF0F6)
val RoseChip = Color(0xFFFCE7F3)
val RoseBorder = Color(0xFFF1DAE2)
val RosePrimary = Color(0xFFD6336C)
val RosePrimaryDark = Color(0xFFB82358)
val RoseText = Color(0xFF231822)
val RoseTextSub = Color(0xFF6B5869)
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
