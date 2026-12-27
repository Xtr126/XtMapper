package xtr.keymapper.server

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.RemoteException
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import rikka.shizuku.Shizuku
import xtr.keymapper.BuildConfig
import xtr.keymapper.IRemoteService
import xtr.keymapper.IShellAuthenticationCallback
import xtr.keymapper.TouchPointer
import xtr.keymapper.keymap.KeymapConfig
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

object RemoteServiceHelper {

    @Volatile
    private var service: IRemoteService? = null

    @Volatile
    private var cachedServiceIsShizuku: Boolean? = null

    @Volatile
    private var desktopFallbackService: IRemoteService? = null

    @Volatile
    private var desktopFallbackIsShizuku: Boolean? = null

    @Volatile
    private var forceSelectedBackend = false

    @Volatile
    private var backendGeneration = 0L

    private val backendLock = Any()
    private val backendSessionId = UUID.randomUUID().toString()

    @Volatile
    private var shellServiceBinder: IBinder? = null

    @Volatile
    private var systemAppServiceBinder: IBinder? = null

    private class DesktopClientRecord(
        val requestId: Long,
        var binder: IBinder? = null,
        var service: IRemoteService? = null,
        var isSystemApp: Boolean = false,
    )

    private val desktopClients = HashMap<Any, DesktopClientRecord>()
    private val retiringBinders = HashSet<IBinder>()
    private val activeRootConnections = HashMap<IBinder, RemoteServiceConnection>()
    private var desktopClientRequestId = 0L

    @Volatile
    private var shellServiceAuthenticationPending = false
    private val nativeShellServiceReady = mutableStateOf(false)
    private val nativeShellCaptureEnabled = mutableStateOf(false)

    internal val isWaydroidShellServiceReady: Boolean
        get() = nativeShellServiceReady.value

    internal val isWaydroidShellCaptureEnabled: Boolean
        get() = nativeShellCaptureEnabled.value

    private var shellAuthenticationRequestId = 0L

    private const val SHELL_AUTHENTICATION_TIMEOUT_MILLIS = 2_000L
    private const val SHELL_VERSION_CHECK_TIMEOUT_MILLIS = 2_000L

    @JvmStatic
    @Volatile
    var useShizuku = false

    @JvmStatic
    fun pauseKeymap(context: Context) {
        getInstance(context) { service ->
            try {
                service?.pauseMouse()
            } catch (e: RemoteException) {
                Log.i(RemoteService.TAG, e.message, e)
            }
        }
    }

    @JvmStatic
    fun resumeKeymap(context: Context) {
        getInstance(context) { service ->
            try {
                service?.resumeMouse()
            } catch (e: RemoteException) {
                Log.i(RemoteService.TAG, e.message, e)
            }
        }
    }

    @JvmStatic
    fun reloadKeymap(context: Context) {
        getInstance(context) { service ->
            try {
                service?.reloadKeymap()
            } catch (e: RemoteException) {
                Log.i(RemoteService.TAG, e.message, e)
            }
        }
    }

    @JvmStatic
    fun runIfActive(context: Context, runnable: Runnable) {
        getInstance(context) { service ->
            try {
                if (service != null && service.isActive) runnable.run()
            } catch (_: RemoteException) {
            }
        }
    }

    fun interface RootRemoteServiceCallback {
        fun onConnection(service: IRemoteService?)
    }

    @JvmStatic
    fun prepareForBackendSwitch() {
        val obsoleteWaydroidService = synchronized(backendLock) {
            val obsolete = service?.takeIf { isWaydroidShellServiceReady }
            backendGeneration++
            shellAuthenticationRequestId++
            shellServiceAuthenticationPending = false
            shellServiceBinder = null
            systemAppServiceBinder = null
            nativeShellServiceReady.value = false
            nativeShellCaptureEnabled.value = false
            service = null
            cachedServiceIsShizuku = null
            desktopFallbackService = null
            desktopFallbackIsShizuku = null
            forceSelectedBackend = true
            obsolete
        }
        if (obsoleteWaydroidService != null) {
            Thread({
                runCatching { obsoleteWaydroidService.destroy() }
                    .onFailure { Log.w("xtmapper-startup", "Failed to close the old Waydroid backend", it) }
            }, "xtmapper-waydroid-backend-stop").start()
        }
    }

    /**
     * Root bind/unbind/scheduling seam. libsu 5.3.0 can hand back its cached Binder while that
     * Binder is still retiring, so a rejected root bind is re-issued through this driver.
     */
    interface RootBindDriver {
        fun bind(connection: ServiceConnection)
        fun unbind(connection: ServiceConnection)
        fun postDelayed(delayMillis: Long, task: Runnable)
    }

