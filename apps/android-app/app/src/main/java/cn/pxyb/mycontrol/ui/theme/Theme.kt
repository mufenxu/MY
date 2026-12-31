package cn.pxyb.mycontrol.ui.theme

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = HomeFocusBlue,
    onPrimary = Surface,
    primaryContainer = ColorTokens.PrimaryContainerLight,
    onPrimaryContainer = Ink,
    secondary = ColorTokens.GreenLight.foreground,
    onSecondary = Surface,
    secondaryContainer = ColorTokens.GreenLight.container,
    onSecondaryContainer = ColorTokens.GreenLight.foreground,
    tertiary = ColorTokens.AmberLight.foreground,
    onTertiary = Surface,
    tertiaryContainer = ColorTokens.AmberLight.container,
    onTertiaryContainer = ColorTokens.AmberLight.foreground,
    error = ColorTokens.RedLight.foreground,
    onError = Surface,
    errorContainer = ColorTokens.RedLight.container,
    onErrorContainer = ColorTokens.RedLight.foreground,
    background = ColorTokens.BackgroundLight,
    onBackground = ColorTokens.TextLight,
    surface = ColorTokens.AppSurfaceLight,
    onSurface = ColorTokens.TextLight,
    surfaceVariant = ColorTokens.FieldSurfaceLight,
    onSurfaceVariant = ColorTokens.TextMutedLight,
    outline = ColorTokens.OutlineLight,
    outlineVariant = ColorTokens.AppOutlineLight,
    surfaceTint = HomeFocusBlue,
    inverseSurface = DarkSurface,
    inverseOnSurface = DarkText,
    inversePrimary = ColorTokens.BlueDark.foreground,
    surfaceDim = ColorTokens.SurfaceDim,
    surfaceBright = Surface,
    surfaceContainerLowest = Surface,
    surfaceContainerLow = ColorTokens.ContainerLowLight,
    surfaceContainer = ColorTokens.AppSurfaceLight,
    surfaceContainerHigh = ColorTokens.ContainerHighLight,
    surfaceContainerHighest = ColorTokens.ContainerHighestLight,
)

private val DarkColors = darkColorScheme(
    primary = ColorTokens.PrimaryDark,
    onPrimary = DarkCanvas,
    primaryContainer = ColorTokens.PrimaryContainerDark,
    onPrimaryContainer = ColorTokens.BlueDark.foreground,
    secondary = ColorTokens.GreenDark.foreground,
    onSecondary = DarkCanvas,
    secondaryContainer = ColorTokens.GreenDark.container,
    onSecondaryContainer = ColorTokens.GreenDark.foreground,
    tertiary = ColorTokens.AmberDark.foreground,
    onTertiary = DarkCanvas,
    tertiaryContainer = ColorTokens.AmberDark.container,
    onTertiaryContainer = ColorTokens.AmberDark.foreground,
    error = ColorTokens.RedDark.foreground,
    onError = DarkCanvas,
    errorContainer = ColorTokens.RedDark.container,
    onErrorContainer = ColorTokens.RedDark.foreground,
    background = ColorTokens.BackgroundDark,
    onBackground = ColorTokens.TextDark,
    surface = ColorTokens.AppSurfaceDark,
    onSurface = ColorTokens.TextDark,
    surfaceVariant = ColorTokens.FieldSurfaceDark,
    onSurfaceVariant = ColorTokens.TextMutedDark,
    outline = ColorTokens.OutlineDark,
    outlineVariant = ColorTokens.AppOutlineDark,
    surfaceTint = ColorTokens.PrimaryDark,
    inverseSurface = ColorTokens.SurfaceContainerHighest,
    inverseOnSurface = Ink,
    inversePrimary = BrandBlue,
    surfaceDim = DarkCanvas,
    surfaceBright = DarkSurfaceRaised,
    surfaceContainerLowest = ColorTokens.DarkSurfaceLowest,
    surfaceContainerLow = ColorTokens.ContainerLowDark,
    surfaceContainer = ColorTokens.AppSurfaceDark,
    surfaceContainerHigh = ColorTokens.ContainerHighDark,
    surfaceContainerHighest = ColorTokens.ContainerHighestDark,
)

private val LocalAppDarkTheme = staticCompositionLocalOf { false }
internal val LocalLowPowerGlass = staticCompositionLocalOf { false }
private val LocalAppReduceMotion = staticCompositionLocalOf { false }

@Composable
@ReadOnlyComposable
fun isAppInDarkTheme(): Boolean = LocalAppDarkTheme.current

@Composable
@ReadOnlyComposable
fun isReduceMotionEnabled(): Boolean = LocalAppReduceMotion.current

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun MYControlTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    val context = LocalContext.current
    val colors = if (dynamicColor && !view.isInEditMode && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (darkTheme) {
        DarkColors
    } else {
        LightColors
    }
    fun animationsDisabled() = Settings.Global.getFloat(
        context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f,
    ) == 0f
    val power = remember(context) { if (view.isInEditMode) null else context.getSystemService(PowerManager::class.java) }
    var powerSave by remember(context) { mutableStateOf(power?.isPowerSaveMode == true) }
    var reduceMotion by remember(context) { mutableStateOf(!view.isInEditMode && animationsDisabled()) }
    if (!view.isInEditMode) {
        DisposableEffect(context) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    powerSave = power?.isPowerSaveMode == true
                }
            }
            ContextCompat.registerReceiver(context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) { reduceMotion = animationsDisabled() }
            }
            context.contentResolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer,
            )
            onDispose {
                context.unregisterReceiver(receiver)
                context.contentResolver.unregisterContentObserver(observer)
            }
        }
        SideEffect {
            val activity = view.context.findActivity() ?: return@SideEffect
            val window = activity.window
            window.setBackgroundDrawable(ColorDrawable(colors.background.toArgb()))
            if (activity is ComponentActivity) {
                val statusBarStyle = if (darkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                    )
                }
                val navigationBarStyle = if (darkTheme) {
                    SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.argb(0x66, 0x00, 0x00, 0x00),
                    )
                }
                activity.enableEdgeToEdge(
                    statusBarStyle = statusBarStyle,
                    navigationBarStyle = navigationBarStyle,
                )
            } else {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }
    CompositionLocalProvider(
        LocalAppDarkTheme provides darkTheme,
        LocalAppReduceMotion provides reduceMotion,
        LocalLowPowerGlass provides (powerSave || reduceMotion),
        LocalContentColor provides colors.onBackground,
    ) {
        MaterialTheme(
            colorScheme = colors,
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}
