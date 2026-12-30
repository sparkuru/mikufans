package im.majo.mikufans.health

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import im.majo.mikufans.BuildConfig
import android.os.IBinder
import android.os.Parcel
import android.util.Log
import im.majo.mikufans.feats.RoamingEnv
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val ACTION = "im.majo.mikufans.REFRESH_HEALTH"
private const val PERMISSION = "im.majo.mikufans.permission.REFRESH_HEALTH"
private const val REQUEST = "request"
private const val CHANNEL = "channel"
private const val CONNECT = "im.majo.mikufans.CONNECT_HEALTH"
private const val TRANSACTION = IBinder.FIRST_CALL_TRANSACTION

private fun trace(stage: String, scope: Scope? = null, error: Throwable? = null) {
    if (!BuildConfig.DEBUG) return
    val category = when (error) {
        null -> "ok"
        is SecurityException -> "access"
        is android.os.RemoteException -> "remote"
        is java.io.IOException -> "storage"
        is IllegalArgumentException -> "invalid"
        else -> "other"
    }
    Log.d("mikufans", "health $stage ${scope?.name ?: "module"} $category")
}

private fun Context.boot() = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT)

// An explicit wake-up carries no data or callback. Only the fixed host package
// gets the endpoint, and every transaction is authenticated independently.
class HealthBootstrap : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != CONNECT) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 34 && sentFromUid != context.packageManager.getPackageUid(HOST, 0)) return
            HealthBridge.connect(context.applicationContext)
        }.onFailure { trace("bootstrap", error = it) }
    }
}

private data class State(val generation: Long, val boot: Int, val predates: Boolean)

internal object HealthBridge {
    private var endpoint: IBinder? = null
    private var lastConnect = -1000L

    @Synchronized fun connect(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastConnect < 500) return
        lastConnect = now
        notifyCollectors(context, 0)
        trace("bootstrap")
    }

    private class Endpoint(private val context: Context) : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code != TRANSACTION || reply == null) return super.onTransact(code, data, reply, flags)
            val uid = getCallingUid()
            val pid = getCallingPid()
            val identity = clearCallingIdentity()
            try {
                require(pid > 0 && context.packageManager.getPackageUid(HOST, 0) == uid)
                require(data.dataSize() in 12..(Wire.LIMIT + 32))
                val scope = requireNotNull(Scope.entries.getOrNull(data.readInt()))
                val run = Run(scope, context.boot(), data.readLong(), pid)
                require(run.startNanos in 1..SystemClock.elapsedRealtimeNanos())
                val history = if (data.dataAvail() == 0) {
                    accept(context, run, null)
                } else {
                    val epoch = data.readLong()
                    val request = data.readLong()
                    val payload = Wire.decode(requireNotNull(data.createByteArray()))
                    require(data.dataAvail() == 0 && payload.run == run)
                    accept(context, run, payload, epoch, request)
                }
                reply.writeNoException()
                reply.writeLong(history.generation)
                reply.writeInt(run.boot)
                reply.writeInt(if (history.predatesClear(run)) 1 else 0)
            } catch (error: Exception) {
                trace("reject", error = error)
                reply.writeException(SecurityException("Health request rejected"))
            } finally {
                restoreCallingIdentity(identity)
            }
            return true
        }
    }

    private var storage: HistoryStore? = null
    private val refresh = RefreshWindow()
    private val owners = mutableMapOf<Int, Run>()

    @Synchronized private fun store(context: Context) =
        storage ?: HistoryStore(context.noBackupFilesDir).also { storage = it }

    fun read(context: Context) = store(context).read()

    @Synchronized fun clear(context: Context) {
        store(context).update { History(it.generation + 1, context.boot(), SystemClock.elapsedRealtimeNanos()) }
        refresh.begin(0)
        // Wake idle collectors as well. A missed notification is covered by the epoch handshake.
        runCatching { notifyCollectors(context, -1L) }
    }

    @Synchronized fun request(context: Context): Long {
        val pending = SystemClock.elapsedRealtimeNanos()
        refresh.begin(pending)
        notifyCollectors(context, pending)
        return pending
    }

    private fun notifyCollectors(context: Context, request: Long) {
        val binder = endpoint ?: Endpoint(context.applicationContext).also { endpoint = it }
        context.sendBroadcast(Intent(ACTION).setPackage(HOST)
            .putExtras(Bundle().apply { putBinder(CHANNEL, binder) })
            .addFlags(Intent.FLAG_RECEIVER_REGISTERED_ONLY).putExtra(REQUEST, request))
    }

    @Synchronized fun finish(request: Long) = refresh.finish(request)

    @Synchronized private fun accept(
        context: Context, run: Run, payload: Snapshot?, epoch: Long = -1, request: Long = 0,
    ): History {
        val pid = run.pid
        val scope = run.scope
        if (owners[pid] != run) {
            val visible = context.getSystemService(ActivityManager::class.java)?.runningAppProcesses
                ?.find { it.pid == pid }
            require(visible == null || visible.processName == HOST + scope.suffix)
            require(owners[pid] == null || visible != null)
            owners.entries.removeAll { it.value.scope == scope }
            owners[pid] = run
        }
        if (payload == null) return read(context)
        val saved = store(context).update { it.merge(epoch, payload) }
        refresh.saved(request, run)
        trace(if (request > 0) "refreshed" else "saved", scope)
        return saved
    }
}

