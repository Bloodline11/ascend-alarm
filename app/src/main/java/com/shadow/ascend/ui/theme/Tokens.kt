package com.shadow.ascend.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** design.md 1.1. Dark only; elevation is shown by lighter slate plus a hairline, never a shadow. */
object AscendColors {
    val bg = Color(0xFF0B0E13)
    val surface0 = Color(0xFF11151C)
    val surface1 = Color(0xFF161B23)
    val surface2 = Color(0xFF1C222C)
    val surface3 = Color(0xFF242B36)
    val surface4 = Color(0xFF2D3541)
    val hairline = Color(0xFF232A34)
    val hairlineStrong = Color(0xFF313946)
    val scrim = Color(0xB80B0E13)

    val textPrimary = Color(0xFFE8ECF1)
    val textSecondary = Color(0xFF98A2B0)
    val textTertiary = Color(0xFF626C7A)
    val textOnAccent = Color(0xFF1A1006)

    val accent = Color(0xFFEBA866)
    val accentPressed = Color(0xFFD9944F)
    val accentMuted = Color(0xFF24201C)
    val accentGlow = Color(0x38EBA866)

    val success = Color(0xFF6CC296)
    val successMuted = Color(0xFF18282A)
    val warn = Color(0xFFE2BD62)
    val warnMuted = Color(0xFF2A271D)
    val error = Color(0xFFE5736F)
    val errorMuted = Color(0xFF2C1D21)

    val dawn0 = Color(0xFF0B0E13)
    val dawn1 = Color(0xFF1A1A2A)
    val dawn2 = Color(0xFF3A2530)
    val dawn3 = Color(0xFF7A3F2C)
    val dawn4 = Color(0xFFC9743E)

    /** App icon track and horizon greys (design.md 5). */
    val iconTrack = Color(0xFF3A4350)
    val iconHorizon = Color(0xFF5C6675)
}

/** design.md 1.2. System sans only; every style that can show digits uses tabular figures. */
object AscendType {
    private val sans = FontFamily.SansSerif
    private const val TNUM = "tnum"

    val timeHero = TextStyle(fontFamily = sans, fontSize = 112.sp, lineHeight = 112.sp, fontWeight = FontWeight.W200, letterSpacing = (-4.5).sp, fontFeatureSettings = TNUM)
    val timeXL = TextStyle(fontFamily = sans, fontSize = 84.sp, lineHeight = 88.sp, fontWeight = FontWeight.W200, letterSpacing = (-3).sp, fontFeatureSettings = TNUM)
    val timeL = TextStyle(fontFamily = sans, fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.W300, letterSpacing = (-1.5).sp, fontFeatureSettings = TNUM)
    val timeM = TextStyle(fontFamily = sans, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.W300, letterSpacing = (-0.5).sp, fontFeatureSettings = TNUM)
    val title = TextStyle(fontFamily = sans, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.W500, letterSpacing = (-0.2).sp, fontFeatureSettings = TNUM)
    val heading = TextStyle(fontFamily = sans, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.W500, letterSpacing = 0.sp, fontFeatureSettings = TNUM)
    val body = TextStyle(fontFamily = sans, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.W400, letterSpacing = 0.1.sp, fontFeatureSettings = TNUM)
    val bodyStrong = TextStyle(fontFamily = sans, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.W500, letterSpacing = 0.1.sp, fontFeatureSettings = TNUM)
    val label = TextStyle(fontFamily = sans, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.W400, letterSpacing = 0.2.sp, fontFeatureSettings = TNUM)
    val overline = TextStyle(fontFamily = sans, fontSize = 11.sp, lineHeight = 16.sp, fontWeight = FontWeight.W500, letterSpacing = 1.4.sp, fontFeatureSettings = TNUM)
    val numeric = TextStyle(fontFamily = sans, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.W500, letterSpacing = 0.sp, fontFeatureSettings = TNUM)
    val key = TextStyle(fontFamily = sans, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.W400, letterSpacing = 0.sp, fontFeatureSettings = TNUM)
}

/** design.md 1.3. 4dp grid. */
object AscendSpace {
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
    val xxxl = 48.dp
    val huge = 64.dp

    val screen = 20.dp
    val cardH = 20.dp
    val cardV = 18.dp
    val cardGap = 12.dp
    val section = 32.dp
    val rowTwoLine = 64.dp
    val rowOneLine = 56.dp
    val touch = 48.dp
    val touchRing = 72.dp
}

/** design.md 1.4. */
object AscendShape {
    val rXS = RoundedCornerShape(6.dp)
    val rS = RoundedCornerShape(10.dp)
    val rM = RoundedCornerShape(16.dp)
    val rL = RoundedCornerShape(24.dp)
    val rXL = RoundedCornerShape(32.dp)
    val full = CircleShape
    val sheet = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
}

/** design.md 1.6. */
object AscendMotion {
    const val QUICK = 120
    const val STANDARD = 240
    const val EMPHASIS = 420
    const val SLOW = 900

    val emphasisedDecelerate = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val emphasis = CubicBezierEasing(0.3f, 0f, 0f, 1f)

    fun <T> quick() = tween<T>(QUICK, easing = FastOutLinearInEasing)
    fun <T> standard() = tween<T>(STANDARD, easing = emphasisedDecelerate)
    fun <T> emphasis() = tween<T>(EMPHASIS, easing = emphasis)
    fun <T> slow() = tween<T>(SLOW, easing = LinearOutSlowInEasing)
    fun <T> spring() = spring<T>(dampingRatio = 0.72f, stiffness = 380f)
}
