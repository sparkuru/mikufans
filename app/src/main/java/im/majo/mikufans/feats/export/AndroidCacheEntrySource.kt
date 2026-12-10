package im.majo.mikufans.feats.export

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File

/**
 * Read-only view of the host download database. The database belongs to the host
 * application; it is opened without write access and never modified.
 */
internal class AndroidCacheEntrySource(private val context: Context) :
    CacheEntrySource,
    CachePartSource {
    override fun query(page: Int, bvid: String): List<CacheEntryRow>? {
        if (page < 1 || !ExportTask.BVID_PATTERN.matches(bvid)) return null
        val databaseFile = context.getDatabasePath(DATABASE_NAME)
        if (!databaseFile.isFile) return null

        return runCatching {
            openReadOnly(databaseFile).use { database ->
                database.rawQuery(
                    "SELECT video_download_entry, entry_path FROM download_entry " +
                        "WHERE entry_type = ? AND page = ? AND instr(video_download_entry, ?) > 0",
                    arrayOf(ENTRY_TYPE.toString(), page.toString(), bvid),
                ).use { cursor ->
                    val rows = mutableListOf<CacheEntryRow>()
                    while (cursor.moveToNext() && rows.size < 2) {
                        rows += CacheEntryRow(cursor.getString(0), cursor.getString(1))
                    }
                    rows
                }
            }
        }.getOrNull()
    }

    override fun list(bvid: String): List<CacheEntryRow>? {
        if (!ExportTask.BVID_PATTERN.matches(bvid)) return null
        val databaseFile = context.getDatabasePath(DATABASE_NAME)
        if (!databaseFile.isFile) return null

        return runCatching {
            openReadOnly(databaseFile).use { database ->
                database.rawQuery(
                    "SELECT video_download_entry, entry_path FROM download_entry " +
                        "WHERE entry_type = ? AND instr(video_download_entry, ?) > 0",
                    arrayOf(ENTRY_TYPE.toString(), bvid),
                ).use { cursor ->
                    val rows = mutableListOf<CacheEntryRow>()
                    while (cursor.moveToNext() && rows.size < MAX_LIST_ROWS) {
                        rows += CacheEntryRow(cursor.getString(0), cursor.getString(1))
                    }
                    rows
                }
            }
        }.getOrNull()
    }

    private fun openReadOnly(databaseFile: File): SQLiteDatabase = SQLiteDatabase.openDatabase(
        databaseFile.path,
        null,
        SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
    )

    private companion object {
        const val DATABASE_NAME = "downloader.video_download_database"
        const val ENTRY_TYPE = 1
        const val MAX_LIST_ROWS = 512
    }
}

/** Reads the declared MIME type without decoding media. */
internal class AndroidTrackClassifier : TrackClassifier {
    override fun mimeOf(file: File): String? {
        val descriptor = openTrackNoFollow(file) ?: return null
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(descriptor)
            if (extractor.trackCount < 1) {
                null
            } else {
                extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME)
            }
        } catch (ignored: Exception) {
            null
        } finally {
            runCatching { extractor.release() }
            closeTrackQuietly(descriptor)
        }
    }
}
