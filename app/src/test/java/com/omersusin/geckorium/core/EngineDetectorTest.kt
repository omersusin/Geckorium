package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.EngineDetector.ApkMarker
import com.omersusin.geckorium.core.capability.EngineKind
import org.junit.Assert.assertEquals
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
    fun webViewOnlyMarkerIsNotABrowserEngine() {
        assertEquals(
            EngineKind.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes",
                setOf(ApkMarker.WEBVIEW_CHROMIUM)
            )
        )
        assertEquals(
            EngineKind.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes",
                setOf(ApkMarker.WEBVIEW_CHROMIUM, ApkMarker.CHROMIUM_LINKER)
            )
        )
    }

    @Test
    fun monochromeAndChromiumLinkerClassifySharedEngineBrowsers() {
        assertEquals(
            EngineKind.CHROMIUM,
            EngineDetector.score("app.unknown", "Notes", setOf(ApkMarker.MONOCHROME))
        )
        assertEquals(
            EngineKind.CHROMIUM,
            EngineDetector.score("app.unknown", "Notes", setOf(ApkMarker.CHROMIUM_LINKER))
        )
        assertEquals(
            EngineKind.UNKNOWN,
            EngineDetector.score(
                "app.unknown", "Notes", setOf(ApkMarker.XUL, ApkMarker.CHROMIUM_LINKER)
            )
        )
    }

    @Test
    fun nativeLibraryNamesMapToEngineMarkers() {
        assertEquals(ApkMarker.CHROME, EngineDetector.markerForLibraryName("libchrome.so"))
        assertEquals(ApkMarker.MONOCHROME, EngineDetector.markerForLibraryName("libmonochrome.so"))
        assertEquals(ApkMarker.MONOCHROME, EngineDetector.markerForLibraryName("libmonochrome_64.so"))
        assertEquals(ApkMarker.MONOCHROME, EngineDetector.markerForLibraryName("libmonochrome.cr.so"))
        assertEquals(
            ApkMarker.CHROMIUM_LINKER,
            EngineDetector.markerForLibraryName("libchromium_android_linker.so")
        )
        assertEquals(ApkMarker.XUL, EngineDetector.markerForLibraryName("libxul.so"))
        assertEquals(ApkMarker.WEBVIEW_CHROMIUM, EngineDetector.markerForLibraryName("libwebviewchromium.so"))
        assertEquals(null, EngineDetector.markerForLibraryName("libother.so"))
    }
}
