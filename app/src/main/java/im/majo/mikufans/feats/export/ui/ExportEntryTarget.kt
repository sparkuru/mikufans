package im.majo.mikufans.feats.export.ui

import im.majo.mikufans.feats.export.ExportTask
import im.majo.mikufans.feats.getObjectField
import im.majo.mikufans.feats.methodOrNull
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Immutable video identity captured when the user starts an export. */
internal data class ExportIdentity(
    val bvid: String,
    val aid: Long,
    val cid: Long,
    val title: String,
)

/**
 * Reads the current video identity from the host archive repository.
 *
 * Only the observed 3.20.4 accessors are accepted: `a()`/`d()` return the current
 * aid/cid, `c()` the BV and `f()` the title. Every method is re-validated by name,
 * arity and return type before use; a mismatch or an exception disables the entry
 * point rather than guessing another accessor.
 */
internal class ArchiveIdentity private constructor(
    private val repositoryType: Class<*>,
    private val aidMethod: Method,
    private val bvidMethod: Method,
    private val cidMethod: Method,
    private val titleMethod: Method,
) {
    fun accepts(repository: Any): Boolean = repositoryType.isInstance(repository)

    /** Reads the identity from the `MenuService` instance, or null when unusable. */
    fun read(menuService: Any): ExportIdentity? = runCatching {
        val repository = menuService.getObjectField(REPOSITORY_FIELD)
            ?.takeIf(repositoryType::isInstance)
            ?: return null
        val aid = aidMethod.invoke(repository) as? Long ?: return null
        val bvid = bvidMethod.invoke(repository) as? String ?: return null
        val cid = cidMethod.invoke(repository) as? Long ?: return null
        val title = titleMethod.invoke(repository) as? String ?: return null
        if (aid <= 0L || cid <= 0L) return null
        if (!ExportTask.BVID_PATTERN.matches(bvid)) return null
        ExportIdentity(bvid = bvid, aid = aid, cid = cid, title = title.trim())
    }.getOrNull()

    companion object {
        private const val REPOSITORY_FIELD = "d"

        fun resolve(repositoryType: Class<*>): ArchiveIdentity? = runCatching {
            val longType = Long::class.javaPrimitiveType ?: return null
            val aid = repositoryType.accessor("a", longType) ?: return null
            val bvid = repositoryType.accessor("c", String::class.java) ?: return null
            val cid = repositoryType.accessor("d", longType) ?: return null
            val title = repositoryType.accessor("f", String::class.java) ?: return null
            ArchiveIdentity(repositoryType, aid, bvid, cid, title)
        }.getOrNull()

        private fun Class<*>.accessor(name: String, returnType: Class<*>): Method? =
            methodOrNull(name)?.takeIf { method ->
                method.parameterCount == 0 &&
                    method.returnType == returnType &&
                    !Modifier.isStatic(method.modifiers)
            }
    }
}