    private class LibsuRootBindDriver(private val intent: Intent) : RootBindDriver {
        private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

        override fun bind(connection: ServiceConnection) = RootService.bind(intent, connection)

        override fun unbind(connection: ServiceConnection) = RootService.unbind(connection)

        override fun postDelayed(delayMillis: Long, task: Runnable) {
            mainHandler.postDelayed(task, delayMillis)
        }
    }

    internal const val MAX_ROOT_BIND_RETRIES = 5
    internal const val ROOT_BIND_RETRY_DELAY_MILLIS = 200L

    internal fun markBinderRetiringForTest(binder: IBinder, retiring: Boolean) {
        synchronized(backendLock) {
            if (retiring) retiringBinders.add(binder) else retiringBinders.remove(binder)
        }
    }

    internal fun resetRootBindStateForTest() {
        synchronized(backendLock) {
            retiringBinders.clear()
            activeRootConnections.clear()
            service = null
            cachedServiceIsShizuku = null
            desktopFallbackService = null
            desktopFallbackIsShizuku = null
        }
    }

    internal fun backendGenerationForTest(): Long = backendGeneration

    internal data class BackendStateSnapshotForTest(
        val service: IRemoteService?,
        val cachedServiceIsShizuku: Boolean?,
        val desktopFallbackService: IRemoteService?,
        val desktopFallbackIsShizuku: Boolean?,
        val forceSelectedBackend: Boolean,
        val backendGeneration: Long,
        val shellServiceBinder: IBinder?,
        val systemAppServiceBinder: IBinder?,
        val shellServiceAuthenticationPending: Boolean,
        val nativeShellServiceReady: Boolean,
        val nativeShellCaptureEnabled: Boolean,
        val shellAuthenticationRequestId: Long,
        val useShizuku: Boolean,
    )

    internal fun snapshotBackendStateForTest(): BackendStateSnapshotForTest = synchronized(backendLock) {
        BackendStateSnapshotForTest(
            service = service,
            cachedServiceIsShizuku = cachedServiceIsShizuku,
            desktopFallbackService = desktopFallbackService,
            desktopFallbackIsShizuku = desktopFallbackIsShizuku,
            forceSelectedBackend = forceSelectedBackend,
            backendGeneration = backendGeneration,
            shellServiceBinder = shellServiceBinder,
            systemAppServiceBinder = systemAppServiceBinder,
            shellServiceAuthenticationPending = shellServiceAuthenticationPending,
            nativeShellServiceReady = nativeShellServiceReady.value,
            nativeShellCaptureEnabled = nativeShellCaptureEnabled.value,
            shellAuthenticationRequestId = shellAuthenticationRequestId,
            useShizuku = useShizuku,
        )
    }

    internal fun restoreBackendStateForTest(snapshot: BackendStateSnapshotForTest) {
        synchronized(backendLock) {
            service = snapshot.service
            cachedServiceIsShizuku = snapshot.cachedServiceIsShizuku
            desktopFallbackService = snapshot.desktopFallbackService
            desktopFallbackIsShizuku = snapshot.desktopFallbackIsShizuku
            forceSelectedBackend = snapshot.forceSelectedBackend
            backendGeneration = snapshot.backendGeneration
            shellServiceBinder = snapshot.shellServiceBinder
            systemAppServiceBinder = snapshot.systemAppServiceBinder
            shellServiceAuthenticationPending = snapshot.shellServiceAuthenticationPending
            nativeShellServiceReady.value = snapshot.nativeShellServiceReady
            nativeShellCaptureEnabled.value = snapshot.nativeShellCaptureEnabled
            shellAuthenticationRequestId = snapshot.shellAuthenticationRequestId
            useShizuku = snapshot.useShizuku
        }
    }

