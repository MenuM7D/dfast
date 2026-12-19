package dfast.app.util

import android.content.Context
import android.util.Log
import dfast.app.database.DBManager
import dfast.app.database.enums.DownloadType
import dfast.app.database.models.Format
import dfast.app.database.models.LogItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.system.exitProcess

class CrashListener(private val context: Context) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(p0: Thread, p1: Throwable) {
        // A crash raised inside this handler comes straight back here, and it used to: once the VM is shutting down
        // the exit below throws instead of halting, that throw is uncaught as well, and the loop wrote 115,060 crash
        // rows in one run while the app never finished dying. One crash, one record, one exit.
        if (!handling.compareAndSet(false, true)) return
        // logcat first: logd owns that line, so it outlives the process. Without it a crash left nothing to read.
        runCatching { Log.e(TAG, "uncaught on ${p0.name}, API ${android.os.Build.VERSION.SDK_INT}", p1) }
        // and a copy that cannot lose the race with the exit below, because this one is written synchronously
        runCatching { CrashRecorder.record(context, p0, p1) }
        CoroutineScope(SupervisorJob()).launch(Dispatchers.IO) {
            createLog("${p1.message}\n\n${p1.stackTrace.joinToString("\n")}")
        }
    }

    private suspend fun createLog(message: String){
        kotlin.runCatching {
            val db = DBManager.getInstance(context)
            val dao = db.logDao
            dao.insert(LogItem(
                id = 0L,
                title = "APP CRASH",
                content = message,
                format = Format("", "", "", "", "", 0, "", "", "", "", "", ""),
                downloadType = DownloadType.command,
                downloadTime = System.currentTimeMillis()
            ))
        }
        // a crash must not look like a clean exit: 0 is what a normal stop reports
        exitProcess(1)
    }

    fun registerExceptionHandler(){
        Thread.setDefaultUncaughtExceptionHandler(this)
    }

    private companion object {
        const val TAG = "DFastCrash"
        val handling = java.util.concurrent.atomic.AtomicBoolean(false)
    }
}
