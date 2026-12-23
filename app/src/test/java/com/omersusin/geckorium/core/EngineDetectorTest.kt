package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.EngineDetector.ApkMarker
import com.omersusin.geckorium.core.capability.EngineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EngineDetectorTest {

    @Test
    fun sideravenForkIsClassifiedFromNativeMarkers() {
        assertEquals(
            EngineKind.GECKO,
            EngineDetector.score(
                "app.sideraven.browser",
                "Sideraven",
                setOf(ApkMarker.XUL)
            )
        )
    }

    @Test
    fun strongNativeLibraryDecidesEngine() {
        assertEquals(
            EngineKind.GECKO,
            EngineDetector.score("app.unknown", "Notes", setOf(ApkMarker.XUL))
        )
        assertEquals(
            EngineKind.CHROMIUM,
            EngineDetector.score("app.unknown", "Notes", setOf(ApkMarker.CHROME))
        )
    }

    @Test
    fun weakSignalsAloneStayUnknown() {
        assertEquals(
            EngineKind.UNKNOWN,
            EngineDetector.score("app.unknown", "Notes", emptySet())
        )
        assertEquals(
            EngineKind.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes", emptySet(),
                EngineDetector.ProfileSignals(gecko = true)
            )
        )
        assertEquals(
            EngineKind.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes", emptySet(),
                EngineDetector.ProfileSignals(gecko = true, chromium = true)
            )
        )
    }

    @Test
    fun profileSignalsCombineWithSecondaryMarkersOrHints() {
        assertEquals(
            EngineKind.GECKO,
            EngineDetector.score(
                "app.unknown", "Notes", setOf(ApkMarker.MOZGLUE),
                EngineDetector.ProfileSignals(gecko = true)
            )
        )
        assertEquals(
            EngineKind.GECKO,
            EngineDetector.score(
                "app.unknown", "Waterfox Classic", emptySet(),
                EngineDetector.ProfileSignals(gecko = true)
            )
        )
        assertEquals(
            EngineKind.CHROMIUM,
            EngineDetector.score(
                "app.unknown", "Chromium Browser", emptySet(),
                EngineDetector.ProfileSignals(chromium = true)
            )
        )
    }

    @Test
    fun conflictingStrongMarkersNeedMoreEvidence() {
        assertEquals(
            EngineKind.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes",
                setOf(ApkMarker.XUL, ApkMarker.CHROME)
            )
        )
        assertEquals(
            EngineKind.GECKO,
            EngineDetector.score(
                "app.unknown", "Notes",
                setOf(ApkMarker.XUL, ApkMarker.CHROME),
                EngineDetector.ProfileSignals(gecko = true)
            )
        )
    }

    @Test
    fun migrationRequiresKnownEnginesOnBothSides() {
        assertEquals(EngineKind.GECKO, DataMover.migrationEngine(EngineKind.GECKO, EngineKind.GECKO))
        assertEquals(EngineKind.CHROMIUM, DataMover.migrationEngine(EngineKind.CHROMIUM, EngineKind.CHROMIUM))
        assertNull(DataMover.migrationEngine(EngineKind.GECKO, EngineKind.UNKNOWN))
        assertNull(DataMover.migrationEngine(EngineKind.UNKNOWN, EngineKind.CHROMIUM))
        assertNull(DataMover.migrationEngine(EngineKind.GECKO, EngineKind.CHROMIUM))
        assertNull(DataMover.migrationEngine(EngineKind.WEBVIEW, EngineKind.WEBVIEW))
    }

    @Test
    fun webViewOnlyMarkerIsNotABrowserEngine() {
        assertEquals(
            EngineKind.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes",
                setOf(ApkMarker.WEBVIEW_CHROMIUM)
            )
        )
    }
}
