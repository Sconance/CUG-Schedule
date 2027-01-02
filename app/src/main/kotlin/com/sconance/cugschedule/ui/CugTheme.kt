package com.sconance.cugschedule.ui
import android.content.SharedPreferences
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat

internal enum class ThemeMode(val label: String) { SYSTEM("跟随系统"), LIGHT("浅色"), DARK("深色") }
internal fun SharedPreferences.themeMode() =
    ThemeMode.entries.firstOrNull { it.name == getString("mode", null) } ?: ThemeMode.SYSTEM
private fun type(size: Int, height: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = height.sp, fontWeight = weight, letterSpacing = 0.sp)

private val appType = Typography(
    headlineMedium = type(26, 34, FontWeight.Bold),
    headlineSmall = type(22, 30, FontWeight.Bold),
    titleLarge = type(20, 28, FontWeight.Bold),
    titleMedium = type(16, 23, FontWeight.SemiBold),
    titleSmall = type(15, 22, FontWeight.SemiBold),
    bodyLarge = type(16, 24), bodyMedium = type(15, 22), bodySmall = type(13, 19),
    labelLarge = type(14, 20, FontWeight.SemiBold), labelMedium = type(13, 18, FontWeight.Medium)
)

private val Light = lightColorScheme(primary = Color(0xFF1665E8), onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE9FF), onPrimaryContainer = Color(0xFF153A75),
    secondary = Color(0xFF456D7E), secondaryContainer = Color(0xFFE4EFF3),
    onSecondaryContainer = Color(0xFF244654), background = Color(0xFFF5F6FA),
    onBackground = Color(0xFF192B41), surface = Color(0xFFFFFFFF), onSurface = Color(0xFF192B41),
    surfaceVariant = Color(0xFFE5EAF2), onSurfaceVariant = Color(0xFF536478),
    outline = Color(0xFF8191A7), outlineVariant = Color(0xFFD5DEEA))
private val Dark = darkColorScheme(primary = Color(0xFFC4BCFF), onPrimary = Color(0xFF242043),
    primaryContainer = Color(0xFF37335D), onPrimaryContainer = Color(0xFFDCE9FF),
    secondary = Color(0xFFC5BFF9), secondaryContainer = Color(0xFF373550),
    onSecondaryContainer = Color(0xFFD5EAF1), background = Color(0xFF101018),
    onBackground = Color(0xFFE2EBF7), surface = Color(0xFF1B1B29), onSurface = Color(0xFFE2EBF7),
    surfaceVariant = Color(0xFF292939), onSurfaceVariant = Color(0xFFB5C4D8),
    outline = Color(0xFF8B9DB1), outlineVariant = Color(0xFF39394B))
@Composable
internal fun CugTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("appearance", 0) }
    var mode by remember(prefs) { mutableStateOf(prefs.themeMode()) }
    var jade by remember(prefs) { mutableStateOf(prefs.getBoolean("jade",false)) }
    var glass by remember(prefs) { mutableStateOf(prefs.getBoolean("glass", false)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, _ ->
            mode = p.themeMode()
            jade = p.getBoolean("jade",false)
            glass = p.getBoolean("glass", false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val dark = mode == ThemeMode.DARK || (mode == ThemeMode.SYSTEM && isSystemInDarkTheme())
    val scheme = if (dark) Dark.copy(surfaceContainer=Color(0xFF20202E), surfaceContainerHigh=Color(0xFF282838), surfaceContainerLow=Color(0xFF181824)) else if(glass && jade) Light.copy(
        primary=Color(0xFF08734F), onSurface=Color(0xFF10362A), onBackground=Color(0xFF10362A),
        background=Color(0xFFF3F8F1), surface=Color(0xFFFAFFF9), primaryContainer=Color(0xFFBEEBD6),
        onPrimaryContainer=Color(0xFF003722), secondaryContainer=Color(0xFFD8EDE1),
        onSecondaryContainer=Color(0xFF194935),surfaceVariant=Color(0xFFDFECE4),onSurfaceVariant=Color(0xFF416153))
    else if (glass) Light.copy(primary = Color(0xFF1856DD),
        onSurface = Color(0xFF101F3B), primaryContainer = Color(0xFFCEE4FF)) else Light
    SideEffect {
        (context as? ComponentActivity)?.window?.let { window ->
            val insets = WindowCompat.getInsetsController(window, window.decorView)
            insets.isAppearanceLightStatusBars = !dark
            insets.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = scheme, typography = appType, shapes = Shapes(extraSmall = RoundedCornerShape(8.dp),
        small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
        large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(28.dp))) {
        CompositionLocalProvider(LocalGlass provides glass, LocalJade provides (glass && jade)) {
            Surface(Modifier.fillMaxSize(), color = scheme.background, content = content)
        }
    }
}
