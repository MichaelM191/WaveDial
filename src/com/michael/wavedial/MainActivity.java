package com.michael.wavedial;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.MacAddress;
import android.net.Uri;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSuggestion;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@SuppressLint({"MissingPermission", "SetTextI18n"})
public class MainActivity extends Activity {
    private static final String PREFIX = "DIRECT-WD-";
    private final Handler main = new Handler(Looper.getMainLooper());
    private WifiManager wifi;
    private SharedPreferences prefs;
    private List<ScanResult> scans = new ArrayList<>();
    private final List<Channels.Signal> air = new ArrayList<>();
    private int band, mhz;
    private boolean startAfterPermission, byChannel = true;
    private int filter; // 0 shows every band

    private LinearLayout hotspotPage, networksPage, list;
    private TextView tabHotspot, tabNetworks, b24, b5, b6, readout, detail, start, status, scanNote, scanButton, onAir, sort, byBand[];
    private EditText nameField, passField;
    private SpectrumView spectrum;
    private HorizontalScrollView spectrumScroll;
    private ScrollView page;

    private final BroadcastReceiver scanDone = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { loadScan(); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        wifi = getApplicationContext().getSystemService(WifiManager.class);
        prefs = getSharedPreferences("wavedial", MODE_PRIVATE);
        mhz = prefs.getInt("mhz", 5180);
        band = Channels.band(mhz);
        build();
        registerReceiver(scanDone, new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION));
        if (granted()) scan(); else askPermission();
    }

    @Override protected void onStart() { super.onStart(); HotspotService.onChange = this::render; render(); }
    @Override protected void onStop() { HotspotService.onChange = null; save(); super.onStop(); }
    @Override protected void onDestroy() {
        unregisterReceiver(scanDone);
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    // ---- Layout ----

    private void build() {
        LinearLayout root = Ui.column(this);
        int pad = Ui.dp(this, 20);
        root.setPadding(pad, Ui.dp(this, 16), pad, Ui.dp(this, 32));
        root.setFocusableInTouchMode(true); // stops the keyboard opening by itself
        Ui.add(root, Ui.text(this, "WaveDial", 26, Ui.TEXT), 0);
        tabHotspot = Ui.button(this, "My hotspot", v -> tab(true));
        tabNetworks = Ui.button(this, "Nearby Wi-Fi", v -> tab(false));
        Ui.add(root, Ui.row(this, tabHotspot, tabNetworks), 14);
        hotspotPage = Ui.column(this);
        networksPage = Ui.column(this);
        Ui.add(root, hotspotPage, 24);
        Ui.add(root, networksPage, 24);
        buildHotspot();
        buildNetworks();
        showList();
        page = new ScrollView(this);
        page.setFillViewport(true);
        page.addView(root);
        setContentView(page);
        tab(true);
        pickBand(band, false);
    }

    private void buildHotspot() {
        readout = Ui.text(this, "", 34, Ui.TEXT);
        detail = Ui.text(this, "", 15, Ui.SOFT);
        Ui.add(hotspotPage, readout, 0);
        Ui.add(hotspotPage, detail, 2);

        b24 = Ui.button(this, "2.4 GHz", v -> pickBand(Channels.B24, true));
        b5 = Ui.button(this, "5 GHz", v -> pickBand(Channels.B5, true));
        b6 = Ui.button(this, "6 GHz", v -> toast(Build.VERSION.SDK_INT >= 30 && wifi.is6GHzBandSupported()
                ? "Android doesn't let apps host this kind of hotspot on 6 GHz. You can still join 6 GHz networks."
                : "This phone's Wi-Fi chip doesn't have 6 GHz."));
        b6.setAlpha(.5f);
        Ui.add(hotspotPage, Ui.row(this, b24, b5, b6), 18);

        spectrum = new SpectrumView(this);
        spectrum.setMinimumWidth(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 40));
        spectrum.onPick = f -> { mhz = f; render(); };
        spectrumScroll = new HorizontalScrollView(this);
        spectrumScroll.setBackground(Ui.box(this, Ui.PANEL, 0));
        spectrumScroll.addView(spectrum);
        Ui.add(hotspotPage, spectrumScroll, 12);
        Ui.add(hotspotPage, Ui.text(this, "Taller bars are more crowded. Swipe for more channels.", 14, Ui.SOFT), 6);
        onAir = Ui.text(this, "", 15, Ui.TEXT);
        Ui.add(hotspotPage, onAir, 10);

        TextView quiet = Ui.button(this, "Pick the quietest", v -> quietest());
        TextView exact = Ui.button(this, "Type a frequency", v -> typeFrequency());
        Ui.add(hotspotPage, Ui.row(this, quiet, exact), 12);

        nameField = Ui.field(this, "Name", prefs.getString("name", "Michael"));
        passField = Ui.field(this, "8 characters or more", prefs.getString("pass", randomPass()));
        nameField.setContentDescription("Hotspot name");
        passField.setContentDescription("Hotspot password");
        Ui.add(hotspotPage, Ui.text(this, "Hotspot name (Android adds " + PREFIX + " in front)", 14, Ui.SOFT), 22);
        Ui.add(hotspotPage, nameField, 6);
        Ui.add(hotspotPage, Ui.text(this, "Password", 14, Ui.SOFT), 14);
        Ui.add(hotspotPage, passField, 6);

        start = Ui.button(this, "", v -> toggle());
        start.setMinHeight(Ui.dp(this, 56));
        Ui.add(hotspotPage, start, 22);
        status = Ui.text(this, "", 15, Ui.TEXT);
        status.setTextIsSelectable(true);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        Ui.add(hotspotPage, status, 14);
    }

    private void buildNetworks() {
        Ui.add(networksPage, Ui.text(this, "The big number is the channel each network is on. Tap one to lock your phone to it.", 16, Ui.TEXT), 0);
        byBand = new TextView[4];
        String[] names = {"All", "2.4", "5", "6"};
        int[] bands = {0, Channels.B24, Channels.B5, Channels.B6};
        for (int i = 0; i < 4; i++) {
            final int b = bands[i];
            byBand[i] = Ui.button(this, names[i], v -> { filter = b; showList(); });
            byBand[i].setTag(b);
            byBand[i].setContentDescription(b == 0 ? "All bands" : Channels.bandName(b));
        }
        Ui.add(networksPage, Ui.row(this, byBand), 14);
        sort = Ui.button(this, "", v -> { byChannel = !byChannel; showList(); });
        scanButton = Ui.button(this, "Scan again", v -> scan());
        Ui.add(networksPage, Ui.row(this, sort, scanButton), 8);
        scanNote = Ui.text(this, "", 14, Ui.SOFT);
        Ui.add(networksPage, scanNote, 10);
        list = Ui.column(this);
        Ui.add(networksPage, list, 6);
    }

    private void tab(boolean hotspot) {
        hotspotPage.setVisibility(hotspot ? View.VISIBLE : View.GONE);
        networksPage.setVisibility(hotspot ? View.GONE : View.VISIBLE);
        Ui.paint(tabHotspot, hotspot);
        Ui.paint(tabNetworks, !hotspot);
        hideKeyboard();
    }

    // ---- Channel choice ----

    private void pickBand(int b, boolean reset) {
        band = b;
        if (reset) mhz = Channels.freq(b, Channels.quietest(b, air));
        render();
        scrollToPick();
    }

    private void scrollToPick() {
        spectrumScroll.post(() -> {
            int x = spectrum.selectedX();
            if (x >= 0) spectrumScroll.smoothScrollTo(x - spectrumScroll.getWidth() / 2 + Ui.dp(this, 24), 0);
        });
    }

    private void quietest() {
        if (air.isEmpty()) { toast("No scan yet. Scanning now, then try again."); scan(); return; }
        pickBand(band, true);
        toast("Channel " + Channels.channel(mhz) + " is the quietest near you.");
    }

    private void typeFrequency() {
        EditText e = Ui.field(this, "For example 5220", String.valueOf(mhz));
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.selectAll();
        AlertDialog d = dialog("Frequency in MHz", e, "Use it");
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int f = 0;
            try { f = Integer.parseInt(e.getText().toString().trim()); } catch (NumberFormatException ignored) { }
            int b = Channels.band(f);
            if ((b != Channels.B24 && b != Channels.B5) || Channels.channel(f) < 0) {
                e.setError("Use a channel centre from 2412 to 2472, or 5160 to 5885 in steps of 5");
                return;
            }
            mhz = f;
            pickBand(b, false);
            d.dismiss();
        });
    }

    // ---- Hotspot ----

    private void toggle() {
        hideKeyboard();
        if (HotspotService.state != HotspotService.OFF) {
            startService(new Intent(this, HotspotService.class).setAction(HotspotService.STOP));
            return;
        }
        String n = nameField.getText().toString().trim(), p = passField.getText().toString();
        if (n.isEmpty() || (PREFIX + n).getBytes(StandardCharsets.UTF_8).length > 32) {
            nameField.setError("Use 1 to 22 characters"); nameField.requestFocus(); return;
        }
        if (!p.matches("[\\x20-\\x7e]{8,63}")) {
            passField.setError("Use 8 to 63 normal letters, numbers or symbols"); passField.requestFocus(); return;
        }
        if (!granted()) { startAfterPermission = true; askPermission(); return; }
        if (!wifi.isWifiEnabled()) { turnOnWifi(); return; }
        save();
        startForegroundService(new Intent(this, HotspotService.class).putExtra(HotspotService.NAME, PREFIX + n)
                .putExtra(HotspotService.PASS, p).putExtra(HotspotService.FREQ, mhz));
    }

    private void render() {
        int ch = Channels.channel(mhz);
        readout.setText("Channel " + ch);
        detail.setText(mhz + " MHz on " + Channels.bandName(band)
                + (Channels.radar(mhz) ? "\nShared with weather radar, so your phone will probably refuse it." : ""));
        Ui.paint(b24, band == Channels.B24);
        Ui.paint(b5, band == Channels.B5);
        spectrum.set(band, mhz, air);
        onAir.setText(neighbours());

        int s = HotspotService.state;
        String before = status.getText().toString();
        start.setText(s == HotspotService.OFF ? "Turn on hotspot" : s == HotspotService.STARTING ? "Starting… tap to cancel" : "Turn off hotspot");
        Ui.paint(start, s == HotspotService.OFF);
        nameField.setEnabled(s == HotspotService.OFF);
        passField.setEnabled(s == HotspotService.OFF);
        status.setTextColor(Ui.TEXT);
        if (s == HotspotService.OFF) {
            status.setText(HotspotService.error);
            status.setTextColor(Ui.RED);
        } else if (s == HotspotService.STARTING) {
            status.setText("Asking your phone for " + HotspotService.wantedMhz + " MHz…");
        } else {
            int f = HotspotService.actualMhz;
            String t = "On: " + HotspotService.name + "\nPassword: " + HotspotService.pass
                    + "\nRunning on channel " + Channels.channel(f) + " (" + f + " MHz), " + HotspotService.guests
                    + (HotspotService.guests == 1 ? " device" : " devices") + " connected\n\n" + HotspotService.sharing;
            if (f != HotspotService.wantedMhz) t += "\n\nYour phone chose this channel instead of " + HotspotService.wantedMhz
                    + " MHz. To get the one you picked, disconnect from your current Wi-Fi network (leave Wi-Fi on), then turn the hotspot off and on.";
            else if (mhz != f) t += "\n\nTurn the hotspot off and on to move it to channel " + ch + ".";
            status.setText(t);
        }
        // The message sits under the button, so bring it on screen when it changes.
        if (status.length() > 0 && !before.equals(status.getText().toString()) && hotspotPage.getVisibility() == View.VISIBLE)
            page.post(() -> page.smoothScrollTo(0, page.getChildAt(0).getHeight()));
    }

    // ---- Scanning and joining ----

    private void scan() {
        if (!granted()) { askPermission(); return; }
        if (!wifi.isWifiEnabled()) { scanNote.setText("Wi-Fi is off. Turn it on to see networks."); turnOnWifi(); return; }
        if (!getSystemService(LocationManager.class).isLocationEnabled()) {
            scanNote.setText("Android only shows networks while Location is on. Turn it on, then scan again.");
            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
            return;
        }
        scanNote.setText("Scanning…");
        if (!wifi.startScan()) { loadScan(); scanNote.setText("Android limits scans to 4 every 2 minutes. Showing the last results."); }
    }

    private void loadScan() {
        if (!granted()) return;
        scans = new ArrayList<>(wifi.getScanResults());
        air.clear();
        for (ScanResult r : scans) air.add(signal(r));
        render();
        showList();
    }

    private static Channels.Signal signal(ScanResult r) {
        int width = r.channelWidth == ScanResult.CHANNEL_WIDTH_40MHZ ? 40 : r.channelWidth == ScanResult.CHANNEL_WIDTH_80MHZ ? 80
                : r.channelWidth == ScanResult.CHANNEL_WIDTH_160MHZ ? 160 : r.channelWidth == 5 ? 320 : 20;
        return new Channels.Signal(width > 20 && r.centerFreq0 > 0 ? r.centerFreq0 : r.frequency, width, r.level);
    }

    private void showList() {
        for (TextView t : byBand) Ui.paint(t, (int) t.getTag() == filter);
        sort.setText(byChannel ? "Sorted by channel" : "Sorted by signal");
        String current = granted() ? wifi.getConnectionInfo().getBSSID() : null;
        Collections.sort(scans, (a, b) -> byChannel && a.frequency != b.frequency ? a.frequency - b.frequency : b.level - a.level);
        list.removeAllViews();
        int shown = 0;
        for (ScanResult r : scans) {
            int b = Channels.band(r.frequency);
            if (b == 0 || (filter != 0 && filter != b)) continue;
            shown++;
            boolean mine = r.BSSID.equals(current), hidden = title(r) == HIDDEN;
            TextView ch = Ui.text(this, String.valueOf(Channels.channel(r.frequency)), 26, mine ? Ui.AMBER : Ui.TEXT);
            LinearLayout words = Ui.column(this);
            words.addView(Ui.text(this, title(r), 17, mine ? Ui.AMBER : hidden ? Ui.SOFT : Ui.TEXT));
            words.addView(Ui.text(this, (mine ? "Connected, " : "") + Channels.bandName(b) + ", " + r.frequency + " MHz\n" + strength(r.level), 14, Ui.SOFT));
            LinearLayout item = new LinearLayout(this);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
            item.addView(ch, new LinearLayout.LayoutParams(Ui.dp(this, 64), -2));
            item.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
            item.setContentDescription("Channel " + Channels.channel(r.frequency) + ", " + title(r) + ", " + Channels.bandName(b) + ", " + strength(r.level));
            item.setOnClickListener(v -> { if (hidden) toast("This network hides its name. Join it from Wi-Fi settings."); else join(r); });
            Ui.add(list, item, 0);
            View line = new View(this);
            line.setBackgroundColor(Ui.LINE);
            list.addView(line, new LinearLayout.LayoutParams(-1, 1));
        }
        scanNote.setText(shown == 0 ? "No networks found" + (filter == 0 ? " nearby." : " on this band.") : shown + (shown == 1 ? " network found" : " networks found"));
    }

    private static final String HIDDEN = "Hidden network";

    private static String title(ScanResult r) { return r.SSID == null || r.SSID.isEmpty() ? HIDDEN : r.SSID; }

    /** Names the networks whose signal overlaps the chosen channel. */
    private String neighbours() {
        if (scans.isEmpty()) return "";
        Set<String> names = new LinkedHashSet<>();
        for (ScanResult r : scans)
            if (Channels.crowding(mhz, Collections.singletonList(signal(r))) > 0) names.add(title(r));
        return names.isEmpty() ? "No nearby Wi-Fi is using this channel." : "Also using this channel: " + String.join(", ", names);
    }

    private static String where(int f) { return Channels.bandName(Channels.band(f)) + " channel " + Channels.channel(f) + " (" + f + " MHz)"; }

    private static String strength(int dbm) {
        return (dbm >= -55 ? "excellent" : dbm >= -67 ? "good" : dbm >= -75 ? "fair" : "weak") + " signal (" + dbm + " dBm)";
    }

    private void join(ScanResult r) {
        String caps = r.capabilities;
        boolean wpa3 = caps.contains("SAE") && !caps.contains("PSK"), psk = caps.contains("PSK") || caps.contains("SAE");
        if (!psk && (caps.contains("EAP") || caps.contains("WEP") || caps.contains("OWE"))) {
            toast("This network uses a sign-in type WaveDial can't lock. Join it from Wi-Fi settings.");
            return;
        }
        LinearLayout box = Ui.column(this);
        Ui.add(box, Ui.text(this, where(r.frequency) + "\nAccess point " + r.BSSID, 15, Ui.SOFT), 0);
        EditText pass = Ui.field(this, "Wi-Fi password", "");
        if (psk) Ui.add(box, pass, 14);
        AlertDialog d = dialog(r.SSID, box, "Connect");
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String p = pass.getText().toString();
            if (psk && !p.matches("[\\x20-\\x7e]{8,63}")) { pass.setError("Passwords are 8 to 63 characters"); return; }
            d.dismiss();
            connect(r, !psk ? "open" : wpa3 ? "wpa3" : "wpa2", p);
        });
    }

    private void connect(ScanResult r, String type, String pass) {
        scanNote.setText("Connecting to " + r.SSID + " on " + where(r.frequency) + "…");
        new Thread(() -> {
            boolean root = Shell.hasRoot();
            Shell.Result res = root ? Shell.su("cmd wifi connect-network " + Shell.quote(r.SSID) + " " + type
                    + (type.equals("open") ? "" : " " + Shell.quote(pass)) + " -b " + r.BSSID) : null;
            main.post(() -> {
                if (isDestroyed()) return;
                if (!root) suggest(r, type, pass);
                else if (!res.ok()) scanNote.setText("Android couldn't connect: " + res.out);
                else check(r, 15);
            });
        }).start();
    }

    /** Only claims success once the phone is really on that access point. */
    private void check(ScanResult r, int tries) {
        WifiInfo now = wifi.getConnectionInfo();
        if (r.BSSID.equalsIgnoreCase(now.getBSSID()) && now.getIpAddress() != 0) {
            loadScan();
            scanNote.setText("Connected to " + r.SSID + " on " + where(now.getFrequency()) + ", " + now.getLinkSpeed()
                    + " Mbps. To let your phone roam again, forget this network in Wi-Fi settings and rejoin it.");
        } else if (tries == 0) scanNote.setText("Couldn't join " + r.SSID + " on that channel. Check the password, or move closer.");
        else main.postDelayed(() -> check(r, tries - 1), 1000);
    }

    /** Without root, Android only takes suggestions and makes the final choice itself. */
    private void suggest(ScanResult r, String type, String pass) {
        WifiNetworkSuggestion.Builder b = new WifiNetworkSuggestion.Builder().setSsid(r.SSID).setBssid(MacAddress.fromString(r.BSSID));
        if (type.equals("wpa3")) b.setWpa3Passphrase(pass); else if (type.equals("wpa2")) b.setWpa2Passphrase(pass);
        wifi.removeNetworkSuggestions(new ArrayList<>());
        int code = wifi.addNetworkSuggestions(Collections.singletonList(b.build()));
        scanNote.setText(code == WifiManager.STATUS_NETWORK_SUGGESTIONS_SUCCESS
                ? "Sent to Android. Allow WaveDial's Wi-Fi suggestion if a notification appears. If this network is already saved, forget it in Wi-Fi settings first."
                : "Android didn't accept this network (code " + code + ").");
    }

    // ---- Helpers ----

    private AlertDialog dialog(String title, View content, String ok) {
        LinearLayout wrap = Ui.column(this);
        int p = Ui.dp(this, 22);
        wrap.setPadding(p, Ui.dp(this, 12), p, 0);
        wrap.addView(content, new LinearLayout.LayoutParams(-1, -2));
        return new AlertDialog.Builder(this).setTitle(title).setView(wrap).setPositiveButton(ok, null).setNegativeButton("Cancel", null).show();
    }

    private String[] permissions() {
        return Build.VERSION.SDK_INT >= 33 ? new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
    }

    private boolean granted() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                && (Build.VERSION.SDK_INT < 33 || checkSelfPermission(Manifest.permission.NEARBY_WIFI_DEVICES) == PackageManager.PERMISSION_GRANTED);
    }

    private void askPermission() { requestPermissions(permissions(), 1); }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        if (r.length == 0) return;
        boolean go = startAfterPermission;
        startAfterPermission = false;
        if (granted()) { if (go) toggle(); else scan(); return; }
        new AlertDialog.Builder(this).setTitle("Permission needed")
                .setMessage("Android needs precise Location and Nearby devices allowed before an app can control Wi-Fi. WaveDial doesn't record where you are.")
                .setPositiveButton("Open settings", (d, w) -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)))).setNegativeButton("Not now", null).show();
    }

    private void turnOnWifi() {
        toast("Turn Wi-Fi on, then try again.");
        startActivity(new Intent(Settings.Panel.ACTION_WIFI));
    }

    private void save() {
        prefs.edit().putInt("mhz", mhz).putString("name", nameField.getText().toString()).putString("pass", passField.getText().toString()).apply();
    }

    private static String randomPass() {
        String abc = "abcdefghjkmnpqrstuvwxyz23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 12; i++) s.append(abc.charAt(r.nextInt(abc.length())));
        return s.toString();
    }

    private void hideKeyboard() {
        View v = getCurrentFocus();
        if (v != null) { getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(), 0); v.clearFocus(); }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
