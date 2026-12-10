package im.majo.mikufans.feats.export

import android.content.Context
import java.io.File

/**
 * Builds export state and one [ExportSession] for the host process.
 *
 * The entry point uses [stateStore] to close a record left by a killed process
 * before offering a new job; [createSession] owns the resolver, the shared state
 * store and the private temporary directory.
 */
internal object ExportEngine {
    private const val TEMP_DIRECTORY = "mikufans-export"

    fun stateStore(context: Context): ExportStateStore =
        ExportStateStore(SharedPreferencesExportStorage(context.applicationContext ?: context))

    fun createSession(
        context: Context,
        logger: (String, Throwable?) -> Unit = { _, _ -> },
    ): ExportSession {
        val appContext = context.applicationContext ?: context
        val resolver = CacheMediaResolver(
            source = AndroidCacheEntrySource(appContext),
            downloadRoot = appContext.getExternalFilesDir(null)
                ?.parentFile
                ?.let { parent -> File(parent, "download") },
            classifier = AndroidTrackClassifier(),
        )
        val store = stateStore(appContext)
        val tempRoot = File(appContext.cacheDir, TEMP_DIRECTORY)
        return ExportSession(
            resolver = resolver,
            store = store,
            remuxerFactory = { task ->
                MediaRemuxer(AndroidRemuxBackend(), File(tempRoot, task.tempKey()))
            },
            logger = logger,
        )
    }
}
