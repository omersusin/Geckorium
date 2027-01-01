package com.omersusin.geckorium.core.engine

import android.content.Context
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.PackageValidator
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferRouter
import com.omersusin.geckorium.core.detect.ProfileMap
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.PrefsXml
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.source.SourceAdapterId
import com.omersusin.geckorium.core.source.WebViewSourceAdapters
import kotlinx.coroutines.delay

/**
 * Finds out what kind of browser an app is and where its profile is. It works
 * for browsers that no list knows, because it looks at evidence: first the
 * files inside the APK, then the files that the app has written.
 */
internal class BrowserPlaces(
    private val context: Context,
    private val session: TransferSession,
    private val files: RootFiles
) {
    private val screen = ScreenPilot(context)

    fun labelOf(packageName: String): String =
        BrowserCatalog.findByPackage(context, packageName)?.label ?: BrowserCatalog.labelFor(packageName)

    /** [EngineKind.UNKNOWN] when the evidence points nowhere or in two directions. */
    suspend fun engineOf(packageName: String): EngineKind {
        val fromApk = BrowserCatalog.findByPackage(context, packageName)?.engine ?: EngineKind.UNKNOWN
        if (fromApk != EngineKind.UNKNOWN) return fromApk
        val signals = BrowserPaths.scan(packageName)?.signals ?: return EngineKind.UNKNOWN
        return when {
            signals.gecko == signals.chromium -> EngineKind.UNKNOWN
            signals.gecko -> EngineKind.GECKO
            else -> EngineKind.CHROMIUM
        }
    }

    /** The profile as it is now, or null when the browser has not made one yet. */
    suspend fun find(packageName: String, engine: EngineKind): BrowserPlace? {
        val map = BrowserPaths.scan(packageName) ?: return null
        return when (engine) {
            EngineKind.CHROMIUM -> map.chromium()?.takeIf { map.exists(it.history) }
                ?.let { BrowserPlace.Chromium(packageName, labelOf(packageName), it) }
            EngineKind.GECKO -> map.gecko()?.takeIf { it.profileDir != null || map.exists(it.placesDb) }
                ?.let { BrowserPlace.Gecko(packageName, labelOf(packageName), it) }
            else -> null
        }
    }

    /** Opens a browser or an app with a WebView for reading. [target] is null when the data leaves the phone. */
    suspend fun openSource(packageName: String, target: EngineKind?): SourceReader {
        PackageValidator.validateOrThrow(packageName, "Source")
        // The user chose this app as a source, and it is no browser. Then it can only be a WebView app.
        val engine = engineOf(packageName).let { if (it == EngineKind.UNKNOWN) EngineKind.WEBVIEW else it }
        val adapter = BrowserCatalog.adapterIdFor(packageName) ?: SourceAdapterId.GENERIC.id
        if (!TransferRouter.route(engine, target ?: EngineKind.CHROMIUM, sourceAdapterId = adapter).canStart) {
            session.stop(CoreMessageId.ENGINE_UNKNOWN)
        }
        val label = labelOf(packageName)
        val source = if (engine == EngineKind.WEBVIEW) {
            WebViewSourceAdapters.resolve(packageName)?.let { WebViewSource(it, label, files) }
        } else {
            find(packageName, engine)?.let { BrowserSource(it, files) }
        }
        return source ?: session.stop(CoreMessageId.SOURCE_NOT_READY, label)
    }

    /**
     * The profile of the target. A browser that was never opened has none, and
     * one that root made up would be ignored: browsers choose the folder at
     * their first start. So the browser is opened once and closed again.
     */
    suspend fun prepare(packageName: String, engine: EngineKind): BrowserPlace? {
        find(packageName, engine)?.takeIf { isComplete(it) }?.let { return it }
        session.show("The target has no profile yet, so it is opened once")
        session.diary.add(DiaryCode.BROWSER, "role" to "TARGET", "first_start" to true)
        FirstRun.skipQuestions(packageName, files)
        screen.open(packageName)
        var place: BrowserPlace? = null
        for (second in 1..FIRST_START_SECONDS) {
            session.checkCancelled()
            delay(1_000)
            place = find(packageName, engine)
            if (place != null && isComplete(place)) {
                // The files are there. Give the browser a moment to fill them.
                delay(1_500)
                break
            }
        }
        session.script.stop(listOf(packageName))
        screen.comeBack()
        return (find(packageName, engine) ?: place).also {
            session.diary.add(DiaryCode.BROWSER, "role" to "TARGET", "profile_found" to (it != null), "complete" to (it != null && isComplete(it)))
        }
    }

    /** History is the last file that Firefox creates. Some GeckoView browsers never do. */
    private suspend fun isComplete(place: BrowserPlace): Boolean = when (place) {
        is BrowserPlace.Chromium -> true
        is BrowserPlace.Gecko -> place.profile.profileDir != null && BrowserPaths.exists(place.profile.placesDb)
    }

    private companion object {
        const val FIRST_START_SECONDS = 25
    }
}

/**
 * Browsers that ask questions before they create a profile. This is the only
 * place in the engine where a package name may decide anything: everything
 * else has to work for browsers that nobody has heard of.
 */
internal object FirstRun {

    private class Answers(val packageName: String, val values: Map<String, Boolean>)

    private val KNOWN = listOf(
        Answers("com.jhaiian.clint.gecko", mapOf("setup_complete" to true, "setup_notifications_asked" to true))
    )

    suspend fun skipQuestions(packageName: String, files: RootFiles) {
        val answers = KNOWN.firstOrNull { it.packageName == packageName } ?: return
        val folder = "${BrowserPaths.dataDir(packageName) ?: return}/shared_prefs"
        val path = "$folder/${packageName}_preferences.xml"
        val changes = answers.values.mapValues { (name, value) -> PrefsXml.boolean(name, value) }
        files.ensureDir(folder, packageName)
        files.pushText(PrefsXml.merge(files.pullText(path), changes), path, packageName)
    }
}
