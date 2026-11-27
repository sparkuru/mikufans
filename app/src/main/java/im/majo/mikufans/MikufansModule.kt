package im.majo.mikufans

import android.app.Application
import android.content.Context
import android.os.Build
import android.util.Log
import im.majo.mikufans.feats.RoamingRuntime
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import java.util.concurrent.atomic.AtomicBoolean

class MikufansModule : XposedModule() {
    private var packageName: String = ""
    private var processName: String = ""
    private val attachHookInstalled = AtomicBoolean(false)
    private val runtimeStarted = AtomicBoolean(false)

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        processName = param.getProcessName()
        log(
            Log.INFO,
            LOG_TAG,
            "Loaded in $processName on $frameworkName($frameworkVersionCode), api=$apiVersion",
        )
    }

    override fun onPackageLoaded(param: PackageLoadedParam) {
        val packageName = param.getPackageName()
        if (packageName !in TARGET_PACKAGES) return
        if (!RoamingRuntime.isProcessSupported(packageName, processName)) {
            log(
                Log.INFO,
                LOG_TAG,
                "Skip unsupported process $processName for $packageName",
            )
            return
        }
        this.packageName = packageName

        if (attachHookInstalled.compareAndSet(false, true).not()) {
            maybeStartRuntime(packageName, processName, param)
            return
        }

        val attach = Application::class.java.getDeclaredMethod("attach", Context::class.java)
        attach.isAccessible = true
        hook(attach)
            .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
            .intercept { chain ->
                chain.proceed()
                val application = chain.getThisObject() as? Application ?: return@intercept null
                startRuntimeOnce(
                    packageName = packageName,
                    processName = processName,
                    application = application,
                    classLoader = resolveClassLoader(application, param),
                )
            }

        maybeStartRuntime(packageName, processName, param)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        param.setSavedInstanceState(packageName.takeIf { it.isNotBlank() })
        log(Log.INFO, LOG_TAG, "Hot reloading requested for ${packageName.ifBlank { processName }}")
        return true
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        processName = param.getProcessName()
        val application = resolveCurrentApplication()
        val resolvedPackageName = application?.packageName
            ?: (param.getSavedInstanceState() as? String)
            ?: packageName

        if (resolvedPackageName !in TARGET_PACKAGES) {
            log(Log.WARN, LOG_TAG, "Skip hot reload outside target packages: $resolvedPackageName")
            super.onHotReloaded(param)
            return
        }
        if (!RoamingRuntime.isProcessSupported(resolvedPackageName, processName)) {
            log(
                Log.INFO,
                LOG_TAG,
                "Skip hot reload in unsupported process $processName for $resolvedPackageName",
            )
            super.onHotReloaded(param)
            return
        }

        val classLoader = application?.javaClass?.classLoader
        if (application == null || classLoader == null) {
            log(Log.WARN, LOG_TAG, "Hot reload skipped because current application is unavailable")
            super.onHotReloaded(param)
            return
        }

        packageName = resolvedPackageName
        startRuntimeOnce(
            packageName = resolvedPackageName,
            processName = processName,
            application = application,
            classLoader = classLoader,
        )
        super.onHotReloaded(param)
    }

    private fun startRuntimeOnce(
        packageName: String,
        processName: String,
        application: Context,
        classLoader: ClassLoader,
    ) {
        if (runtimeStarted.compareAndSet(false, true).not()) return
        startRuntime(
            packageName = packageName,
            processName = processName,
            application = application,
            classLoader = classLoader,
        )
    }

    private fun startRuntime(
        packageName: String,
        processName: String,
        application: Context,
        classLoader: ClassLoader,
    ) {
        RoamingRuntime.start(
            xposed = this,
            packageName = packageName,
            processName = processName,
            application = application,
            classLoader = classLoader,
        ) { message, throwable ->
            if (throwable == null) {
                log(Log.INFO, LOG_TAG, message)
            } else {
                log(Log.WARN, LOG_TAG, message, throwable)
            }
        }
    }

    private fun maybeStartRuntime(
        packageName: String,
        processName: String,
        param: PackageLoadedParam,
    ) {
        val application = resolveCurrentApplication() ?: return
        startRuntimeOnce(
            packageName = packageName,
            processName = processName,
            application = application,
            classLoader = resolveClassLoader(application, param),
        )
    }

    private fun resolveClassLoader(application: Application, param: PackageLoadedParam): ClassLoader =
        application.javaClass.classLoader ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            param.getDefaultClassLoader()
        } else {
            application.classLoader
        }

    private fun resolveCurrentApplication(): Application? {
        return runCatching {
            currentApplicationMethod.invoke(null) as? Application
        }.getOrNull()
    }

    private companion object {
        private const val LOG_TAG = "mikufans"

        private val TARGET_PACKAGES = setOf(
            "tv.danmaku.bili",
            "com.bilibili.app.in",
            "tv.danmaku.bilibilihd",
            "com.bilibili.app.blue",
        )

        private val currentApplicationMethod: java.lang.reflect.Method by lazy(LazyThreadSafetyMode.NONE) {
            Class.forName("android.app.ActivityThread")
                .getDeclaredMethod("currentApplication")
                .apply { isAccessible = true }
        }
    }
}
