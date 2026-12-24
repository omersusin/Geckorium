package com.omersusin.geckorium.root

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class CommandResult(
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val success: Boolean
) {
    val outputLines: List<String>
        get() = stdout.lines().filter { it.isNotBlank() }
}

/**
 * Runs privileged commands through one of two backends:
 *
 *  - su (root), or
 *  - Shizuku when the Shizuku server itself is running as UID 0.
 *
 * Shizuku with the normal ADB backend runs as UID 2000. It is useful for
 * package/activity control, but Linux permissions still block access to
 * /data/user/0/<package>. [accessLabel] reports that honestly; the UI does not
 * enable migration in that mode.
 */
object RootHelper {

    private const val COMMAND_TIMEOUT_MS = 600_000L
    private const val STREAM_TIMEOUT_MS = 1_800_000L

    /**
     * FIX: Mount namespace isolation bypass.
     * On Android, su shell runs in the app's mount namespace.
     * nsenter -t 1 -m enters PID 1's (init) mount namespace.
     */
    private const val ENTER_GLOBAL_NS =
        "if command -v nsenter >/dev/null 2>&1; then " +
            "nsenter -t 1 -m -- /system/bin/true >/dev/null 2>&1 && " +
            "exec nsenter -t 1 -m -- /system/bin/sh; fi"

    @Volatile private var suChecked: Boolean? = null
    @Volatile private var suGeneration: Int = 0
    @Volatile private var enterGlobalNs: String = ENTER_GLOBAL_NS
    @Volatile private var globalNsProbed: Boolean = false

    /** Shell-quote a value for safe use as one argv token in `sh -c`. */
    fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"

    /** Clear the cached su result so an explicit "Retry" can prompt again. */
    fun invalidateRootCache() {
        suGeneration++
        suChecked = null
        globalNsProbed = false
        enterGlobalNs = ENTER_GLOBAL_NS
    }

    suspend fun checkRoot(): Boolean = withContext(Dispatchers.IO) {
        if (checkSu()) return@withContext true
        if (!ShizukuShell.isRootBackend()) return@withContext false
        withTimeoutOrNull(15_000) { ShizukuShell.connectAndWait() } == true
    }

    enum class AccessMode {
        SU_ROOT,
        SHIZUKU_ROOT,
        SHIZUKU_NO_PERMISSION,
        SHIZUKU_ADB,
        NONE
    }

    /** Structured access mode so the UI can localize its status line. */
    suspend fun accessMode(): AccessMode = withContext(Dispatchers.IO) {
        when {
            checkSu() -> AccessMode.SU_ROOT
            ShizukuShell.isRootBackend() -> AccessMode.SHIZUKU_ROOT
            ShizukuShell.installed() && !ShizukuShell.hasPermission() ->
                AccessMode.SHIZUKU_NO_PERMISSION
            ShizukuShell.installed() -> AccessMode.SHIZUKU_ADB
            else -> AccessMode.NONE
        }
    }

    /** Human-readable access mode for diagnostics. */
    suspend fun accessLabel(): String = withContext(Dispatchers.IO) {
        when {
            checkSu() -> "Root (su)"
            ShizukuShell.isRootBackend() -> "Shizuku root (UID 0)"
            ShizukuShell.installed() && !ShizukuShell.hasPermission() ->
                "Shizuku found; permission not granted"
            ShizukuShell.installed() ->
                "Shizuku ${ShizukuShell.backendLabel()} — app-private data is not readable"
            else -> "No root or Shizuku root access"
        }
    }

