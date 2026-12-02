package com.mlmvpn.powertunnel;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * STAGED: local proxy service only, not a VpnService. This class is not registered in
 * the application. It does not route device traffic, enforce a kill switch, or handle UDP.
 * Foreground start must be user-initiated and requires the appropriate Android permissions.
 */
public final class PowerTunnelProxyService extends Service {
    public static final String START = "com.mma.vpn.powertunnel.START";
    public static final String STOP = "com.mma.vpn.powertunnel.STOP";
    private static final String CHANNEL = "mma_powertunnel_proxy";
    private static final int NOTIFICATION_ID = 9022;

    public enum Phase { OFF, STARTING, RUNNING, STOPPING, FAILED }
    public static final class Snapshot {
        public final Phase phase;
        public final int httpPort;
        public final int socksPort;
        public final String error;
        private Snapshot(Phase phase, int httpPort, int socksPort, String error) {
            this.phase = phase; this.httpPort = httpPort; this.socksPort = socksPort; this.error = error;
        }
    }
    private static final AtomicReference<Snapshot> STATE = new AtomicReference<>(snapshot(Phase.OFF, 0, 0, null));
    private static final Object STATE_LOCK = new Object();
    private static PowerTunnelProxyService owner;
    public static Snapshot currentState() { return STATE.get(); }
    private static Snapshot snapshot(Phase phase, int httpPort, int socksPort, String error) {
        return new Snapshot(phase, httpPort, socksPort, error);
    }

    private final AtomicBoolean stopRequested = new AtomicBoolean(false);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    // Only touched on worker. STOP and destruction signal cancellation from the main thread.
    private PowerTunnelProxy proxy;
    private SocksToHttpBridge bridge;
    private boolean started;

    @Override public void onCreate() {
        super.onCreate();
        synchronized (STATE_LOCK) {
            owner = this;
            STATE.set(snapshot(Phase.OFF, 0, 0, null));
        }
    }

    private boolean publish(Phase phase, int httpPort, int socksPort, String error) {
        synchronized (STATE_LOCK) {
            if (owner != this || (phase == Phase.RUNNING && stopRequested.get())) return false;
            STATE.set(snapshot(phase, httpPort, socksPort, error));
            return true;
        }
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || STOP.equals(intent.getAction())) {
            requestStop();
            return START_NOT_STICKY;
        }
        if (!START.equals(intent.getAction())) { requestStop(); return START_NOT_STICKY; }
        if (started || stopRequested.get()) return START_NOT_STICKY;
        started = true;
        publish(Phase.STARTING, 0, 0, null);
        try {
            startForeground(NOTIFICATION_ID, notification(false));
            worker.execute(this::startOnWorker);
        } catch (RuntimeException e) {
            publish(Phase.FAILED, 0, 0, "foreground_start_failed");
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startOnWorker() {
        boolean failed = false;
        try {
            if (stopRequested.get()) return;
            String httpUser = LocalProxyCredentials.newToken();
            String httpSecret = LocalProxyCredentials.newToken();
            String socksUser = LocalProxyCredentials.newToken();
            String socksSecret = LocalProxyCredentials.newToken();
            proxy = new PowerTunnelProxy();
            int httpPort = proxy.start(new File(getFilesDir(), "powertunnel"), 0, httpUser, httpSecret);
            if (stopRequested.get()) return;
            bridge = new SocksToHttpBridge(0, httpPort, socksUser, socksSecret, httpUser, httpSecret);
            if (stopRequested.get()) return;
            if (!publish(Phase.RUNNING, httpPort, bridge.port(), null)) return;
            main.post(() -> {
                if (!stopRequested.get()) {
                    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                    if (nm != null) nm.notify(NOTIFICATION_ID, notification(true));
                }
            });
            return;
        } catch (Exception | LinkageError e) {
            failed = true;
            if (!stopRequested.get()) publish(Phase.FAILED, 0, 0, "proxy_start_failed");
        } finally {
            if (stopRequested.get() || failed) {
                closeOnWorker();
                main.post(this::stopSelf);
            }
        }
    }

    private void requestStop() {
        if (!stopRequested.compareAndSet(false, true)) return;
        publish(Phase.STOPPING, 0, 0, null);
        try {
            worker.execute(() -> {
                closeOnWorker();
                publish(Phase.OFF, 0, 0, null);
                main.post(this::stopSelf);
            });
        } catch (RejectedExecutionException ignored) {
            stopSelf();
        }
    }

    private void closeOnWorker() {
        SocksToHttpBridge oldBridge = bridge; bridge = null;
        if (oldBridge != null) oldBridge.close();
        PowerTunnelProxy oldProxy = proxy; proxy = null;
        if (oldProxy != null) try { oldProxy.close(); } catch (RuntimeException ignored) {}
    }

    @Override public void onDestroy() {
        stopRequested.set(true);
        try { worker.execute(this::closeOnWorker); } catch (RejectedExecutionException ignored) {}
        worker.shutdown();
        synchronized (STATE_LOCK) {
            if (owner == this) {
                owner = null;
                if (STATE.get().phase != Phase.FAILED) STATE.set(snapshot(Phase.OFF, 0, 0, null));
            }
        }
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        super.onDestroy();
    }

    private Notification notification(boolean running) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "PowerTunnel proxy", NotificationManager.IMPORTANCE_LOW));
        }
        Intent stop = new Intent(this, PowerTunnelProxyService.class).setAction(STOP);
        PendingIntent action = PendingIntent.getService(this, 0, stop,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return builder.setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(running ? "PowerTunnel local proxy active" : "Starting PowerTunnel proxy")
                .setContentText("TCP proxy only; device traffic is not automatically routed")
                .setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Stop", action).build())
                .build();
    }
}
