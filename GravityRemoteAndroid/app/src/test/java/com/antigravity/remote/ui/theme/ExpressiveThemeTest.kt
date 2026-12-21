package com.antigravity.remote.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.antigravity.remote.model.AppPreferences
import com.antigravity.remote.model.SurfaceMaterialPreference
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressiveThemeTest {
    @Test
    fun existingPreferencesEnableDynamicColorAndOptOutPersists() {
        val old = Json.decodeFromString<AppPreferences>("{}")
        assertTrue(old.dynamicColor)
        val updated = old.copy(dynamicColor = false)
        val saved = Json.encodeToString(AppPreferences.serializer(), updated)
        assertEquals(updated, Json.decodeFromString<AppPreferences>(saved))
    }

    @Test
    fun legacyAndNewPreferencesUseStandardMaterial() {
        val standard = SurfaceMaterialPreference.STANDARD_M3
        assertEquals(standard.rawValue, AppPreferences().surfaceMaterialRaw)
        assertEquals(standard, SurfaceMaterialPreference.fromRaw("clear"))
        val legacy = Json.decodeFromString<AppPreferences>("""{"surfaceMaterialRaw":"clear"}""")
        assertEquals(standard, legacy.surfaceMaterial)
    }

    @Test
    fun fallbackSurfacesHaveOrderedTonesAndReadableText() {
        listOf(LightColors, DarkColors).forEach { colors ->
            with(colors) {
                val containers = listOf(
                    surfaceContainerLowest, surfaceContainerLow, surfaceContainer,
                    surfaceContainerHigh, surfaceContainerHighest
                )
                containers.zipWithNext().forEach { (a, b) ->
                    assertTrue(if (colors === DarkColors) a.luminance() < b.luminance()
                               else a.luminance() > b.luminance())
                }
                (containers + surface).forEach {
                    assertReadable(it, onSurface)
                    assertReadable(it, onSurfaceVariant)
                }
                assertReadable(primary, onPrimary)
                assertReadable(primaryContainer, onPrimaryContainer)
                assertReadable(secondaryContainer, onSecondaryContainer)
                assertReadable(tertiaryContainer, onTertiaryContainer)
                assertReadable(errorContainer, onErrorContainer)
            }
        }
    }

    @Test
    fun customControlsUseTheSuppliedPalette() {
        val scheme = DarkColors.copy(primary = DarkColors.tertiary)
        val controls = buildSurfaceTokens(isDark = true, colors = scheme)
        assertEquals(SurfaceMaterialPreference.STANDARD_M3, controls.material)
        assertEquals(scheme.primary, controls.primaryActionBg)
        assertEquals(scheme.onPrimary, controls.primaryActionContent)
        assertEquals(scheme.secondaryContainer, controls.navHighlightPillBg)
        assertEquals(scheme.onSecondaryContainer, controls.navActiveContent)
        assertEquals(scheme.primaryContainer, controls.userBubbleBg)
        assertEquals(scheme.surfaceContainerLow, controls.cardSurface)
        assertEquals(scheme.surfaceContainerHigh, controls.pillSurface)
        assertEquals(scheme.surfaceContainerHigh, controls.navContainerBg)
        assertEquals(scheme.surfaceContainerHigh, controls.composerSurface)
    }

    private fun assertReadable(background: Color, foreground: Color) {
        val a = background.luminance()
        val b = foreground.luminance()
        val contrast = (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
        assertTrue("Text contrast $contrast", contrast >= 4.5f)
    }
}
