package com.water.carhome;

import android.Manifest;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

public class MainActivity extends Activity {
    private WebView wv;
    private String lastArtKey = null;   // only re-send album art when the track changes
    private static final String RELEASES_API =
        "https://api.github.com/repos/coolgamer101coolgamer-ai/car-home/releases/latest";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        wv = new WebView(this);
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUserAgentString(s.getUserAgentString() + " CarHomeApp");
        wv.addJavascriptInterface(new Bridge(), "Native");
        wv.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return open(r.getUrl().toString());
            }
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
                recreate();
                return true;
            }
        });
        setContentView(wv);
        immersive();
        wv.loadUrl("file:///android_asset/index.html");
        ensureLocation();
    }

    private void immersive() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) immersive(); }

    @Override public void onBackPressed() {
        if (wv != null) wv.evaluateJavascript("window.__onBack && window.__onBack()", null);
    }

    private void toast(final String m) {
        if (wv != null) wv.post(new Runnable() { public void run() {
            wv.evaluateJavascript("window.__toast&&window.__toast('" + m.replace("'", " ") + "')", null);
        }});
    }

    // ---- GPS trip tracking ----
    private void ensureLocation() {
        try {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startLocation();
            else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION}, 7);
        } catch (Exception e) {}
    }
    @Override public void onRequestPermissionsResult(int rc, String[] p, int[] res) {
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) startLocation();
    }
    private void startLocation() {
        try {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) return;
            LocationListener ll = new LocationListener() {
                public void onLocationChanged(Location loc) {
                    final float sp = loc.hasSpeed() ? loc.getSpeed() : -1f;
                    final float acc = loc.hasAccuracy() ? loc.getAccuracy() : 999f;
                    final double lat = loc.getLatitude(), lon = loc.getLongitude();
                    final long tm = loc.getTime();
                    if (wv != null) wv.post(new Runnable() { public void run() {
                        wv.evaluateJavascript("window.__loc&&window.__loc(" + sp + "," + acc + "," + lat + "," + lon + "," + tm + ")", null);
                    }});
                }
                public void onStatusChanged(String pr, int st, Bundle ex) {}
                public void onProviderEnabled(String pr) {}
                public void onProviderDisabled(String pr) {}
            };
            try { lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, ll); } catch (Exception e) {}
            try { lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000, 0, ll); } catch (Exception e) {}
        } catch (Exception e) {}
    }

    // ---- in-app auto-update: fetch latest release APK, download, launch installer ----
    private void doUpdate() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(RELEASES_API).openConnection();
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setConnectTimeout(12000); c.setReadTimeout(12000);
            BufferedReader br = new BufferedReader(new InputStreamReader(c.getInputStream()));
            StringBuilder sb = new StringBuilder(); String ln;
            while ((ln = br.readLine()) != null) sb.append(ln);
            br.close();
            JSONObject rel = new JSONObject(sb.toString());
            JSONArray assets = rel.getJSONArray("assets");
            String url = null;
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                if (a.getString("name").endsWith(".apk")) { url = a.getString("browser_download_url"); break; }
            }
            if (url == null) { toast("No update file found"); return; }

            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            req.setTitle("Car Home update");
            req.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, "CarHome-latest.apk");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            final long id = dm.enqueue(req);
            toast("Downloading update\u2026");

            BroadcastReceiver rcv = new BroadcastReceiver() {
                public void onReceive(Context ctx, Intent it) {
                    long did = it.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                    if (did != id) return;
                    try { unregisterReceiver(this); } catch (Exception e) {}
                    try {
                        DownloadManager dm2 = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                        Uri uri = dm2.getUriForDownloadedFile(id);
                        if (uri == null) { toast("Update download failed"); return; }
                        Intent inst = new Intent(Intent.ACTION_VIEW);
                        inst.setDataAndType(uri, "application/vnd.android.package-archive");
                        inst.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(inst);
                    } catch (Exception e) { toast("Couldn't open installer"); }
                }
            };
            IntentFilter flt = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(rcv, flt, Context.RECEIVER_EXPORTED);
            else registerReceiver(rcv, flt);
        } catch (Exception e) {
            toast("Update check failed");
        }
    }

    // ---- media session helpers (drive the now-playing card) ----
    private boolean notifAccess() {
        try {
            String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
            return flat != null && flat.contains(getPackageName());
        } catch (Exception e) { return false; }
    }
    private MediaController pickController() {
        try {
            MediaSessionManager msm = (MediaSessionManager) getSystemService(MEDIA_SESSION_SERVICE);
            if (msm == null) return null;
            ComponentName cn = new ComponentName(this, CHNotifListener.class);
            List<MediaController> list = msm.getActiveSessions(cn);
            if (list == null || list.isEmpty()) return null;
            MediaController any = null;
            for (MediaController c : list) {
                if (any == null) any = c;
                PlaybackState ps = c.getPlaybackState();
                if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) return c;
            }
            return any;
        } catch (Exception e) { return null; }
    }
    private String bmpB64(Bitmap src, int max) {
        try {
            int w = src.getWidth(), h = src.getHeight();
            float sc = Math.min(1f, (float) max / Math.max(w, h));
            Bitmap b = sc < 1f ? Bitmap.createScaledBitmap(src, Math.round(w * sc), Math.round(h * sc), true) : src;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
            return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) { return null; }
    }

    private boolean open(String url) {
        if (url.startsWith("file:")) return false;
        try {
            Intent i = url.startsWith("intent:")
                ? Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                : new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            try {
                Intent i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                String fb = i.getStringExtra("browser_fallback_url");
                if (fb != null) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(fb)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e2) {}
        }
        return true;
    }

    class Bridge {
        @JavascriptInterface public void update() {
            new Thread(new Runnable() { public void run() { doUpdate(); } }).start();
        }
        @JavascriptInterface public void launch(String pkg) {
            try {
                Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
                if (i != null) { i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); }
            } catch (Exception e) {}
        }
        @JavascriptInterface public void openIntent(String action) {
            try { startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception e) {}
        }
        // ---- now-playing bridge ----
        @JavascriptInterface public boolean mediaAccess() { return notifAccess(); }
        @JavascriptInterface public void openMediaAccess() {
            try { startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception e) {}
        }
        @JavascriptInterface public String media() {
            try {
                if (!notifAccess()) return "";
                MediaController c = pickController();
                if (c == null) return "";
                MediaMetadata m = c.getMetadata();
                PlaybackState ps = c.getPlaybackState();
                String title = m != null ? m.getString(MediaMetadata.METADATA_KEY_TITLE) : null;
                String artist = m != null ? m.getString(MediaMetadata.METADATA_KEY_ARTIST) : null;
                if (artist == null && m != null) artist = m.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
                if (title == null && artist == null) return "";
                JSONObject o = new JSONObject();
                o.put("t", title != null ? title : "");
                o.put("a", artist != null ? artist : "");
                o.put("playing", ps != null && ps.getState() == PlaybackState.STATE_PLAYING);
                String key = (title != null ? title : "") + "\u0001" + (artist != null ? artist : "");
                o.put("tk", key);
                // only fetch + marshal album art when the track actually changes
                if (!key.equals(lastArtKey)) {
                    lastArtKey = key;
                    Bitmap art = null;
                    if (m != null) {
                        art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                        if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
                        if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                    }
                    if (art != null) { String b = bmpB64(art, 160); if (b != null) o.put("art", b); }
                }
                return o.toString();
            } catch (Exception e) { return ""; }
        }
        @JavascriptInterface public void mediaCmd(String cmd) {
            try {
                MediaController c = pickController();
                if (c == null) return;
                MediaController.TransportControls tc = c.getTransportControls();
                if ("next".equals(cmd)) tc.skipToNext();
                else if ("prev".equals(cmd)) tc.skipToPrevious();
                else {
                    PlaybackState ps = c.getPlaybackState();
                    if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) tc.pause(); else tc.play();
                }
            } catch (Exception e) {}
        }
        @JavascriptInterface public String listApps() {
            JSONArray arr = new JSONArray();
            try {
                PackageManager pm = getPackageManager();
                Intent main = new Intent(Intent.ACTION_MAIN, null);
                main.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> apps = pm.queryIntentActivities(main, 0);
                List<JSONObject> list = new ArrayList<JSONObject>();
                String self = getPackageName();
                for (ResolveInfo ri : apps) {
                    try {
                        String pkg = ri.activityInfo.packageName;
                        if (pkg.equals(self)) continue;
                        JSONObject o = new JSONObject();
                        o.put("n", ri.loadLabel(pm).toString());
                        o.put("pkg", pkg);
                        o.put("icon", iconB64(ri.loadIcon(pm)));
                        list.add(o);
                    } catch (Exception ex) {}
                }
                Collections.sort(list, new Comparator<JSONObject>() {
                    public int compare(JSONObject a, JSONObject b) {
                        return a.optString("n").compareToIgnoreCase(b.optString("n"));
                    }
                });
                for (JSONObject o : list) arr.put(o);
            } catch (Exception e) {}
            return arr.toString();
        }
        private String iconB64(Drawable d) {
            try {
                int sz = 96;
                Bitmap bmp = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(bmp);
                d.setBounds(0, 0, sz, sz);
                d.draw(c);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
                return "data:image/png;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
            } catch (Exception e) { return ""; }
        }
    }
}
