package im.majo.mikufans.g0probe;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One-shot, bounded output test: remux the verified public cache tracks into a
 * user-selected document and report only fixed status codes.
 */
final class OutputProbe {
    static final int REQUEST_CODE = 0x6d6b;
    private static final long MAX_OUTPUT_BYTES = 128L * 1024 * 1024;
    private static final AtomicBoolean started = new AtomicBoolean();

    private OutputProbe() {}

    static boolean pending() {
        return started.get();
    }

    static void onTargetResumed(Activity activity) {
        if (!"com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity"
                .equals(activity.getClass().getName())) return;
        if (CacheProbe.lastTracks().size() != 2) return;
        if (!started.compareAndSet(false, true)) return;
        try {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("video/mp4");
            intent.putExtra(Intent.EXTRA_TITLE, "mikufans-g0-output.mp4");
            activity.startActivityForResult(intent, REQUEST_CODE);
            ProbeModule.state("saf_picker_requested");
        } catch (Throwable ignored) {
            ProbeModule.state("saf_picker_failed");
        }
    }

    static void onResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_CODE) return;
        if (resultCode != Activity.RESULT_OK) {
            ProbeModule.state("saf_result_cancelled");
            return;
        }
        Uri uri = data == null ? null : data.getData();
        if (uri == null || !"content".equals(uri.getScheme())) {
            ProbeModule.state("saf_result_invalid");
            return;
        }
        ProbeModule.state("saf_result_ok");
        Context app = activity.getApplicationContext();
        Thread thread = new Thread(() -> copy(app, uri), "g0-output-probe");
        thread.setDaemon(true);
        thread.start();
    }

    private static void copy(Context context, Uri uri) {
        ParcelFileDescriptor descriptor = null;
        try {
            descriptor = context.getContentResolver().openFileDescriptor(uri, "rw");
            if (descriptor == null) {
                ProbeModule.state("saf_unwritable");
                return;
            }
            if (muxDirect(descriptor.getFileDescriptor())) {
                ProbeModule.state("output_direct_done");
                return;
            }
            ProbeModule.state("mux_fd_unsupported");
            if (muxThroughTemp(context, descriptor)) {
                ProbeModule.state("output_temp_done");
            } else {
                ProbeModule.state("mux_temp_copy_failed");
            }
        } catch (Throwable ignored) {
            ProbeModule.state("output_failed");
        } finally {
            if (descriptor != null) {
                try {
                    descriptor.close();
                } catch (Throwable ignored) {
                    // Closing a diagnostic descriptor must not affect the host.
                }
            }
        }
    }

    /** @return false only when the muxer refuses the document descriptor itself. */
    private static boolean muxDirect(FileDescriptor output) throws Exception {
        MediaMuxer muxer;
        try {
            muxer = new MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        } catch (Throwable ignored) {
            return false;
        }
        try {
            return muxInto(muxer, true);
        } finally {
            release(muxer);
        }
    }

    private static boolean muxThroughTemp(Context context, ParcelFileDescriptor output) {
        File temp = new File(context.getCacheDir(), "g0-output-probe.mp4");
        ParcelFileDescriptor tempDescriptor = null;
        try {
            tempDescriptor = ParcelFileDescriptor.open(temp,
                    ParcelFileDescriptor.MODE_CREATE | ParcelFileDescriptor.MODE_TRUNCATE
                            | ParcelFileDescriptor.MODE_READ_WRITE);
            MediaMuxer muxer = new MediaMuxer(tempDescriptor.getFileDescriptor(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            boolean written;
            try {
                written = muxInto(muxer, false);
            } finally {
                release(muxer);
            }
            if (!written) return false;
            try (InputStream input = new FileInputStream(temp);
                 OutputStream stream = new FileOutputStream(output.getFileDescriptor())) {
                byte[] buffer = new byte[65536];
                long total = 0;
                int read;
                while ((read = input.read(buffer)) != -1) {
                    total += read;
                    if (total > MAX_OUTPUT_BYTES) return false;
                    stream.write(buffer, 0, read);
                }
                stream.flush();
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (tempDescriptor != null) {
                try {
                    tempDescriptor.close();
                } catch (Throwable ignored) {
                    // Best effort.
                }
            }
            if (temp.exists() && !temp.delete()) {
                ProbeModule.state("temp_left=1");
            }
        }
    }

    /**
     * Adds tracks, starts the muxer and copies samples.
     *
     * @return true on success; false only when the muxer rejects setup (used to
     * decide the descriptor fallback); sample errors propagate as exceptions.
     */
    private static boolean muxInto(MediaMuxer muxer, boolean reportDirect) throws Exception {
        List<File> tracks = CacheProbe.lastTracks();
        if (tracks.size() != 2) return false;
        MediaExtractor video = new MediaExtractor();
        MediaExtractor audio = new MediaExtractor();
        try {
            File videoFile = null;
            File audioFile = null;
            for (File track : tracks) {
                String mime = firstMime(track.getPath());
                if (mime == null) return false;
                if (mime.startsWith("video/") && videoFile == null) {
                    videoFile = track;
                } else if (mime.startsWith("audio/") && audioFile == null) {
                    audioFile = track;
                } else {
                    return false;
                }
            }
            if (videoFile == null || audioFile == null) return false;
            video.setDataSource(videoFile.getPath());
            audio.setDataSource(audioFile.getPath());
            int videoTrack = selectTrack(video, "video/");
            int audioTrack = selectTrack(audio, "audio/");
            if (videoTrack < 0 || audioTrack < 0) return false;

            int outVideo;
            int outAudio;
            try {
                outVideo = muxer.addTrack(video.getTrackFormat(videoTrack));
                outAudio = muxer.addTrack(audio.getTrackFormat(audioTrack));
                muxer.start();
            } catch (Throwable ignored) {
                if (!reportDirect) throw new IllegalStateException("temp muxer rejected setup");
                return false;
            }

            long videoSamples = 0;
            long audioSamples = 0;
            long lastPts = 0;
            long bytes = 0;
            ByteBuffer buffer = ByteBuffer.allocateDirect(1024 * 1024);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            for (int pass = 0; pass < 2; pass++) {
                MediaExtractor source = pass == 0 ? video : audio;
                int track = pass == 0 ? videoTrack : audioTrack;
                int outTrack = pass == 0 ? outVideo : outAudio;
                source.selectTrack(track);
                while (true) {
                    buffer.clear();
                    int size = source.readSampleData(buffer, 0);
                    if (size < 0) break;
                    info.offset = 0;
                    info.size = size;
                    info.presentationTimeUs = source.getSampleTime();
                    info.flags = source.getSampleFlags();
                    muxer.writeSampleData(outTrack, buffer, info);
                    bytes += size;
                    if (bytes > MAX_OUTPUT_BYTES) throw new IllegalStateException("too large");
                    if (info.presentationTimeUs > lastPts) lastPts = info.presentationTimeUs;
                    if (pass == 0) videoSamples++;
                    else audioSamples++;
                    source.advance();
                }
                source.unselectTrack(track);
            }
            muxer.stop();
            ProbeModule.state("mux_done video_samples=" + videoSamples + " audio_samples="
                    + audioSamples + " last_pts_ms=" + (lastPts / 1000)
                    + " bytes_bucket=" + bucket(bytes));
            return true;
        } finally {
            video.release();
            audio.release();
        }
    }

    private static void release(MediaMuxer muxer) {
        try {
            muxer.release();
        } catch (Throwable ignored) {
            // Release failures must not affect the host.
        }
    }

    private static String firstMime(String path) {
        MediaExtractor extractor = new MediaExtractor();
        try {
            extractor.setDataSource(path);
            if (extractor.getTrackCount() < 1) return null;
            return extractor.getTrackFormat(0).getString(MediaFormat.KEY_MIME);
        } catch (Throwable ignored) {
            return null;
        } finally {
            extractor.release();
        }
    }

    private static int selectTrack(MediaExtractor extractor, String prefix) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            String mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith(prefix)) return i;
        }
        return -1;
    }

    private static String bucket(long bytes) {
        if (bytes <= 0) return "empty";
        if (bytes < 1024 * 1024) return "lt1m";
        if (bytes < 10L * 1024 * 1024) return "lt10m";
        if (bytes < 40L * 1024 * 1024) return "lt40m";
        return "ge40m";
    }
}
