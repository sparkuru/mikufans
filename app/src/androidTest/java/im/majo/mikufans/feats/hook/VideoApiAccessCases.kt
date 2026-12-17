package im.majo.mikufans.feats.hook

import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.IOException

/** Opt in only with the host listener running and BV1MW411H79p in the foreground. */
internal fun videoApiAccessCases(): List<Pair<String, () -> Unit>> {
    val uid = Process.myUid()
    val address = LocalSocketAddress("im.majo.mikufans.video.v1", LocalSocketAddress.Namespace.ABSTRACT)
    return listOf("video", "export_status", "export").map { method ->
        "reject $method from application uid $uid" to {
            check(uid >= 10000)
            LocalSocket().use { socket ->
                // Android may enforce app isolation before the listener sees a peer.
                // Never count an absent listener or timeout as an access denial.
                try {
                    socket.connect(address)
                } catch (error: IOException) {
                    if (!error.matchesErrno(OsConstants.EACCES)) throw error
                    Log.i("VideoApiAccess", "$method denied at connect (EACCES)")
                    return@use
                }
                socket.soTimeout = 3000
                try {
                    val request = """{"method":"$method","bvid":"BV1MW411H79p"}"""
                    socket.outputStream.write((request + "\n").toByteArray())
                    check(socket.inputStream.read() == -1) { "received response from restricted API" }
                } catch (error: IOException) {
                    if (!error.matchesErrno(OsConstants.ECONNRESET) && !error.matchesErrno(OsConstants.EPIPE)) throw error
                }
                Log.i("VideoApiAccess", "$method connection closed by peer")
            }
        }
    }
}

// LocalSocket JNI can report strerror directly without an ErrnoException cause.
private fun IOException.matchesErrno(code: Int): Boolean =
    (cause as? ErrnoException)?.errno?.let { it == code } ?: (message == Os.strerror(code))
