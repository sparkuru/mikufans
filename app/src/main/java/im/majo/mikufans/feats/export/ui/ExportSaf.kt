package im.majo.mikufans.feats.export.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import im.majo.mikufans.feats.MethodHookParam
import im.majo.mikufans.feats.RoamingEnv
import im.majo.mikufans.feats.hookBefore
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Asks the host page activity for one write-authorised document URI.
 *
 * The modern route uses the activity's `ActivityResultRegistry`, reached reflectively
 * because the module does not compile against AndroidX. When any part of that route is
 * missing the request falls back to `startActivityForResult` and an
 * `onActivityResult` hook installed on the actual activity class, which is how the
 * observed 3.20.4 host dispatches results. Only one request is pending at a time and
 * only [REQUEST_CODE] results of the fallback route are consumed; everything else is
 * passed through untouched.
 */
internal class ExportSaf(
    private val env: RoamingEnv,
    private val mainHandler: Handler,
    private val logger: (String, Throwable?) -> Unit,
) {
    private val pending = AtomicReference<Pending?>(null)
    private val hookedClasses = ConcurrentHashMap.newKeySet<Class<*>>()

    /** Installs the fallback result hook for [activity]'s class hierarchy once. */
    fun prepare(activity: Activity) {
        var type: Class<*>? = activity.javaClass
        while (type != null && type != Activity::class.java && Activity::class.java.isAssignableFrom(type)) {
            val current = type
            val method = runCatching {
                current.getDeclaredMethod(
                    "onActivityResult",
                    Int::class.javaPrimitiveType,
                    Int::class.javaPrimitiveType,
                    Intent::class.java,
                )
            }.getOrNull()
            if (method != null && hookedClasses.add(current)) {
                runCatching { env.hookBefore(method) { param -> onResultHook(param) } }
                    .onFailure { logger("video export result hook failed", it) }
            }
            type = current.superclass
        }
    }

    fun request(
        activity: Activity,
        suggestedName: String,
        onResult: (Uri?, SafOutcome) -> Unit,
    ): Boolean {
        val entry = Pending(onResult, System.currentTimeMillis())
        val current = pending.get()
        if (current != null && !current.isFresh(System.currentTimeMillis())) {
            pending.compareAndSet(current, null)
        }
        if (!pending.compareAndSet(null, entry)) return false
        if (launchThroughRegistry(activity, suggestedName, entry)) return true
        return launchThroughActivity(activity, suggestedName, entry)
    }

    private fun onResultHook(param: MethodHookParam) {
        val requestCode = param.args.getOrNull(0) as? Int ?: return
        if (requestCode != REQUEST_CODE) return
        val entry = pending.get() ?: return
        val resultCode = param.args.getOrNull(1) as? Int ?: SafResultClassifier.RESULT_CANCELED
        val data = param.args.getOrNull(2) as? Intent
        entry.deliver(data?.data, resultCode, data?.flags)
    }

    private fun launchThroughRegistry(activity: Activity, suggestedName: String, entry: Pending): Boolean =
        runCatching {
            val loader = activity.javaClass.classLoader ?: return false
            val registryClass = Class.forName(REGISTRY_CLASS, false, loader)
            val contractClass = Class.forName(CONTRACT_CLASS, false, loader)
            val callbackClass = Class.forName(CALLBACK_CLASS, false, loader)
            val contract = createDocumentContract(loader)?.takeIf(contractClass::isInstance) ?: return false
            val registry = activity.javaClass.methods
                .firstOrNull { it.name == "getActivityResultRegistry" && it.parameterCount == 0 }
                ?.invoke(activity)
                ?.takeIf(registryClass::isInstance)
                ?: return false

            val callbackMethod = callbackClass.methods.firstOrNull {
                it.name == "onActivityResult" && it.parameterCount == 1
            } ?: callbackClass.methods.singleOrNull { it.parameterCount == 1 }
            val callbackMethodName = callbackMethod?.name ?: "onActivityResult"
            val callback = Proxy.newProxyInstance(callbackClass.classLoader, arrayOf(callbackClass)) { proxy, method, args ->
                when {
                    // The AndroidX interface can be obfuscated, so match the resolved
                    // single-argument callback method instead of the source name.
                    method.name == callbackMethodName -> {
                        val uri = args?.getOrNull(0) as? Uri
                        if (uri == null) {
                            entry.deliver(null, SafResultClassifier.RESULT_CANCELED, null)
                        } else {
                            entry.deliver(uri, SafResultClassifier.RESULT_OK, null)
                        }
                        null
                    }

                    method.name == "equals" -> proxy === args?.getOrNull(0)
                    method.name == "hashCode" -> System.identityHashCode(proxy)
                    else -> null
                }
            }

            val register = registryClass.methods.firstOrNull { method ->
                method.name == "register" &&
                    method.parameterCount == 3 &&
                    method.parameterTypes[0] == String::class.java &&
                    method.parameterTypes[1].isAssignableFrom(contract.javaClass) &&
                    method.parameterTypes[2].isInstance(callback)
            } ?: return false

            val key = "mikufans-export-$REQUEST_CODE"
            val launcher = register.invoke(registry, key, contract, callback) ?: return false
            entry.attachUnregister {
                runCatching { registryClass.getMethod("unregister", String::class.java).invoke(registry, key) }
            }
            val launch = launcher.javaClass.methods.firstOrNull { it.name == "launch" && it.parameterCount == 1 }
                ?: return false
            launch.invoke(launcher, suggestedName)
            true
        }.getOrElse { error ->
            logger("video export registry picker unavailable: ${error.javaClass.simpleName}", null)
            false
        }

    private fun launchThroughActivity(activity: Activity, suggestedName: String, entry: Pending): Boolean =
        runCatching {
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = MIME_TYPE
                putExtra(Intent.EXTRA_TITLE, suggestedName)
            }
            @Suppress("DEPRECATION")
            activity.startActivityForResult(intent, REQUEST_CODE)
            true
        }.getOrElse { error ->
            logger("video export picker launch failed: ${error.javaClass.simpleName}", null)
            entry.abandon()
            false
        }

    private fun createDocumentContract(loader: ClassLoader): Any? = runCatching {
        Class.forName(CREATE_DOCUMENT_CLASS, false, loader)
            .getConstructor(String::class.java)
            .newInstance(MIME_TYPE)
    }.getOrNull()

    private inner class Pending(
        private val onResult: (Uri?, SafOutcome) -> Unit,
        private val createdAt: Long,
    ) {
        private val done = AtomicBoolean(false)

        @Volatile
        private var unregister: (() -> Unit)? = null

        /** A request that never received a result (e.g. a killed activity) is abandoned. */
        fun isFresh(now: Long): Boolean = now - createdAt <= MAX_PENDING_AGE_MS

        fun attachUnregister(block: () -> Unit) {
            unregister = block
        }

        /** Drops a request that never launched, including any registry registration. */
        fun abandon() {
            done.set(true)
            pending.compareAndSet(this, null)
            unregister?.let { block -> runCatching { block() } }
        }

        fun deliver(uri: Uri?, resultCode: Int, flags: Int?) {
            if (!done.compareAndSet(false, true)) return
            pending.compareAndSet(this, null)
            unregister?.let { block -> runCatching { block() } }
            val outcome = SafResultClassifier.classify(resultCode, uri?.scheme, flags)
            val accepted = uri.takeIf { outcome == SafOutcome.ACCEPTED }
            mainHandler.post { onResult(accepted, outcome) }
        }
    }

    private companion object {
        const val MIME_TYPE = "video/mp4"
        const val REQUEST_CODE = 0x4D4B
        const val MAX_PENDING_AGE_MS = 10L * 60L * 1000L
        const val REGISTRY_CLASS = "androidx.activity.result.ActivityResultRegistry"
        const val CONTRACT_CLASS = "androidx.activity.result.contract.ActivityResultContract"
        const val CALLBACK_CLASS = "androidx.activity.result.ActivityResultCallback"
        const val CREATE_DOCUMENT_CLASS = "androidx.activity.result.contract.ActivityResultContracts\$CreateDocument"
    }
}
