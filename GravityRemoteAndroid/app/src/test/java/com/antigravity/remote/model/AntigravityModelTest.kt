package com.antigravity.remote.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AntigravityModelTest {
    @Test
    fun orchestratorPlannerEffortsAndClamping() {
        assertEquals(
            listOf(
                ThinkingEffortLevel.LOW,
                ThinkingEffortLevel.MEDIUM,
                ThinkingEffortLevel.HIGH,
                ThinkingEffortLevel.EXTRA
            ),
            OrchestratorPlannerModel.NEON.supportedEfforts
        )
        assertEquals(
            listOf(
                ThinkingEffortLevel.LOW,
                ThinkingEffortLevel.MEDIUM,
                ThinkingEffortLevel.HIGH
            ),
            OrchestratorPlannerModel.CARBON.supportedEfforts
        )
        assertEquals(ThinkingEffortLevel.EXTRA, OrchestratorPlannerModel.NEON.clampedEffort(ThinkingEffortLevel.EXTRA))
        assertEquals(ThinkingEffortLevel.HIGH, OrchestratorPlannerModel.CARBON.clampedEffort(ThinkingEffortLevel.EXTRA))
        assertEquals(ThinkingEffortLevel.HIGH, OrchestratorPlannerModel.ARGON.clampedEffort(ThinkingEffortLevel.EXTRA))
    }

    @Test
    fun orchestratorResolvedModelIdAndSummary() {
        val m = AntigravityModel.ORCHESTRATOR
        assertTrue(m.supportsAdjustableEffort)
        assertEquals(
            "gemini-pro-orchestrator-neon-xhigh",
            m.resolvedModelId(ThinkingEffortLevel.EXTRA, OrchestratorPlannerModel.NEON)
        )
        assertEquals(
            "gemini-pro-orchestrator-carbon-high",
            m.resolvedModelId(ThinkingEffortLevel.EXTRA, OrchestratorPlannerModel.CARBON)
        )
        assertEquals(
            "gemini-pro-orchestrator-argon-low",
            m.resolvedModelId(ThinkingEffortLevel.LOW, OrchestratorPlannerModel.ARGON)
        )
        assertEquals(
            "编排器 · Neon · 极高",
            m.displaySummary(ThinkingEffortLevel.EXTRA, OrchestratorPlannerModel.NEON)
        )
        assertEquals(
            "编排器 · Carbon · 高",
            m.displaySummary(ThinkingEffortLevel.EXTRA, OrchestratorPlannerModel.CARBON)
        )
    }

    @Test
    fun standardModelsResolvedCorrectly() {
        assertEquals(
            "gemini-4-neon-xhigh",
            AntigravityModel.GEMINI_4_NEON.resolvedModelId(ThinkingEffortLevel.EXTRA)
        )
        assertEquals(
            "gemini-4-hydrogen-xhigh",
            AntigravityModel.GEMINI_4_HYDROGEN.resolvedModelId(ThinkingEffortLevel.EXTRA)
        )
        assertEquals(
            "claude-opus-5-5-high",
            AntigravityModel.CLAUDE_OPUS_55.resolvedModelId(ThinkingEffortLevel.EXTRA)
        )
        assertEquals(
            "claude-sonnet-5-5-medium",
            AntigravityModel.CLAUDE_SONNET_55.resolvedModelId(ThinkingEffortLevel.MEDIUM)
        )
    }

    @Test
    fun retiredModelsFallbackGracefully() {
        assertEquals(AntigravityModel.GEMINI_4_CARBON, AntigravityModel.fromRaw("gemini-4-argon"))
        assertEquals(AntigravityModel.GEMINI_4_HYDROGEN, AntigravityModel.fromRaw("gemini-3.8-flash"))
        assertEquals(AntigravityModel.GEMINI_4_NEON, AntigravityModel.fromRaw("gpt-oss-120b"))
        assertEquals(AntigravityModel.GEMINI_4_NEON, AntigravityModel.fromRaw("gpt-oss-120b-medium"))
    }

    @Test
    fun heliumAliasesAndEffortsRoundTrip() {
        val helium = AntigravityModel.GEMINI_4_HELIUM
        assertEquals("4 Helium", helium.shortTitle)
        assertEquals(AntigravityModel.ModelFamily.GEMINI, helium.family)
        assertEquals(ThinkingEffortLevel.entries, helium.supportedEfforts())
        for (alias in listOf("helium", "Gemini Helium", "gemini-helium", "Gemini 4 Helium (XHigh)")) {
            assertEquals(helium, AntigravityModel.fromRaw(alias))
        }
        for (level in ThinkingEffortLevel.entries) {
            val id = helium.resolvedModelId(level)
            assertEquals("gemini-4-helium-${level.apiSuffix}", id)
            assertEquals(helium, AntigravityModel.fromRaw(id))
            assertEquals(helium, AntigravityModel.fromRaw("gemini-helium-${level.apiSuffix}"))
        }
    }

    @Test
    fun compactShortTitlesMatchNarrowLayout() {
        assertEquals("4 Neon", AntigravityModel.GEMINI_4_NEON.shortTitle)
        assertEquals("4 Carbon", AntigravityModel.GEMINI_4_CARBON.shortTitle)
        assertEquals("4 Hydrogen", AntigravityModel.GEMINI_4_HYDROGEN.shortTitle)
        assertEquals("Opus 5.5", AntigravityModel.CLAUDE_OPUS_55.shortTitle)
        assertEquals("Sonnet 5.5", AntigravityModel.CLAUDE_SONNET_55.shortTitle)
        assertEquals(5, AntigravityModel.geminiModels.size)
        assertEquals(2, AntigravityModel.claudeModels.size)
    }
}
