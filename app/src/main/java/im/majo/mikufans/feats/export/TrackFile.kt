package im.majo.mikufans.feats.export

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FileDescriptor

/**
 * Opens a cache track read-only without following a final symbolic link.
 *
 * The resolver validates the entry path first, but the file could be replaced
 * between that validation and the read. `O_NOFOLLOW` closes that window; the
 * caller owns the returned descriptor and must close it with [closeTrackQuietly].
 */
internal fun openTrackNoFollow(file: File): FileDescriptor? = try {
    Os.open(
        file.path,
        OsConstants.O_RDONLY or OsConstants.O_NOFOLLOW,
        0,
    )
} catch (ignored: ErrnoException) {
    null
} catch (ignored: Exception) {
    null
}

internal fun closeTrackQuietly(descriptor: FileDescriptor?) {
    if (descriptor == null) return
    runCatching { Os.close(descriptor) }
}
