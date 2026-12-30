package im.majo.mikufans.health

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

internal const val HOST = "com.bilibili.app.in"
internal enum class Scope(val suffix: String, val title: String) {
    MAIN("", "主进程"), WEB(":web", "网页进程 :web"), DOWNLOAD(":download", "下载进程 :download");

    fun permits(id: HookId) = when (this) {
        MAIN -> id != HookId.DownloadThreadHook
        WEB -> id == HookId.ShareHook || id == HookId.RewardAdHook
        DOWNLOAD -> id == HookId.DownloadThreadHook
    }
}

internal data class Version(val host3204: Boolean, val module: Int, val android: Int, val framework: Long, val api: Int)
internal data class Run(val scope: Scope, val boot: Int, val startNanos: Long, val pid: Int)
internal data class Snapshot(
    val run: Run, val sequence: Long, val captured: Long, val version: Version, val hooks: List<Reading>,
)

internal data class History(
    val generation: Long = 0, val clearedBoot: Int = -1, val clearedAt: Long = 0,
    val runs: List<Snapshot> = emptyList(),
) {
    fun predatesClear(run: Run) = run.boot == clearedBoot && run.startNanos <= clearedAt

    fun merge(epoch: Long, next: Snapshot): History {
        require(epoch == generation)
        val run = next.run
        val previous = runs.find { it.run == run }
        require(previous == null || previous.sequence < next.sequence)
        require(runs.none { it.run.pid == run.pid && it.run.boot == run.boot &&
            it.run.startNanos == run.startNanos && it.run.scope != run.scope })
        val group = (runs.filter { it.run.scope == run.scope && it.run != run } + next)
            .sortedWith(compareByDescending<Snapshot> { it.run.boot }.thenByDescending { it.run.startNanos })
            .take(5)
        require(next in group)
        return copy(runs = runs.filter { it.run.scope != run.scope } + group)
    }
}

// Fixed-width numbers and enum codes only. Append enum members or bump the schema.
internal object Wire {
    const val LIMIT = 8192
    private const val VERSION = 1

    private fun DataOutputStream.snapshot(s: Snapshot) {
        writeByte(VERSION)
        with(s.run) {
            writeByte(scope.ordinal)
            writeInt(boot)
            writeLong(startNanos)
            writeInt(pid)
        }
        writeLong(s.sequence)
        writeLong(s.captured)
        with(s.version) {
            writeBoolean(host3204)
            writeInt(module)
            writeInt(android)
            writeLong(framework)
            writeInt(api)
        }
        writeByte(s.hooks.size)
        for (h in s.hooks) {
            writeByte(h.id.ordinal)
            writeByte(h.skip.ordinal)
            writeInt(h.installed)
            writeInt(h.failed)
            writeLong(h.calls)
            writeLong(h.last)
            writeLong(h.errors)
            writeByte(h.recent.size)
            for (event in h.recent) {
                writeLong(event.time)
                writeByte(event.phase.ordinal)
                writeByte(event.kind.ordinal)
            }
        }
    }

    private fun DataInputStream.snapshot(): Snapshot {
        require(readUnsignedByte() == VERSION)
        val run = Run(Scope.entries[readUnsignedByte()], readInt(), readLong(), readInt())
        require(run.boot >= 0 && run.startNanos > 0 && run.pid > 0)
        val sequence = readLong()
        val captured = readLong()
        require(sequence > 0 && captured > 0)
        val version = Version(readBoolean(), readInt(), readInt(), readLong(), readInt())
        require(version.module in 1..9999 && version.android in 27..100 && version.api in 102..9999 && version.framework >= 0)
        val ids = mutableSetOf<HookId>()
        val hooks = List(readUnsignedByte().also { require(it in 1..HookId.entries.size) }) {
            val id = HookId.entries[readUnsignedByte()]
            require(run.scope.permits(id) && ids.add(id))
            val skip = Skip.entries[readUnsignedByte()]
            val installed = readInt()
            val failed = readInt()
            val calls = readLong()
            val last = readLong()
            val errors = readLong()
            require(installed >= 0 && failed >= 0 && calls >= 0 && last >= 0 && errors >= failed)
            require((calls == 0L) == (last == 0L))
            val count = readUnsignedByte()
            require(count.toLong() == minOf(errors, 5L))
            val recent = List(count) {
                Incident(readLong().also { require(it > 0) }, Phase.entries[readUnsignedByte()], Fault.entries[readUnsignedByte()])
            }
            Reading(id, skip, installed, failed, calls, last, errors, recent)
        }
        return Snapshot(run, sequence, captured, version, hooks)
    }

    fun encode(value: Snapshot): ByteArray = ByteArrayOutputStream().also {
        DataOutputStream(it).snapshot(value)
    }.toByteArray()

    fun decode(bytes: ByteArray): Snapshot {
        require(bytes.size <= LIMIT)
        val input = DataInputStream(bytes.inputStream())
        return input.snapshot().also { require(input.available() == 0 && bytes.contentEquals(encode(it))) }
    }

    fun write(file: File, history: History) {
        FileOutputStream(file).use { stream ->
            val out = DataOutputStream(stream.buffered())
            out.writeByte(VERSION)
            out.writeLong(history.generation)
            out.writeInt(history.clearedBoot)
            out.writeLong(history.clearedAt)
            out.writeByte(history.runs.size)
            history.runs.forEach { out.snapshot(it) }
            out.flush()
            stream.fd.sync()
        }
    }

    fun read(file: File): History {
        if (!file.exists()) return History()
        return DataInputStream(file.inputStream().buffered()).use { input ->
            require(input.readUnsignedByte() == VERSION)
            val epoch = input.readLong()
            val boot = input.readInt()
            val cleared = input.readLong()
            val runs = List(input.readUnsignedByte().also { require(it <= 15) }) { input.snapshot() }
            require(input.read() == -1)
            History(epoch, boot, cleared, runs)
        }
    }
}

// Only the module's default process opens these files. Publish by same-directory rename.
internal class HistoryStore(private val directory: File) {
    private val file = File(directory, "hooks.bin")

    @Synchronized fun read() = Wire.read(file)

    @Synchronized fun update(transform: (History) -> History): History {
        val next = transform(read())
        val temp = File(directory, "hooks.pending")
        Wire.write(temp, next)
        check(temp.renameTo(file))
        return next
    }
}

// Accessed under HealthBridge's monitor. Periodic writes and expired responses
// must never turn a read of local history into a successful refresh.
internal class RefreshWindow {
    private var pending = 0L
    private val replies = mutableMapOf<Scope, Run>()

    fun begin(id: Long) {
        pending = id
        replies.clear()
    }

    fun saved(id: Long, run: Run) {
        if (pending > 0 && id == pending) replies[run.scope] = run
    }

    fun finish(id: Long): Map<Scope, Run> {
        if (pending != id || id <= 0) return emptyMap()
        return replies.toMap().also { begin(0) }
    }
}
