package xtr.keymapper.server

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.AttributionSource
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import org.lsposed.hiddenapibypass.HiddenApiBypass
import xtr.keymapper.ActivityObserver
import xtr.keymapper.IRemoteService
import xtr.keymapper.IRemoteServiceCallback
import xtr.keymapper.IShellAuthenticationCallback
import xtr.keymapper.OnKeyEventListener
import xtr.keymapper.activity.MainActivity
import xtr.keymapper.keymap.KeymapConfig
import xtr.keymapper.keymap.KeymapProfile
import java.io.Closeable
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

open class BaseFakeRemoteService : IRemoteService.Stub() {
    private val active = AtomicBoolean(false)

    override fun destroy() {}

    override fun startServer(
        profile: KeymapProfile?,
        keymapConfig: KeymapConfig?,
        cb: IRemoteServiceCallback?,
        screenWidth: Int,
        screenHeight: Int,
        displayId: Int,
        activationReason: Int,
    ) {
        active.set(true)
    }

    override fun stopServer() {
        active.set(false)
    }

    override fun registerOnKeyEventListener(l: OnKeyEventListener?) {}

    override fun unregisterOnKeyEventListener(l: OnKeyEventListener?) {}

    override fun registerActivityObserver(callback: ActivityObserver?) {}

    override fun unregisterActivityObserver(callback: ActivityObserver?) {}

    override fun resumeMouse() {}

    override fun pauseMouse() {}

    override fun reloadKeymap() {}

    override fun isActive(): Boolean = active.get()

    override fun authenticateShellClient(callback: IShellAuthenticationCallback, challenge: Long) {
        callback.onShellServiceAuthenticated(challenge)
    }

    override fun getVersion(): Int = RemoteService.PROTOCOL_VERSION

    override fun grantOverlayPermission(): Boolean = false

    override fun isNativeWaylandBackend(): Boolean = false

    override fun isNativeWaylandCaptureEnabled(): Boolean = false

    override fun getCompoundService(): IBinder? = null

    override fun stopInputServer() {
        active.set(false)
    }
}

/**
 * Helper process invoked via app_process under UID 0 (pre-started via adb root) or UID 2000
 * (shell) to deliver real cross-process Binder callbacks and activity launches with kernel-verified UIDs.
 */
object ShellAuthScenario {
    const val MODE_DAEMON = "daemon"
    const val MODE_LAUNCH_MAIN = "launch_main"
    private const val DEFAULT_WAIT_TIMEOUT_MS = 60_000L

    @JvmStatic
    @Suppress("DEPRECATION")
    fun main(args: Array<String>) {
        if (Looper.myLooper() == null) {
            Looper.prepareMainLooper()
        }
        val authority = args[0]
        val sessionToken = args[1]
        val expectedUid = args[2].toInt()
        val mode = args[3]
        val targetPackage = args.getOrNull(4).orEmpty()
        val shareIdentity = args.getOrNull(5)?.toBooleanStrictOrNull() ?: true
        val waitTimeoutMs = args.getOrNull(6)?.toLongOrNull() ?: DEFAULT_WAIT_TIMEOUT_MS

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            HiddenApiBypass.addHiddenApiExemptions("")
        }

