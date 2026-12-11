package im.majo.mikufans.g0probe;

import android.app.Application;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

/** One-use, read-only observation of a public fixture in International 3.20.4. */
public final class ProbeModule extends XposedModule {
    static final String TAG = "VectorContext";
    static final String LOG_PREFIX = "MikufansG0Probe ";
    private static final String HOST = "com.bilibili.app.in";
    private static final String REPLY = "com.bapis.bilibili.app.playerunite.v1.PlayViewUniteReply";
    private static final String PLAYER = "com.bilibili.ship.theseus.keel.player.TheseusPlayableKt";
    private static final long AID = 18994029L;
    private static final long P1 = 30988039L;
    private static final long P2 = 30988040L;

    private final AtomicBoolean attachedHook = new AtomicBoolean();
    private final AtomicBoolean initialized = new AtomicBoolean();
    private final AtomicBoolean p1Reply = new AtomicBoolean();
    private final AtomicBoolean p2Reply = new AtomicBoolean();
    private final AtomicBoolean p1WithoutVod = new AtomicBoolean();
    private final AtomicBoolean p2WithoutVod = new AtomicBoolean();
    private final AtomicBoolean replyError = new AtomicBoolean();
    private volatile String processName = "";

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        try {
            processName = param.getProcessName();
            boolean matched = HOST.equals(processName);
            lifecycle(matched ? "process_match=true" : "process_match=false");
            if (matched) installAttachHook();
        } catch (Throwable ignored) {
            lifecycle("module_callback_failed");
        }
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        try {
            if (HOST.equals(processName) && HOST.equals(param.getPackageName())) {
                lifecycle("target_package_loaded");
                installAttachHook();
            }
        } catch (Throwable ignored) {
            lifecycle("package_callback_failed");
        }
    }

    @Override
    public boolean onHotReloading(HotReloadingParam param) {
        lifecycle("hot_reload_rejected");
        return false;
    }

    private void installAttachHook() {
        if (!attachedHook.compareAndSet(false, true)) return;
        try {
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            attach.setAccessible(true);
            hook(attach).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            Object receiver = chain.getThisObject();
                            if (receiver instanceof Application) {
                                initialize((Application) receiver);
                            }
                        } catch (Throwable ignored) {
                            lifecycle("attach_probe_failed");
                        }
                        return result;
                    });
            lifecycle("attach_hook_installed");
        } catch (Throwable ignored) {
            lifecycle("attach_hook_unavailable");
        }
    }

    private void initialize(Application application) {
        try {
            if (!HOST.equals(application.getPackageName())) {
                lifecycle("attach_non_target");
                return;
            }
            if (!initialized.compareAndSet(false, true)) return;
            lifecycle("target_attach_received");
            PackageInfo info = application.getPackageManager().getPackageInfo(HOST, 0);
            long versionCode = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            if (!"3.20.4".equals(info.versionName) || versionCode != 8230800L) {
                lifecycle("host_version_mismatch");
                return;
            }
            lifecycle("target_ready");
            installReplyHook(application.getClassLoader());
            installActivityHooks(application.getClassLoader());
            boolean scheduled = new Handler(Looper.getMainLooper()).postDelayed(() -> {
                try {
                    Thread thread = new Thread(() -> CacheProbe.check(application), "g0-cache-probe");
                    thread.setDaemon(true);
                    thread.start();
                } catch (Throwable ignored) {
                    lifecycle("cache_thread_unavailable");
                }
            }, 5000L);
            if (!scheduled) lifecycle("cache_schedule_failed");
        } catch (Throwable ignored) {
            lifecycle("target_initialization_failed");
        }
    }

    private void installReplyHook(ClassLoader loader) {
        try {
            Class<?> player = Class.forName(PLAYER, false, loader);
            Method matched = null;
            int matches = 0;
            for (Method method : player.getDeclaredMethods()) {
                Class<?>[] params = method.getParameterTypes();
                if (method.getName().equals("r") && Modifier.isStatic(method.getModifiers())
                        && method.getReturnType() == Object.class && params.length == 17
                        && REPLY.equals(params[13].getName())) {
                    matched = method;
                    matches++;
                }
            }
            if (matches != 1) {
                lifecycle("reply_signature_unavailable");
                return;
            }
            matched.setAccessible(true);
            hook(matched).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                    .intercept(chain -> {
                        try {
                            observeReply(chain.getArg(13));
                        } catch (Throwable ignored) {
                            if (replyError.compareAndSet(false, true)) state("reply_observation_failed");
                        }
                        return chain.proceed();
                    });
            lifecycle("reply_hook_installed");
        } catch (Throwable ignored) {
            lifecycle("reply_hook_unavailable");
        }
    }

    private void installActivityHooks(ClassLoader loader) {
        try {
            Method onResume = android.app.Activity.class.getDeclaredMethod("onResume");
            onResume.setAccessible(true);
            hook(onResume).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            Object receiver = chain.getThisObject();
                            if (receiver instanceof android.app.Activity) {
                                OutputProbe.onTargetResumed((android.app.Activity) receiver);
                            }
                        } catch (Throwable ignored) {
                            lifecycle("resume_probe_failed");
                        }
                        return result;
                    });
            Method onResult = android.app.Activity.class.getDeclaredMethod(
                    "onActivityResult", int.class, int.class, android.content.Intent.class);
            onResult.setAccessible(true);
            hook(onResult).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                    .intercept(chain -> {
                        try {
                            Object receiver = chain.getThisObject();
                            if (receiver instanceof android.app.Activity) {
                                OutputProbe.onResult((android.app.Activity) receiver,
                                        (Integer) chain.getArg(0), (Integer) chain.getArg(1),
                                        (android.content.Intent) chain.getArg(2));
                            }
                        } catch (Throwable ignored) {
                            lifecycle("result_probe_failed");
                        }
                        return chain.proceed();
                    });
            lifecycle("activity_hooks_installed");
        } catch (Throwable ignored) {
            lifecycle("activity_hooks_unavailable");
        }
    }

    private void observeReply(Object reply) throws Exception {
        if (reply == null || !Boolean.TRUE.equals(call(reply, "hasPlayArc"))) return;
        Object arc = call(reply, "getPlayArc");
        if (arc == null || number(arc, "getAid") != AID) return;
        long cid = number(arc, "getCid");
        if (cid != P1 && cid != P2) return;
        int part = cid == P1 ? 1 : 2;

        if (!Boolean.TRUE.equals(call(reply, "hasVodInfo"))) {
            AtomicBoolean marker = part == 1 ? p1WithoutVod : p2WithoutVod;
            if (marker.compareAndSet(false, true)) state("reply part=" + part + " vod=absent");
            return;
        }
        AtomicBoolean marker = part == 1 ? p1Reply : p2Reply;
        if (marker.get()) return;

        Object vod = call(reply, "getVodInfo");
        Object rawStreams = call(vod, "getStreamListList");
        Object rawAudio = call(vod, "getDashAudioList");
        if (!(rawStreams instanceof List) || !(rawAudio instanceof List)) {
            throw new IllegalStateException();
        }
        List<?> streams = (List<?>) rawStreams;
        List<?> audio = (List<?>) rawAudio;
        if (streams.size() > 100 || audio.size() > 100) throw new IllegalStateException();
        int dash = 0;
        int segment = 0;
        int other = 0;
        for (Object stream : streams) {
            if (Boolean.TRUE.equals(call(stream, "hasDashVideo"))) dash++;
            else if (Boolean.TRUE.equals(call(stream, "hasSegmentVideo"))) segment++;
            else other++;
        }
        String category = safeCategory(call(arc, "getVideoType"));
        long quality = safeNumber(vod, "getQuality");
        long codec = safeNumber(vod, "getVideoCodecid");
        long drm = safeNumber(arc, "getDrmTechTypeValue");
        String preview = safeBoolean(arc, "getIsPreview");
        String facts = mediaFacts(streams, audio);
        if (marker.compareAndSet(false, true)) {
            state("reply part=" + part + " aid=" + AID + " cid=" + cid
                    + " category=" + category + " video_representations=" + streams.size()
                    + " dash=" + dash + " segment=" + segment + " other=" + other
                    + " dash_audio_representations=" + audio.size() + " quality=" + quality
                    + " video_codec_id=" + codec + " drm_proto=" + drm + " preview_proto=" + preview);
            state("media part=" + part + " " + facts);
        }
    }

    /** Fixed counts only: no address, host text, title or object string leaves this method. */
    private static String mediaFacts(List<?> streams, List<?> audio) {
        StringBuilder out = new StringBuilder("video=").append(streams.size());
        StringBuilder videoIds = new StringBuilder();
        int videoBase = 0;
        int videoHttps = 0;
        int videoHostOk = 0;
        int videoHostOther = 0;
        int videoBackup = 0;
        int videoFieldsUnavailable = 0;
        for (Object stream : streams) {
            Object dash;
            try {
                if (!Boolean.TRUE.equals(call(stream, "hasDashVideo"))) continue;
                dash = call(stream, "getDashVideo");
            } catch (Throwable ignored) {
                videoFieldsUnavailable++;
                continue;
            }
            if (dash == null) {
                videoFieldsUnavailable++;
                continue;
            }
            appendNumber(videoIds, safeIdentifier(dash, "getId"));
            String base = safeString(dash, "getBaseUrl");
            if (base == null) {
                videoFieldsUnavailable++;
            } else if (base.isEmpty()) {
                // An empty reference is a real observation, not a missing field.
            } else {
                videoBase++;
                int kind = addressKind(base);
                if (kind == 1 || kind == 2) videoHttps++;
                if (kind == 1 || kind == 3) videoHostOk++;
                if (kind == 2 || kind == 4) videoHostOther++;
            }
            videoBackup += backupCount(dash);
        }
        out.append(" video_ids=").append(videoIds.length() == 0 ? "none" : videoIds)
                .append(" video_base=").append(videoBase)
                .append(" video_https=").append(videoHttps)
                .append(" video_host_ok=").append(videoHostOk)
                .append(" video_host_other=").append(videoHostOther)
                .append(" video_backup=").append(videoBackup)
                .append(" video_fields_unavailable=").append(videoFieldsUnavailable);

        StringBuilder audioIds = new StringBuilder();
        int audioBase = 0;
        int audioHostOk = 0;
        int audioHostOther = 0;
        int audioBackup = 0;
        int audioFieldsUnavailable = 0;
        for (Object item : audio) {
            if (item == null) {
                audioFieldsUnavailable++;
                continue;
            }
            appendNumber(audioIds, safeIdentifier(item, "getId"));
            String base = safeString(item, "getBaseUrl");
            if (base == null) {
                audioFieldsUnavailable++;
            } else if (!base.isEmpty()) {
                audioBase++;
                int kind = addressKind(base);
                if (kind == 1 || kind == 2) audioHostOk++;
                if (kind == 2 || kind == 4) audioHostOther++;
            }
            audioBackup += backupCount(item);
        }
        out.append(" audio=").append(audio.size())
                .append(" audio_ids=").append(audioIds.length() == 0 ? "none" : audioIds)
                .append(" audio_base=").append(audioBase)
                .append(" audio_host_ok=").append(audioHostOk)
                .append(" audio_host_other=").append(audioHostOther)
                .append(" audio_backup=").append(audioBackup)
                .append(" audio_fields_unavailable=").append(audioFieldsUnavailable);
        return out.toString();
    }

    private static void appendNumber(StringBuilder out, long value) {
        if (value < 0) return;
        if (out.length() > 0) out.append(',');
        out.append(value);
    }

    /**
     * 1 = https on an allowed media domain, 2 = https elsewhere, 3 = http on an allowed
     * media domain, 4 = http elsewhere, 5 = another scheme, 0 = unparsable.
     */
    private static int addressKind(String address) {
        try {
            String lower = address.toLowerCase(java.util.Locale.ROOT);
            boolean https = lower.startsWith("https://");
            boolean http = lower.startsWith("http://");
            if (!https && !http) return 5;
            int start = lower.indexOf("://") + 3;
            int end = start;
            while (end < lower.length() && lower.charAt(end) != '/' && lower.charAt(end) != '?'
                    && lower.charAt(end) != '#') {
                end++;
            }
            String host = lower.substring(start, end);
            int port = host.indexOf(':');
            if (port >= 0) host = host.substring(0, port);
            boolean allowed = host.equals("bilivideo.com") || host.endsWith(".bilivideo.com");
            if (https) return allowed ? 1 : 2;
            return allowed ? 3 : 4;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int backupCount(Object item) {
        try {
            Object value = call(item, "getBackupUrlList");
            if (value instanceof List) return Math.min(((List<?>) value).size(), 8);
        } catch (Throwable ignored) {
            // Absent optional field.
        }
        return 0;
    }

    private static String safeString(Object object, String method) {
        try {
            Object value = call(object, method);
            if (value instanceof String) {
                String text = (String) value;
                return text.length() > 4096 ? null : text;
            }
        } catch (Throwable ignored) {
            // Missing optional field.
        }
        return null;
    }

    private static Object call(Object object, String method) throws Exception {
        return object.getClass().getMethod(method).invoke(object);
    }

    private static long number(Object object, String method) throws Exception {
        Object value = call(object, method);
        if (!(value instanceof Number)) throw new IllegalStateException();
        return ((Number) value).longValue();
    }

    private static long safeNumber(Object object, String method) {
        try {
            long value = number(object, method);
            return value >= 0 && value <= 10000 ? value : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static long safeIdentifier(Object object, String method) {
        try {
            long value = number(object, method);
            return value >= 0 && value <= 1000000L ? value : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    private static String safeBoolean(Object object, String method) {
        try {
            Object value = call(object, method);
            if (Boolean.TRUE.equals(value)) return "true";
            if (Boolean.FALSE.equals(value)) return "false";
        } catch (Throwable ignored) {
            // Missing optional fields remain unknown.
        }
        return "unknown";
    }

    private static String safeCategory(Object value) {
        if (!(value instanceof Enum<?>)) return "unknown";
        String name = ((Enum<?>) value).name();
        switch (name) {
            case "BIZ_TYPE_UGC":
            case "BIZ_TYPE_PGC":
            case "BIZ_TYPE_PUGV":
            case "BIZ_TYPE_UNKNOWN":
                return name;
            default:
                return "unknown";
        }
    }

    private void lifecycle(String fixedMessage) {
        try {
            log(Log.INFO, TAG, LOG_PREFIX + fixedMessage);
        } catch (Throwable ignored) {
            // The framework log is optional and must not affect host behavior.
        }
        state(fixedMessage);
    }

    static void state(String fixedMessage) {
        try {
            Log.i(TAG, LOG_PREFIX + fixedMessage);
        } catch (Throwable ignored) {
            // A diagnostic must never change the host's return or exception.
        }
    }
}
