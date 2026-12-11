package im.majo.mikufans.feats.hook

import im.majo.mikufans.feats.from
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal class SkipVideoAdInternational3204 private constructor(
    val progressMethod: Method,
    private val contextField: Field,
    private val coreType: Class<*>,
    private val coreMethod: Method,
    private val directorMethod: Method,
    private val videoMethod: Method,
    private val paramsMethod: Method,
    private val aidMethod: Method,
    private val cidMethod: Method,
    private val positionMethod: Method,
    private val seekMethod: Method,
) {
    fun snapshot(widget: Any): Snapshot? = runCatching {
        val context = contextField.get(widget) ?: return null
        val core = coreMethod.invoke(context)?.takeIf(coreType::isInstance) ?: return null
        val director = directorMethod.invoke(context) ?: return null
        val video = videoMethod.invoke(director) ?: return null
        val params = paramsMethod.invoke(video) ?: return null
        val aid = (aidMethod.invoke(params) as? Long)?.takeIf { it > 0 } ?: return null
        val cid = (cidMethod.invoke(params) as? Long)?.takeIf { it > 0 } ?: return null
        val identity = SkipVideoAdState.resolveVideoIdentity(null, cid, aid) ?: return null
        Snapshot(identity, core, aid = aid, cid = cid)
    }.getOrNull()

    fun currentPosition(controller: Any): Long? = runCatching {
        if (!coreType.isInstance(controller)) return null
        (positionMethod.invoke(controller) as? Int)?.toLong()
    }.getOrNull()

    fun seek(controller: Any, positionMs: Long): Boolean = runCatching {
        if (!coreType.isInstance(controller) || positionMs !in 0..Int.MAX_VALUE.toLong()) return false
        seekMethod.invoke(controller, positionMs.toInt())
        true
    }.getOrDefault(false)

    data class Snapshot(
        val identity: SkipVideoAdState.VideoIdentity,
        val controller: Any,
        val aid: Long = 0L,
        val cid: Long = 0L,
    )

    companion object {
        private const val WIDGET = "com.bilibili.playerbizcommonv2.widget.seek.v3.PlayerSeekWidget3"
        private const val CONTEXT = "tv.danmaku.biliplayerv2.h"
        private const val CONTAINER = "tv.danmaku.biliplayerv2.e"
        private const val CORE = "tv.danmaku.biliplayerv2.service.f0"
        private const val DIRECTOR = "tv.danmaku.biliplayerv2.service.c0"
        private const val VIDEO = "tv.danmaku.biliplayerv2.service.Video\$f"
        private const val PARAMS = "tv.danmaku.biliplayerv2.service.Video\$b"

        fun resolve(loader: ClassLoader): SkipVideoAdInternational3204? = runCatching {
            val widget = WIDGET.from(loader) ?: return null
            val context = CONTEXT.from(loader) ?: return null
            val container = CONTAINER.from(loader) ?: return null
            val core = CORE.from(loader) ?: return null
            val director = DIRECTOR.from(loader) ?: return null
            val video = VIDEO.from(loader) ?: return null
            val params = PARAMS.from(loader) ?: return null
            if (!container.isAssignableFrom(context)) return null

            val progress = widget.getDeclaredMethod("q3", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Float::class.javaPrimitiveType)
                .takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) } ?: return null
            val field = widget.declaredFields.singleOrNull { it.type == context && !Modifier.isStatic(it.modifiers) }
                ?: return null
            val coreMethod = container.getMethod("q").returning(core) ?: return null
            val directorMethod = container.getMethod("f").returning(director) ?: return null
            val videoMethod = director.getMethod("P").returning(video) ?: return null
            val paramsMethod = video.getMethod("D").returning(params) ?: return null
            val aidMethod = params.getMethod("c").returning(Long::class.javaPrimitiveType!!) ?: return null
            val cidMethod = params.getMethod("d").returning(Long::class.javaPrimitiveType!!) ?: return null
            val positionMethod = core.getMethod("getCurrentPosition").returning(Int::class.javaPrimitiveType!!) ?: return null
            val seekMethod = core.getMethod("seekTo", Int::class.javaPrimitiveType)
                .takeIf { it.returnType == Void.TYPE && !Modifier.isStatic(it.modifiers) } ?: return null
            progress.isAccessible = true
            field.isAccessible = true
            SkipVideoAdInternational3204(
                progress, field, core, coreMethod, directorMethod, videoMethod,
                paramsMethod, aidMethod, cidMethod, positionMethod, seekMethod,
            )
        }.getOrNull()

        private fun Method.returning(type: Class<*>): Method? =
            takeIf { returnType == type && parameterCount == 0 && !Modifier.isStatic(modifiers) }
    }
}
