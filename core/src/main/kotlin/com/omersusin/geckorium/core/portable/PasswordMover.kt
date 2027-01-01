package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.GeckoProfile
import java.io.File

/** What happened to the passwords. Texts for the user are made elsewhere. */
sealed interface PasswordOutcome {
    /** The source has no saved passwords. */
    object Empty : PasswordOutcome

    /** The source has no password store in its profile, e.g. Chrome with Google Password Manager. */
    object SourceHasNoStore : PasswordOutcome

    /** The source's key could not be opened. */
    object SourceLocked : PasswordOutcome

    /** The target never made a password key, or it cannot be opened. */
    object TargetLocked : PasswordOutcome

    object WriteFailed : PasswordOutcome

    data class Moved(val write: LoginWriteResult, val unreadable: Int) : PasswordOutcome

    /** The target keeps passwords out of reach. [logins] can go into a file that it imports. */
    class NeedsFile(val logins: List<SavedLogin>, val unreadable: Int) : PasswordOutcome {
        override fun toString() = "NeedsFile(${logins.size})"
    }
}

/**
 * Copies saved passwords from any supported browser to any other.
 *
 * The passwords exist in clear text only in this process and, for as long as
 * [BrowserFiles] is open, encrypted in the copied databases. They never go into a
 * log, a command line or an event.
 */
