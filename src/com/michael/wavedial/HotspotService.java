package com.michael.wavedial;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pGroup;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.net.InetAddress;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Runs the hotspot and keeps it alive while the app is in the background. */
@SuppressLint("MissingPermission")
public class HotspotService extends Service {
    static final String STOP = "stop", NAME = "name", PASS = "pass", FREQ = "freq";
    static final int OFF = 0, STARTING = 1, ON = 2;
    private static final int PROXY_PORT = 8282;

    // What the screen shows. Only touched on the main thread.
    static int state = OFF, wantedMhz, actualMhz, guests;
    static String name = "", pass = "", error = "", sharing = "";
    static Runnable onChange;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Map<Network, LinkProperties> links = new LinkedHashMap<>();
    private final Map<Network, Boolean> wifi = new LinkedHashMap<>();
    private WifiP2pManager p2p;
    private WifiP2pManager.Channel channel;
    private ConnectivityManager cm;
    private PowerManager.WakeLock wake;
    private String iface, upstream;
    private volatile boolean closed;
    private boolean usedRoot;      // worker thread only
    private Proxy proxy;           // worker thread only

    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { if (state == ON) refresh(); }
    };

    private final ConnectivityManager.NetworkCallback internet = new ConnectivityManager.NetworkCallback() {
        @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities c) {
            main.post(() -> wifi.put(n, c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)));
        }
        @Override public void onLinkPropertiesChanged(Network n, LinkProperties l) {
            main.post(() -> { links.put(n, l); share(); });
        }
        @Override public void onLost(Network n) {
            main.post(() -> { links.remove(n); wifi.remove(n); share(); });
        }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("hotspot", "Hotspot", NotificationManager.IMPORTANCE_LOW));
        p2p = getSystemService(WifiP2pManager.class);
        cm = getSystemService(ConnectivityManager.class);
        wake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "wavedial:hotspot");
        registerReceiver(changes, new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION));
        cm.registerNetworkCallback(new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), internet);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        startForeground(1, notification("Starting…"));
        if (i == null || STOP.equals(i.getAction())) { finish(""); return START_NOT_STICKY; }
        if (state != OFF) return START_NOT_STICKY;
        state = STARTING;
        name = i.getStringExtra(NAME);
        pass = i.getStringExtra(PASS);
        wantedMhz = i.getIntExtra(FREQ, 0);
        actualMhz = guests = 0;
        error = sharing = "";
        changed();
        channel = p2p == null ? null : p2p.initialize(this, Looper.getMainLooper(), null);
        if (channel == null) { finish("This phone doesn't support Wi-Fi Direct, which the hotspot needs."); return START_NOT_STICKY; }
        // Clear any group left over from before, then create ours whether or not there was one.
        p2p.removeGroup(channel, new WifiP2pManager.ActionListener() {
            @Override public void onSuccess() { main.postDelayed(HotspotService.this::create, 1000); }
            @Override public void onFailure(int reason) { create(); }
        });
        return START_NOT_STICKY;
    }

    private void create() {
        if (closed) return;
        try {
            WifiP2pConfig cfg = new WifiP2pConfig.Builder().setNetworkName(name).setPassphrase(pass)
                    .setGroupOperatingFrequency(wantedMhz).build();
            p2p.createGroup(channel, cfg, new WifiP2pManager.ActionListener() {
                @Override public void onSuccess() { await(20); }
                @Override public void onFailure(int r) {
                    finish(r == WifiP2pManager.BUSY ? "Wi-Fi is busy. Turn Wi-Fi off and on, then try again."
                            : r == WifiP2pManager.P2P_UNSUPPORTED ? "Wi-Fi Direct isn't available. Turn Wi-Fi on and try again."
                            : refused());
                }
            });
        } catch (IllegalArgumentException | SecurityException e) {
            finish("Android rejected these settings: " + e.getMessage());
        }
    }

    private static String refused() {
        return "Your phone refused " + wantedMhz + " MHz. Try another channel, or disconnect from your current Wi-Fi network (leave Wi-Fi on) and try again.";
    }

    private void await(int tries) {
        if (closed) return;
        p2p.requestGroupInfo(channel, g -> {
            if (closed) return;
            if (g != null && g.getInterface() != null && g.isGroupOwner()) {
                state = ON;
                iface = g.getInterface();
                wake.acquire();
                show(g);
                share();
            } else if (tries == 0) finish(refused());
            else main.postDelayed(() -> await(tries - 1), 700);
        });
    }

    private void refresh() {
        p2p.requestGroupInfo(channel, g -> {
            if (closed || state != ON) return;
            if (g == null) finish("Android turned the hotspot off."); else show(g);
        });
    }

    private void show(WifiP2pGroup g) {
        name = g.getNetworkName();
        if (g.getPassphrase() != null) pass = g.getPassphrase();
        actualMhz = g.getFrequency();
        guests = g.getClientList().size();
        getSystemService(NotificationManager.class).notify(1, notification(name + " · channel "
                + Channels.channel(actualMhz) + " · " + guests + (guests == 1 ? " device" : " devices")));
        changed();
    }

    /** Points hotspot traffic at whichever connection has internet: Wi-Fi first, then mobile data. */
    private void share() {
        if (state != ON) return;
        String best = null;
        for (Map.Entry<Network, LinkProperties> e : links.entrySet()) {
            String n = e.getValue().getInterfaceName();
            if (n == null || n.equals(iface)) continue;
            if (best == null || Boolean.TRUE.equals(wifi.get(e.getKey()))) best = n;
        }
        if (best == null) { upstream = null; sharing = "Your phone has no internet to share right now."; changed(); return; }
        if (best.equals(upstream)) return;
        upstream = best;
        sharing = "Setting up internet sharing…";
        changed();
        final String up = best, hot = iface;
        p2p.requestConnectionInfo(channel, info -> {
            if (closed || info == null || info.groupOwnerAddress == null) {
                if (!closed) { upstream = null; main.postDelayed(this::share, 1000); }
                return;
            }
            InetAddress ip = info.groupOwnerAddress;
            worker.execute(() -> route(hot, ip, up));
        });
    }

    private void route(String hot, InetAddress ip, String up) {
        if (closed) return;
        String msg;
        if (Shell.hasRoot()) {
            usedRoot = true;
            Shell.Result r = Shell.su(Router.share(hot, ip.getHostAddress(), up));
            if (r.ok()) {
                if (proxy != null) { proxy.stop(); proxy = null; }
                tell("Sharing your phone's internet. Connected devices need no setup.");
                return;
            }
            Shell.su(Router.CLEAN);
            msg = "Automatic sharing failed (" + r.out + "). ";
        } else msg = "No root access, so devices need a proxy. ";
        try {
            if (proxy == null) proxy = new Proxy(ip, PROXY_PORT);
            tell(msg + "In their Wi-Fi settings, set a manual proxy: " + ip.getHostAddress() + ", port " + PROXY_PORT + ".");
        } catch (Exception e) {
            tell(msg + "The proxy couldn't start either: " + e.getMessage());
        }
    }

    private void tell(String s) { main.post(() -> { if (!closed) { sharing = s; changed(); } }); }

    private void finish(String why) {
        if (closed) return;
        closed = true;
        error = why;
        state = OFF;
        guests = 0;
        sharing = "";
        if (channel != null) p2p.removeGroup(channel, null);
        changed();
        stopForeground(true);
        stopSelf();
    }

    @Override public void onDestroy() {
        finish(error);
        unregisterReceiver(changes);
        cm.unregisterNetworkCallback(internet);
        if (wake.isHeld()) wake.release();
        main.removeCallbacksAndMessages(null);
        worker.execute(() -> {
            if (proxy != null) proxy.stop();
            if (usedRoot) Shell.su(Router.CLEAN);
        });
        worker.shutdown();
        super.onDestroy();
    }

    private static void changed() { if (onChange != null) onChange.run(); }

    private Notification notification(String text) {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, HotspotService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "hotspot").setSmallIcon(R.drawable.stat).setContentTitle("WaveDial hotspot")
                .setContentText(text).setContentIntent(open).setOngoing(true)
                .addAction(new Notification.Action.Builder(null, "Turn off", stop).build()).build();
    }
}