    class RemoteServiceConnection(
        private val cb: RootRemoteServiceCallback,
        private val requestGeneration: Long,
        private val requestedShizuku: Boolean,
        private val shizukuArgs: Shizuku.UserServiceArgs?,
        private val enforceModeMatch: Boolean = true,
        private val isDesktopFallback: Boolean = false,
        private val rootBindDriver: RootBindDriver? = null,
        private val rootBindAttempt: Int = 0,
    ) : ServiceConnection {
        @Volatile
        private var connectedBinder: IBinder? = null
        private val staleBindingReleased = AtomicBoolean(false)

        private fun isSuperseded(): Boolean = synchronized(backendLock) {
            requestGeneration != backendGeneration ||
                (enforceModeMatch && requestedShizuku != useShizuku)
        }

        /**
         * The root bind returned a retiring Binder. Keep the pending callback and re-issue the
         * bind with backoff; fail with null once retries are exhausted or the request is superseded.
         */
        private fun retryRootBindOrFail() {
            val driver = rootBindDriver
            if (requestedShizuku || driver == null ||
                rootBindAttempt >= MAX_ROOT_BIND_RETRIES || isSuperseded()
            ) {
                cb.onConnection(null)
                return
            }
            val delayMillis = ROOT_BIND_RETRY_DELAY_MILLIS * (rootBindAttempt + 1)
            Log.i("xtmapper-startup", "Root bind returned a retiring Binder; retry ${rootBindAttempt + 1}/$MAX_ROOT_BIND_RETRIES in ${delayMillis}ms")
            driver.postDelayed(delayMillis) {
                if (isSuperseded()) {
                    cb.onConnection(null)
                    return@postDelayed
                }
                val next = RemoteServiceConnection(
                    cb,
                    requestGeneration,
                    requestedShizuku,
                    shizukuArgs,
                    enforceModeMatch,
                    isDesktopFallback,
                    driver,
                    rootBindAttempt + 1,
                )
                try {
                    driver.bind(next)
                } catch (e: Throwable) {
                    Log.w("xtmapper-startup", "Failed to re-issue root bind", e)
                    cb.onConnection(null)
                }
            }
        }

        private fun releaseStaleBinding(staleBinder: IBinder? = connectedBinder) {
            if (!staleBindingReleased.compareAndSet(false, true)) return

            if (requestedShizuku) {
                val args = shizukuArgs ?: return
                // Each backend generation has a distinct Shizuku tag, so this cannot detach
                // a newer generation that uses the same RemoteService component.
                runCatching { Shizuku.unbindUserService(args, this, false) }
                    .onFailure { Log.w("xtmapper-startup", "Failed to unbind a stale Shizuku service connection", it) }
                if (staleBinder?.isBinderAlive == true) {
                    // destroy() is called from the app UID, which RemoteService authenticates.
                    // Shizuku's remove=true targets the whole tagged service record instead.
                    runCatching { IRemoteService.Stub.asInterface(staleBinder)?.destroy() }
                        .onFailure { Log.w("xtmapper-startup", "Failed to stop a stale Shizuku user service", it) }
                }
            } else {
                runCatching { rootBindDriver?.unbind(this) ?: RootService.unbind(this) }
                    .onFailure { Log.w("xtmapper-startup", "Failed to unbind a stale root service connection", it) }
            }
        }

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            Log.i("xtmapper-startup", "onServiceConnected: component=$name alive=${service.isBinderAlive}")
            connectedBinder = service
            val staleOrRetiring = synchronized(backendLock) {
                val retiring = service in retiringBinders
                val stale = requestGeneration != backendGeneration ||
                    (enforceModeMatch && requestedShizuku != useShizuku)
                if (stale || retiring) retiring else null
            }
            if (staleOrRetiring != null) {
                releaseStaleBinding(service)
                if (staleOrRetiring) retryRootBindOrFail()
                return
            }

            val remote = IRemoteService.Stub.asInterface(service)
            val rejectedAsRetiring = synchronized(backendLock) {
                if (service in retiringBinders) {
                    true
                } else {
                    if (isDesktopFallback) {
                        desktopFallbackService = remote
                        desktopFallbackIsShizuku = requestedShizuku
                    } else {
                        RemoteServiceHelper.service = remote
                        cachedServiceIsShizuku = requestedShizuku
                        forceSelectedBackend = false
                    }
                    if (!requestedShizuku) {
                        activeRootConnections[service] = this
                    }
                    false
                }
            }
            if (rejectedAsRetiring) {
                releaseStaleBinding(service)
                retryRootBindOrFail()
                return
            }
            try {
                service.linkToDeath({
                    synchronized(backendLock) {
                        retiringBinders.remove(service)
                        activeRootConnections.remove(service)
                        clearCachedServiceForBinderLocked(service)
                        desktopClients.entries.removeAll { it.value.binder == service }
                    }
                }, 0)
            } catch (_: RemoteException) {
                synchronized(backendLock) {
                    retiringBinders.remove(service)
                    activeRootConnections.remove(service)
                    clearCachedServiceForBinderLocked(service)
                    desktopClients.entries.removeAll { it.value.binder == service }
                }
            }
            cb.onConnection(remote)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            connectedBinder?.let { binder ->
                synchronized(backendLock) {
                    activeRootConnections.remove(binder, this)
                    if (desktopFallbackService?.asBinder() == binder) {
                        desktopFallbackService = null
                        desktopFallbackIsShizuku = null
                    }
                }
            }
            if (requestGeneration != backendGeneration ||
                (enforceModeMatch && requestedShizuku != useShizuku)
            ) {
                releaseStaleBinding()
                return
            }
            if (service?.asBinder() == connectedBinder) {
                synchronized(backendLock) {
                    if (service?.asBinder() == connectedBinder) {
                        service = null
                        cachedServiceIsShizuku = null
                    }
                }
                cb.onConnection(null)
            }
        }
    }

    @JvmStatic
    fun hasLiveShellService(): Boolean {
        if (forceSelectedBackend) return false
        val shellBinder = shellServiceBinder ?: return false
        return shellBinder.isBinderAlive && service?.asBinder() == shellBinder
    }

    internal fun hasLiveShellService(binder: IBinder): Boolean =
        synchronized(backendLock) { shellServiceBinder == binder && hasLiveShellService() }

    @JvmStatic
    fun isShellServiceAuthenticationPending(): Boolean = shellServiceAuthenticationPending

    /** Clear pending state only while the request still owns it. Caller must hold backendLock. */
    private fun clearShellServiceAuthenticationPendingLocked(
        requestId: Long,
        expectedBackendGeneration: Long,
    ) {
        if (shellAuthenticationRequestId != requestId ||
            backendGeneration != expectedBackendGeneration
        ) return

        shellServiceAuthenticationPending = false
    }

    /** Cache a shell Binder only after Android has verified the launching UID. */
    @JvmStatic
    fun setAuthenticatedShellServiceBinder(binder: IBinder, waydroid: Boolean, onVerified: () -> Unit) {
        val (requestId, expectedBackendGeneration) = synchronized(backendLock) {
            if ((!waydroid && forceSelectedBackend) || !binder.isBinderAlive) return
            shellAuthenticationRequestId++
            shellServiceAuthenticationPending = true
            shellAuthenticationRequestId to backendGeneration
        }
        validateShellServiceBinderAsync(binder, requestId, expectedBackendGeneration, waydroid, onVerified)
    }

    /**
     * Authenticate a shell Binder on Android versions that do not expose the activity's
     * launching UID. The callback's Binder caller UID is supplied by the kernel.
     */
    @JvmStatic
    fun authenticateShellServiceBinder(binder: IBinder, waydroid: Boolean, onVerified: () -> Unit) {
        if (!binder.isBinderAlive) return

        val (requestId, expectedBackendGeneration) = synchronized(backendLock) {
            if (!waydroid && forceSelectedBackend) return
            shellAuthenticationRequestId++
            shellServiceAuthenticationPending = true
            shellAuthenticationRequestId to backendGeneration
        }

        val challenge = SecureRandom().nextLong()
        val authenticator = ShellServiceAuthenticator(
            challenge,
            ShellServiceAuthenticator.PRIVILEGED_SHELL_UIDS,
        ) {
            validateShellServiceBinderAsync(binder, requestId, expectedBackendGeneration, waydroid, onVerified)
        }
        val callback = object : IShellAuthenticationCallback.Stub() {
            override fun onShellServiceAuthenticated(challengeResponse: Long) {
                authenticator.authenticate(getCallingUid(), challengeResponse)
            }
        }

        Handler(Looper.getMainLooper()).postDelayed({
            synchronized(backendLock) {
                clearShellServiceAuthenticationPendingLocked(requestId, expectedBackendGeneration)
            }
        }, SHELL_AUTHENTICATION_TIMEOUT_MILLIS)

        Thread({
            try {
                IRemoteService.Stub.asInterface(binder)
                    ?.authenticateShellClient(callback, challenge)
            } catch (e: Exception) {
                Log.w("xtmapper-startup", "Shell service Binder authentication failed", e)
            } finally {
                if (!authenticator.isAuthenticated) {
                    synchronized(backendLock) {
                        clearShellServiceAuthenticationPendingLocked(requestId, expectedBackendGeneration)
                    }
                }
            }
        }, "xtmapper-shell-binder-auth").apply {
            isDaemon = true
            start()
        }
    }

   /**
    * Caches the shell service Binder after verifying that the daemon's protocol version
    * matches the current application build. Mismatched or outdated daemons are rejected.
    */
    private fun validateShellServiceBinderAsync(
        binder: IBinder,
        requestId: Long,
        expectedBackendGeneration: Long,
        waydroid: Boolean,
        onVerified: () -> Unit,
    ) {
        val versionCheckDeadline = SystemClock.uptimeMillis() + SHELL_VERSION_CHECK_TIMEOUT_MILLIS
        Handler(Looper.getMainLooper()).postDelayed({
            synchronized(backendLock) {
                // clear pending state only for the matching request and backend generation; a late version result is rejected before it can be cached
                clearShellServiceAuthenticationPendingLocked(requestId, expectedBackendGeneration)
            }
        }, SHELL_VERSION_CHECK_TIMEOUT_MILLIS)

        Thread({
            val remote = IRemoteService.Stub.asInterface(binder)
            val daemonVersion = try {
                remote.version
            } catch (e: Exception) {
                Log.w("xtmapper-startup", "Failed to query shell daemon version; daemon is likely from an older incompatible build", e)
                -1
            }
            val matchesBackend = daemonVersion == RemoteService.PROTOCOL_VERSION && try {
                remote.isNativeWaylandBackend() == waydroid
            } catch (e: Exception) {
                Log.w("xtmapper-startup", "Unable to verify the shell daemon backend", e)
                false
            }
            val captureEnabled = matchesBackend && waydroid && try {
                remote.isNativeWaylandCaptureEnabled()
            } catch (e: Exception) {
                Log.w("xtmapper-startup", "Unable to verify Waydroid capture availability", e)
                false
            }
            var rejectDaemon = false
            val verified = synchronized(backendLock) {
                if (shellAuthenticationRequestId != requestId ||
                    backendGeneration != expectedBackendGeneration ||
                    (!waydroid && forceSelectedBackend) ||
                    !shellServiceAuthenticationPending
                ) return@synchronized false

                if (SystemClock.uptimeMillis() >= versionCheckDeadline) {
                    clearShellServiceAuthenticationPendingLocked(requestId, expectedBackendGeneration)
                    return@synchronized false
                }

                clearShellServiceAuthenticationPendingLocked(requestId, expectedBackendGeneration)
                if (!binder.isBinderAlive) return@synchronized false
                if (matchesBackend) {
                    forceSelectedBackend = false
                    cacheShellServiceBinderLocked(remote, daemonVersion, waydroid, captureEnabled)
                } else {
                    Log.w(
                        "xtmapper-startup",
                        "Rejected shell daemon: version=$daemonVersion, app=${RemoteService.PROTOCOL_VERSION}, requestedWaydroid=$waydroid"
                    )
                    rejectDaemon = daemonVersion != RemoteService.PROTOCOL_VERSION
                }
                hasLiveShellService() && shellServiceBinder == binder
            }
            if (verified) {
                Handler(Looper.getMainLooper()).post {
                    val stillCurrent = synchronized(backendLock) {
                        shellAuthenticationRequestId == requestId &&
                            backendGeneration == expectedBackendGeneration &&
                            shellServiceBinder == binder && hasLiveShellService()
                    }
                    if (stillCurrent) onVerified()
                }
            }
            if (rejectDaemon) runCatching { remote.destroy() }
        }, "xtmapper-shell-version-check").apply {
            isDaemon = true
            start()
        }
    }

    private fun cacheShellServiceBinderLocked(
        remote: IRemoteService,
        daemonVersion: Int,
        waydroid: Boolean,
        captureEnabled: Boolean,
    ) {
        val remoteBinder = remote.asBinder()
        shellServiceBinder = remoteBinder
        service = remote
        cachedServiceIsShizuku = null
        nativeShellServiceReady.value = waydroid
        nativeShellCaptureEnabled.value = captureEnabled
        try {
            remoteBinder.linkToDeath({
                synchronized(backendLock) {
                    if (shellServiceBinder == remoteBinder) {
                        shellServiceBinder = null
                        nativeShellServiceReady.value = false
                        nativeShellCaptureEnabled.value = false
                    }
                    if (service?.asBinder() == remoteBinder) {
                        service = null
                        cachedServiceIsShizuku = null
                    }
                }
            }, 0)
        } catch (_: RemoteException) {
            if (shellServiceBinder == remoteBinder) {
                shellServiceBinder = null
                nativeShellServiceReady.value = false
                nativeShellCaptureEnabled.value = false
            }
            if (service?.asBinder() == remoteBinder) {
                service = null
                cachedServiceIsShizuku = null
            }
        }
        Log.i("xtmapper-startup", "authenticated shell Binder cached: alive=${remoteBinder.isBinderAlive} version=$daemonVersion")
    }

    private fun createShizukuUserServiceArgs(
        context: Context,
        requestGeneration: Long,
    ): Shizuku.UserServiceArgs =
        Shizuku.UserServiceArgs(ComponentName(context, RemoteService::class.java.name))
            .daemon(false)
            .processNameSuffix("service")
            .tag("xtmapper-$backendSessionId-$requestGeneration")
            .debuggable(BuildConfig.DEBUG)
            .version(RemoteService.PROTOCOL_VERSION)

    private fun bindShizukuService(
        userServiceArgs: Shizuku.UserServiceArgs,
        connection: RemoteServiceConnection,
    ) {
        Shizuku.bindUserService(userServiceArgs, connection)
    }

    @JvmStatic
    fun isSystemApp(context: Context): Boolean {
        return try {
            val packageName = context.packageName
            val pm = context.packageManager
            val ai = pm.getApplicationInfo(packageName, 0)
            (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    private fun getInstanceAsSystemApp(context: Context, callback: RootRemoteServiceCallback?) {
        val systemService = synchronized(backendLock) {
            val existing = service
            val resolved = if (existing != null && existing.asBinder().isBinderAlive) {
                existing
            } else {
                RemoteService(context.applicationContext).also {
                    it.startedFromShell = true
                    service = it
                    cachedServiceIsShizuku = null
                }
            }
            systemAppServiceBinder = resolved.asBinder()
            forceSelectedBackend = false
            resolved
        }
        callback?.onConnection(systemService)
    }

    @JvmStatic
    fun getInstance(context: Context, callback: RootRemoteServiceCallback) {
        val config = KeymapConfig(context)
        useShizuku = config.isShizukuMode
        Log.i("xtmapper-startup", "getInstance: shizuku=$useShizuku cachedPresent=${service != null} cachedAlive=${service?.asBinder()?.isBinderAlive}")

        if (config.isWaydroidMode) {
            callback.onConnection(synchronized(backendLock) {
                service?.takeIf { isWaydroidShellServiceReady && hasLiveShellService() }
            })
            return
        }

        val forceBackend = forceSelectedBackend

        val activePointerService = TouchPointer.activeInstance?.mService
        if (!forceBackend && activePointerService != null) {
            val usable = synchronized(backendLock) {
                val activeBinder = activePointerService.asBinder()
                val isShellOrSystem = activeBinder == shellServiceBinder ||
                    activeBinder == systemAppServiceBinder
                val matchesCache = service?.asBinder() == activeBinder &&
                    shouldReuseCachedServiceForMode(
                        requestedShizuku = useShizuku,
                        cachedServiceIsShizuku = cachedServiceIsShizuku,
                        isShellOrSystemBinder = isShellOrSystem,
                    )
                activeBinder.isBinderAlive && activeBinder !in retiringBinders &&
                    (isShellOrSystem || matchesCache)
            }
            if (usable) {
                Log.i("xtmapper-startup", "getInstance: using active TouchPointer service")
                callback.onConnection(activePointerService)
                return
            }
        }

        // 2. Check if we are a system app
        if (isSystemApp(context)) {
            getInstanceAsSystemApp(context, callback)
            return
        }

        if (!forceBackend) {
            val existing = synchronized(backendLock) {
                val candidate = service
                val candidateBinder = candidate?.asBinder()
                val isShellOrSystem = candidateBinder != null &&
                    (candidateBinder == shellServiceBinder || candidateBinder == systemAppServiceBinder)
                if (candidate != null && candidateBinder != null &&
                    candidateBinder.isBinderAlive &&
                    candidateBinder !in retiringBinders &&
                    shouldReuseCachedServiceForMode(
                        requestedShizuku = useShizuku,
                        cachedServiceIsShizuku = cachedServiceIsShizuku,
                        isShellOrSystemBinder = isShellOrSystem,
                    )
                ) {
                    candidate
                } else {
                    null
                }
            }
            if (existing != null) {
                Log.i("xtmapper-startup", "getInstance: using cached service Binder")
                callback.onConnection(existing)
                return
            }
        }

        Log.i("xtmapper-startup", "getInstance: falling back to ${if (useShizuku) "Shizuku" else "root"} binding")
        val requestGeneration = backendGeneration
        val requestedShizuku = useShizuku
        val shizukuArgs = if (requestedShizuku) {
            createShizukuUserServiceArgs(context, requestGeneration)
        } else {
            null
        }
        val rootIntent = Intent(context, RootRemoteService::class.java)
        val connection = RemoteServiceConnection(
            callback,
            requestGeneration,
            requestedShizuku,
            shizukuArgs,
            rootBindDriver = if (requestedShizuku) null else LibsuRootBindDriver(rootIntent),
        )
        if (requestedShizuku) {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                bindShizukuService(shizukuArgs!!, connection)
            } else {
                callback.onConnection(null)
            }
        } else {
            if (Shell.isAppGrantedRoot() != false) {
                RootService.bind(rootIntent, connection)
            } else {
                callback.onConnection(null)
            }
        }
    }

    private fun clearCachedServiceForBinderLocked(binder: IBinder) {
        if (service?.asBinder() == binder) {
            service = null
            cachedServiceIsShizuku = null
        }
        if (desktopFallbackService?.asBinder() == binder) {
            desktopFallbackService = null
            desktopFallbackIsShizuku = null
        }
    }

    internal fun shouldReuseCachedServiceForMode(
        requestedShizuku: Boolean,
        cachedServiceIsShizuku: Boolean?,
        isShellOrSystemBinder: Boolean,
    ): Boolean = isShellOrSystemBinder || cachedServiceIsShizuku == requestedShizuku

    private fun isBinderRetiring(binder: IBinder): Boolean =
        synchronized(backendLock) { binder in retiringBinders }

    private fun markBinderRetiringLocked(binder: IBinder): RemoteServiceConnection? {
        retiringBinders.add(binder)
        clearCachedServiceForBinderLocked(binder)
        return activeRootConnections.remove(binder)
    }

    @JvmStatic
    fun stopKeymapperServer(target: IRemoteService) {
        val binder = target.asBinder()
        var rootConnToUnbind: RemoteServiceConnection? = null
        val keepDaemonAlive = synchronized(backendLock) {
            if (hasDesktopClientsForBinderLocked(binder)) {
                true
            } else {
                if (shellServiceBinder != binder && systemAppServiceBinder != binder) {
                    rootConnToUnbind = markBinderRetiringLocked(binder)
                }
                false
            }
        }
        if (keepDaemonAlive) {
            target.stopInputServer()
        } else {
            val unbindConn = rootConnToUnbind
            if (unbindConn != null) {
                val doUnbind = { runCatching { RootService.unbind(unbindConn) } }
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    doUnbind()
                } else {
                    Handler(Looper.getMainLooper()).post { doUnbind() }
                }
            }
            try {
                target.stopServer()
            } catch (e: Throwable) {
                synchronized(backendLock) { retiringBinders.remove(binder) }
                throw e
            }
        }
    }

    @JvmStatic
    fun releaseVirtualDesktopClient(clientToken: Any) {
        val idleServiceToStop: IRemoteService? = synchronized(backendLock) {
            val entry = desktopClients.remove(clientToken) ?: return
            val binder = entry.binder ?: return@synchronized null
            val remote = entry.service ?: return@synchronized null
            if (entry.isSystemApp ||
                shellServiceBinder == binder ||
                systemAppServiceBinder == binder ||
                hasDesktopClientsForBinderLocked(binder) ||
                isKeymappingActiveForBinderLocked(binder)
            ) {
                return@synchronized null
            }
            remote
        }
        if (idleServiceToStop != null) {
            stopIdleServiceAsync(idleServiceToStop)
        }
    }

    private fun hasDesktopClientsForBinderLocked(binder: IBinder): Boolean {
        val iterator = desktopClients.entries.iterator()
        var held = false
        while (iterator.hasNext()) {
            val record = iterator.next().value
            val recordBinder = record.binder
            if (recordBinder != null && !recordBinder.isBinderAlive) {
                iterator.remove()
                continue
            }
            if (recordBinder == null || recordBinder == binder) {
                held = true
            }
        }
        return held
    }

    private fun isKeymappingActiveForBinderLocked(binder: IBinder): Boolean {
        val active = TouchPointer.activeInstance ?: return false
        val pointerService = active.mService ?: return true
        val pointerBinder = pointerService.asBinder()
        return pointerBinder == binder && pointerBinder.isBinderAlive
    }

    private fun stopIdleServiceAsync(target: IRemoteService) {
        val binder = target.asBinder()
        val rootConnToUnbind: RemoteServiceConnection? = synchronized(backendLock) {
            val idle = !hasDesktopClientsForBinderLocked(binder) &&
                !isKeymappingActiveForBinderLocked(binder) &&
                shellServiceBinder != binder &&
                systemAppServiceBinder != binder &&
                binder !in retiringBinders
            if (!idle || !binder.isBinderAlive) return
            markBinderRetiringLocked(binder)
        }
        val dispatchStop = {
            Thread({
                try {
                    if (binder.isBinderAlive) {
                        target.stopServer()
                    } else {
                        synchronized(backendLock) { retiringBinders.remove(binder) }
                    }
                } catch (e: Throwable) {
                    synchronized(backendLock) { retiringBinders.remove(binder) }
                    Log.w("xtmapper-startup", "Failed to stop idle remote service after desktop release", e)
                }
            }, "xtmapper-desktop-service-stop").apply {
                isDaemon = true
                start()
            }
        }
        if (rootConnToUnbind != null) {
            // Unbind on the main thread first so libsu drops its cached root service record
            // before stopServer() tears down the process.
            Handler(Looper.getMainLooper()).post {
                runCatching { RootService.unbind(rootConnToUnbind) }
                    .onFailure { Log.w("xtmapper-startup", "Failed to unbind retiring root service", it) }
                dispatchStop()
            }
        } else {
            dispatchStop()
        }
    }

    @JvmStatic
    fun getInstanceForVirtualDesktop(context: Context, callback: RootRemoteServiceCallback) {
        getInstanceForVirtualDesktop(context, null, callback)
    }

    @JvmStatic
    fun getInstanceForVirtualDesktop(
        context: Context,
        clientToken: Any?,
        callback: RootRemoteServiceCallback,
    ) {
        val config = KeymapConfig(context)
        val forceBackend = forceSelectedBackend
        val requestId = if (clientToken != null) {
            synchronized(backendLock) {
                val id = ++desktopClientRequestId
                desktopClients[clientToken] = DesktopClientRecord(requestId = id)
                id
            }
        } else {
            0L
        }

        fun deliver(remote: IRemoteService?, isSystemApp: Boolean = false) {
            if (clientToken == null) {
                callback.onConnection(remote)
                return
            }
            var stopOrphan = false
            synchronized(backendLock) {
                val record = desktopClients[clientToken]
                if (remote == null) {
                    if (record != null && record.requestId == requestId) {
                        desktopClients.remove(clientToken)
                    }
                } else if (record != null && record.requestId == requestId) {
                    record.binder = remote.asBinder()
                    record.service = remote
                    record.isSystemApp = isSystemApp
                } else if (record == null) {
                    stopOrphan = !isSystemApp &&
                        shellServiceBinder != remote.asBinder() &&
                        systemAppServiceBinder != remote.asBinder()
                }
            }
            callback.onConnection(remote)
            if (stopOrphan && remote != null) {
                stopIdleServiceAsync(remote)
            }
        }

        if (hasLiveShellService()) {
            val shell = service
            if (shell != null && shell.asBinder().isBinderAlive) {
                deliver(shell)
                return
            }
        }

        val activePointerService = TouchPointer.activeInstance?.mService
        if (!forceBackend && activePointerService != null &&
            activePointerService.asBinder().isBinderAlive &&
            !isBinderRetiring(activePointerService.asBinder())
        ) {
            deliver(activePointerService)
            return
        }

        if (isSystemApp(context)) {
            getInstanceAsSystemApp(context) { systemService ->
                deliver(systemService, isSystemApp = true)
            }
            return
        }

        if (!forceBackend) {
            val existing = synchronized(backendLock) {
                val primary = service?.takeIf {
                    it.asBinder().isBinderAlive && it.asBinder() !in retiringBinders
                }
                primary ?: desktopFallbackService?.takeIf {
                    it.asBinder().isBinderAlive && it.asBinder() !in retiringBinders
                }
            }
            if (existing != null) {
                deliver(existing)
                return
            }
        }

        val shizukuReady = runCatching {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val rootGranted = Shell.isAppGrantedRoot()
        val chooseShizuku = when {
            config.isShizukuMode -> when {
                shizukuReady -> true
                rootGranted == true -> false
                else -> null
            }
            rootGranted != false -> false
            shizukuReady -> true
            else -> null
        }

        if (chooseShizuku == null) {
            deliver(null)
            return
        }

        val isDesktopFallback = chooseShizuku != config.isShizukuMode
        val requestGeneration = backendGeneration
        val shizukuArgs = if (chooseShizuku) {
            createShizukuUserServiceArgs(context, requestGeneration)
        } else {
            null
        }
        val rootIntent = Intent(context, RootRemoteService::class.java)
        val connection = RemoteServiceConnection(
            { remote -> deliver(remote) },
            requestGeneration,
            chooseShizuku,
            shizukuArgs,
            enforceModeMatch = false,
            isDesktopFallback = isDesktopFallback,
            rootBindDriver = if (chooseShizuku) null else LibsuRootBindDriver(rootIntent),
        )
        if (chooseShizuku) {
            bindShizukuService(shizukuArgs!!, connection)
        } else {
            RootService.bind(rootIntent, connection)
        }
    }
}