class PasswordMover(
    private val files: BrowserFiles,
    /**
     * Opens a preference that the browser sealed with Android Keystore (Firefox
     * Nightly). Gets package, path of the sealed file and name of the value.
     */
    private val unseal: suspend (packageName: String, sealedFile: String, name: String) -> String? =
        { _, _, _ -> null }
) {

    suspend fun move(source: BrowserPlace, target: BrowserPlace, nowMillis: Long): PasswordOutcome {
        val read = when (source) {
            is BrowserPlace.Chromium -> readChromium(source) ?: return PasswordOutcome.SourceHasNoStore
            is BrowserPlace.Gecko -> {
                val file = files.pull(loginsDb(source.profile), "source_logins.db")
                    ?: return PasswordOutcome.SourceHasNoStore
                val key = fenixKey(source) ?: return emptyOrLocked(file)
                FenixLoginStore.read(file, key)
            }
        }
        if (read.logins.isEmpty()) {
            return when {
                read.unreadable > 0 -> PasswordOutcome.SourceLocked
                source is BrowserPlace.Chromium && usesGoogleStore(source.profile) -> PasswordOutcome.SourceHasNoStore
                else -> PasswordOutcome.Empty
            }
        }
        return write(target, read.logins, read.unreadable, nowMillis)
    }

    /** Also used for passwords that come from a CSV file. */
    suspend fun write(
        target: BrowserPlace,
        logins: List<SavedLogin>,
        unreadable: Int,
        nowMillis: Long
    ): PasswordOutcome = when (target) {
        is BrowserPlace.Chromium -> writeChromium(target, logins, unreadable, nowMillis)
        is BrowserPlace.Gecko -> writeFenix(target, logins, unreadable, nowMillis)
    }

    // ---- Chromium ---------------------------------------------------------

    /**
     * Reads without writing anywhere, for a parcel. Null when the browser never
     * saved a password. A locked store has no logins and counts them as unreadable.
     */
    suspend fun read(source: BrowserPlace): LoginReadResult? = when (source) {
        is BrowserPlace.Chromium -> readChromium(source)
        is BrowserPlace.Gecko -> files.pull(loginsDb(source.profile), "source_logins.db")?.let { file ->
            fenixKey(source)?.let { FenixLoginStore.read(file, it) }
                ?: LoginReadResult(emptyList(), unreadable = FenixLoginStore.countReadable(file, null).first)
        }
    }

    private suspend fun readChromium(source: BrowserPlace.Chromium): LoginReadResult? {
        val stores = listOf(LOGIN_DATA, ACCOUNT_LOGIN_DATA).mapIndexedNotNull { i, name ->
            files.pull("${source.profile.profileDir}/$name", "source_logins_$i.db")
        }
        if (stores.isEmpty()) return null
        val parts = stores.map { ChromiumLoginStore.read(it, source.cipher) }
        return LoginReadResult(parts.flatMap { it.logins }, parts.sumOf { it.unreadable })
    }

    private suspend fun writeChromium(
        target: BrowserPlace.Chromium,
        logins: List<SavedLogin>,
        unreadable: Int,
        nowMillis: Long
    ): PasswordOutcome {
        val path = "${target.profile.profileDir}/$LOGIN_DATA"
        val file = files.pull(path, "target_logins.db")
        if (file == null || !ChromiumLoginStore.canWrite(file) || usesGoogleStore(target.profile)) {
            return PasswordOutcome.NeedsFile(logins, unreadable)
        }
        val result = ChromiumLoginStore.merge(file, logins, nowMillis, target.cipher)
        if (result.added + result.changed > 0 && !files.push(file, path, target.packageName)) {
            return PasswordOutcome.WriteFailed
        }
        return PasswordOutcome.Moved(result, unreadable)
    }

    /**
     * Chrome can hand its passwords over to Google Play services. Then it
     * ignores Login Data, even when the file is still there. 2 means "on" in
     * password_manager::prefs::UseUpmLocalAndSeparateStoresState.
     */
    private suspend fun usesGoogleStore(profile: ChromiumProfile): Boolean {
        val preferences = files.pullText(profile.preferences) ?: return false
        return GOOGLE_STORE.containsMatchIn(preferences)
    }

    // ---- Firefox for Android and its forks -----------------------------------

    private suspend fun writeFenix(
        target: BrowserPlace.Gecko,
        logins: List<SavedLogin>,
        unreadable: Int,
        nowMillis: Long
    ): PasswordOutcome {
        val path = loginsDb(target.profile)
        val file = files.pull(path, "target_logins.db")
            ?: files.local("target_logins.db").also(FenixLoginStore::create)
        val known = fenixKey(target)
        val (rows, readable) = FenixLoginStore.countReadable(file, known)
        // Rows that nobody can open mean a wrong key. New rows would be lost too.
        if (rows > 0 && readable == 0) return PasswordOutcome.TargetLocked
        val key = known ?: makeFenixKey(target) ?: return PasswordOutcome.TargetLocked
        val result = FenixLoginStore.merge(file, key, logins, nowMillis)
        if (result.added + result.changed > 0) {
            val folder = path.substringBeforeLast('/')
            if (!files.ensureDir(folder, target.packageName) || !files.push(file, path, target.packageName)) {
                return PasswordOutcome.WriteFailed
            }
        }
        return PasswordOutcome.Moved(result, unreadable)
    }

    private suspend fun fenixKey(place: BrowserPlace.Gecko): ByteArray? {
        val plain = files.pullText(plainPrefs(place.profile))
        FenixCrypto.fromJwk(PrefsXml.get(plain, KEY_NAME))?.let { return it }
        val sealedFile = "${place.profile.dataDir}/shared_prefs/core_prefs_kp_post_m.xml"
        if (PrefsXml.get(files.pullText(sealedFile), KEY_NAME).isNullOrEmpty()) return null
        return FenixCrypto.fromJwk(unseal(place.packageName, sealedFile, KEY_NAME))
    }

    /**
     * Gives a browser that never saved a password its key. The browser deletes
     * all logins when the key is there without the control text, or the other
     * way round, so both files are written, and before the first login. Nightly
     * takes the key over from the plain file at its next start.
     */
    private suspend fun makeFenixKey(place: BrowserPlace.Gecko): ByteArray? {
        val sealedFile = "${place.profile.dataDir}/shared_prefs/core_prefs_kp_post_m.xml"
        if (!PrefsXml.get(files.pullText(sealedFile), KEY_NAME).isNullOrEmpty()) return null
        val key = FenixCrypto.newKey()
        val jwk = FenixCrypto.toJwk(key)
        val keyFile = plainPrefs(place.profile)
        val canaryFile = "${place.profile.dataDir}/shared_prefs/loginsCrypto.xml"
        val placed = files.ensureDir("${place.profile.dataDir}/shared_prefs", place.packageName) &&
            files.pushText(PrefsXml.put(files.pullText(keyFile), KEY_NAME, jwk), keyFile, place.packageName) &&
            files.pushText(
                PrefsXml.put(files.pullText(canaryFile), CANARY_NAME, FenixCrypto.encrypt(key, FenixCrypto.CANARY)),
                canaryFile,
                place.packageName
            )
        return key.takeIf { placed }
    }

    private fun emptyOrLocked(file: File): PasswordOutcome =
        if (FenixLoginStore.countReadable(file, null).first == 0) PasswordOutcome.Empty
        else PasswordOutcome.SourceLocked

    private fun plainPrefs(profile: GeckoProfile) = "${profile.dataDir}/shared_prefs/core_prefs_kp_pre_m.xml"
    private fun loginsDb(profile: GeckoProfile) = "${profile.dataDir}/databases/logins2.sqlite"

    private companion object {
        const val LOGIN_DATA = "Login Data"
        const val ACCOUNT_LOGIN_DATA = "Login Data For Account"
        const val KEY_NAME = "loginsKey"
        const val CANARY_NAME = "canaryPhrase"
        val GOOGLE_STORE = Regex("\"passwords_use_upm_local_and_separate_stores\"\\s*:\\s*2\\b")
    }
}
