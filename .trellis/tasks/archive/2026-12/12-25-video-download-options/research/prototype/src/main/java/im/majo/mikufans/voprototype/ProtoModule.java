package im.majo.mikufans.voprototype;

import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.os.Build;

import java.io.File;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

/**
 * Temporary host-side experiment entry. Only hooks Application.attach and registers
 * a local trigger receiver; it never reads credentials, intercepts requests, or
 * modifies host behavior.
 */
public final class ProtoModule extends XposedModule {
    private static final String HOST = "com.bilibili.app.in";
    private static final String VERSION = "3.20.4";
    private static final long VERSION_CODE = 8230800L;

    private final AtomicBoolean attachHook = new AtomicBoolean();
    private final AtomicBoolean initialized = new AtomicBoolean();
    private volatile String processName = "";

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        try {
            processName = param.getProcessName();
            boolean matched = HOST.equals(processName);
            Report.line("lifecycle=module_loaded process_match=" + matched);
            if (matched) installAttachHook();
        } catch (Throwable ignored) {
            Report.line("lifecycle=module_callback_failed");
        }
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        try {
            if (HOST.equals(processName) && HOST.equals(param.getPackageName())) {
                Report.line("lifecycle=target_package_loaded");
                installAttachHook();
            }
        } catch (Throwable ignored) {
            Report.line("lifecycle=package_callback_failed");
        }
    }

    @Override
    public boolean onHotReloading(HotReloadingParam param) {
        Report.line("lifecycle=hot_reload_rejected");
        return false;
    }

    private void installAttachHook() {
        if (!attachHook.compareAndSet(false, true)) return;
        try {
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            attach.setAccessible(true);
            hook(attach).setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            Object receiver = chain.getThisObject();
                            if (receiver instanceof Application) initialize((Application) receiver);
                        } catch (Throwable ignored) {
                            Report.line("lifecycle=attach_probe_failed");
                        }
                        return result;
                    });
            Report.line("lifecycle=attach_hook_installed");
        } catch (Throwable ignored) {
            Report.line("lifecycle=attach_hook_unavailable");
        }
    }

    private static void startTriggerWatcher(final Application application, final File filesDir) {
        Thread watcher = new Thread(() -> {
            Report.line("lifecycle=trigger_watcher_started");
            File marker = new File(filesDir, "trigger.auth");
            File anonMarker = new File(filesDir, "trigger.anon");
            long deadline = System.currentTimeMillis() + 30L * 60L * 1000L;
            while (System.currentTimeMillis() < deadline) {
                if (marker.isFile()) {
                    ExperimentCore.Config config = ExperimentCore.Config.load(marker);
                    boolean removed = marker.delete();
                    Report.line("side=AUTH phase=RUN status=file_trigger removed=" + removed);
                    try {
                        HostExperiment.trigger(application, config,
                                new File(filesDir, "auth"));
                    } catch (Throwable ignored) {
                        Report.line("side=AUTH phase=RUN status=watcher_failed");
                    }
                }
                if (anonMarker.isFile()) {
                    boolean removed = anonMarker.delete();
                    Report.line("side=ANON phase=RUN status=file_trigger removed=" + removed);
                    Thread worker = new Thread(() -> ExperimentCore.runAnonymous(
                            new File(filesDir, "experiment.properties"),
                            new File(filesDir, "anon")), "vo-proto-host-anon");
                    worker.setDaemon(true);
                    worker.start();
                }
                try {
                    Thread.sleep(1000L);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
            Report.line("lifecycle=trigger_watcher_expired");
        }, "vo-proto-trigger");
        watcher.setDaemon(true);
        watcher.start();
    }

    private void initialize(Application application) {
        try {
            if (!HOST.equals(application.getPackageName())) return;
            if (!initialized.compareAndSet(false, true)) return;
            PackageInfo info = application.getPackageManager().getPackageInfo(HOST, 0);
            long versionCode = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            if (!VERSION.equals(info.versionName) || versionCode != VERSION_CODE) {
                Report.line("lifecycle=host_version_mismatch");
                return;
            }
            Report.line("lifecycle=target_ready");
            final File filesDir = new File(application.getCacheDir(), "vo-proto-tmp");
            if (!filesDir.isDirectory() && !filesDir.mkdirs()) {
                Report.line("lifecycle=proto_workdir_failed");
                return;
            }
            try {
                IntentFilter filter = new IntentFilter(ExperimentCore.RUN_HOST_ACTION);
                application.registerReceiver(new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        try {
                            Report.line("side=AUTH phase=RUN status=triggered");
                            HostExperiment.trigger(application,
                                    ExperimentCore.Config.load(new File(application.getCacheDir(), "vo-proto-tmp/trigger.auth")),
                                    new File(new File(application.getCacheDir(), "vo-proto-tmp"), "auth"));
                        } catch (Throwable ignored) {
                            Report.line("side=AUTH phase=RUN status=receiver_failed");
                        }
                    }
                }, filter);
                Report.line("lifecycle=receiver_registered");
            } catch (Throwable ignored) {
                Report.line("lifecycle=receiver_register_failed");
            }
            startTriggerWatcher(application, filesDir);
        } catch (Throwable ignored) {
            Report.line("lifecycle=initialization_failed");
        }
    }
}
