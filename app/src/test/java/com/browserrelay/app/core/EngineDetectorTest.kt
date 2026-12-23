package com.browserrelay.app.core

import com.browserrelay.app.model.BrowserType
import com.browserrelay.app.core.EngineDetector.ApkMarker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EngineDetectorTest {

    @Test
    fun sideravenForkIsClassifiedFromNativeMarkers() {
        assertEquals(
            BrowserType.GECKO,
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
            BrowserType.GECKO,
            EngineDetector.score("app.unknown", "Notes", setOf(ApkMarker.XUL))
        )
        assertEquals(
            BrowserType.CHROMIUM,
            EngineDetector.score("app.unknown", "Notes", setOf(ApkMarker.CHROME))
        )
    }

    @Test
    fun weakSignalsAloneStayUnknown() {
        assertEquals(
            BrowserType.UNKNOWN,
            EngineDetector.score("app.unknown", "Notes", emptySet())
        )
        assertEquals(
            BrowserType.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes", emptySet(),
                EngineDetector.ProfileSignals(gecko = true)
            )
        )
        assertEquals(
            BrowserType.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes", emptySet(),
                EngineDetector.ProfileSignals(gecko = true, chromium = true)
            )
        )
    }

    @Test
    fun profileSignalsCombineWithSecondaryMarkersOrHints() {
        assertEquals(
            BrowserType.GECKO,
            EngineDetector.score(
                "app.unknown", "Notes", setOf(ApkMarker.MOZGLUE),
                EngineDetector.ProfileSignals(gecko = true)
            )
        )
        assertEquals(
            BrowserType.GECKO,
            EngineDetector.score(
                "app.unknown", "Waterfox Classic", emptySet(),
                EngineDetector.ProfileSignals(gecko = true)
            )
        )
        assertEquals(
            BrowserType.CHROMIUM,
            EngineDetector.score(
                "app.unknown", "Chromium Browser", emptySet(),
                EngineDetector.ProfileSignals(chromium = true)
            )
        )
    }

    @Test
    fun conflictingStrongMarkersNeedMoreEvidence() {
        assertEquals(
            BrowserType.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes",
                setOf(ApkMarker.XUL, ApkMarker.CHROME)
            )
        )
        assertEquals(
            BrowserType.GECKO,
            EngineDetector.score(
                "app.unknown", "Notes",
                setOf(ApkMarker.XUL, ApkMarker.CHROME),
                EngineDetector.ProfileSignals(gecko = true)
            )
        )
    }

    @Test
    fun migrationRequiresKnownEnginesOnBothSides() {
        assertEquals(BrowserType.GECKO, DataMover.migrationEngine(BrowserType.GECKO, BrowserType.GECKO))
        assertEquals(BrowserType.CHROMIUM, DataMover.migrationEngine(BrowserType.CHROMIUM, BrowserType.CHROMIUM))
        assertNull(DataMover.migrationEngine(BrowserType.GECKO, BrowserType.UNKNOWN))
        assertNull(DataMover.migrationEngine(BrowserType.UNKNOWN, BrowserType.CHROMIUM))
        assertNull(DataMover.migrationEngine(BrowserType.GECKO, BrowserType.CHROMIUM))
    }

    @Test
    fun webViewOnlyMarkerIsNotABrowserEngine() {
        assertEquals(
            BrowserType.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes",
                setOf(ApkMarker.WEBVIEW_CHROMIUM)
            )
        )
    }
}
