package com.pocketrag.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Neutral, calm. A single warm copper for primary action only.

// ─── Dark ──────────────────────────────────────────────────────────────
internal val DarkInk            = Color(0xFF121212)
internal val DarkVellum         = Color(0xFF1A1A1A)
internal val DarkVellumRaised   = Color(0xFF222222)
internal val DarkHairline       = Color(0xFF2C2C2C)
internal val DarkHairlineBright = Color(0xFF3D3D3D)
internal val DarkIvory          = Color(0xFFECECEC)
internal val DarkParchment      = Color(0xFFB8B8B8)
internal val DarkMute           = Color(0xFF8C8C8C)
internal val DarkQuiet          = Color(0xFF5E5E5E)
internal val DarkBrass          = Color(0xFFD97757)   // warm copper accent
internal val DarkBrassDim       = Color(0xFFBA5F42)
internal val DarkTerracotta     = Color(0xFFE26A5A)
internal val DarkSage           = Color(0xFF62A87C)
internal val DarkUserBubble     = Color(0xFF2A2A2A)

// ─── Light ─────────────────────────────────────────────────────────────
internal val LightInk            = Color(0xFFFAFAF7)
internal val LightVellum         = Color(0xFFFFFFFF)
internal val LightVellumRaised   = Color(0xFFF2F0EB)
internal val LightHairline       = Color(0xFFE5E2DA)
internal val LightHairlineBright = Color(0xFFD0CDC4)
internal val LightIvory          = Color(0xFF1F1F1F)
internal val LightParchment      = Color(0xFF4A4A4A)
internal val LightMute           = Color(0xFF6C6C6C)
internal val LightQuiet          = Color(0xFFA0A0A0)
internal val LightBrass          = Color(0xFFC8674A)   // warm copper accent
internal val LightBrassDim       = Color(0xFFAE5234)
internal val LightTerracotta     = Color(0xFFB94B2A)
internal val LightSage           = Color(0xFF4F8B6A)
internal val LightUserBubble     = Color(0xFFEFEDE7)

// ─── Palette ───────────────────────────────────────────────────────────

data class AtelierPalette(
    val ink: Color,
    val vellum: Color,
    val vellumRaised: Color,
    val hairline: Color,
    val hairlineBright: Color,
    val ivory: Color,
    val parchment: Color,
    val mute: Color,
    val quiet: Color,
    val brass: Color,
    val brassDim: Color,
    val brassWash: Color,
    val terracotta: Color,
    val sage: Color,
    val userBubble: Color,
)

internal val AtelierDark = AtelierPalette(
    ink            = DarkInk,
    vellum         = DarkVellum,
    vellumRaised   = DarkVellumRaised,
    hairline       = DarkHairline,
    hairlineBright = DarkHairlineBright,
    ivory          = DarkIvory,
    parchment      = DarkParchment,
    mute           = DarkMute,
    quiet          = DarkQuiet,
    brass          = DarkBrass,
    brassDim       = DarkBrassDim,
    brassWash      = DarkBrass.copy(alpha = 0.14f),
    terracotta     = DarkTerracotta,
    sage           = DarkSage,
    userBubble     = DarkUserBubble,
)

internal val AtelierLight = AtelierPalette(
    ink            = LightInk,
    vellum         = LightVellum,
    vellumRaised   = LightVellumRaised,
    hairline       = LightHairline,
    hairlineBright = LightHairlineBright,
    ivory          = LightIvory,
    parchment      = LightParchment,
    mute           = LightMute,
    quiet          = LightQuiet,
    brass          = LightBrass,
    brassDim       = LightBrassDim,
    brassWash      = LightBrass.copy(alpha = 0.12f),
    terracotta     = LightTerracotta,
    sage           = LightSage,
    userBubble     = LightUserBubble,
)

internal val LocalAtelierPalette = staticCompositionLocalOf { AtelierDark }

val Ink:            Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.ink
val Vellum:         Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.vellum
val VellumRaised:   Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.vellumRaised
val Hairline:       Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.hairline
val HairlineBright: Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.hairlineBright
val Ivory:          Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.ivory
val Parchment:      Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.parchment
val Mute:           Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.mute
val Quiet:          Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.quiet
val Brass:          Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.brass
val BrassDim:       Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.brassDim
val BrassWash:      Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.brassWash
val Terracotta:     Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.terracotta
val Sage:           Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.sage
val UserBubble:     Color @Composable @ReadOnlyComposable get() = LocalAtelierPalette.current.userBubble
