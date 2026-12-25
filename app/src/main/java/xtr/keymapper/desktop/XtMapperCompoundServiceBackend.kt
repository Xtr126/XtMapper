package xtr.keymapper.desktop

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import androidx.annotation.RequiresApi
import com.topjohnwu.superuser.Shell
import rikka.shizuku.Shizuku
import xtr.compound.IRemoteService
import xtr.compound.server.RemoteServiceHelper.ExternalServiceBackend
import xtr.compound.server.RemoteServiceHelper.RemoteServiceConnectionCallback
import xtr.compound.server.RemoteServiceHelper.State
import xtr.compound.server.RemoteServiceHelper.StateListener
import xtr.keymapper.R
import xtr.keymapper.log.XtLogger
import xtr.keymapper.server.RemoteServiceHelper
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicLong

/**
 * Bridges Compound-desktop's privileged service lookup to XtMapper's single privileged daemon
 * (Shell app_process, System-app, Root, or Shizuku). All Binder resolution runs off the UI thread.
 */
@RequiresApi(Build.VERSION_CODES.S)
class XtMapperCompoundServiceBackend(
    context: Context,
) : ExternalServiceBackend {

    private val appContext: Context = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "xtmapper-compound-ipc").apply { isDaemon = true }
    }

    private val stateListeners = LinkedHashSet<StateListener>()
    private val pendingCallbacks = ArrayList<RemoteServiceConnectionCallback>()
    private val pendingCallbacksLock = Any()
    private val workToken = Any()
    private val desktopClientToken = Any()

    private val connectionGeneration = AtomicLong(0L)
    @Volatile
    private var released: Boolean = false
    private var compoundService: IRemoteService? = null
    private var compoundBinder: IBinder? = null
    private var deathRecipient: IBinder.DeathRecipient? = null
    @Volatile
    private var state: State = State.CONNECTING
    @Volatile
    private var statusMessage: String =
        appContext.getString(R.string.vd_status_connecting)
    private var shizukuListenersRegistered = false
    @Volatile
    private var activeTimeoutRunnable: Runnable? = null

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        if (released) return@OnBinderReceivedListener
        postWork {
            if (released) return@postWork
            if (compoundService?.asBinder()?.isBinderAlive != true) {
                connectIfNeeded()
            }
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        if (released) return@OnBinderDeadListener
        postWork {
            if (released) return@postWork
            if (compoundService?.asBinder()?.isBinderAlive != true &&
                Shell.isAppGrantedRoot() != true &&
                !RemoteServiceHelper.hasLiveShellService()
            ) {
                val unavailable = classifyUnavailableState()
                publishFailure(unavailable, defaultMessageFor(unavailable))
            }
        }
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (released || requestCode != SHIZUKU_REQUEST_CODE) return@OnRequestPermissionResultListener
            postWork {
                if (released) return@postWork
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    retry(appContext)
                } else {
                    publishFailure(
                        State.PERMISSION_DENIED,
                        appContext.getString(R.string.vd_status_shizuku_permission_denied),
                    )
                }
            }
        }

    override fun initialize(context: Context) {
        if (released) return
        runWorkOnMain {
            if (released) return@runWorkOnMain
            registerShizukuListeners()
            connectIfNeeded()
        }
    }

    override fun retry(context: Context) {
        if (released) return
        runWorkOnMain {
            if (released) return@runWorkOnMain
            registerShizukuListeners()
            unlinkDeathRecipient()
            compoundService = null
            startConnectLocked()
        }
    }

    override fun requestPermission() {
        if (released) return
        runWorkOnMain {
            if (released) return@runWorkOnMain
            val shizukuAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
            if (shizukuAlive) {
                val granted = runCatching {
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
                }.getOrDefault(false)
                if (granted) {
                    retry(appContext)
                    return@runWorkOnMain
                }
                val deniedOnce = runCatching {
                    Shizuku.shouldShowRequestPermissionRationale()
                }.getOrDefault(false)
                if (deniedOnce) {
                    publishFailure(
                        State.PERMISSION_DENIED,
                        appContext.getString(R.string.vd_status_shizuku_permission_denied),
                    )
                    return@runWorkOnMain
                }
                val requested = runCatching {
                    Shizuku.requestPermission(SHIZUKU_REQUEST_CODE)
                    true
                }.getOrDefault(false)
                if (!requested) {
                    publishFailure(
                        State.SHIZUKU_UNAVAILABLE,
                        appContext.getString(R.string.vd_status_privileged_unavailable),
                    )
                }
            } else {
                retry(appContext)
            }
        }
    }

    override fun getInstance(context: Context, callback: RemoteServiceConnectionCallback) {
        val unavailableSnapshot = synchronized(pendingCallbacksLock) {
            if (released) {
                state to statusMessage
            } else {
                pendingCallbacks.add(callback)
                null
            }
        }
        if (unavailableSnapshot != null) {
            runOnMain {
                callback.onServiceUnavailable(unavailableSnapshot.first, unavailableSnapshot.second)
            }
            return
        }
        runOnMain {
            if (released) {
                drainUnavailable(state, statusMessage)
                return@runOnMain
            }
            val current = compoundService
            if (current != null && current.asBinder().isBinderAlive) {
                val removed = synchronized(pendingCallbacksLock) {
                    pendingCallbacks.remove(callback)
                }
                if (removed) {
                    callback.onServiceConnected(current)
                }
                return@runOnMain
            }
            if (state != State.CONNECTING) {
                connectIfNeeded()
            }
        }
    }

    override fun getState(): State = state

    override fun getStatusMessage(): String = statusMessage

    override fun addStateListener(listener: StateListener?) {
        if (listener == null || released) return
        runWorkOnMain {
            if (released) return@runWorkOnMain
            stateListeners.add(listener)
            listener.onStateChanged(state)
        }
    }

    override fun removeStateListener(listener: StateListener?) {
        if (listener == null) return
        runOnMain {
            stateListeners.remove(listener)
        }
    }

    fun release() {
        val terminalState: State
        val terminalMessage: String
        synchronized(pendingCallbacksLock) {
            if (released) return
            val shouldFallbackUnavailable = state == State.CONNECTED || state == State.CONNECTING
            terminalState = if (shouldFallbackUnavailable) State.SHIZUKU_UNAVAILABLE else state
            terminalMessage = if (shouldFallbackUnavailable) {
                defaultMessageFor(terminalState)
            } else {
                statusMessage
            }
            state = terminalState
            statusMessage = terminalMessage
            released = true
        }
        connectionGeneration.incrementAndGet()
        cancelTimeout()
        mainHandler.removeCallbacksAndMessages(workToken)
        worker.shutdownNow()
        RemoteServiceHelper.releaseVirtualDesktopClient(desktopClientToken)
        runOnMain {
            cancelTimeout()
            mainHandler.removeCallbacksAndMessages(workToken)
            unlinkDeathRecipient()
            compoundService = null
            if (shizukuListenersRegistered) {
                runCatching { Shizuku.removeBinderReceivedListener(binderReceivedListener) }
                runCatching { Shizuku.removeBinderDeadListener(binderDeadListener) }
                runCatching { Shizuku.removeRequestPermissionResultListener(permissionResultListener) }
                shizukuListenersRegistered = false
            }
            stateListeners.clear()
            drainUnavailable(terminalState, terminalMessage)
        }
    }

    private fun connectIfNeeded() {
        if (released) return
        val current = compoundService
        if (current != null && current.asBinder().isBinderAlive) {
            setState(State.CONNECTED, appContext.getString(R.string.vd_status_connected))
            if (released) return
            drainConnected(current)
            return
        }
        if (connectionGeneration.get() == 0L || state != State.CONNECTING) {
            startConnectLocked()
        }
    }

    private fun startConnectLocked() {
        if (released) return
        val gen = connectionGeneration.incrementAndGet()
        cancelTimeout()
        setState(State.CONNECTING, appContext.getString(R.string.vd_status_connecting))
        if (released || gen != connectionGeneration.get()) return
        scheduleTimeout(gen)

        val fastPathReady = RemoteServiceHelper.hasLiveShellService() ||
            RemoteServiceHelper.isSystemApp(appContext) ||
            Shell.getCachedShell() != null
        if (fastPathReady) {
            resolveServiceOnWorker(gen)
        } else {
            // Probe root availability before selecting root vs Shizuku fallback.
            Shell.getShell {
                if (released || gen != connectionGeneration.get()) return@getShell
                resolveServiceOnWorker(gen)
            }
        }
    }

    private fun resolveServiceOnWorker(gen: Long) {
        if (released || gen != connectionGeneration.get()) return
        RemoteServiceHelper.getInstanceForVirtualDesktop(appContext, desktopClientToken) { xtRemote ->
            if (released || gen != connectionGeneration.get()) return@getInstanceForVirtualDesktop
            if (xtRemote == null) {
                postWork {
                    if (released || gen != connectionGeneration.get()) return@postWork
                    val nextState = classifyUnavailableState()
                    publishFailure(nextState, defaultMessageFor(nextState))
                }
                return@getInstanceForVirtualDesktop
            }
            try {
                worker.execute {
                    if (released || gen != connectionGeneration.get()) return@execute
                    val resolved = runCatching {
                        val binder = xtRemote.compoundService ?: return@runCatching null
                        if (!binder.isBinderAlive) return@runCatching null
                        binder to IRemoteService.Stub.asInterface(binder)
                    }.onFailure {
                        if (!released && gen == connectionGeneration.get()) {
                            XtLogger.error(TAG, "Failed to obtain Compound binder from XtMapper service", it)
                        }
                    }.getOrNull()

                    if (released || gen != connectionGeneration.get()) return@execute
                    postWork {
                        if (released || gen != connectionGeneration.get()) return@postWork
                        if (resolved == null || resolved.second == null) {
                            RemoteServiceHelper.releaseVirtualDesktopClient(desktopClientToken)
                            val nextState = classifyUnavailableState()
                            publishFailure(
                                if (nextState == State.SHIZUKU_UNAVAILABLE) State.ERROR else nextState,
                                appContext.getString(R.string.vd_status_connection_error),
                            )
                            return@postWork
                        }
                        val (binder, iface) = resolved
                        attachService(binder, iface)
                    }
                }
            } catch (e: RejectedExecutionException) {
                if (!released && gen == connectionGeneration.get()) {
                    RemoteServiceHelper.releaseVirtualDesktopClient(desktopClientToken)
                    XtLogger.error(TAG, "Failed to queue Compound binder resolution", e)
                }
            }
        }
    }

    private fun attachService(binder: IBinder, iface: IRemoteService) {
        if (released) return
        cancelTimeout()
        unlinkDeathRecipient()
        val recipient = IBinder.DeathRecipient {
            if (released) return@DeathRecipient
            postWork {
                if (released || compoundBinder !== binder) return@postWork
                unlinkDeathRecipient()
                compoundService = null
                RemoteServiceHelper.releaseVirtualDesktopClient(desktopClientToken)
                val nextState = classifyUnavailableState()
                publishFailure(nextState, defaultMessageFor(nextState))
            }
        }
        val linked = runCatching {
            binder.linkToDeath(recipient, 0)
            true
        }.getOrDefault(false)
        if (!linked || !binder.isBinderAlive) {
            RemoteServiceHelper.releaseVirtualDesktopClient(desktopClientToken)
            publishFailure(State.ERROR, appContext.getString(R.string.vd_status_connection_error))
            return
        }
        compoundBinder = binder
        deathRecipient = recipient
        compoundService = iface
        setState(State.CONNECTED, appContext.getString(R.string.vd_status_connected))
        if (released) return
        drainConnected(iface)
    }

    private fun unlinkDeathRecipient() {
        val binder = compoundBinder
        val recipient = deathRecipient
        compoundBinder = null
        deathRecipient = null
        if (binder != null && recipient != null) {
            runCatching { binder.unlinkToDeath(recipient, 0) }
        }
    }

    private fun publishFailure(nextState: State, message: String) {
        if (released) return
        cancelTimeout()
        setState(nextState, message)
        if (released) return
        drainUnavailable(nextState, message)
    }

    private fun setState(nextState: State, message: String) {
        synchronized(pendingCallbacksLock) {
            if (released) return
            state = nextState
            statusMessage = message
        }
        for (listener in stateListeners.toList()) {
            if (released) return
            listener.onStateChanged(nextState)
        }
    }

    private fun drainConnected(service: IRemoteService) {
        val callbacks = synchronized(pendingCallbacksLock) {
            if (pendingCallbacks.isEmpty()) return
            ArrayList(pendingCallbacks).also { pendingCallbacks.clear() }
        }
        callbacks.forEach {
            if (released) {
                it.onServiceUnavailable(state, statusMessage)
            } else {
                it.onServiceConnected(service)
            }
        }
    }

    private fun drainUnavailable(nextState: State, message: String) {
        val callbacks = synchronized(pendingCallbacksLock) {
            if (pendingCallbacks.isEmpty()) return
            ArrayList(pendingCallbacks).also { pendingCallbacks.clear() }
        }
        callbacks.forEach { it.onServiceUnavailable(nextState, message) }
    }

    private fun classifyUnavailableState(): State {
        val shizukuAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!shizukuAlive) return State.SHIZUKU_UNAVAILABLE
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (granted) return State.ERROR
        val rationale = runCatching {
            Shizuku.shouldShowRequestPermissionRationale()
        }.getOrDefault(false)
        return if (rationale) State.PERMISSION_DENIED else State.PERMISSION_REQUIRED
    }

    private fun defaultMessageFor(targetState: State): String = when (targetState) {
        State.CONNECTING -> appContext.getString(R.string.vd_status_connecting)
        State.CONNECTED -> appContext.getString(R.string.vd_status_connected)
        State.PERMISSION_REQUIRED -> appContext.getString(R.string.vd_status_shizuku_permission_required)
        State.PERMISSION_DENIED -> appContext.getString(R.string.vd_status_shizuku_permission_denied)
        State.ERROR -> appContext.getString(R.string.vd_status_connection_error)
        State.SHIZUKU_UNAVAILABLE -> appContext.getString(R.string.vd_status_privileged_unavailable)
    }

    private fun registerShizukuListeners() {
        if (released || shizukuListenersRegistered) return
        shizukuListenersRegistered = true
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
    }

    private fun cancelTimeout() {
        val pending = activeTimeoutRunnable ?: return
        activeTimeoutRunnable = null
        mainHandler.removeCallbacks(pending)
    }

    private fun scheduleTimeout(gen: Long) {
        if (released || gen != connectionGeneration.get()) return
        cancelTimeout()
        val runnable = Runnable {
            if (released || state != State.CONNECTING || gen != connectionGeneration.get()) return@Runnable
            if (!connectionGeneration.compareAndSet(gen, gen + 1)) return@Runnable
            activeTimeoutRunnable = null
            RemoteServiceHelper.releaseVirtualDesktopClient(desktopClientToken)
            val timeoutState = classifyUnavailableState()
            val message = defaultMessageFor(timeoutState)
            publishFailure(timeoutState, message)
        }
        activeTimeoutRunnable = runnable
        val message = Message.obtain(mainHandler, runnable).apply { obj = workToken }
        mainHandler.sendMessageDelayed(message, CONNECTION_TIMEOUT_MS)
    }

    private fun postWork(block: () -> Unit) {
        if (released) return
        val message = Message.obtain(mainHandler, block).apply { obj = workToken }
        mainHandler.sendMessage(message)
    }

    private fun runWorkOnMain(block: () -> Unit) {
        if (released) return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            postWork(block)
        }
    }

    private inline fun runOnMain(crossinline block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { block() }
        }
    }

    companion object {
        private const val TAG = "xtmapper-vd-service"
        private const val SHIZUKU_REQUEST_CODE = 4702
        private const val CONNECTION_TIMEOUT_MS = 15_000L
    }
}
