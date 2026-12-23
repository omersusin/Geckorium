package com.omersusin.geckorium.root

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import com.omersusin.geckorium.IShellService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Optional Shizuku backend.
 *
 * A Shizuku service started by ADB runs as shell UID 2000; it can control
 * packages and launch activities, but Linux permissions still prevent it from
 * reading /data/user/0/<package>. A Shizuku service started with root runs as
 * UID 0 and is equivalent to su for this app. [backendLabel] makes that
 * distinction visible instead of pretending rootless ADB can migrate data.
 */
object ShizukuShell {
    private const val REQUEST_CODE = 1001
    private const val TAG = "geckorium_shell"

    @Volatile private var appContext: Context? = null
    @Volatile private var service: IShellService? = null
    private val connecting = AtomicBoolean(false)
    @Volatile private var pendingConnect: ((Boolean) -> Unit)? = null
    @Volatile private var lastError: String? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = binder?.let { IShellService.Stub.asInterface(it) }
            connecting.set(false)
            pendingConnect?.invoke(service != null)
            pendingConnect = null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            connecting.set(false)
            pendingConnect?.invoke(false)
            pendingConnect = null
        }
    }

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { _, grantResult ->
            val granted = grantResult == PackageManager.PERMISSION_GRANTED
            if (granted) connect(null)
            pendingPermission?.invoke(granted)
            pendingPermission = null
        }

    @Volatile private var pendingPermission: ((Boolean) -> Unit)? = null

    fun initialize(context: Context) {
        appContext = context.applicationContext
        runCatching { Shizuku.addRequestPermissionResultListener(permissionListener) }
    }

    fun release() {
        runCatching { Shizuku.removeRequestPermissionResultListener(permissionListener) }
    }

    fun installed(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun hasPermission(): Boolean = try {
        installed() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    fun uid(): Int? = try {
        if (hasPermission()) Shizuku.getUid() else null
    } catch (_: Throwable) {
        null
    }

    fun isRootBackend(): Boolean = uid() == 0

    fun backendLabel(): String = when {
        !installed() -> "Shizuku not running"
        !hasPermission() -> "Shizuku found; permission not granted"
        uid() == 0 -> "Shizuku root (UID 0)"
        uid() != null -> "Shizuku ADB (UID ${uid()}) — cannot read app-private data"
        else -> "Shizuku unavailable"
    }

    fun requestPermission(callback: (Boolean) -> Unit) {
        if (!installed()) {
            callback(false)
            return
        }
        if (hasPermission()) {
            connect(callback)
            return
        }
        pendingPermission = callback
        try {
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (e: Throwable) {
            pendingPermission = null
            lastError = e.message
            callback(false)
        }
    }

    suspend fun connectAndWait(): Boolean = withContext(Dispatchers.IO) {
        if (hasPermission() && service != null) return@withContext true
        if (!hasPermission()) return@withContext false
        suspendCancellableCoroutine { cont ->
            connect { ok -> if (cont.isActive) cont.resume(ok) }
        }
    }

    fun connect(callback: ((Boolean) -> Unit)? = null) {
        if (!hasPermission()) {
            callback?.invoke(false)
            return
        }
        if (service != null) {
            callback?.invoke(true)
            return
        }
        val context = appContext
        if (context == null) {
            callback?.invoke(false)
            return
        }
        if (!connecting.compareAndSet(false, true)) {
            pendingConnect = callback
            return
        }
        try {
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, ShellUserService::class.java.name)
            )
                .daemon(false)
                .processNameSuffix("shizuku_shell")
                .version(1)
                .tag(TAG)
            pendingConnect = callback
            Shizuku.bindUserService(args, connection)
        } catch (e: Throwable) {
            connecting.set(false)
            lastError = e.message
            callback?.invoke(false)
        }
    }

    suspend fun exec(command: String): CommandResult? = withContext(Dispatchers.IO) {
        if (!connectAndWait()) return@withContext null
        val svc = service ?: return@withContext null
        try {
            val raw = svc.exec(command) ?: return@withContext null
            parseExecOutput(raw)
        } catch (e: Throwable) {
            lastError = e.message
            null
        }
    }

    /**
     * Parse either the framed Shizuku service response or the legacy
     * `RELAY_EXIT:<code>\n<merged output>` format so an app update never
     * breaks an already-running service process.
     */
    internal fun parseExecOutput(raw: String): CommandResult {
        val firstBreak = raw.indexOf('\n')
        val firstLine = if (firstBreak >= 0) raw.substring(0, firstBreak) else raw
        val exit = firstLine.removePrefix("RELAY_EXIT:").toIntOrNull() ?: -1
        val rest = if (firstBreak >= 0) raw.substring(firstBreak + 1) else ""
        if (rest.startsWith("RELAY_FRAMED\n")) {
            val parsed = parseFramed(rest.removePrefix("RELAY_FRAMED\n"))
            if (parsed != null) {
                val (stdout, stderr) = parsed
                return CommandResult(exit, stdout.trim(), stderr.trim(), exit == 0)
            }
        }
        return CommandResult(
            exitCode = exit,
            stdout = rest.trim(),
            stderr = if (exit == 0) "" else rest.trim(),
            success = exit == 0
        )
    }

    private fun parseFramed(body: String): Pair<String, String>? {
        val outLenEnd = body.indexOf('\n')
        if (outLenEnd <= 0) return null
        val outLen = body.substring(0, outLenEnd).toIntOrNull() ?: return null
        val outStart = outLenEnd + 1
        val outEnd = outStart + outLen
        if (outLen < 0 || outEnd > body.length) return null
        val stdout = body.substring(outStart, outEnd)
        val errHeaderEnd = body.indexOf('\n', outEnd)
        if (errHeaderEnd <= outEnd) return null
        val errLen = body.substring(outEnd, errHeaderEnd).toIntOrNull() ?: return null
        val errStart = errHeaderEnd + 1
        val errEnd = errStart + errLen
        if (errLen < 0 || errEnd > body.length) return null
        return stdout to body.substring(errStart, errEnd)
    }

    fun lastError(): String? = lastError
}
