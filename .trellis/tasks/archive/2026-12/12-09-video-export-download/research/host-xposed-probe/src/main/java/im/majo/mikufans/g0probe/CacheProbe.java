package im.majo.mikufans.g0probe;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;

import org.json.JSONObject;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Only the single public P1 cache created for this investigation is eligible. */
final class CacheProbe {
    private static final String BVID = "BV1MW411H79p";
    private static final long AID = 18994029L;
    private static final long CID = 30988039L;
    private static final long AUDIO_BYTES = 8960688L;
    private static final long VIDEO_BYTES = 20399206L;
    private static final String AUDIO_SHA256 = "70009306661b27c3b0101c38928897640d1837381acbbc1b698f4ae0133f8ff9";
    private static final String VIDEO_SHA256 = "a0f1ae46c6419fa1c3429358e4179f55a346b0ab389df21eb8f96e9ae408b3e5";
    private static final int MAX_JSON_CHARS = 256 * 1024;
    private static final int MAX_ENTRIES = 128;
    private static final int MAX_DEPTH = 4;
    private static volatile List<File> lastTracks = Collections.emptyList();

    private CacheProbe() {}

    static List<File> lastTracks() {
        return lastTracks;
    }

    static void check(Context context) {
        try {
            checkSelectedCache(context);
        } catch (Skip skip) {
            ProbeModule.state(skip.status);
        } catch (Throwable ignored) {
            ProbeModule.state("cache_access_failed");
        }
    }

    private static void checkSelectedCache(Context context) throws Exception {
        File database = context.getDatabasePath("downloader.video_download_database");
        if (!database.isFile()) throw new Skip("cache_database_missing");
        String entryPath;
        int flags = SQLiteDatabase.OPEN_READONLY | SQLiteDatabase.NO_LOCALIZED_COLLATORS;
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(database.getPath(), null, flags);
             Cursor cursor = db.rawQuery(
                     "SELECT video_download_entry, entry_path FROM download_entry "
                             + "WHERE entry_type = ? AND page = ? AND instr(video_download_entry, ?) > 0",
                     new String[]{"1", "1", BVID})) {
            if (!cursor.moveToFirst() || cursor.getCount() != 1) {
                throw new Skip("cache_unique_fixture_unavailable");
            }
            String serialized = cursor.getString(0);
            if (serialized == null || serialized.length() > MAX_JSON_CHARS) {
                throw new Skip("cache_identity_unavailable");
            }
            JSONObject envelope = new JSONObject(serialized);
            Object encoded = envelope.opt("json_str");
            if (!(encoded instanceof String) || ((String) encoded).length() > MAX_JSON_CHARS) {
                throw new Skip("cache_identity_unavailable");
            }
            JSONObject entry = new JSONObject((String) encoded);
            JSONObject page = entry.optJSONObject("page_data");
            if (entry.optLong("avid", -1) != AID || !BVID.equals(entry.optString("bvid", ""))
                    || page == null || page.optLong("cid", -1) != CID
                    || page.optInt("page", -1) != 1 || entry.opt("is_completed") != Boolean.TRUE) {
                throw new Skip("cache_identity_or_completion_mismatch");
            }
            entryPath = cursor.getString(1);
        }

        File externalFiles = context.getExternalFilesDir(null);
        if (externalFiles == null || externalFiles.getParentFile() == null || entryPath == null) {
            throw new Skip("cache_path_unavailable");
        }
        Uri uri = Uri.parse(entryPath);
        String authority = uri.getAuthority();
        if (!"file".equals(uri.getScheme()) || (authority != null && !authority.isEmpty())
                || uri.getQuery() != null || uri.getFragment() != null || uri.getPath() == null) {
            throw new Skip("cache_path_rejected");
        }
        File appRoot = externalFiles.getParentFile().getAbsoluteFile();
        File root = new File(appRoot, "download").getAbsoluteFile();
        File directory = new File(uri.getPath()).getAbsoluteFile();
        if (!insideWithoutLinks(root, appRoot) || !directory.isDirectory()
                || !insideWithoutLinks(directory, root)) {
            throw new Skip("cache_path_rejected");
        }
        List<File> tracks = new ArrayList<>();
        int[] visited = {0};
        collectTracks(directory, directory, 0, visited, tracks);
        if (tracks.size() != 2) throw new Skip("cache_media_shape_rejected");

