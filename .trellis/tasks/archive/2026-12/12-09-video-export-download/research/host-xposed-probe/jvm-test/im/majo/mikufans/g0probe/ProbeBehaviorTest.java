package im.majo.mikufans.g0probe;

import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.util.Log;
import com.bapis.bilibili.app.playerunite.v1.PlayViewUniteReply;

import java.lang.reflect.Executable;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

public final class ProbeBehaviorTest {
    private static final Object RESULT = new Object();
    private static final Map<String, XposedInterface.Hooker> hooks = new ConcurrentHashMap<>();
    private static final List<String> frameworkLogs = Collections.synchronizedList(new ArrayList<>());
    private static final List<String> frameworkTags = Collections.synchronizedList(new ArrayList<>());
    private static final AtomicInteger attachRegistrations = new AtomicInteger();

    public static void main(String[] args) throws Throwable {
        ProbeModule module = newModule("com.bilibili.app.in:download");
        require(Log.messages.contains(mark("process_match=false")) && frameworkLogs.contains(mark("process_match=false")),
                "non-main process marker missing from one log channel");
        module.onPackageLoaded(packageParam());
        require(hooks.isEmpty(), "non-main process registered a hook");

        module = newModule("com.bilibili.app.in", true);
        require(Log.messages.contains(mark("attach_hook_unavailable"))
                        && frameworkLogs.contains(mark("attach_hook_unavailable")),
                "hook installation failure missing from one log channel");
        module.onPackageLoaded(packageParam());
        require(hooks.isEmpty(), "ambiguous registration failure was retried");

        module = newModule("com.bilibili.app.in", false, true);
        require(hooks.containsKey("attach") && Log.messages.contains(mark("process_match=true"))
                        && Log.messages.contains(mark("attach_hook_installed")),
                "framework logging failure blocked Android logs or hook registration");

        module = newModule("com.bilibili.app.in");
        require(Log.messages.contains(mark("process_match=true")) && frameworkLogs.contains(mark("process_match=true")),
                "main process marker missing from one log channel");
        require(hooks.containsKey("attach") && attachRegistrations.get() == 1,
                "module load did not install attach without a package callback");
        require(!module.onHotReloading(null), "temporary module accepted hot reload");
        require(Log.messages.contains(mark("hot_reload_rejected"))
                        && frameworkLogs.contains(mark("hot_reload_rejected")),
                "hot reload marker missing from one log channel");
        ProbeModule sharedModule = module;
        Thread[] callbacks = new Thread[8];
        for (int i = 0; i < callbacks.length; i++) {
            callbacks[i] = new Thread(() -> sharedModule.onPackageLoaded(packageParam()));
            callbacks[i].start();
        }
        for (Thread callback : callbacks) callback.join();
        require(attachRegistrations.get() == 1, "concurrent callbacks duplicated attach hook");

        XposedInterface.Hooker attach = hooks.get("attach");
        RuntimeException attachError = new RuntimeException("attach-original");
        TestChain failingAttach = new TestChain(new Application(), null, attachError);
        try {
            attach.intercept(failingAttach);
            throw new AssertionError("attach exception swallowed");
        } catch (RuntimeException observed) {
            require(observed == attachError && failingAttach.calls == 1 && !hooks.containsKey("r"),
                    "attach original exception or call count changed");
        }
        Application unrelatedApplication = new Application() {
            @Override public String getPackageName() { return "example.unrelated"; }
        };
        TestChain unrelatedAttach = new TestChain(unrelatedApplication, null, null);
        require(attach.intercept(unrelatedAttach) == RESULT && unrelatedAttach.calls == 1
                        && !hooks.containsKey("r") && Log.messages.contains(mark("attach_non_target")),
                "unrelated application initialized the probe");

        TestChain attachChain = new TestChain(new Application(), null, null);
        require(attach.intercept(attachChain) == RESULT && attachChain.calls == 1,
                "attach changed original result or call count");
        require(Log.messages.contains(mark("target_attach_received")) && Log.messages.contains(mark("target_ready"))
                        && frameworkLogs.contains(mark("target_attach_received")) && frameworkLogs.contains(mark("target_ready")),
                "initialization markers missing from one log channel");
        require(hooks.containsKey("r") && Log.messages.contains(mark("reply_hook_installed"))
                        && frameworkLogs.contains(mark("reply_hook_installed")),
                "reply hook or its dual-channel marker absent");
        TestChain duplicateAttach = new TestChain(new Application(), null, null);
        require(attach.intercept(duplicateAttach) == RESULT && duplicateAttach.calls == 1
                        && frameworkLogs.stream().filter(mark("target_ready")::equals).count() == 1,
                "repeated attachment duplicated initialization or changed original");

        module = newModule("com.bilibili.app.in");
        Application wrongVersion = new Application() {
            @Override public PackageManager getPackageManager() {
                return new PackageManager() {
                    @Override public PackageInfo getPackageInfo(String name, int flags) {
                        PackageInfo info = new PackageInfo();
                        info.versionCode = 1;
                        return info;
                    }
                };
            }
        };
        TestChain wrongVersionChain = new TestChain(wrongVersion, null, null);
        require(hooks.get("attach").intercept(wrongVersionChain) == RESULT
                        && wrongVersionChain.calls == 1 && !hooks.containsKey("r")
                        && Log.messages.contains(mark("host_version_mismatch"))
                        && frameworkLogs.contains(mark("host_version_mismatch")),
                "unsupported host version initialized probe or omitted diagnostics");

        module = newModule("com.bilibili.app.in");
        module.onPackageLoaded(packageParam());
        hooks.get("attach").intercept(new TestChain(new Application(), null, null));
        XposedInterface.Hooker replyHook = hooks.get("r");
        require(replyHook != null, "reply hook absent");
        require(!Log.tags.isEmpty() && Log.tags.stream().allMatch("VectorContext"::equals)
                        && Log.messages.stream().allMatch(message -> message.startsWith("MikufansG0Probe "))
                        && !frameworkTags.isEmpty() && frameworkTags.stream().allMatch("VectorContext"::equals)
                        && frameworkLogs.stream().allMatch(message -> message.startsWith("MikufansG0Probe ")),
                "lifecycle messages did not use the expected tag and prefix");

        Log.messages.clear();
        Log.tags.clear();
        PlayViewUniteReply unrelated = new PlayViewUniteReply();
        unrelated.aid = 1;
        TestChain unrelatedChain = new TestChain(null, unrelated, null);
        require(replyHook.intercept(unrelatedChain) == RESULT && unrelatedChain.calls == 1,
                "unrelated reply changed original");
        require(Log.messages.isEmpty(), "unrelated reply produced a log");

        PlayViewUniteReply fixture = new PlayViewUniteReply();
        TestChain fixtureChain = new TestChain(null, fixture, null);
        require(replyHook.intercept(fixtureChain) == RESULT && fixtureChain.calls == 1,
                "matching reply changed original");
        require(Log.messages.size() == 2, "fixture did not emit summary and media facts");
        String message = Log.messages.get(0);
        require(message.startsWith("MikufansG0Probe ") && Log.tags.equals(List.of("VectorContext", "VectorContext"))
                        && message.contains("part=2") && message.contains("category=BIZ_TYPE_UGC")
                        && message.contains("dash=2") && message.contains("segment=1")
                        && message.contains("dash_audio_representations=2"),
                "fixture fields or format count incorrect");
        String facts = Log.messages.get(1);
        require(facts.startsWith("MikufansG0Probe media part=2 ") && facts.contains("video_base=2")
                        && facts.contains("video_https=2") && facts.contains("video_host_ok=2")
                        && facts.contains("video_host_other=0") && facts.contains("video_backup=2")
                        && facts.contains("video_ids=16,16") && facts.contains("audio_base=2")
                        && facts.contains("audio_host_ok=2") && facts.contains("audio_ids=30216,30280"),
                "media facts counts incorrect: " + facts);
        for (String logged : Log.messages) {
            require(!logged.contains("private-fixture-sentinel"), "private sentinel disclosed");
            require(!logged.contains("https://") && !logged.contains("http://")
                            && !logged.contains("bilivideo.com"),
                    "media address text disclosed");
        }
        replyHook.intercept(new TestChain(null, fixture, null));
        require(Log.messages.size() == 2, "duplicate fixture log");

        Log.messages.clear();
        Log.tags.clear();
        PlayViewUniteReply broken = new PlayViewUniteReply();
        broken.broken = true;
        TestChain brokenChain = new TestChain(null, broken, null);
        require(replyHook.intercept(brokenChain) == RESULT && brokenChain.calls == 1,
                "diagnostic exception changed original");
        require(Log.messages.size() == 1 && Log.messages.get(0).equals(mark("reply_observation_failed"))
                        && Log.tags.equals(List.of("VectorContext")),
                "diagnostic exception text disclosed or failure omitted");

        RuntimeException hostError = new RuntimeException("host-original");
        TestChain throwingChain = new TestChain(null, unrelated, hostError);
        try {
            replyHook.intercept(throwingChain);
            throw new AssertionError("host exception swallowed");
        } catch (RuntimeException observed) {
            require(observed == hostError && throwingChain.calls == 1,
                    "host exception or call count changed");
        }
        Log.messages.clear();
        Log.tags.clear();
        ProbeModule.state("cache_database_missing");
        require(Log.messages.equals(List.of(mark("cache_database_missing")))
                        && Log.tags.equals(List.of("VectorContext")),
                "cache diagnostics did not use the expected tag and prefix");
        System.out.println("PASS: scoped VectorContext prefix, early lifecycle, dual logs, concurrency, fail-open and reply filtering");
    }

