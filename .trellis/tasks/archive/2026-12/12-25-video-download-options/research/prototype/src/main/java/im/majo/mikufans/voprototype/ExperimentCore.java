package im.majo.mikufans.voprototype;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * Shared experiment core, used from both the cookie-free prototype process (ANON)
 * and the host process (AUTH). It never logs URLs, headers, responses or identity.
 */
final class ExperimentCore {
    static final String PROTO_PKG = "im.majo.mikufans.voprototype";
    static final String CONFIG_NAME = "experiment.properties";
    static final String RUN_HOST_ACTION = "im.majo.mikufans.voprototype.RUN_HOST";
    static final String API_HOST = "https://api.bilibili.com";
    static final String NAV_PATH = "/x/web-interface/nav";
    private static final int MAX_JSON_BYTES = 1_048_576;
    private static final int MAX_REDIRECTS = 3;
    private static final long MAX_TRACK_BYTES = 256L * 1024L * 1024L;
    private static final int BUFFER_BYTES = 64 * 1024;

    private ExperimentCore() {
    }

    static final class Config {
        long aid;
        long cid;
        int qn = 64;
        int fnval = 16;
        int fourk = 1;
        boolean wbi = false;
        String playPath = "/x/player/playurl";

        static Config load(File file) {
            Config config = new Config();
            Properties props = new Properties();
            if (file.isFile()) {
                try (InputStream in = new FileInputStream(file)) {
                    props.load(in);
                } catch (Throwable ignored) {
                    Report.line("phase=CONFIG status=unreadable");
                }
            }
            config.aid = parseLong(props, "aid", 117823468733905L);
            config.cid = parseLong(props, "cid", 44639127918L);
            config.qn = (int) parseLong(props, "qn", 64L);
            config.fnval = (int) parseLong(props, "fnval", 16L);
            config.fourk = (int) parseLong(props, "fourk", 1L);
            config.wbi = "true".equalsIgnoreCase(props.getProperty("wbi", "false"));
            String path = props.getProperty("path", "/x/player/playurl");
            config.playPath = ("/x/player/playurl".equals(path) || "/x/player/wbi/playurl".equals(path))
                    ? path : "/x/player/playurl";
            return config;
        }

        Map<String, String> baseParams() {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("avid", Long.toString(aid));
            params.put("cid", Long.toString(cid));
            params.put("qn", Integer.toString(qn));
            params.put("fnval", Integer.toString(fnval));
            params.put("fourk", Integer.toString(fourk));
            return params;
        }

        String query(Map<String, String> params) {
            StringBuilder out = new StringBuilder(256);
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (out.length() > 0) out.append('&');
                out.append(entry.getKey()).append('=').append(entry.getValue());
            }
            return out.toString();
        }

