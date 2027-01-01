package com.argogps.app;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int LOCATION_PERMISSION_REQUEST = 20;
    private static final int NOTIFICATION_PERMISSION_REQUEST = 21;
    private static final int GOLD = Color.rgb(255, 201, 74);
    private static final int BLUE = Color.rgb(84, 186, 255);
    private static final int MUTED = Color.rgb(156, 171, 192);
    private static final int PANEL = Color.rgb(14, 25, 44);
    private final Handler handler = new Handler();
    private LinearLayout root;
    private FrameLayout content;
    private TextView statusView;
    private TextView distanceView;
    private TextView fareView;
    private TextView durationView;
    private TextView averageView;
    private TextView shareCodeView;
    private Button tripButton;
    private LinearLayout friendsContainer;
    private WebView mapView;
    private JSONArray routeToShow;
    private long lastRouteDrawAt;
    private String screen = "home";
    private String pendingMode;
    private final List<JSONObject> friendDocs = new ArrayList<>();
    private boolean loadingFriends;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if ("trip".equals(screen)) updateTripMetrics();
            if ("share".equals(screen) && !loadingFriends) refreshFriends();
            handler.postDelayed(this, "share".equals(screen) ? 8_000 : 1_000);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        AppState.getOrCreateShareCode(this);
        buildShell();
        showScreen("home");
        if (AppState.prefs(this).getBoolean(AppState.TRACKING, false) && hasLocationPermission()) {
            startTrackingService();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.post(refresh);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (mapView != null) {
            if (mapView.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) mapView.getParent()).removeView(mapView);
            }
            mapView.destroy();
            mapView = null;
        }
        super.onDestroy();
    }

    private void buildShell() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.rgb(7, 13, 27));
        root.setPadding(dp(18), dp(12), dp(18), dp(8));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, dp(12));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.argo_logo);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        top.addView(logo, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setPadding(dp(10), 0, 0, 0);
        titleCol.addView(text("Argo GPS", 20, Color.WHITE, true));
        statusView = text("", 11, MUTED, false);
        titleCol.addView(statusView);
        top.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1));
        Button settings = smallButton("⚙", () -> showScreen("settings"));
        top.addView(settings);
        root.addView(top);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout navigation = new LinearLayout(this);
        navigation.setGravity(Gravity.CENTER);
        navigation.setPadding(0, dp(8), 0, dp(2));
        addNavButton(navigation, "⌂\nBeranda", "home");
        addNavButton(navigation, "◷\nRiwayat", "history");
        addNavButton(navigation, "⌁\nSharelok", "share");
        root.addView(navigation);
        setContentView(root);
    }

    private void addNavButton(LinearLayout row, String label, String destination) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(11);
        button.setTextColor(GOLD);
        button.setAllCaps(false);
        button.setBackgroundColor(Color.TRANSPARENT);
        button.setOnClickListener(v -> showScreen(destination));
        row.addView(button, new LinearLayout.LayoutParams(0, dp(48), 1));
    }

    private void showScreen(String destination) {
        screen = destination;
        if (mapView != null) {
            if (mapView.getParent() instanceof android.view.ViewGroup) {
                ((android.view.ViewGroup) mapView.getParent()).removeView(mapView);
            }
            mapView.destroy();
            mapView = null;
        }
        content.removeAllViews();
        switch (destination) {
            case "trip": renderTrip(); break;
            case "route": renderSavedRoute(); break;
            case "share": renderShare(); break;
            case "history": renderHistory(); break;
            case "settings": renderSettings(); break;
            default: renderHome();
        }
        if ("share".equals(destination)) refreshFriends();
        renderStatus();
    }

    private ScrollView screenBody() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(5), 0, dp(14));
        scroll.addView(body);
        return scroll;
    }

    private LinearLayout bodyOf(ScrollView scroll) {
        return (LinearLayout) scroll.getChildAt(0);
    }

    private void renderHome() {
        LinearLayout body = bodyOf(screenBody());
        body.addView(text("Perjalanan Anda, lebih mudah", 12, GOLD, true));
        body.addView(text("Argo digital siap menemani.", 25, Color.WHITE, true), spaced(0, 3, 0, 15));

        LinearLayout tariff = card();
        tariff.addView(text("Tarif perjalanan", 12, MUTED, false));
        tariff.addView(text(AppState.money(AppState.prefs(this).getLong(AppState.BASE_FARE, 10_000))
                + " + " + AppState.money(AppState.prefs(this).getLong(AppState.PER_KM, 3_000)) + "/km",
                18, GOLD, true));
        body.addView(tariff, spaced(0, 0, 0, 12));

        body.addView(text("MULAI PERJALANAN", 11, GOLD, true), spaced(2, 6, 0, 8));
        body.addView(actionButton("🚕  Hitung Argo Jarak", "Mulai penghitungan GPS dan tarif otomatis", GOLD,
                () -> beginTracking("trip")), spaced(0, 0, 0, 10));
        body.addView(actionButton("⌁  Sharelok", "Bagikan lokasi langsung dan cari teman", BLUE,
                () -> showScreen("share")), spaced(0, 0, 0, 16));

        JSONArray history = readArray(AppState.HISTORY);
        long total = 0;
        for (int i = 0; i < history.length(); i++) total += history.optJSONObject(i) == null
                ? 0 : history.optJSONObject(i).optLong("fare", 0);
        LinearLayout stats = card();
        stats.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout trips = new LinearLayout(this);
        trips.setOrientation(LinearLayout.VERTICAL);
        trips.addView(text("TOTAL PERJALANAN", 10, MUTED, true));
        trips.addView(text(history.length() + " Trip", 18, Color.WHITE, true));
        LinearLayout earnings = new LinearLayout(this);
        earnings.setOrientation(LinearLayout.VERTICAL);
        earnings.addView(text("AKUMULASI ARGO", 10, MUTED, true));
        earnings.addView(text(AppState.money(total), 18, GOLD, true));
        stats.addView(trips, new LinearLayout.LayoutParams(0, -2, 1));
        stats.addView(earnings, new LinearLayout.LayoutParams(0, -2, 1));
        body.addView(stats);
    }

    private void renderTrip() {
        LinearLayout body = bodyOf(screenBody());
        boolean tracking = isTracking();
        body.addView(text(tracking ? "PERJALANAN BERLANGSUNG" : "SIAP MEMULAI", 11, GOLD, true));
        body.addView(text("Hitung Argo Jarak", 24, Color.WHITE, true), spaced(0, 3, 0, 14));
        LinearLayout metrics = card();
        metrics.addView(text("JARAK", 10, MUTED, true));
        distanceView = text("0,00 km", 30, Color.WHITE, true);
        metrics.addView(distanceView);
        fareView = text(AppState.money(AppState.fare(this, 0)), 23, GOLD, true);
        metrics.addView(fareView, spaced(0, 2, 0, 8));
        durationView = text("Durasi: 00:00", 14, MUTED, true);
        metrics.addView(durationView);
        averageView = text("Rata-rata: 0 km/j", 14, MUTED, false);
        metrics.addView(averageView, spaced(0, 4, 0, 0));
        body.addView(metrics, spaced(0, 0, 0, 14));
        mapView = new WebView(this);
        mapView.getSettings().setJavaScriptEnabled(true);
        mapView.setBackgroundColor(Color.rgb(22, 45, 57));
        mapView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                updateRoutePolyline(readArray(AppState.ROUTE_POINTS));
            }
        });
        body.addView(mapView, new LinearLayout.LayoutParams(-1, dp(260)));
        mapView.loadDataWithBaseURL("https://unpkg.com/", mapHtml(), "text/html", "UTF-8", null);
        tripButton = actionButton(tracking ? "Selesaikan Perjalanan" : "Mulai Perjalanan",
                tracking ? "Simpan hasil ke Riwayat" : "GPS akan tetap aktif saat layar mati",
                tracking ? Color.rgb(241, 67, 78) : GOLD,
                () -> { if (isTracking()) finishTrip(); else beginTracking("trip"); });
        body.addView(tripButton);
        updateTripMetrics();
    }

    private void updateTripMetrics() {
        if (!"trip".equals(screen) || distanceView == null) return;
        android.content.SharedPreferences prefs = AppState.prefs(this);
        double distanceKm = prefs.getFloat(AppState.DISTANCE_METERS, 0) / 1000.0;
        long started = prefs.getLong(AppState.STARTED_AT, System.currentTimeMillis());
        long seconds = isTracking() ? Math.max(0, (System.currentTimeMillis() - started) / 1000) : 0;
        distanceView.setText(String.format(Locale.US, "%.2f km", distanceKm).replace('.', ','));
        fareView.setText(AppState.money(AppState.fare(this, distanceKm)));
        durationView.setText("Durasi: " + formatDuration(seconds));
        int speed = seconds > 0 ? (int) Math.round(distanceKm * 3600 / seconds) : 0;
        averageView.setText("Rata-rata: " + speed + " km/j");
        if (tripButton != null) {
            tripButton.setText(isTracking() ? "Selesaikan Perjalanan" : "Mulai Perjalanan");
        }
        if (System.currentTimeMillis() - lastRouteDrawAt >= 5_000) {
            updateRoutePolyline(readArray(AppState.ROUTE_POINTS));
            lastRouteDrawAt = System.currentTimeMillis();
        }
    }

    private void beginTracking(String mode) {
        if (!hasLocationPermission()) {
            pendingMode = mode;
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, LOCATION_PERMISSION_REQUEST);
            return;
        }
        requestNotificationPermission();
        android.content.SharedPreferences prefs = AppState.prefs(this);
        boolean alreadyRunning = prefs.getBoolean(AppState.TRACKING, false);
        String currentMode = prefs.getString(AppState.RUN_MODE, "");
        if (!alreadyRunning || ("trip".equals(mode) && !"trip".equals(currentMode))) {
            prefs.edit()
                    .putFloat(AppState.DISTANCE_METERS, 0)
                    .putLong(AppState.STARTED_AT, System.currentTimeMillis())
                    .putLong(AppState.LAST_LOCATION_AT, 0)
                    .putString(AppState.ROUTE_POINTS, "[]")
                    .putString(AppState.RUN_MODE, mode)
                    .putBoolean(AppState.TRACKING, true)
                    .apply();
        }
        startTrackingService();
        showScreen("trip".equals(mode) ? "trip" : "share");
    }

    private void finishTrip() {
        android.content.SharedPreferences prefs = AppState.prefs(this);
        long started = prefs.getLong(AppState.STARTED_AT, System.currentTimeMillis());
        double distanceKm = prefs.getFloat(AppState.DISTANCE_METERS, 0) / 1000.0;
        JSONObject entry = new JSONObject();
        try {
            entry.put("id", System.currentTimeMillis());
            entry.put("distanceKm", distanceKm);
            entry.put("durationSec", Math.max(0, (System.currentTimeMillis() - started) / 1000));
            entry.put("fare", AppState.fare(this, distanceKm));
            entry.put("startedAt", started);
            entry.put("endedAt", System.currentTimeMillis());
            entry.put("points", readArray(AppState.ROUTE_POINTS));
            JSONArray oldHistory = readArray(AppState.HISTORY);
            JSONArray newHistory = new JSONArray().put(entry);
            for (int i = 0; i < Math.min(oldHistory.length(), 29); i++) {
                newHistory.put(oldHistory.opt(i));
            }
            prefs.edit().putString(AppState.HISTORY, newHistory.toString()).apply();
        } catch (JSONException e) {
            showMessage("Gagal menyimpan riwayat: " + e.getMessage());
            return;
        }
        stopTrackingService();
        routeToShow = null;
        showScreen("home");
        showMessage("Perjalanan disimpan ke Riwayat");
    }

    private void renderShare() {
        LinearLayout body = bodyOf(screenBody());
        body.addView(text("Bagikan lokasi langsung", 23, Color.WHITE, true));
        body.addView(text("Kode Sharelok Anda", 12, MUTED, false), spaced(0, 8, 0, 3));
        LinearLayout codeRow = new LinearLayout(this);
        codeRow.setGravity(Gravity.CENTER_VERTICAL);
        shareCodeView = text(AppState.getOrCreateShareCode(this), 24, GOLD, true);
        codeRow.addView(shareCodeView, new LinearLayout.LayoutParams(0, -2, 1));
        codeRow.addView(smallButton("Salin", this::copyShareCode));
        body.addView(codeRow, spaced(0, 0, 0, 10));
        boolean tracking = isTracking();
        boolean shareOnly = tracking && !"trip".equals(
                AppState.prefs(this).getString(AppState.RUN_MODE, ""));
        String shareAction = !tracking ? "Mulai bagikan lokasi"
                : (shareOnly ? "Hentikan berbagi lokasi" : "Perjalanan argo sedang aktif");
        String shareDescription = !tracking ? "Pelacakan tetap berjalan dengan notifikasi saat layar mati"
                : (shareOnly ? "Hentikan layanan GPS setelah selesai berbagi" : "Selesaikan perjalanan dari layar Argo");
        body.addView(actionButton(shareAction, shareDescription, BLUE, () -> {
                    if (!isTracking()) beginTracking("share");
                    else if (shareOnly) {
                        stopTrackingService();
                        showScreen("share");
                        showMessage("Berbagi lokasi dihentikan");
                    } else showScreen("trip");
                }),
                spaced(0, 0, 0, 10));

        LinearLayout search = new LinearLayout(this);
        EditText codeInput = field("Kode teman 6 digit", 6);
        codeInput.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        search.addView(codeInput, new LinearLayout.LayoutParams(0, dp(52), 1));
        Button join = smallButton("Hubungkan", () -> addFriend(codeInput.getText().toString()));
        LinearLayout.LayoutParams joinParams = new LinearLayout.LayoutParams(-2, dp(52));
        joinParams.leftMargin = dp(7);
        search.addView(join, joinParams);
        body.addView(search, spaced(0, 0, 0, 10));

        mapView = new WebView(this);
        mapView.getSettings().setJavaScriptEnabled(true);
        mapView.setBackgroundColor(Color.rgb(22, 45, 57));
        mapView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                updateMapMarkers();
            }
        });
        body.addView(mapView, new LinearLayout.LayoutParams(-1, dp(240)));
        mapView.loadDataWithBaseURL("https://unpkg.com/",
                mapHtml(), "text/html", "UTF-8", null);
        body.addView(text("TEMAN", 11, GOLD, true), spaced(0, 12, 0, 4));
        friendsContainer = new LinearLayout(this);
        friendsContainer.setOrientation(LinearLayout.VERTICAL);
        body.addView(friendsContainer);
        renderFriendRows(friendsContainer);
    }

    private void renderFriendRows(LinearLayout body) {
        body.removeAllViews();
        JSONArray codes = readArray(AppState.FRIEND_CODES);
        if (codes.length() == 0) {
            body.addView(text("Belum ada teman. Masukkan kode 6 digit untuk menghubungkan.", 13, MUTED, false),
                    spaced(0, 8, 0, 4));
            return;
        }
        for (int i = 0; i < codes.length(); i++) {
            String code = codes.optString(i);
            JSONObject doc = findFriendDoc(code);
            LinearLayout row = card();
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout info = new LinearLayout(this);
            info.setOrientation(LinearLayout.VERTICAL);
            String name = doc == null ? code : doc.optString("name", code);
            info.addView(text(name, 14, Color.WHITE, true));
            long updated = doc == null ? 0 : doc.optLong("updatedAt", 0);
            info.addView(text(updated > 0 ? code + " • " + ago(updated) : code + " • belum aktif",
                    11, MUTED, false));
            row.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            if (doc != null && doc.has("lat") && doc.has("lng")) {
                row.addView(smallButton("Peta", () -> openFriendMap(doc)));
            }
            row.addView(smallButton("×", () -> removeFriend(code)), spaced(dp(4), 0, 0, 0));
            body.addView(row, spaced(0, 0, 0, 7));
        }
    }

    private String mapHtml() {
        return "<!doctype html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<link rel='stylesheet' href='https://unpkg.com/leaflet@1.9.4/dist/leaflet.css'>"
                + "<script src='https://unpkg.com/leaflet@1.9.4/dist/leaflet.js'></script>"
                + "<style>html,body,#map{height:100%;margin:0;background:#162d39}</style></head>"
                + "<body><div id='map'></div><script>"
                + "var map=L.map('map').setView([-6.3360,107.2995],13);"
                + "L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png',"
                + "{maxZoom:19,attribution:'© OpenStreetMap'}).addTo(map);"
                + "var markers=L.layerGroup().addTo(map);"
                + "var routeLine=null;"
                + "function setPoints(p){markers.clearLayers();var b=[];"
                + "p.forEach(function(x){if(Number.isFinite(x.lat)&&Number.isFinite(x.lng)){"
                + "var m=L.marker([x.lat,x.lng]).bindPopup(x.name).addTo(markers);b.push(m.getLatLng());}});"
                + "if(b.length)map.fitBounds(b,{padding:[30,30],maxZoom:16});}"
                + "function setRoute(p){if(routeLine)map.removeLayer(routeLine);"
                + "if(p&&p.length){routeLine=L.polyline(p,{color:'#1687ff',weight:5}).addTo(map);"
                + "map.fitBounds(routeLine.getBounds(),{padding:[24,24],maxZoom:17});}}"
                + "</script></body></html>";
    }

    private void updateRoutePolyline(JSONArray points) {
        if (mapView == null) return;
        mapView.evaluateJavascript("setRoute(" + points + ")", null);
    }

    private void updateMapMarkers() {
        if (mapView == null || !"share".equals(screen)) return;
        JSONArray points = new JSONArray();
        android.content.SharedPreferences prefs = AppState.prefs(this);
        double lat = Double.longBitsToDouble(prefs.getLong(AppState.LAST_LAT,
                Double.doubleToLongBits(Double.NaN)));
        double lng = Double.longBitsToDouble(prefs.getLong(AppState.LAST_LNG,
                Double.doubleToLongBits(Double.NaN)));
        if (Double.isFinite(lat) && Double.isFinite(lng)) {
            JSONObject self = new JSONObject();
            try {
                self.put("lat", lat);
                self.put("lng", lng);
                self.put("name", "Saya");
                points.put(self);
            } catch (JSONException ignored) {}
        }
        for (JSONObject friend : friendDocs) {
            JSONObject point = new JSONObject();
            try {
                point.put("lat", friend.getDouble("lat"));
                point.put("lng", friend.getDouble("lng"));
                point.put("name", friend.optString("name", friend.optString("code", "Teman")));
                points.put(point);
            } catch (JSONException ignored) {}
        }
        mapView.evaluateJavascript("setPoints(" + points + ")", null);
    }

    private void addFriend(String rawCode) {
        String code = rawCode.replaceAll("\\D", "");
        if (!code.matches("\\d{6}")) {
            showMessage("Masukkan kode teman 6 digit");
            return;
        }
        if (code.equals(AppState.getOrCreateShareCode(this))) {
            showMessage("Itu kode Sharelok Anda sendiri");
            return;
        }
        loadingFriends = true;
        showMessage("Mencari kode " + code + "...");
        new Thread(() -> {
            try {
                JSONObject doc = FirebaseClient.getPresence(this, code);
                runOnUiThread(() -> {
                    loadingFriends = false;
                    if (doc == null || !doc.has("lat") || !doc.has("lng")) {
                        showMessage("Kode tidak ditemukan atau belum aktif");
                        return;
                    }
                    JSONArray codes = readArray(AppState.FRIEND_CODES);
                    boolean exists = false;
                    for (int i = 0; i < codes.length(); i++) if (code.equals(codes.optString(i))) exists = true;
                    if (!exists) codes.put(code);
                    AppState.prefs(this).edit().putString(AppState.FRIEND_CODES, codes.toString()).apply();
                    showScreen("share");
                    showMessage("Terhubung dengan " + doc.optString("name", code));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    loadingFriends = false;
                    showMessage("Gagal terhubung ke Firebase: " + e.getMessage());
                });
            }
        }).start();
    }

    private void refreshFriends() {
        if (loadingFriends || !"share".equals(screen)) return;
        JSONArray codes = readArray(AppState.FRIEND_CODES);
        if (codes.length() == 0) {
            friendDocs.clear();
            updateMapMarkers();
            return;
        }
        loadingFriends = true;
        List<String> requested = new ArrayList<>();
        for (int i = 0; i < codes.length(); i++) requested.add(codes.optString(i));
        new Thread(() -> {
            List<JSONObject> found = new ArrayList<>();
            for (String code : requested) {
                try {
                    JSONObject doc = FirebaseClient.getPresence(this, code);
                    if (doc != null && doc.has("lat") && doc.has("lng")) {
                        doc.put("code", code);
                        found.add(doc);
                    }
                } catch (Exception e) {
                    android.util.Log.w("ArgoGPS", "Gagal membaca lokasi teman " + code, e);
                }
            }
            runOnUiThread(() -> {
                loadingFriends = false;
                if (!"share".equals(screen)) return;
                friendDocs.clear();
                friendDocs.addAll(found);
                if (friendsContainer != null) renderFriendRows(friendsContainer);
                updateMapMarkers();
            });
        }).start();
    }

    private JSONObject findFriendDoc(String code) {
        for (JSONObject doc : friendDocs) if (code.equals(doc.optString("code"))) return doc;
        return null;
    }

    private void removeFriend(String code) {
        JSONArray current = readArray(AppState.FRIEND_CODES);
        JSONArray next = new JSONArray();
        for (int i = 0; i < current.length(); i++) {
            String value = current.optString(i);
            if (!code.equals(value)) next.put(value);
        }
        AppState.prefs(this).edit().putString(AppState.FRIEND_CODES, next.toString()).apply();
        friendDocs.removeIf(doc -> code.equals(doc.optString("code")));
        showScreen("share");
    }

    private void openFriendMap(JSONObject friend) {
        double lat = friend.optDouble("lat");
        double lng = friend.optDouble("lng");
        Intent intent = new Intent(Intent.ACTION_VIEW,
                Uri.parse("geo:" + lat + "," + lng + "?q=" + lat + "," + lng));
        if (intent.resolveActivity(getPackageManager()) != null) startActivity(intent);
        else startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("https://www.google.com/maps/search/?api=1&query=" + lat + "," + lng)));
    }

    private void renderHistory() {
        LinearLayout body = bodyOf(screenBody());
        body.addView(text("Riwayat Perjalanan", 23, Color.WHITE, true));
        JSONArray history = readArray(AppState.HISTORY);
        if (history.length() == 0) {
            body.addView(text("Belum ada perjalanan yang tersimpan.", 14, MUTED, false),
                    spaced(0, 14, 0, 0));
            return;
        }
        for (int i = 0; i < history.length(); i++) {
            JSONObject entry = history.optJSONObject(i);
            if (entry == null) continue;
            final int index = i;
            LinearLayout row = card();
            row.addView(text("Hitung Argo Jarak • " + date(entry.optLong("startedAt")),
                    14, Color.WHITE, true));
            row.addView(text(String.format(Locale.US, "%.2f km", entry.optDouble("distanceKm"))
                    .replace('.', ',') + " • " + formatDuration(entry.optLong("durationSec")),
                    12, MUTED, false));
            LinearLayout bottom = new LinearLayout(this);
            bottom.setGravity(Gravity.CENTER_VERTICAL);
            bottom.addView(text(AppState.money(entry.optLong("fare")), 16, GOLD, true),
                    new LinearLayout.LayoutParams(0, -2, 1));
            if (entry.optJSONArray("points") != null && entry.optJSONArray("points").length() > 0) {
                bottom.addView(smallButton("Rute", () -> {
                    routeToShow = entry.optJSONArray("points");
                    showScreen("route");
                }));
            }
            bottom.addView(smallButton("Hapus", () -> deleteHistory(index)));
            row.addView(bottom, spaced(0, 6, 0, 0));
            body.addView(row, spaced(0, 10, 0, 0));
        }
    }

    private void renderSavedRoute() {
        LinearLayout body = bodyOf(screenBody());
        body.addView(text("Rute Perjalanan", 23, Color.WHITE, true));
        body.addView(smallButton("Kembali ke Riwayat", () -> showScreen("history")),
                spaced(0, 8, 0, 10));
        mapView = new WebView(this);
        mapView.getSettings().setJavaScriptEnabled(true);
        mapView.setBackgroundColor(Color.rgb(22, 45, 57));
        mapView.setWebViewClient(new WebViewClient() {
            @Override public void onPageFinished(WebView view, String url) {
                updateRoutePolyline(routeToShow == null ? new JSONArray() : routeToShow);
            }
        });
        body.addView(mapView, new LinearLayout.LayoutParams(-1, dp(420)));
        mapView.loadDataWithBaseURL("https://unpkg.com/", mapHtml(), "text/html", "UTF-8", null);
    }

    private void deleteHistory(int index) {
        JSONArray old = readArray(AppState.HISTORY);
        JSONArray next = new JSONArray();
        for (int i = 0; i < old.length(); i++) if (i != index) next.put(old.opt(i));
        AppState.prefs(this).edit().putString(AppState.HISTORY, next.toString()).apply();
        showScreen("history");
    }

    private void renderSettings() {
        LinearLayout body = bodyOf(screenBody());
        body.addView(text("Pengaturan", 23, Color.WHITE, true));
        EditText name = field("Nama profil", 24);
        name.setText(AppState.prefs(this).getString(AppState.PROFILE_NAME, ""));
        body.addView(text("Nama", 12, MUTED, true), spaced(0, 14, 0, 3));
        body.addView(name);

        EditText base = numberField("Argo dasar (Rupiah)",
                AppState.prefs(this).getLong(AppState.BASE_FARE, 10_000));
        EditText rate = numberField("Harga per kilometer (Rupiah)",
                AppState.prefs(this).getLong(AppState.PER_KM, 3_000));
        body.addView(text("Argo Dasar", 12, MUTED, true), spaced(0, 12, 0, 3));
        body.addView(base);
        body.addView(text("Harga / Km", 12, MUTED, true), spaced(0, 10, 0, 3));
        body.addView(rate);
        body.addView(actionButton("Simpan Pengaturan", "", GOLD, () -> {
            long baseValue = parseMoney(base.getText().toString());
            long rateValue = parseMoney(rate.getText().toString());
            if (baseValue <= 0 || rateValue < 0) {
                showMessage("Masukkan tarif yang valid");
                return;
            }
            AppState.prefs(this).edit()
                    .putString(AppState.PROFILE_NAME, name.getText().toString().trim())
                    .putLong(AppState.BASE_FARE, baseValue)
                    .putLong(AppState.PER_KM, rateValue)
                    .apply();
            showScreen("home");
            showMessage("Pengaturan disimpan");
        }), spaced(0, 16, 0, 0));
        body.addView(text("Kode Sharelok: " + AppState.getOrCreateShareCode(this), 12, MUTED, false),
                spaced(0, 15, 0, 0));
    }

    private void renderStatus() {
        if (statusView == null) return;
        String status = AppState.prefs(this).getString(AppState.LAST_STATUS, "");
        if (isTracking()) {
            statusView.setText(status == null || status.isEmpty() ? "GPS aktif • berbagi lokasi" : status);
            statusView.setTextColor(status != null && status.startsWith("Firebase:") ? Color.RED : Color.rgb(34, 211, 109));
        } else {
            statusView.setText(status == null || status.isEmpty() ? "GPS siap" : status);
            statusView.setTextColor(MUTED);
        }
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},
                    NOTIFICATION_PERMISSION_REQUEST);
        }
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void startTrackingService() {
        Intent intent = new Intent(this, LocationForegroundService.class)
                .setAction(LocationForegroundService.ACTION_START)
                .putExtra(LocationForegroundService.EXTRA_CODE, AppState.getOrCreateShareCode(this));
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent);
        else startService(intent);
    }

    private void stopTrackingService() {
        Intent intent = new Intent(this, LocationForegroundService.class)
                .setAction(LocationForegroundService.ACTION_STOP);
        startService(intent);
        AppState.prefs(this).edit().putBoolean(AppState.TRACKING, false).apply();
    }

    private boolean isTracking() {
        return AppState.prefs(this).getBoolean(AppState.TRACKING, false);
    }

    private JSONArray readArray(String key) {
        try {
            return new JSONArray(AppState.prefs(this).getString(key, "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private void copyShareCode() {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("Kode Sharelok",
                AppState.getOrCreateShareCode(this)));
        showMessage("Kode Sharelok disalin");
    }

    private void showMessage(String message) {
        android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
    }

    private LinearLayout card() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        view.setPadding(dp(14), dp(12), dp(14), dp(12));
        view.setBackgroundColor(PANEL);
        return view;
    }

    private Button actionButton(String title, String subtitle, int color, Runnable action) {
        Button button = new Button(this);
        button.setText(subtitle.isEmpty() ? title : title + "\n" + subtitle);
        button.setTextColor(color == GOLD ? Color.rgb(7, 16, 31) : Color.WHITE);
        button.setTextSize(14);
        button.setTypeface(null, Typeface.BOLD);
        button.setAllCaps(false);
        button.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        button.setPadding(dp(14), dp(4), dp(14), dp(4));
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(color));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private Button smallButton(String title, Runnable action) {
        Button button = new Button(this);
        button.setText(title);
        button.setTextSize(12);
        button.setTextColor(GOLD);
        button.setAllCaps(false);
        button.setMinWidth(dp(48));
        button.setBackgroundTintList(android.content.res.ColorStateList.valueOf(PANEL));
        button.setOnClickListener(v -> action.run());
        return button;
    }

    private EditText field(String hint, int maxLength) {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint(hint);
        input.setHintTextColor(MUTED);
        input.setTextColor(Color.WHITE);
        input.setTextSize(14);
        input.setPadding(dp(12), 0, dp(12), 0);
        input.setBackgroundTintList(android.content.res.ColorStateList.valueOf(MUTED));
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maxLength)});
        return input;
    }

    private EditText numberField(String hint, long value) {
        EditText input = field(hint, 16);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(Long.toString(value));
        return input;
    }

    private long parseMoney(String value) {
        try {
            return Long.parseLong(value.replaceAll("\\D", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private LinearLayout.LayoutParams spaced(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(left, top, right, bottom);
        return params;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, Typeface.BOLD);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String formatDuration(long seconds) {
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private String date(long timestamp) {
        return android.text.format.DateFormat.format("dd MMM yyyy, HH:mm", timestamp).toString();
    }

    private String ago(long timestamp) {
        long seconds = Math.max(0, (System.currentTimeMillis() - timestamp) / 1000);
        if (seconds < 20) return "Live";
        if (seconds < 3600) return (seconds / 60) + " menit lalu";
        if (seconds < 86400) return (seconds / 3600) + " jam lalu";
        return (seconds / 86400) + " hari lalu";
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST) {
            boolean granted = false;
            for (int result : grantResults) if (result == PackageManager.PERMISSION_GRANTED) granted = true;
            if (granted) {
                String mode = pendingMode == null ? "trip" : pendingMode;
                pendingMode = null;
                beginTracking(mode);
            } else {
                AppState.prefs(this).edit().putString(AppState.LAST_STATUS, "Izin lokasi diperlukan").apply();
                renderStatus();
                showMessage("Izinkan akses lokasi untuk menggunakan GPS");
            }
        }
    }
}
