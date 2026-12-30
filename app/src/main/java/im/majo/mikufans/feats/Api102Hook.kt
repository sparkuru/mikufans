package im.majo.mikufans.feats

import im.majo.mikufans.health.*
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Executable
import java.lang.reflect.Method

class MethodHookParam internal constructor(
    private val chain: XposedInterface.Chain,
    val executable: Executable,
    val thisObject: Any?,
    val args: MutableList<Any?>,
) {
    private var returnEarly = false
    private var resultValue: Any? = null

    var result: Any?
        get() = resultValue
        set(value) {
            resultValue = value
            returnEarly = true
        }

    internal fun setInitialResult(value: Any?) {
        resultValue = value
        returnEarly = false
    }

    internal fun shouldReturnEarly(): Boolean = returnEarly

    internal var originalFailure: Throwable? = null
        private set

    fun invokeOriginalMethod(): Any? = try {
        chain.proceed(args.toTypedArray())
    } catch (error: Throwable) {
        originalFailure = error
        throw error
    }
}

typealias Hooker = (MethodHookParam) -> Unit
typealias Replacer = (MethodHookParam) -> Any?

private fun RoamingEnv.register(executable: Executable, intercept: (MethodHookParam) -> Any?) {
    health.installing(registration = true) {
        executable.isAccessible = true
        xposed.hook(executable)
            .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
            .intercept { chain ->
                intercept(MethodHookParam(chain, executable, chain.getThisObject(), chain.getArgs().toMutableList()))
            }
    }
}

fun RoamingEnv.hookBefore(executable: Executable, hooker: Hooker) {
    val owner = health
    register(executable) { param ->
        owner.callback(Phase.BEFORE, { param.originalFailure }) { hooker(param) }
        if (param.shouldReturnEarly()) param.result else param.invokeOriginalMethod()
    }
}

fun RoamingEnv.hookAfter(executable: Executable, hooker: Hooker) {
    val owner = health
    register(executable) { param ->
        param.setInitialResult(param.invokeOriginalMethod())
        owner.callback(Phase.AFTER, { param.originalFailure }) { hooker(param) }
        param.result
    }
}

fun RoamingEnv.replace(executable: Executable, replacer: Replacer) {
    val owner = health
    register(executable) { param ->
        owner.callback(Phase.REPLACE, { param.originalFailure }) { replacer(param) }
    }
}

fun RoamingEnv.hookBeforeMethod(
    type: Class<*>,
    methodName: String,
    vararg parameterTypes: Class<*>,
    hooker: Hooker,
): Int {
    val method = type.findMethodOrNull(methodName, *parameterTypes) ?: return 0
    hookBefore(method, hooker)
    return 1
}

fun RoamingEnv.hookAfterMethod(
    type: Class<*>,
    methodName: String,
    vararg parameterTypes: Class<*>,
    hooker: Hooker,
): Int {
    val method = type.findMethodOrNull(methodName, *parameterTypes) ?: return 0
    hookAfter(method, hooker)
    return 1
}

fun RoamingEnv.replaceMethod(
    type: Class<*>,
    methodName: String,
    vararg parameterTypes: Class<*>,
    replacer: Replacer,
): Int {
    val method = type.findMethodOrNull(methodName, *parameterTypes) ?: return 0
    replace(method, replacer)
    return 1
}

fun RoamingEnv.hookBeforeAllMethods(type: Class<*>, methodName: String?, hooker: Hooker): Int {
    val methods = type.allMethods()
        .filter { methodName == null || it.name == methodName }
        .distinctBy(Method::toGenericString)
        .toList()
    methods.forEach { hookBefore(it, hooker) }
    return methods.size
}

fun RoamingEnv.hookAfterAllMethods(type: Class<*>, methodName: String?, hooker: Hooker): Int {
    val methods = type.allMethods()
        .filter { methodName == null || it.name == methodName }
        .distinctBy(Method::toGenericString)
        .toList()
    methods.forEach { hookAfter(it, hooker) }
    return methods.size
}

fun RoamingEnv.hookBeforeAllConstructors(type: Class<*>, hooker: Hooker): Int {
    val constructors = type.declaredConstructors.onEach { it.isAccessible = true }
    constructors.forEach { hookBefore(it, hooker) }
    return constructors.size
}

fun RoamingEnv.hookAfterAllConstructors(type: Class<*>, hooker: Hooker): Int {
    val constructors = type.declaredConstructors.onEach { it.isAccessible = true }
    constructors.forEach { hookAfter(it, hooker) }
    return constructors.size
}

fun RoamingEnv.hookBeforeConstructor(
    type: Class<*>,
    vararg parameterTypes: Class<*>,
    hooker: Hooker,
): Int {
    val constructor = runCatching {
        type.getDeclaredConstructor(*parameterTypes).apply { isAccessible = true }
    }.getOrNull() ?: return 0
    hookBefore(constructor, hooker)
    return 1
}

private fun Class<*>.findMethodOrNull(name: String, vararg parameterTypes: Class<*>): Method? {
    return runCatching {
        getDeclaredMethod(name, *parameterTypes).apply { isAccessible = true }
    }.getOrNull() ?: methodsNamed(name).firstOrNull {
        it.name == name && it.parameterTypes.contentEquals(parameterTypes)
    }
}