        val bridge = ExternalBridgeClient(authority, sessionToken, expectedUid)
        try {
            check(Process.myUid() == expectedUid) {
                "Expected UID $expectedUid, got ${Process.myUid()}"
            }

            bridge.awaitSessionReady(waitTimeoutMs)

            val doneLatch = CountDownLatch(1)
            val daemon = object : BaseFakeRemoteService() {
                override fun authenticateShellClient(
                    callback: IShellAuthenticationCallback,
                    challenge: Long,
                ) {
                    bridge.reportEvent(ShellAuthBridgeProvider.EVENT_AUTH_CLIENT_CALLED)
                    super.authenticateShellClient(callback, challenge)
                }

                override fun getVersion(): Int {
                    bridge.reportEvent(ShellAuthBridgeProvider.EVENT_VERSION_READ)
                    return super.getVersion()
                }

                override fun destroy() {
                    doneLatch.countDown()
                }
            }

            bridge.call(
                ShellAuthBridgeProvider.METHOD_REGISTER_DAEMON,
                Bundle().apply { putBinder(ShellAuthBridgeProvider.EXTRA_DAEMON, daemon.asBinder()) },
            )

            if (mode == MODE_LAUNCH_MAIN) {
                val result = startActivityAsShell(
                    Intent(Intent.ACTION_MAIN).apply {
                        component = ComponentName(targetPackage, MainActivity::class.java.name)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        putExtra("data", MainActivity.SHELL_INIT)
                        putExtra(MainActivity.WAYDROID_SHELL_SERVICE, false)
                        putExtras(Bundle().apply {
                            putBinder(MainActivity.SHELL_SERVICE_BINDER, daemon.asBinder())
                        })
                    },
                    shareIdentity,
                )
                bridge.call(
                    ShellAuthBridgeProvider.METHOD_REPORT_EVENT,
                    Bundle().apply {
                        putString(
                            ShellAuthBridgeProvider.EXTRA_EVENT,
                            ShellAuthBridgeProvider.EVENT_ACTIVITY_LAUNCHED,
                        )
                        putInt(ShellAuthBridgeProvider.EXTRA_RESULT, result ?: 0)
                    },
                )
            }

            doneLatch.await(30, TimeUnit.SECONDS)
            bridge.close()
            exitProcess(0)
        } catch (t: Throwable) {
            Log.e("ShellAuthScenario", "Helper failed for uid=$expectedUid mode=$mode", t)
            t.printStackTrace()
            runCatching {
                bridge.call(
                    ShellAuthBridgeProvider.METHOD_REPORT_EVENT,
                    Bundle().apply {
                        putString(ShellAuthBridgeProvider.EXTRA_EVENT, ShellAuthBridgeProvider.EVENT_ERROR)
                        putString(ShellAuthBridgeProvider.EXTRA_MESSAGE, t.stackTraceToString())
                    },
                )
            }
            runCatching { bridge.close() }
            exitProcess(1)
        }
    }

    /** Calls the test ContentProvider through ActivityManager external provider API (valid from app_process). */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private class ExternalBridgeClient(
        private val authority: String,
        private val sessionToken: String,
        expectedUid: Int,
    ) : Closeable {
        private val activityManager = ActivityManager::class.java.getMethod("getService").invoke(null)
        private val userId = runCatching {
            ActivityManager::class.java.getMethod("getCurrentUser").invoke(null) as Int
        }.getOrElse { Process.myUid() / 100000 }
        private val token = Binder()
        private val callingPackage = when (expectedUid) {
            ShellServiceAuthenticator.ROOT_UID -> "root"
            ShellServiceAuthenticator.SHELL_UID -> "com.android.shell"
            else -> null
        }
        private var cachedProvider: Any? = null

        fun awaitSessionReady(timeoutMs: Long) {
            val deadline = SystemClock.elapsedRealtime() + timeoutMs
            var lastError: Throwable? = null
            while (SystemClock.elapsedRealtime() < deadline) {
                try {
                    val reply = call(ShellAuthBridgeProvider.METHOD_AWAIT_SESSION, null)
                    if (reply?.getBoolean(ShellAuthBridgeProvider.EXTRA_READY, false) == true) {
                        return
                    }
                } catch (t: Throwable) {
                    val unwrapped = (t as? InvocationTargetException)?.targetException ?: t
                    if (unwrapped is SecurityException) {
                        throw unwrapped
                    }
                    lastError = unwrapped
                    releaseProvider()
                }
                SystemClock.sleep(50)
            }
            error("Timed out waiting for test bridge session $sessionToken (lastError=${lastError?.stackTraceToString()})")
        }

        fun reportEvent(event: String) {
            call(
                ShellAuthBridgeProvider.METHOD_REPORT_EVENT,
                Bundle().apply { putString(ShellAuthBridgeProvider.EXTRA_EVENT, event) },
            )
        }

        fun call(method: String, extras: Bundle?): Bundle? {
            val provider = acquireProvider()
                ?: error("Test bridge provider not available: $authority")
            return invokeProviderCall(provider, method, extras)
        }

        private fun acquireProvider(): Any? {
            cachedProvider?.let { return it }
            val getExternal = activityManager.javaClass.getMethod(
                "getContentProviderExternal",
                String::class.java,
                Int::class.javaPrimitiveType,
                IBinder::class.java,
                String::class.java,
            )
            val holder = getExternal.invoke(activityManager, authority, userId, token, "*xtmapper_test*")
                ?: return null
            val providerField = holder.javaClass.getField("provider")
            val provider = providerField.get(holder) ?: return null
            cachedProvider = provider
            return provider
        }

        private fun invokeProviderCall(provider: Any, method: String, extras: Bundle?): Bundle? {
            val providerClass = provider.javaClass
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val attrMethod = providerClass.methods.firstOrNull { candidate ->
                    candidate.name == "call" &&
                        candidate.parameterCount == 5 &&
                        candidate.parameterTypes[0] == AttributionSource::class.java
                }
                if (attrMethod != null) {
                    val attribution = AttributionSource.Builder(Process.myUid())
                        .setPackageName(callingPackage)
                        .build()
                    return attrMethod.invoke(provider, attribution, authority, method, sessionToken, extras) as? Bundle
                }
            }
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.R) {
                val rMethod = providerClass.methods.firstOrNull { candidate ->
                    candidate.name == "call" && candidate.parameterCount == 6
                }
                if (rMethod != null) {
                    return rMethod.invoke(provider, callingPackage, null, authority, method, sessionToken, extras) as? Bundle
                }
            }
            if (Build.VERSION.SDK_INT == Build.VERSION_CODES.Q) {
                val qMethod = providerClass.methods.firstOrNull { candidate ->
                    candidate.name == "call" &&
                        candidate.parameterCount == 5 &&
                        candidate.parameterTypes[0] == String::class.java
                }
                if (qMethod != null) {
                    return qMethod.invoke(provider, callingPackage, authority, method, sessionToken, extras) as? Bundle
                }
            }
            val legacyMethod = providerClass.methods.firstOrNull { candidate ->
                candidate.name == "call" && candidate.parameterCount == 4
            } ?: error("Unsupported IContentProvider.call signature on API ${Build.VERSION.SDK_INT}")
            return legacyMethod.invoke(provider, callingPackage, method, sessionToken, extras) as? Bundle
        }

        private fun releaseProvider() {
            if (cachedProvider == null) return
            cachedProvider = null
            runCatching {
                val removeAsUser = activityManager.javaClass.methods.firstOrNull {
                    it.name == "removeContentProviderExternalAsUser" && it.parameterCount == 3
                }
                if (removeAsUser != null) {
                    removeAsUser.invoke(activityManager, authority, token, userId)
                } else {
                    activityManager.javaClass.getMethod(
                        "removeContentProviderExternal",
                        String::class.java,
                        IBinder::class.java,
                    ).invoke(activityManager, authority, token)
                }
            }
        }

        override fun close() {
            releaseProvider()
        }
    }

    /** Mirrors RemoteServiceShell.startActivityAsShell so UID 0 and UID 2000 launches use the same path. */
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun startActivityAsShell(intent: Intent, shareIdentity: Boolean): Int? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            HiddenApiBypass.addHiddenApiExemptions("")
        }
        val activityManager = ActivityManager::class.java.getMethod("getService").invoke(null)
        val currentUserId = runCatching {
            ActivityManager::class.java.getMethod("getCurrentUser").invoke(null) as Int
        }.getOrElse { Process.myUid() / 100000 }
        val expectedTypes = listOf(
            "android.app.IApplicationThread",
            String::class.java.name,
            Intent::class.java.name,
            String::class.java.name,
            IBinder::class.java.name,
            String::class.java.name,
            Int::class.javaPrimitiveType!!.name,
            Int::class.javaPrimitiveType!!.name,
            Bundle::class.java.name,
            Int::class.javaPrimitiveType!!.name,
        )
        val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ActivityOptions.makeBasic().setShareIdentityEnabled(shareIdentity).toBundle()
        } else {
            null
        }
        val values = listOf(
            null,
            "com.android.shell",
            intent,
            intent.type,
            null,
            null,
            -1,
            0,
            options,
            currentUserId,
        )

        val method = activityManager.javaClass.methods.firstOrNull { candidate ->
            if (candidate.name != "startActivityAsUser") return@firstOrNull false
            var expectedIndex = 0
            for (parameterType in candidate.parameterTypes) {
                if (expectedIndex < expectedTypes.size && parameterType.name == expectedTypes[expectedIndex]) {
                    expectedIndex++
                }
            }
            expectedIndex == expectedTypes.size
        } ?: error("ActivityManager.startActivityAsUser method not found")

        val args = arrayOfNulls<Any>(method.parameterCount)
        var expectedIndex = 0
        for ((index, parameterType) in method.parameterTypes.withIndex()) {
            if (expectedIndex < expectedTypes.size && parameterType.name == expectedTypes[expectedIndex]) {
                args[index] = values[expectedIndex++]
            } else if (parameterType.isPrimitive) {
                args[index] = when (parameterType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Long.TYPE -> 0L
                    java.lang.Float.TYPE -> 0f
                    java.lang.Double.TYPE -> 0.0
                    Character.TYPE -> '\u0000'
                    java.lang.Byte.TYPE -> 0.toByte()
                    java.lang.Short.TYPE -> 0.toShort()
                    else -> 0
                }
            }
        }

        val result = method.invoke(activityManager, *args) as? Int
        check(result == null || result >= 0) { "ActivityManager failed to start MainActivity: $result" }
        return result
    }
}
