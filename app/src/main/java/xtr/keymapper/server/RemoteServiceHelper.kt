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
    private var forceSelectedBackend = false

    @Volatile
    private var backendGeneration = 0L

    private val backendLock = Any()
    private val backendSessionId = UUID.randomUUID().toString()

    @Volatile
    private var shellServiceBinder: IBinder? = null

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
            nativeShellServiceReady.value = false
            nativeShellCaptureEnabled.value = false
            service = null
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

    class RemoteServiceConnection(
        private val cb: RootRemoteServiceCallback,
        private val requestGeneration: Long,
        private val requestedShizuku: Boolean,
        private val shizukuArgs: Shizuku.UserServiceArgs?,
        private val enforceModeMatch: Boolean = true,
    ) : ServiceConnection {
        @Volatile
        private var connectedBinder: IBinder? = null
        private val staleBindingReleased = AtomicBoolean(false)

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
                runCatching { RootService.unbind(this) }
                    .onFailure { Log.w("xtmapper-startup", "Failed to unbind a stale root service connection", it) }
            }
        }

        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            Log.i("xtmapper-startup", "onServiceConnected: component=$name alive=${service.isBinderAlive}")
            connectedBinder = service
            if (requestGeneration != backendGeneration ||
                (enforceModeMatch && requestedShizuku != useShizuku)
            ) {
                releaseStaleBinding(service)
                return
            }


            val remote = IRemoteService.Stub.asInterface(service)
            RemoteServiceHelper.service = remote
            forceSelectedBackend = false
            try {
                service.linkToDeath({
                    if (RemoteServiceHelper.service?.asBinder() == service) {
                        RemoteServiceHelper.service = null
                    }
                }, 0)
            } catch (_: RemoteException) {}
            cb.onConnection(remote)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            if (requestGeneration != backendGeneration ||
                (enforceModeMatch && requestedShizuku != useShizuku)
            ) {
                releaseStaleBinding()
                return
            }
            if (service?.asBinder() == connectedBinder) {
                service = null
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
                    if (service?.asBinder() == remoteBinder) service = null
                }
            }, 0)
        } catch (_: RemoteException) {
            if (shellServiceBinder == remoteBinder) {
                shellServiceBinder = null
                nativeShellServiceReady.value = false
                nativeShellCaptureEnabled.value = false
            }
            if (service?.asBinder() == remoteBinder) service = null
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
        if (service == null) {
            val mService = RemoteService(context.applicationContext)
            mService.startedFromShell = true
            service = mService
        }
        forceSelectedBackend = false
        callback?.onConnection(service)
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
        if (!forceBackend && activePointerService != null && activePointerService.asBinder().isBinderAlive) {
            service = activePointerService
            Log.i("xtmapper-startup", "getInstance: using active TouchPointer service")
            callback.onConnection(activePointerService)
            return
        }

        // 2. Check if we are a system app
        if (isSystemApp(context)) {
            getInstanceAsSystemApp(context, callback)
            return
        }

        if (!forceBackend) {
            val existing = service
            if (existing != null && existing.asBinder().isBinderAlive) {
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
        val connection = RemoteServiceConnection(
            callback,
            requestGeneration,
            requestedShizuku,
            shizukuArgs,
        )
        if (requestedShizuku) {
            if (Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                bindShizukuService(shizukuArgs!!, connection)
            } else {
                callback.onConnection(null)
            }
        } else {
            if (Shell.isAppGrantedRoot() != false) {
                val intent = Intent(context, RootRemoteService::class.java)
                RootService.bind(intent, connection)
            } else {
                callback.onConnection(null)
            }
        }
    }

    @JvmStatic
    fun getInstanceForVirtualDesktop(context: Context, callback: RootRemoteServiceCallback) {
        val config = KeymapConfig(context)
        val forceBackend = forceSelectedBackend

        if (hasLiveShellService()) {
            val shell = service
            if (shell != null && shell.asBinder().isBinderAlive) {
                callback.onConnection(shell)
                return
            }
        }

        val activePointerService = TouchPointer.activeInstance?.mService
        if (!forceBackend && activePointerService != null && activePointerService.asBinder().isBinderAlive) {
            service = activePointerService
            callback.onConnection(activePointerService)
            return
        }

        if (isSystemApp(context)) {
            getInstanceAsSystemApp(context, callback)
            return
        }

        if (!forceBackend) {
            val existing = service
            if (existing != null && existing.asBinder().isBinderAlive) {
                callback.onConnection(existing)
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
            callback.onConnection(null)
            return
        }

        val requestGeneration = backendGeneration
        val shizukuArgs = if (chooseShizuku) {
            createShizukuUserServiceArgs(context, requestGeneration)
        } else {
            null
        }
        val connection = RemoteServiceConnection(
            callback,
            requestGeneration,
            chooseShizuku,
            shizukuArgs,
            enforceModeMatch = false,
        )
        if (chooseShizuku) {
            bindShizukuService(shizukuArgs!!, connection)
        } else {
            val intent = Intent(context, RootRemoteService::class.java)
            RootService.bind(intent, connection)
        }
    }
}