internal class HealthPublisher private constructor(
    private val env: RoamingEnv, private val scope: Scope, private val start: Long,
    private val stats: List<HookStats>,
) {
    private val context = env.hostContext
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private var channel: IBinder? = null
    private var epoch: Long? = null
    private var sequence = 0L
    private var cleared = false
    private var saved: List<Reading>? = null
    private val version by lazy {
        val info = context.packageManager.getPackageInfo(HOST, 0)
        Version(info.versionName == "3.20.4", BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT,
            env.xposed.frameworkVersionCode.toLong(), env.xposed.apiVersion.toInt())
    }

    companion object {
        fun start(env: RoamingEnv, start: Long, stats: List<HookStats>) {
            if (env.packageName != HOST) return
            val scope = Scope.entries.find { HOST + it.suffix == env.processName.ifBlank { HOST } } ?: return
            val publisher = HealthPublisher(env, scope, start, stats)
            runCatching { publisher.listen() }.onFailure { trace("listen", scope, it) }
            publisher.worker.scheduleWithFixedDelay({ publisher.publish(0) }, 0, 30, TimeUnit.SECONDS)
        }
    }

    private fun listen() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != ACTION) return
                runCatching {
                    val request = intent.getLongExtra(REQUEST, 0)
                    val binder = requireNotNull(intent.extras?.getBinder(CHANNEL))
                    worker.execute {
                        channel = binder
                        publish(request)
                    }
                }
            }
        }
        val flags = if (Build.VERSION.SDK_INT >= 33) Context.RECEIVER_EXPORTED else 0
        context.registerReceiver(receiver, IntentFilter(ACTION), PERMISSION, null, flags)
    }

    private fun connect() {
        val intent = Intent(CONNECT).setClassName(BuildConfig.APPLICATION_ID, HealthBootstrap::class.java.name)
        if (Build.VERSION.SDK_INT >= 34) {
            val options = android.app.BroadcastOptions.makeBasic().setShareIdentityEnabled(true)
            context.sendBroadcast(intent, null, options.toBundle())
        } else {
            context.sendBroadcast(intent)
        }
        trace("connect", scope)
    }

    private fun exchange(binder: IBinder, snapshot: Snapshot? = null, request: Long = 0): State {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInt(scope.ordinal)
            data.writeLong(start)
            if (snapshot != null) {
                data.writeLong(checkNotNull(epoch))
                data.writeLong(request)
                data.writeByteArray(Wire.encode(snapshot))
            }
            check(binder.transact(TRANSACTION, data, reply, 0))
            reply.readException()
            return State(reply.readLong(), reply.readInt(), reply.readInt() != 0)
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    private fun publish(request: Long) {
        var stage = "connect"
        runCatching {
            if (request == 0L && saved == stats.map { it.read() }) return
            val binder = channel
            if (binder == null || !binder.isBinderAlive) return connect()
            stage = "handshake"
            val state = exchange(binder)
            val current = state.generation
            if (epoch?.let { it != current } ?: state.predates) {
                stats.forEach { it.reset() }
                cleared = true
                saved = null
            }
            epoch = current
            val readings = stats.map { it.read() }
            if (cleared && readings.all { it.calls == 0L && it.errors == 0L }) {
                saved = readings
                return
            }
            if (request < 0) return
            stage = "version"
            val snapshot = Snapshot(Run(scope, state.boot, start, Process.myPid()), ++sequence,
                System.currentTimeMillis(), version, readings)
            stage = "submit"
            exchange(binder, snapshot, request)
            cleared = false
            saved = readings
        }.onFailure {
            trace(stage, scope, it)
            if (it is android.os.RemoteException) channel = null
        }
    }
}
