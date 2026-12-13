package xtr.keymapper.server;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Pure-Java ContentProvider broker running inside the test package process so cross-process
 * UID 0 / UID 2000 helpers and the instrumented app process can exchange Binder instances and events.
 */
public final class ShellAuthBridgeProvider extends ContentProvider {

    public static final String METHOD_OPEN_SESSION = "openSession";
    public static final String METHOD_CLOSE_SESSION = "closeSession";
    public static final String METHOD_POLL_STATE = "pollState";
    public static final String METHOD_AWAIT_SESSION = "awaitSession";
    public static final String METHOD_REGISTER_DAEMON = "registerDaemon";
    public static final String METHOD_REPORT_EVENT = "reportEvent";

    public static final String EXTRA_EXPECTED_UID = "expectedUid";
    public static final String EXTRA_READY = "ready";
    public static final String EXTRA_DAEMON_READY = "daemonReady";
    public static final String EXTRA_DAEMON = "daemon";
    public static final String EXTRA_AUTH_CLIENT_CALLS = "authClientCalls";
    public static final String EXTRA_VERSION_READ_CALLS = "versionReadCalls";
    public static final String EXTRA_ACTIVITY_LAUNCHED = "activityLaunched";
    public static final String EXTRA_ACTIVITY_LAUNCH_RESULT = "activityLaunchResult";
    public static final String EXTRA_EVENT = "event";
    public static final String EXTRA_RESULT = "result";
    public static final String EXTRA_MESSAGE = "message";

    public static final String EVENT_AUTH_CLIENT_CALLED = "auth_client_called";
    public static final String EVENT_VERSION_READ = "version_read";
    public static final String EVENT_ACTIVITY_LAUNCHED = "activity_launched";
    public static final String EVENT_ERROR = "error";

    private static final int ROOT_UID = 0;
    private static final int SHELL_UID = 2000;

    private static final class SessionState {
        final int expectedUid;
        final AtomicBoolean daemonReady = new AtomicBoolean(false);
        final AtomicReference<IBinder> daemon = new AtomicReference<>();
        final AtomicInteger authClientCalls = new AtomicInteger(0);
        final AtomicInteger versionReadCalls = new AtomicInteger(0);
        final AtomicBoolean activityLaunched = new AtomicBoolean(false);
        final AtomicReference<Integer> activityLaunchResult = new AtomicReference<>();
        final AtomicReference<String> error = new AtomicReference<>();

        SessionState(int expectedUid) {
            this.expectedUid = expectedUid;
        }
    }

    private final ConcurrentHashMap<String, SessionState> sessions = new ConcurrentHashMap<>();

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (arg == null || arg.isEmpty()) {
            throw new IllegalArgumentException("Missing test session token");
        }
        int callingUid = Binder.getCallingUid();

        switch (method) {
            case METHOD_OPEN_SESSION: {
                enforceTestControllerCaller(callingUid);
                int expectedUid = extras != null ? extras.getInt(EXTRA_EXPECTED_UID, -1) : -1;
                if (expectedUid != ROOT_UID && expectedUid != SHELL_UID) {
                    throw new IllegalArgumentException("Invalid expected UID: " + expectedUid);
                }
                if (sessions.putIfAbsent(arg, new SessionState(expectedUid)) != null) {
                    throw new IllegalStateException("Duplicate session token: " + arg);
                }
                return Bundle.EMPTY;
            }
            case METHOD_CLOSE_SESSION: {
                enforceTestControllerCaller(callingUid);
                sessions.remove(arg);
                return Bundle.EMPTY;
            }
            case METHOD_POLL_STATE: {
                enforceTestControllerCaller(callingUid);
                SessionState session = requireSession(arg);
                Bundle state = new Bundle();
                state.putBoolean(EXTRA_DAEMON_READY, session.daemonReady.get());
                state.putBinder(EXTRA_DAEMON, session.daemon.get());
                state.putInt(EXTRA_AUTH_CLIENT_CALLS, session.authClientCalls.get());
                state.putInt(EXTRA_VERSION_READ_CALLS, session.versionReadCalls.get());
                state.putBoolean(EXTRA_ACTIVITY_LAUNCHED, session.activityLaunched.get());
                Integer launchResult = session.activityLaunchResult.get();
                if (launchResult != null) {
                    state.putInt(EXTRA_ACTIVITY_LAUNCH_RESULT, launchResult);
                }
                String err = session.error.get();
                if (err != null) {
                    state.putString(EXTRA_MESSAGE, err);
                }
                return state;
            }
            case METHOD_AWAIT_SESSION: {
                enforcePrivilegedHelperUid(callingUid);
                SessionState session = sessions.get(arg);
                Bundle reply = new Bundle();
                if (session == null) {
                    reply.putBoolean(EXTRA_READY, false);
                    return reply;
                }
                enforceSessionUid(callingUid, session);
                reply.putBoolean(EXTRA_READY, true);
                return reply;
            }
            case METHOD_REGISTER_DAEMON: {
                SessionState session = requireSession(arg);
                enforceSessionUid(callingUid, session);
                session.daemon.set(extras != null ? extras.getBinder(EXTRA_DAEMON) : null);
                session.daemonReady.set(true);
                return Bundle.EMPTY;
            }
            case METHOD_REPORT_EVENT: {
                SessionState session = requireSession(arg);
                enforceSessionUid(callingUid, session);
                String event = extras != null ? extras.getString(EXTRA_EVENT) : null;
                if (EVENT_AUTH_CLIENT_CALLED.equals(event)) {
                    session.authClientCalls.incrementAndGet();
                } else if (EVENT_VERSION_READ.equals(event)) {
                    session.versionReadCalls.incrementAndGet();
                } else if (EVENT_ACTIVITY_LAUNCHED.equals(event)) {
                    int result = extras.getInt(EXTRA_RESULT, Integer.MIN_VALUE);
                    session.activityLaunchResult.set(result);
                    session.activityLaunched.set(true);
                } else if (EVENT_ERROR.equals(event)) {
                    String msg = extras.getString(EXTRA_MESSAGE);
                    session.error.compareAndSet(null, msg != null ? msg : "Unknown helper error");
                    session.daemonReady.set(true);
                    session.activityLaunched.set(true);
                } else {
                    throw new IllegalArgumentException("Unknown bridge event: " + event);
                }
                return Bundle.EMPTY;
            }
            default:
                throw new IllegalArgumentException("Unknown bridge method: " + method);
        }
    }

    private SessionState requireSession(String token) {
        SessionState session = sessions.get(token);
        if (session == null) {
            throw new IllegalArgumentException("Unknown test session token: " + token);
        }
        return session;
    }

    private void enforceTestControllerCaller(int callingUid) {
        Context context = getContext();
        if (context == null) {
            throw new IllegalStateException("ContentProvider context unavailable");
        }
        if (callingUid == Process.myUid()) {
            return;
        }
        int sigCheck = context.getPackageManager().checkSignatures(Process.myUid(), callingUid);
        if (sigCheck != PackageManager.SIGNATURE_MATCH) {
            throw new SecurityException("Unauthorized bridge controller UID " + callingUid);
        }
    }

    private static void enforcePrivilegedHelperUid(int callingUid) {
        if (callingUid != ROOT_UID && callingUid != SHELL_UID) {
            throw new SecurityException("Unexpected helper caller UID " + callingUid);
        }
    }

    private static void enforceSessionUid(int callingUid, SessionState session) {
        if (callingUid != session.expectedUid) {
            throw new SecurityException(
                "Unexpected bridge caller UID " + callingUid + "; expected " + session.expectedUid
            );
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