    private static ProbeModule newModule(String process) {
        return newModule(process, false);
    }

    private static ProbeModule newModule(String process, boolean failRegistration) {
        return newModule(process, failRegistration, false);
    }

    private static ProbeModule newModule(String process, boolean failRegistration, boolean failFrameworkLog) {
        hooks.clear();
        frameworkLogs.clear();
        frameworkTags.clear();
        Log.messages.clear();
        Log.tags.clear();
        attachRegistrations.set(0);
        XposedInterface framework = (XposedInterface) Proxy.newProxyInstance(
                ProbeBehaviorTest.class.getClassLoader(), new Class<?>[]{XposedInterface.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("log")) {
                        if (failFrameworkLog) throw new IllegalStateException("private-fixture-sentinel");
                        frameworkTags.add((String) args[1]);
                        frameworkLogs.add((String) args[2]);
                        return null;
                    }
                    if (!method.getName().equals("hook")) return null;
                    Executable executable = (Executable) args[0];
                    return Proxy.newProxyInstance(ProbeBehaviorTest.class.getClassLoader(),
                            new Class<?>[]{XposedInterface.HookBuilder.class}, (builder, operation, values) -> {
                                if (operation.getName().equals("setExceptionMode")) return builder;
                                if (operation.getName().equals("intercept")) {
                                    if (executable.getName().equals("attach")) {
                                        attachRegistrations.incrementAndGet();
                                        if (failRegistration) throw new IllegalStateException("private-fixture-sentinel");
                                    }
                                    hooks.put(executable.getName(), (XposedInterface.Hooker) values[0]);
                                }
                                return null;
                            });
                });
        ProbeModule module = new ProbeModule();
        module.attachFramework(framework, () -> {});
        module.onModuleLoaded(new ModuleLoadedParam() {
            @Override public boolean isSystemServer() { return false; }
            @Override public String getProcessName() { return process; }
        });
        return module;
    }

    private static PackageLoadedParam packageParam() {
        return new PackageLoadedParam() {
            @Override public String getPackageName() { return "com.bilibili.app.in"; }
            @Override public ApplicationInfo getApplicationInfo() { return new ApplicationInfo(); }
            @Override public boolean isFirstPackage() { return true; }
            @Override public ClassLoader getDefaultClassLoader() { return getClass().getClassLoader(); }
        };
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static String mark(String message) {
        return "MikufansG0Probe " + message;
    }

    private static final class TestChain implements XposedInterface.Chain {
        private final Object receiver;
        private final Object arg;
        private final RuntimeException error;
        private int calls;
        TestChain(Object receiver, Object arg, RuntimeException error) {
            this.receiver = receiver;
            this.arg = arg;
            this.error = error;
        }
        @Override public Executable getExecutable() { return null; }
        @Override public Object getThisObject() { return receiver; }
        @Override public List<Object> getArgs() { throw new AssertionError("unexpected args read"); }
        @Override public Object getArg(int index) {
            require(index == 13, "unexpected argument index");
            return arg;
        }
        @Override public Object proceed() {
            calls++;
            if (error != null) throw error;
            return RESULT;
        }
        @Override public Object proceed(Object[] args) { throw new AssertionError("arguments changed"); }
        @Override public Object proceedWith(Object object) { throw new AssertionError("receiver changed"); }
        @Override public Object proceedWith(Object object, Object[] args) {
            throw new AssertionError("receiver or arguments changed");
        }
    }
}
