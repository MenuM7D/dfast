package dfast.app.util

import android.content.Context
import android.os.Environment
import dfast.app.BuildConfig
import java.io.File

/**
 * Debug builds copy the run file to Downloads, so a proof can be read off the device without root, without a
 * long-press panel and without logcat. Release builds never do this: [BuildConfig.DEBUG] is false there.
 */
object TraceExport {
    fun copyIfDebug(ctx: Context) {
        if (!BuildConfig.DEBUG) return
        runCatching {
            val src = PlayTrace.csvFile(ctx)
            if (!src.exists()) return
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "DFast")
            dir.mkdirs()
            src.copyTo(File(dir, "playtrace-runs.csv"), overwrite = true)
        }
    }
}