    private suspend fun checkSu(): Boolean = withContext(Dispatchers.IO) {
        suChecked?.let { return@withContext it }
        val generation = suGeneration
        val result = try {
            if (!globalNsProbed) {
                val probe = runSuCaptured(
                    "command -v nsenter >/dev/null 2>&1 && " +
                        "nsenter -t 1 -m -- /system/bin/true >/dev/null 2>&1 && " +
                        "echo GECKORIUM_NS_OK || true",
                    10_000L
                )
                if (probe.exitCode == 0) {
                    enterGlobalNs = if (probe.stdout.contains("GECKORIUM_NS_OK")) ENTER_GLOBAL_NS else ""
                    globalNsProbed = true
                }
            }
            val r = runSuCaptured("id", 10_000L)
            r.exitCode == 0 && r.stdout.contains("uid=0")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        if (generation == suGeneration) suChecked = result
        result
    }

    suspend fun exec(command: String): CommandResult = withContext(Dispatchers.IO) {
        if (checkSu()) {
            suExec(command)
        } else {
            shizukuExec(command)
        }
    }

    suspend fun execMultiple(commands: List<String>): CommandResult =
        withContext(Dispatchers.IO) {
            val joined = commands.joinToString("\n")
            if (checkSu()) {
                suExec(joined)
            } else {
                shizukuExec(joined)
            }
        }

    /** Compatibility wrapper for callers that only consume human log lines. */
    suspend fun execStreaming(
        scriptPath: String,
        args: List<String> = emptyList(),
        onLine: suspend (String) -> Unit
    ): Int = execStreaming(
        scriptPath = scriptPath,
        args = args,
        environment = emptyMap(),
        onProtocolLine = {},
        onLogLine = onLine
    )

    /**
     * Run a script through root and keep the two output streams separated.
     *
     * Script stdout is reserved for protocol events (`EV<TAB>...`); stderr
     * carries human log lines. [environment] values are passed as explicit
     * shell assignments without exposing them through a shared shell profile.
     */
    suspend fun execStreaming(
        scriptPath: String,
        args: List<String>,
        environment: Map<String, String>,
        onProtocolLine: suspend (String) -> Unit,
        onLogLine: suspend (String) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val fullCommand = buildString {
            environment.toSortedMap().forEach { (key, value) ->
                if (key.matches(Regex("[A-Za-z_][A-Za-z0-9_]*"))) {
                    append(key)
                    append('=')
                    append(shellQuote(value))
                    append(' ')
                }
            }
            append("sh ")
            append(shellQuote(scriptPath))
            args.forEach {
                append(' ')
                append(shellQuote(it))
            }
        }
        if (!checkSu()) {
            val result = withTimeoutOrNull(STREAM_TIMEOUT_MS) { ShizukuShell.exec(fullCommand) }
            if (result == null) {
                onLogLine("[EXCEPTION] Shizuku shell timed out")
                return@withContext -1
            }
            // New Shizuku services keep stdout/stderr separate. Older ones
            // return a merged stream, so classify protocol lines explicitly.
            for (line in result.stdout.lineSequence()) {
                if (ScriptProtocolLike.looksLikeEvent(line)) onProtocolLine(line) else onLogLine(line)
            }
            if (result.stderr.isNotBlank()) {
                result.stderr.lineSequence().forEach { line -> onLogLine(line) }
            }
            return@withContext result.exitCode
        }

        try {
            runSuStreaming(fullCommand, STREAM_TIMEOUT_MS, onProtocolLine, onLogLine)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onLogLine("[EXCEPTION] ${e.message}")
            -1
        }
    }

    private object ScriptProtocolLike {
        fun looksLikeEvent(line: String): Boolean {
            val raw = line.trimEnd('\r', '\n')
            if (!raw.startsWith("EV\t")) return false
            return raw.split('\t').size == 8
        }
    }

    private suspend fun shizukuExec(command: String): CommandResult {
        val result = withTimeoutOrNull(COMMAND_TIMEOUT_MS) { ShizukuShell.exec(command) }
            ?: return CommandResult(
                -1, "", "Shizuku shell timed out or is unavailable.", false
            )
        return result
    }

    private suspend fun suExec(command: String): CommandResult =
        runSuCaptured(command, COMMAND_TIMEOUT_MS)

    private suspend fun waitForProcess(process: Process, timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (true) {
            currentCoroutineContext().ensureActive()
            if (process.waitFor(100, TimeUnit.MILLISECONDS)) return true
            if (System.nanoTime() >= deadline) return false
        }
    }

    /**
     * The bytes that go into the root shell.
     *
     * Never use `DataOutputStream.writeBytes(String)` here. It keeps only the
     * low byte of each character, so "\u0127" (h with stroke) turns into a
     * single quote. A crafted extension name could then leave our quoting and
     * run its own command as root.
     */
    internal fun encodeCommand(prefix: String, command: String): ByteArray = buildString {
        if (prefix.isNotBlank()) append(prefix).append('\n')
        append(command).append("\nexit\n")
    }.toByteArray(Charsets.UTF_8)

    private suspend fun runSuCaptured(command: String, timeoutMs: Long): CommandResult =
        coroutineScope {
            var process: Process? = null
            try {
                val p = Runtime.getRuntime().exec("su").also { process = it }
                val stdout = StringBuilder()
                val stderr = StringBuilder()

                val outJob = async(Dispatchers.IO) {
                    try {
                        val reader = BufferedReader(InputStreamReader(p.inputStream))
                        reader.forEachLine { line ->
                            synchronized(stdout) { stdout.appendLine(line) }
                        }
                        reader.close()
                    } catch (_: Exception) {
                    }
                }
                val errJob = async(Dispatchers.IO) {
                    try {
                        val reader = BufferedReader(InputStreamReader(p.errorStream))
                        reader.forEachLine { line ->
                            synchronized(stderr) { stderr.appendLine(line) }
                        }
                        reader.close()
                    } catch (_: Exception) {
                    }
                }

                p.outputStream.use { it.write(encodeCommand(enterGlobalNs, command)) }

                val finished = waitForProcess(p, timeoutMs)
                if (!finished) {
                    p.destroyForcibly()
                    outJob.cancel()
                    errJob.cancel()
                    return@coroutineScope CommandResult(
                        -1,
                        synchronized(stdout) { stdout.toString().trim() },
                        synchronized(stderr) { stderr.toString().trim() }
                            .ifBlank { "Root command timed out after ${timeoutMs / 1000}s" },
                        false
                    )
                }

                outJob.await()
                errJob.await()
                val exitCode = p.exitValue()
                CommandResult(
                    exitCode = exitCode,
                    stdout = synchronized(stdout) { stdout.toString().trim() },
                    stderr = synchronized(stderr) { stderr.toString().trim() },
                    success = exitCode == 0
                )
            } catch (e: CancellationException) {
                process?.destroyForcibly()
                throw e
            } catch (e: Exception) {
                CommandResult(-1, "", e.message ?: "Error", false)
            } finally {
                if (process?.isAlive == true) process?.destroyForcibly()
            }
        }

    private suspend fun runSuStreaming(
        command: String,
        timeoutMs: Long,
        onProtocolLine: suspend (String) -> Unit,
        onLogLine: suspend (String) -> Unit
    ): Int = coroutineScope {
        // stdout and stderr are read by two threads; callers may keep plain lists.
        val oneAtATime = Mutex()
        var process: Process? = null
        try {
            val p = Runtime.getRuntime().exec("su").also { process = it }
            val outJob = async(Dispatchers.IO) {
                try {
                    val reader = BufferedReader(InputStreamReader(p.inputStream))
                    while (true) {
                        val line = reader.readLine() ?: break
                        oneAtATime.withLock { onProtocolLine(line) }
                    }
                    reader.close()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }
            val errJob = async(Dispatchers.IO) {
                try {
                    val reader = BufferedReader(InputStreamReader(p.errorStream))
                    while (true) {
                        val line = reader.readLine() ?: break
                        oneAtATime.withLock { onLogLine(line) }
                    }
                    reader.close()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            }

            p.outputStream.use { it.write(encodeCommand(enterGlobalNs, command)) }

            val finished = waitForProcess(p, timeoutMs)
            if (!finished) {
                p.destroyForcibly()
                outJob.cancel()
                errJob.cancel()
                onLogLine("[EXCEPTION] Root command timed out after ${timeoutMs / 1000}s")
                return@coroutineScope -1
            }

            outJob.await()
            errJob.await()
            p.exitValue()
        } catch (e: CancellationException) {
            process?.destroyForcibly()
            throw e
        } finally {
            if (process?.isAlive == true) process?.destroyForcibly()
        }
    }
}
