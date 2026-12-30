package im.majo.mikufans.feats.export

import android.annotation.SuppressLint
import android.content.Context
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Builds export state and one [ExportSession] for the host process.
 *
 * The entry point uses [stateStore] to close a record left by a killed process
 * before offering a new job; [createSession] owns the per-source resolver, the shared
 * state store and the private temporary directory. [directResolver] exposes the same
 * direct-download source for the pre-flight check before a document is created.
 */
internal object ExportEngine {
    private const val TEMP_DIRECTORY = "mikufans-export"

    fun stateStore(context: Context): ExportStateStore =
        ExportStateStore(SharedPreferencesExportStorage(context.applicationContext ?: context))

    fun createSession(
        context: Context,
        logger: (String, Throwable?) -> Unit = { _, _ -> },
        sessionSourceFactory: (() -> DirectMediaSource?)? = null,
        requestedQualityId: Int? = null,
    ): ExportSession {
        val appContext = context.applicationContext ?: context
        val tempRoot = File(appContext.cacheDir, TEMP_DIRECTORY)
        val store = stateStore(appContext)
        return ExportSession(
            resolverFactory = { task ->
                when (task.source) {
                    ExportSource.CACHE -> cacheResolver(appContext)
                    ExportSource.DIRECT -> directResolver(appContext, logger, sessionSourceFactory, requestedQualityId)
                }
            },
            store = store,
            remuxerFactory = { task ->
                MediaRemuxer(AndroidRemuxBackend(), File(tempRoot, task.tempKey()))
            },
            logger = logger,
        )
    }

    /**
     * Direct-download source for a pre-flight check. The returned instance owns no
     * resources until [DirectMediaResolver.resolve] runs, so a throw-away instance is safe.
     *
     * The free-space value is only a pre-check on the private cache partition, matching
     * [MediaRemuxer]; the actual write error still decides the outcome.
     */
    @SuppressLint("UsableSpace")
    fun directResolver(
        context: Context,
        logger: (String, Throwable?) -> Unit = { _, _ -> },
        sessionSourceFactory: (() -> DirectMediaSource?)? = null,
        requestedQualityId: Int? = null,
    ): DirectMediaResolver {
        val appContext = context.applicationContext ?: context
        val tempRoot = File(appContext.cacheDir, TEMP_DIRECTORY)
        return DirectMediaResolver(
            replies = DirectPlaybackReplies.process,
            downloader = HttpMediaDownloader(
                client = httpClient,
                // The job directory does not exist yet, so ask the cache partition itself;
                // a missing path would otherwise report zero free space.
                availableBytes = { appContext.cacheDir.usableSpace },
            ),
            tempRoot = tempRoot,
            fallback = PublicPlayurlMediaSource(OkHttpPublicPlayurlFetcher(httpClient)),
            // Last resort: a part the user already cached can be exported instead of
            // asking them to cache it first. Read-only; the cache resolver revalidates
            // the exact entry before opening any track.
            cacheSource = AndroidCacheEntrySource(appContext),
            cacheResolverFactory = { cacheResolver(appContext) },
            logger = logger,
            // Assembled only for an enabled direct-download job; the WebView is created
            // per task when the job resolves media, never during pre-flight or cache export.
            authorized = sessionSourceFactory?.invoke(),
            requestedQualityId = requestedQualityId,
        )
    }

    /** Metadata only; the source owns its bounded, cancellable host session. */
    fun queryQualities(
        context: Context,
        task: ExportTask,
        sessionSourceFactory: () -> DirectMediaSource?,
        checkCancelled: () -> Boolean,
        logger: (String, Throwable?) -> Unit = { _, _ -> },
    ): QualityOptions = directResolver(context, logger, sessionSourceFactory).qualities(task, checkCancelled)

    private fun cacheResolver(appContext: Context): CacheMediaResolver = CacheMediaResolver(
        source = AndroidCacheEntrySource(appContext),
        downloadRoot = appContext.getExternalFilesDir(null)
            ?.parentFile
            ?.let { parent -> File(parent, "download") },
        classifier = AndroidTrackClassifier(),
    )

    private val httpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }
}