        private static long parseLong(Properties props, String key, long fallback) {
            try {
                return Long.parseLong(props.getProperty(key, "").trim());
            } catch (Throwable ignored) {
                return fallback;
            }
        }
    }

    static final class Track {
        final int id;
        final int codecId;
        final int width;
        final int height;
        final int bandwidth;
        final List<String> addresses = new ArrayList<>();

        Track(JSONObject raw) {
            id = raw.optInt("id", -1);
            codecId = raw.optInt("codecid", -1);
            width = raw.optInt("width", 0);
            height = raw.optInt("height", 0);
            bandwidth = raw.optInt("bandwidth", 0);
            String base = raw.optString("baseUrl", raw.optString("url", ""));
            String normalized = SafeUrl.normalize(base, false);
            if (normalized != null) addresses.add(normalized);
            JSONArray backups = raw.optJSONArray("backupUrl");
            if (backups != null) {
                for (int i = 0; i < backups.length() && addresses.size() < 8; i++) {
                    String candidate = SafeUrl.normalize(backups.optString(i, ""), false);
                    if (candidate != null && !addresses.contains(candidate)) addresses.add(candidate);
                }
            }
        }
    }

    static final class Playurl {
        int http = -1;
        int code = -999;
        int quality = -1;
        int[] acceptQuality = new int[0];
        boolean serverLogin = false;
        boolean hasLoginSignal = false;
        boolean isPreview = false;
        boolean embeddedAudio = false;
        int drm = -1;
        final List<Track> video = new ArrayList<>();
        final List<Track> audio = new ArrayList<>();
    }

    /** Whitelisted JSON extraction: no raw response text is retained. */
    static Playurl parsePlayurl(String json, int http, Boolean login) {
        Playurl result = new Playurl();
        result.http = http;
        if (login != null) {
            result.serverLogin = login;
            result.hasLoginSignal = true;
        }
        if (json == null || json.length() > MAX_JSON_BYTES) return result;
        try {
            JSONObject root = new JSONObject(json);
            result.code = root.optInt("code", -999);
            JSONObject data = root.optJSONObject("data");
            if (data == null && (root.has("dash") || root.has("durl"))) data = root;
            if (data == null) return result;
            result.quality = data.optInt("quality", -1);
            result.isPreview = data.optBoolean("is_preview", false);
            result.drm = data.optInt("drm_tech_type", -1);
            JSONArray accept = data.optJSONArray("accept_quality");
            if (accept != null) {
                int[] values = new int[accept.length()];
                for (int i = 0; i < accept.length(); i++) values[i] = accept.optInt(i, -1);
                result.acceptQuality = values;
            }
            JSONObject dash = data.optJSONObject("dash");
            if (dash != null) {
                collect(dash.optJSONArray("video"), result.video);
                collect(dash.optJSONArray("audio"), result.audio);
            }
            JSONArray durl = data.optJSONArray("durl");
            if (durl != null && result.video.isEmpty() && durl.length() > 0) {
                result.embeddedAudio = true;
                for (int i = 0; i < durl.length(); i++) {
                    JSONObject entry = durl.optJSONObject(i);
                    if (entry == null) continue;
                    JSONObject synthetic = new JSONObject();
                    synthetic.put("id", entry.optInt("quality", -1));
                    synthetic.put("codecid", 7);
                    synthetic.put("bandwidth", 0);
                    JSONArray urls = new JSONArray();
                    String first = entry.optString("url", "");
                    if (!first.isEmpty()) urls.put(first);
                    JSONArray backups = entry.optJSONArray("backup_url");
                    if (backups != null) {
                        for (int b = 0; b < backups.length(); b++) urls.put(backups.optString(b, ""));
                    }
                    synthetic.put("backupUrl", urls);
                    result.video.add(new Track(synthetic));
                    // Progressive DURL carries audio inside the same MP4.
                    // No separate audio representation is fetched.
                }
            }
        } catch (Throwable ignored) {
            result.code = -998;
        }
        return result;
    }

    private static void collect(JSONArray array, List<Track> target) {
        if (array == null) return;
        for (int i = 0; i < array.length() && target.size() < 32; i++) {
            JSONObject entry = array.optJSONObject(i);
            if (entry != null) target.add(new Track(entry));
        }
    }

    static String readBounded(InputStream input) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(64 * 1024);
        byte[] buffer = new byte[BUFFER_BYTES];
        int total = 0;
        while (true) {
            int read = input.read(buffer);
            if (read < 0) break;
            if (read == 0) continue;
            total += read;
            if (total > MAX_JSON_BYTES) throw new IllegalStateException("TOO_LARGE");
            out.write(buffer, 0, read);
        }
        return new String(out.toByteArray(), "UTF-8");
    }

    /** Anonymous control: no cookie store, no credentials, identical playurl contract. */
    static void runAnonymous(android.content.Context context) {
        runAnonymous(new File(context.getFilesDir(), CONFIG_NAME),
                new File(context.getFilesDir(), "anon"));
    }

    static void runAnonymous(File configFile, File dir) {
        Config config = Config.load(configFile);
        prepareDir(dir);
        String side = "ANON";
        try {
            String navUrl = API_HOST + NAV_PATH;
            HttpURLConnection nav = (HttpURLConnection) SafeUrl.openValidated(navUrl);
            int navHttp = -1;
            String navText = null;
            try {
                navHttp = nav.getResponseCode();
                if (navHttp == 200) navText = readBounded(nav.getInputStream());
            } finally {
                nav.disconnect();
            }
            Boolean login = null;
            String imgKey = "";
            String subKey = "";
            if (navText != null) {
                JSONObject data = new JSONObject(navText).optJSONObject("data");
                if (data != null) {
                    login = Boolean.TRUE.equals(data.optBoolean("isLogin", false));
                    JSONObject wbi = data.optJSONObject("wbi_img");
                    if (wbi != null) {
                        imgKey = tail32(wbi.optString("img_url", ""));
                        subKey = tail32(wbi.optString("sub_url", ""));
                    }
                }
            }
            Report.line("side=" + side + " phase=NAV http=" + navHttp + " server_login=" + boolText(login));

            Map<String, String> params = config.baseParams();
            if (config.wbi) {
                if (imgKey.length() != 32 || subKey.length() != 32) {
                    Report.line("side=" + side + " phase=PLAYURL status=wbi_keys_unavailable");
                    return;
                }
                params = new LinkedHashMap<>(params);
                params.put("wts", Long.toString(System.currentTimeMillis() / 1000L));
                // Recompute w_rid over final query (including wts) using public mixin key.
                String mixin = Wbi.mixinKey(imgKey, subKey);
                String rid = Wbi.md5(config.query(params) + mixin);
                params.put("w_rid", rid);
            }
            String url = API_HOST + config.playPath + "?" + config.query(params);
            HttpURLConnection conn = (HttpURLConnection) SafeUrl.openValidated(url);
            int http = -1;
            String body = null;
            try {
                http = conn.getResponseCode();
                InputStream stream = http >= 400 ? conn.getErrorStream() : conn.getInputStream();
                if (stream != null) body = readBounded(stream);
            } finally {
                conn.disconnect();
            }
            Playurl playurl = parsePlayurl(body, http, login);
            logPlayurl(side, config, playurl);
            downloadAndVerify(config, playurl, dir, side);
        } catch (Throwable ignored) {
            Report.line("side=" + side + " phase=DONE status=experiment_exception");
        } finally {
            deleteQuietly(new File(dir, "video.m4s"));
            deleteQuietly(new File(dir, "audio.m4s"));
        }
    }

    static void logPlayurl(String side, Config config, Playurl playurl) {
        int h264 = 0;
        for (Track track : playurl.video) if (track.codecId == 7) h264++;
        int aac = 0;
        for (Track track : playurl.audio) if (track.codecId == 0) aac++;
        StringBuilder accept = new StringBuilder();
        for (int value : playurl.acceptQuality) {
            if (accept.length() > 0) accept.append(',');
            accept.append(value);
        }
        Report.line("side=" + side + " phase=PLAYURL path="
                + (config.wbi ? "wbi" : "plain") + " http=" + playurl.http
                + " code=" + playurl.code + " quality=" + playurl.quality
                + " accept=" + (accept.length() == 0 ? "NA" : accept)
                + " video_reps=" + playurl.video.size() + " audio_reps=" + playurl.audio.size()
                + " h264_reps=" + h264 + " aac_reps=" + aac
                + " preview=" + boolText(playurl.isPreview)
                + " drm=" + (playurl.drm < 0 ? "unknown" : playurl.drm));
    }

    static void downloadAndVerify(Config config, Playurl playurl, File dir, String side) {
        deleteQuietly(new File(dir, "out.mp4"));
        deleteQuietly(new File(dir, "video.m4s"));
        deleteQuietly(new File(dir, "audio.m4s"));
        if (playurl.code != 0) {
            Report.line("side=" + side + " phase=DONE status=playurl_rejected");
            return;
        }
        Track video = selectVideo(playurl.video);
        Track audio = selectAudio(playurl.audio);
        if (playurl.embeddedAudio) {
            File videoFile = new File(dir, "video.m4s");
            if (!fetchTrack(video, videoFile, side, "video")) {
                Report.line("side=" + side + " phase=DONE status=video_download_failed");
                return;
            }
            File output = new File(dir, "out.mp4");
            if (!videoFile.renameTo(output)) {
                Report.line("side=" + side + " phase=DONE status=rename_failed");
                return;
            }
            try {
                verify(output, side, video, null);
                Report.line("side=" + side + " phase=DONE status=ok cleaned=pending");
            } catch (Throwable ignored) {
                Report.line("side=" + side + " phase=VERIFY status=failed");
                Report.line("side=" + side + " phase=DONE status=verify_failed");
            }
            return;
        }
        if (video == null || audio == null) {
            Report.line("side=" + side + " phase=CDN status=no_usable_track video_present="
                    + (video != null) + " audio_present=" + (audio != null));
            Report.line("side=" + side + " phase=DONE status=track_unavailable");
            return;
        }
        File videoFile = new File(dir, "video.m4s");
        File audioFile = new File(dir, "audio.m4s");
        if (!fetchTrack(video, videoFile, side, "video")) {
            Report.line("side=" + side + " phase=DONE status=video_download_failed");
            return;
        }
        if (!fetchTrack(audio, audioFile, side, "audio")) {
            Report.line("side=" + side + " phase=DONE status=audio_download_failed");
            return;
        }
        File output = new File(dir, "out.mp4");
        try {
            mux(videoFile, audioFile, output);
            verify(output, side, video, audio);
            Report.line("side=" + side + " phase=DONE status=ok cleaned=pending");
        } catch (Throwable ignored) {
            Report.line("side=" + side + " phase=MUX status=failed");
            Report.line("side=" + side + " phase=DONE status=mux_failed");
        } finally {
            deleteQuietly(videoFile);
            deleteQuietly(audioFile);
        }
    }

    private static Track selectVideo(List<Track> tracks) {
        Track best = null;
        for (Track track : tracks) {
            if (track.codecId != 7 || track.addresses.isEmpty()) continue;
            if (best == null || track.id > best.id
                    || (track.id == best.id && track.bandwidth > best.bandwidth)) {
                best = track;
            }
        }
        return best;
    }

    private static Track selectAudio(List<Track> tracks) {
        Track best = null;
        for (Track track : tracks) {
            if (track.codecId != 0 || track.addresses.isEmpty()) continue;
            if (best == null || track.bandwidth > best.bandwidth) best = track;
        }
        return best;
    }

    private static boolean fetchTrack(Track track, File target, String side, String kind) {
        for (int attempt = 0; attempt < track.addresses.size(); attempt++) {
            String current = track.addresses.get(attempt);
            int hops = 0;
            while (true) {
                int status = -1;
                long expected = -1L;
                long written = 0L;
                String failure = "download_failed";
                HttpURLConnection conn = null;
                try {
                    conn = (HttpURLConnection) SafeUrl.openValidated(current);
                    status = conn.getResponseCode();
                    if (status >= 300 && status <= 308) {
                        String location = conn.getHeaderField("Location");
                        conn.disconnect();
                        conn = null;
                        if (hops >= MAX_REDIRECTS) {
                            failure = "redirect_limit";
                            break;
                        }
                        String next = SafeUrl.normalizeRedirect(current, location);
                        if (next == null) {
                            failure = "redirect_host_rejected";
                            break;
                        }
                        hops++;
                        current = next;
                        continue;
                    }
                    if (status != 200) {
                        failure = "http_error";
                        break;
                    }
                    expected = conn.getContentLengthLong();
                    if (expected > MAX_TRACK_BYTES) {
                        failure = "too_large";
                        break;
                    }
                    try (InputStream in = conn.getInputStream(); OutputStream out = new FileOutputStream(target)) {
                        byte[] buffer = new byte[BUFFER_BYTES];
                        while (true) {
                            int read = in.read(buffer);
                            if (read < 0) break;
                            if (read == 0) continue;
                            written += read;
                            if (written > MAX_TRACK_BYTES) {
                                failure = "too_large";
                                break;
                            }
                            out.write(buffer, 0, read);
                        }
                        out.flush();
                    }
                    if ("too_large".equals(failure)) break;
                    if (written <= 0L || (expected > 0L && written != expected)) {
                        failure = "short_body";
                        break;
                    }
                    Report.line("side=" + side + " phase=CDN track=" + kind
                            + " attempt=" + attempt + " status=" + status
                            + " redirect_hops=" + hops + " bytes=" + written
                            + " expected=" + expected + " code=ok");
                    return true;
                } catch (Throwable ignored) {
                    failure = "io_error";
                } finally {
                    if (conn != null) conn.disconnect();
                }
                Report.line("side=" + side + " phase=CDN track=" + kind
                        + " attempt=" + attempt + " status=" + status
                        + " redirect_hops=" + hops + " bytes=" + written
                        + " expected=" + expected + " code=" + failure);
                break;
            }
        }
        deleteQuietly(target);
        return false;
    }

    private static void mux(File videoFile, File audioFile, File output) throws Exception {
        MediaExtractor videoExtractor = new MediaExtractor();
        MediaExtractor audioExtractor = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            try (FileInputStream videoIn = new FileInputStream(videoFile)) {
                videoExtractor.setDataSource(videoIn.getFD());
            }
            try (FileInputStream audioIn = new FileInputStream(audioFile)) {
                audioExtractor.setDataSource(audioIn.getFD());
            }
            int videoTrack = findTrack(videoExtractor, "video/");
            int audioTrack = findTrack(audioExtractor, "audio/");
            if (videoTrack < 0 || audioTrack < 0) throw new IllegalStateException("TRACK_MISSING");
            muxer = new MediaMuxer(output.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outVideo = muxer.addTrack(videoExtractor.getTrackFormat(videoTrack));
            int outAudio = muxer.addTrack(audioExtractor.getTrackFormat(audioTrack));
            muxer.start();
            ByteBuffer buffer = ByteBuffer.allocateDirect(4 * 1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long[] videoStats = copyTrack(videoExtractor, videoTrack, outVideo, muxer, buffer, info);
            long[] audioStats = copyTrack(audioExtractor, audioTrack, outAudio, muxer, buffer, info);
            if (videoStats[1] == 0L || audioStats[1] == 0L) throw new IllegalStateException("EMPTY_TRACK");
            muxer.stop();
            Report.line("phase=MUX status=ok video_samples=" + videoStats[1]
                    + " audio_samples=" + audioStats[1]
                    + " last_pts_us=" + Math.max(videoStats[2], audioStats[2])
                    + " bytes_bucket=" + bucket(output.length()));
        } finally {
            if (muxer != null) try { muxer.release(); } catch (Throwable ignored) { }
            try { videoExtractor.release(); } catch (Throwable ignored) { }
            try { audioExtractor.release(); } catch (Throwable ignored) { }
        }
    }

    private static long[] copyTrack(MediaExtractor extractor, int track, int outTrack,
                                    MediaMuxer muxer, ByteBuffer buffer, MediaCodec.BufferInfo info) {
        extractor.selectTrack(track);
        long bytes = 0L;
        long samples = 0L;
        long lastPts = 0L;
        try {
            while (true) {
                buffer.clear();
                int size = extractor.readSampleData(buffer, 0);
                if (size < 0) break;
                int flags = extractor.getSampleFlags();
                if ((flags & (MediaExtractor.SAMPLE_FLAG_ENCRYPTED
                        | MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME)) != 0) {
                    throw new IllegalStateException("UNSUPPORTED_SAMPLE");
                }
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = extractor.getSampleTime();
                info.flags = (flags & MediaExtractor.SAMPLE_FLAG_SYNC) != 0
                        ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                muxer.writeSampleData(outTrack, buffer, info);
                bytes += size;
                samples++;
                if (info.presentationTimeUs > lastPts) lastPts = info.presentationTimeUs;
                extractor.advance();
            }
        } finally {
            try { extractor.unselectTrack(track); } catch (Throwable ignored) { }
        }
        return new long[]{bytes, samples, lastPts};
    }

    private static int findTrack(MediaExtractor extractor, String prefix) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) return i;
        }
        return -1;
    }

    private static void verify(File output, String side, Track video, Track audio) throws Exception {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(output.getAbsolutePath());
            int videoTrack = -1;
            int audioTrack = -1;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                if (mime.startsWith("video/")) videoTrack = i;
                else if (mime.startsWith("audio/")) audioTrack = i;
            }
            if (videoTrack < 0 || audioTrack < 0) throw new IllegalStateException("VERIFY_TRACK");
            MediaFormat vf = extractor.getTrackFormat(videoTrack);
            long durationUs = vf.getLong(MediaFormat.KEY_DURATION, 0L);
            String digest = sha256Prefix(output);
            Report.line("side=" + side + " phase=VERIFY status=ok tracks=2"
                    + " video_quality_id=" + video.id
                    + " video_width=" + vf.getInteger(MediaFormat.KEY_WIDTH)
                    + " video_height=" + vf.getInteger(MediaFormat.KEY_HEIGHT)
                    + " duration_us=" + durationUs
                    + " bytes=" + output.length()
                    + " audio_quality_id=" + (audio == null ? "embedded" : audio.id)
                    + " sha256_12=" + digest);
        } finally {
            try { extractor.release(); } catch (Throwable ignored) { }
        }
    }

    private static String sha256Prefix(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[BUFFER_BYTES];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) digest.update(buffer, 0, read);
            }
        }
        byte[] bytes = digest.digest();
        char[] hex = "0123456789abcdef".toCharArray();
        StringBuilder out = new StringBuilder(12);
        for (int i = 0; i < 6; i++) {
            out.append(hex[(bytes[i] & 0xff) >>> 4]).append(hex[bytes[i] & 0x0f]);
        }
        return out.toString();
    }

    static void prepareDir(File dir) {
        if (dir.isDirectory()) return;
        if (!dir.mkdirs() && !dir.isDirectory()) Report.line("phase=DIR status=unavailable");
    }

    static void deleteQuietly(File file) {
        if (file.exists()) try { file.delete(); } catch (Throwable ignored) { }
    }

    static String boolText(Boolean value) {
        return value == null ? "unknown" : (value ? "true" : "false");
    }

    static String tail32(String text) {
        return text != null && text.length() >= 32 ? text.substring(text.length() - 32) : "";
    }

    static String bucket(long value) {
        if (value < 1_000_000L) return "lt1m";
        if (value < 10_000_000L) return "lt10m";
        if (value < 50_000_000L) return "lt50m";
        return "ge50m";
    }
}
