package com.nightstand

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Debug
import android.os.Process
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Debug telemetry that survives the process: every log line also goes to
 * files/telemetry.log (rotated at [MAX_BYTES] to telemetry.1.log), and at each
 * process start Android's own record of why the previous process ended
 * (ApplicationExitInfo: crash, native crash, low memory, ANR, killed…) is
 * written in. The in-memory Debug log alone loses everything when the
 * process dies — exactly the case worth seeing. Text only; no photos, names
 * or message content. Shared from Debug → Share log.
 */
object Telemetry {
    private const val MAX_BYTES = 1536 * 1024L // ×2 files: a whole drive with diagnostics on
    private var dir: File? = null
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "telemetry").apply { isDaemon = true } }
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    private fun file() = dir?.let { File(it, "telemetry.log") }
    private fun old() = dir?.let { File(it, "telemetry.1.log") }

    fun init(app: Context) {
        dir = app.filesDir
        val ver = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull()
        write("──── process start pid=${Process.myPid()} v$ver api=${android.os.Build.VERSION.SDK_INT} ${mem()}")
        recordExitReasons(app)
    }

    /** Append one line (any thread; written in order on a background thread). */
    fun write(msg: String) {
        val line = "${synchronized(fmt) { fmt.format(Date()) }}  $msg\n"
        val f = file() ?: return
        io.execute {
            runCatching {
                if (f.length() > MAX_BYTES) { old()?.delete(); f.renameTo(old()!!) }
                f.appendText(line)
            }
        }
    }

    /** Write synchronously (the process may be about to die). */
    fun writeNow(msg: String) {
        val f = file() ?: return
        runCatching { f.appendText("${synchronized(fmt) { fmt.format(Date()) }}  $msg\n") }
    }

    /** Java heap used/max, native heap, in MB. */
    fun mem(): String {
        val rt = Runtime.getRuntime()
        val used = (rt.totalMemory() - rt.freeMemory()) shr 20
        return "mem java=${used}/${rt.maxMemory() shr 20}MB native=${Debug.getNativeHeapAllocatedSize() shr 20}MB"
    }

    /** Newest lines first, both files, at most [maxLines]. */
    fun text(maxLines: Int = 400): String {
        val lines = listOfNotNull(old(), file()).filter { it.exists() }
            .flatMap { runCatching { it.readLines() }.getOrDefault(emptyList()) }
        return lines.takeLast(maxLines).reversed().joinToString("\n")
    }

    /** The whole log (both files, oldest first) as a file in cache/share/, for sharing. */
    fun exportFile(c: Context): File {
        val out = File(File(c.cacheDir, "share").apply { mkdirs() }, "nightstand-telemetry.txt")
        out.writeText("")
        listOfNotNull(old(), file()).filter { it.exists() }.forEach { f -> out.appendBytes(f.readBytes()) }
        return out
    }

    fun clear() { io.execute { file()?.delete(); old()?.delete() } }

    // --- why did the previous process end? -------------------------------------------

    fun reasonName(r: Int) = when (r) {
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_CRASH -> "CRASH (Java)"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH_NATIVE"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "DEPENDENCY_DIED"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE_RESOURCE_USAGE"
        ApplicationExitInfo.REASON_EXIT_SELF -> "EXIT_SELF"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "INITIALIZATION_FAILURE"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW_MEMORY (killed for memory)"
        ApplicationExitInfo.REASON_OTHER -> "OTHER"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "PERMISSION_CHANGE"
        ApplicationExitInfo.REASON_SIGNALED -> "SIGNALED"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "USER_REQUESTED (force stop / update)"
        ApplicationExitInfo.REASON_USER_STOPPED -> "USER_STOPPED"
        ApplicationExitInfo.REASON_FREEZER -> "FREEZER"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "PACKAGE_STATE_CHANGE"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "PACKAGE_UPDATED"
        else -> "reason#$r"
    }

    private fun recordExitReasons(c: Context) {
        val sp = c.getSharedPreferences("telemetry", Context.MODE_PRIVATE)
        val seen = sp.getLong("exitSeen", 0)
        val list = runCatching {
            c.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 8)
        }.getOrDefault(emptyList())
        val fresh = list.filter { it.timestamp > seen }.sortedBy { it.timestamp }
        for (e in fresh) {
            val at = synchronized(fmt) { fmt.format(Date(e.timestamp)) }
            write("previous exit @ $at: ${reasonName(e.reason)} status=${e.status} importance=${e.importance} " +
                "pss=${e.pss shr 10}MB rss=${e.rss shr 10}MB · ${e.description ?: ""}")
            if (e.reason == ApplicationExitInfo.REASON_ANR) runCatching {
                e.traceInputStream?.bufferedReader()?.useLines { l -> write("ANR trace:\n" + l.take(40).joinToString("\n")) }
            }
        }
        list.maxOfOrNull { it.timestamp }?.let { sp.edit().putLong("exitSeen", maxOf(seen, it)).apply() }
    }
}