        boolean audio = false;
        boolean video = false;
        for (File track : tracks) {
            long size = track.length();
            String expected;
            if (size == AUDIO_BYTES && !audio) {
                expected = AUDIO_SHA256;
                audio = true;
            } else if (size == VIDEO_BYTES && !video) {
                expected = VIDEO_SHA256;
                video = true;
            } else {
                throw new Skip("cache_media_shape_rejected");
            }
            if (!insideWithoutLinks(track, directory)) throw new Skip("cache_path_rejected");
            String before = digest(track, size);
            String after = digest(track, size);
            if (!expected.equals(before) || !expected.equals(after)) {
                throw new Skip("cache_digest_mismatch");
            }
        }
        if (!audio || !video) throw new Skip("cache_media_shape_rejected");
        lastTracks = Collections.unmodifiableList(new ArrayList<>(tracks));
        ProbeModule.state("cache_verified part=1 tracks=2 bytes=29359894 digest_matches_twice=true");
    }

    private static boolean insideWithoutLinks(File candidate, File root) throws Exception {
        File normalizedRoot = root.toPath().normalize().toFile();
        File normalizedCandidate = candidate.toPath().normalize().toFile();
        if (!normalizedCandidate.toPath().startsWith(normalizedRoot.toPath())
                || normalizedCandidate.equals(normalizedRoot)) return false;
        String canonicalRoot = normalizedRoot.getCanonicalPath();
        String canonicalCandidate = normalizedCandidate.getCanonicalPath();
        if (!canonicalCandidate.startsWith(canonicalRoot + File.separator)) return false;
        File current = normalizedCandidate;
        while (current != null && !current.equals(normalizedRoot)) {
            if (Files.isSymbolicLink(current.toPath())) return false;
            current = current.getParentFile();
        }
        return normalizedRoot.equals(current);
    }

    private static void collectTracks(File directory, File root, int depth,
                                      int[] visited, List<File> tracks) throws Exception {
        if (depth > MAX_DEPTH) throw new Skip("cache_media_shape_rejected");
        File[] files = directory.listFiles();
        if (files == null) throw new Skip("cache_access_failed");
        for (File file : files) {
            if (++visited[0] > MAX_ENTRIES || !insideWithoutLinks(file, root)) {
                throw new Skip("cache_path_rejected");
            }
            if (file.isDirectory()) {
                collectTracks(file, root, depth + 1, visited, tracks);
            } else if (file.isFile() && file.getName().endsWith(".m4s")) {
                tracks.add(file);
                if (tracks.size() > 2) throw new Skip("cache_media_shape_rejected");
            }
        }
    }

    private static String digest(File file, long expectedBytes) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        FileDescriptor descriptor = Os.open(file.getPath(),
                OsConstants.O_RDONLY | OsConstants.O_NOFOLLOW | OsConstants.O_CLOEXEC, 0);
        try {
            StructStat stat = Os.fstat(descriptor);
            if (!OsConstants.S_ISREG(stat.st_mode) || stat.st_size != expectedBytes) {
                throw new Skip("cache_media_shape_rejected");
            }
            try (FileInputStream input = new FileInputStream(descriptor)) {
                byte[] buffer = new byte[65536];
                long total = 0;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > expectedBytes) throw new Skip("cache_media_shape_rejected");
                    digest.update(buffer, 0, read);
                }
                if (total != expectedBytes) throw new Skip("cache_media_shape_rejected");
            }
        } finally {
            if (descriptor.valid()) Os.close(descriptor);
        }
        char[] digits = "0123456789abcdef".toCharArray();
        byte[] hash = digest.digest();
        char[] text = new char[hash.length * 2];
        for (int i = 0; i < hash.length; i++) {
            int value = hash[i] & 0xff;
            text[i * 2] = digits[value >>> 4];
            text[i * 2 + 1] = digits[value & 0xf];
        }
        return new String(text);
    }

    private static final class Skip extends Exception {
        final String status;

        Skip(String status) {
            this.status = status;
        }
    }
}
