package com.omersusin.geckorium.root

import com.omersusin.geckorium.IShellService
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Runs inside Shizuku's app_process. It is not an Android Service: Shizuku
 * starts this class in a separate process with the UID of the Shizuku backend.
 * If Shizuku was started with root that UID is 0 and the normal root scripts
 * can run; with the ADB backend it is 2000.
 *
 * Stdout and stderr are drained independently and returned in one framed
 * string so the app can keep protocol events separate from human log lines.
 */
class ShellUserService : IShellService.Stub() {

    override fun exec(command: String): String {
        return try {
            val process = ProcessBuilder("/system/bin/sh", "-c", command).start()
            val outBox = arrayOf("")
            val errBox = arrayOf("")
            val outThread = Thread {
                outBox[0] = drain(process.inputStream)
            }.apply { isDaemon = true; start() }
            val errThread = Thread {
                errBox[0] = drain(process.errorStream)
            }.apply { isDaemon = true; start() }

            val finished = process.waitFor(600, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                outThread.join(1_000)
                errThread.join(1_000)
                frame(-1, outBox[0], "Command timed out")
            } else {
                outThread.join(5_000)
                errThread.join(5_000)
                frame(process.exitValue(), outBox[0], errBox[0])
            }
        } catch (e: Exception) {
            frame(-1, "", e.message ?: "shell error")
        }
    }

    private fun drain(stream: InputStream): String {
        return try {
            stream.bufferedReader().use { reader ->
                val sb = StringBuilder()
                val buf = CharArray(8192)
                var read: Int
                while (reader.read(buf).also { read = it } >= 0) {
                    if (read > 0) sb.append(buf, 0, read)
                    if (sb.length > 768_000) sb.delete(0, sb.length / 2)
                }
                sb.toString()
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun frame(code: Int, stdout: String, stderr: String): String =
        "RELAY_EXIT:$code\nRELAY_FRAMED\n${stdout.length}\n$stdout${stderr.length}\n$stderr"

    override fun destroy() {
        exitProcess(0)
    }
}
