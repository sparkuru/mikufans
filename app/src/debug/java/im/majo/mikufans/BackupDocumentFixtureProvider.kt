package im.majo.mikufans

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import java.io.FileNotFoundException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A same-process document source used only by debug instrumentation. */
class BackupDocumentFixtureProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode !in setOf("r", "w", "wt")) throw FileNotFoundException("Unsupported fixture mode")
        val gate = BackupDocumentFixture.find(uri) ?: throw FileNotFoundException("Unknown fixture")
        gate.openedMode = mode
        gate.entered.countDown()
        if (!gate.awaitRelease()) throw FileNotFoundException("Fixture timed out")

        val (read, write) = ParcelFileDescriptor.createPipe()
        if (mode != "r") {
            // A cancelled export must not persist or expose any settings bytes.
            try {
                read.close()
            } catch (error: Exception) {
                write.close()
                throw error
            }
            return write
        }
        try {
            ParcelFileDescriptor.AutoCloseOutputStream(write).use { output ->
                output.write(BACKUP.toByteArray(Charsets.UTF_8))
            }
        } catch (error: Exception) {
            read.close()
            throw error
        }
        return read
    }

    override fun getType(uri: Uri): String = "application/json"

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    private companion object {
        const val BACKUP = """{"format":"mikufans-settings","version":1,"settings":{"purify_share":true}}"""
    }
}

internal object BackupDocumentFixture {
    private const val AUTHORITY = "im.majo.mikufans.backup-fixture"
    private val gates = ConcurrentHashMap<String, Gate>()

    fun create(name: String): Pair<Uri, Gate> {
        require(name.matches(Regex("[a-z0-9-]+")))
        val gate = Gate()
        check(gates.putIfAbsent(name, gate) == null)
        return Uri.Builder().scheme("content").authority(AUTHORITY).appendPath(name).build() to gate
    }

    fun remove(uri: Uri, gate: Gate) {
        gate.release.countDown()
        uri.lastPathSegment?.let { gates.remove(it, gate) }
    }

    fun find(uri: Uri): Gate? = if (uri.authority == AUTHORITY) {
        uri.lastPathSegment?.let { gates[it] }
    } else {
        null
    }

    class Gate {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        @Volatile var openedMode: String? = null

        fun awaitRelease(): Boolean {
            val deadline = SystemClock.elapsedRealtime() + 45_000
            var interrupted = false
            try {
                while (true) {
                    val remaining = deadline - SystemClock.elapsedRealtime()
                    if (remaining <= 0) return false
                    try {
                        if (release.await(remaining, TimeUnit.MILLISECONDS)) return true
                    } catch (_: InterruptedException) {
                        interrupted = true
                    }
                }
            } finally {
                if (interrupted) Thread.currentThread().interrupt()
            }
        }
    }
}
