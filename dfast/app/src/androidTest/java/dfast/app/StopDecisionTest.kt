package dfast.app

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dfast.app.services.PlaybackService
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The stop decision, driven without needing audio: the emulator cannot play anything (no network for a stream, and
 * the resolve path does not take a local file), but the bug lived in the decision, and the decision can be driven.
 *
 * A stop must leave a record that blocks the recovery path; a deliberate start must clear it. Both are read back from
 * the real service and the real preferences, not from a stub.
 */
@RunWith(AndroidJUnit4::class)
class StopDecisionTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx get() = inst.targetContext

    private fun shell(cmd: String) {
        val pfd = inst.uiAutomation.executeShellCommand(cmd)
        java.io.FileInputStream(pfd.fileDescriptor).use { it.readBytes() }
        pfd.close()
    }

    private fun send(action: String) {
        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(
                ctx, android.content.Intent(ctx, PlaybackService::class.java).setAction(action)
            )
        }
        Thread.sleep(2500)
    }

    private fun reenter() {
        runCatching { ActivityScenario.launch(MainActivity::class.java).use { Thread.sleep(6000) } }
        Thread.sleep(1500)
    }

    /** the case the owner hit: he stops the sound, leaves, comes back, and it must stay quiet */
    @Test
    fun aStopBlocksTheRecoveryPath() {
        send("dfast.quit")                                  // the close (x): a deliberate stop
        assertTrue("a stop did not leave its record", PlaybackService.stoppedOnPurpose(ctx))
        shell("am stop-service dfast.app/.services.PlaybackService")
        Thread.sleep(1500)
        reenter()
        assertTrue("the service was started again after a stop", PlaybackService.player == null)
        android.util.Log.i("StopAudit", "stop-blocks-recovery PASSED")
    }

    /** the case that must not break: a deliberate start clears the record, so recovery works again afterwards */
    @Test
    fun aDeliberateStartClearsTheRecord() {
        send("dfast.quit")
        assertTrue("a stop did not leave its record", PlaybackService.stoppedOnPurpose(ctx))
        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(
                ctx, android.content.Intent(ctx, PlaybackService::class.java)   // a start with no action: somebody asked for sound
            )
        }
        Thread.sleep(2500)
        assertFalse("a deliberate start did not clear the record", PlaybackService.stoppedOnPurpose(ctx))
        android.util.Log.i("StopAudit", "start-clears-record PASSED")
    }
}
