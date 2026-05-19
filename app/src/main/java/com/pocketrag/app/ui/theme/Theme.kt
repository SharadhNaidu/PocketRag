package com.pocketrag.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

// ─── Theme mode + persistence ───────────────────────────────────────────

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

/**
 * App-wide theme preference, persisted via SharedPreferences and exposed
 * as observable Compose state. Initialized once from MainActivity.
 */
object ThemePreference {
    private const val PREFS = "pocketrag_prefs"
    private const val KEY_MODE = "theme_mode"

    private var prefs: SharedPreferences? = null

    var mode: ThemeMode by mutableStateOf(ThemeMode.SYSTEM)
        private set

    fun init(context: Context) {
        if (prefs != null) return
        val sp = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = sp
        mode = runCatching {
            ThemeMode.valueOf(sp.getString(KEY_MODE, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
    }

    fun set(newMode: ThemeMode) {
        mode = newMode
        prefs?.edit()?.putString(KEY_MODE, newMode.name)?.apply()
    }
}

// ─── Material color schemes ─────────────────────────────────────────────

private fun darkScheme(p: AtelierPalette) = darkColorScheme(
    primary              = p.brass,
    onPrimary            = p.ink,
    primaryContainer     = p.brassDim,
    onPrimaryContainer   = p.ivory,
    secondary            = p.parchment,
    onSecondary          = p.ink,
    secondaryContainer   = p.vellumRaised,
    onSecondaryContainer = p.parchment,
    tertiary             = p.sage,
    onTertiary           = p.ink,
    background           = p.ink,
    onBackground         = p.ivory,
    surface              = p.vellum,
    onSurface            = p.ivory,
    surfaceVariant       = p.vellumRaised,
    onSurfaceVariant     = p.parchment,
    surfaceTint          = p.vellum,
    outline              = p.hairline,
    outlineVariant       = p.hairlineBright,
    error                = p.terracotta,
    onError              = p.ink,
    errorContainer       = p.vellumRaised,
    onErrorContainer     = p.terracotta,
    scrim                = p.ink,
)

private fun lightScheme(p: AtelierPalette) = lightColorScheme(
    primary              = p.brass,
    onPrimary            = p.vellum,
    primaryContainer     = p.brassDim,
    onPrimaryContainer   = p.ink,
    secondary            = p.parchment,
    onSecondary          = p.vellum,
    secondaryContainer   = p.vellumRaised,
    onSecondaryContainer = p.parchment,
    tertiary             = p.sage,
    onTertiary           = p.vellum,
    background           = p.ink,
    onBackground         = p.ivory,
    surface              = p.vellum,
    onSurface            = p.ivory,
    surfaceVariant       = p.vellumRaised,
    onSurfaceVariant     = p.parchment,
    surfaceTint          = p.vellum,
    outline              = p.hairline,
    outlineVariant       = p.hairlineBright,
    error                = p.terracotta,
    onError              = p.vellum,
    errorContainer       = p.vellumRaised,
    onErrorContainer     = p.terracotta,
    scrim                = p.ink,
)

@Composable
fun PocketRagTheme(
    mode: ThemeMode = ThemePreference.mode,
    content: @Composable () -> Unit,
) {
    val useDark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val palette = if (useDark) AtelierDark else AtelierLight
    val scheme = if (useDark) darkScheme(palette) else lightScheme(palette)

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            (view.context as? Activity)?.window?.let { window ->
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(LocalAtelierPalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography  = PocketRagTypography,
            content     = content,
        )
    }
}
