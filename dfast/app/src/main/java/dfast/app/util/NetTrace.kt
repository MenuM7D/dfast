package dfast.app.util

import android.net.Uri
import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/**
 * The network side of a start: how long the first byte took and how fast the first ten seconds arrived.
 *
 * The player's own marks say when it was ready; they cannot say whether the wait was extraction or delivery.
 * This wraps the data source that sits under the player's disk cache and counts, changing nothing about how
 * bytes move: every call is passed straight through.
 *
 * Off by preference (Settings > Advanced > record playback timings): when it is off the wrapper is never
 * installed, so a phone that does not want the measurement pays nothing for it.
 */
object NetTrace {
    private const val WINDOW_MS = 10_000L

    /** Injectable clock so the arithmetic is unit tested without Android. */
    internal var clock: () -> Long = { SystemClock.elapsedRealtime() }

    @Volatile private var openAt = 0L
    @Volatile private var firstByteAt = 0L
    @Volatile private var bytes = 0L
    @Volatile private var bytesInWindow = 0L

    fun reset() {
        openAt = 0L; firstByteAt = 0L; bytes = 0L; bytesInWindow = 0L
    }

    fun onOpenStart() { openAt = clock() }

    fun onBytes(n: Int) {
        if (n <= 0) return
        val now = clock()
        if (firstByteAt == 0L) firstByteAt = now
        bytes += n
        if (now - openAt <= WINDOW_MS) bytesInWindow += n
    }

    /** ms from open to the first delivered byte; null when nothing arrived (a dead or refused link). */
    fun ttfbMs(): Long? {
        val o = openAt; val f = firstByteAt
        return if (o > 0 && f >= o) f - o else null
    }

    fun bytesFirst10s(): Long = bytesInWindow

    /** kilobits per second over the first ten seconds (bytes counted inside the window, so a later burst cannot flatter it). */
    fun rate10sKbps(): Long? =
        if (bytesInWindow <= 0) null else (bytesInWindow * 8 / WINDOW_MS)

    /** Pass-through data source that only counts. Every read is delegated unchanged. */
    @UnstableApi
    class TimingDataSource(private val upstream: DataSource) : DataSource {
        override fun addTransferListener(transferListener: TransferListener) = upstream.addTransferListener(transferListener)
        override fun open(dataSpec: DataSpec): Long {
            onOpenStart()
            return upstream.open(dataSpec)
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val n = upstream.read(buffer, offset, length)
            if (n > 0) onBytes(n)
            return n
        }
        override fun getUri(): Uri? = upstream.uri
        override fun close() = upstream.close()
    }

    @UnstableApi
    class TimingFactory(private val upstream: DataSource.Factory) : DataSource.Factory {
        override fun createDataSource(): DataSource = TimingDataSource(upstream.createDataSource())
    }
}
