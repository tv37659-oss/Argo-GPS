package com.argogps.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public final class LocationForegroundService extends Service implements LocationListener {
    static final String ACTION_START = "com.argogps.app.START_TRACKING";
    static final String ACTION_STOP = "com.argogps.app.STOP_TRACKING";
    static final String EXTRA_CODE = "share_code";

    private static final String CHANNEL_ID = "argo_location";
    private static final int NOTIFICATION_ID = 42;
    private static final long SYNC_INTERVAL_MS = 5_000;

    private final ExecutorService databaseExecutor = Executors.newSingleThreadExecutor();
    private final AtomicBoolean syncPending = new AtomicBoolean(false);
    private LocationManager locationManager;
    private String shareCode;
    private long lastSyncAt;

    @Override
    public void onCreate() {
        super.onCreate();
        locationManager = (LocationManager) getSystemService(LOCATION_SERVICE);
        createNotificationChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopTracking();
            return START_NOT_STICKY;
        }

        shareCode = intent == null ? null : intent.getStringExtra(EXTRA_CODE);
        if (shareCode == null || !shareCode.matches("\\d{6}")) {
            shareCode = AppState.getOrCreateShareCode(this);
        }
        AppState.prefs(this).edit().putBoolean(AppState.TRACKING, true).apply();
        startForeground(NOTIFICATION_ID, buildNotification("Mencari lokasi GPS..."));
        requestLocationUpdates();
        return START_STICKY;
    }

    private void requestLocationUpdates() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED
                && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            saveStatus("Izin lokasi belum diberikan");
            stopTracking();
            return;
        }
        try {
            boolean hasFineLocation = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
            if (hasFineLocation && locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 2_000, 0, this);
            }
            if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5_000, 0, this);
            }
        } catch (SecurityException | IllegalArgumentException e) {
            saveStatus("GPS tidak dapat dimulai: " + e.getMessage());
            stopTracking();
        }
    }

    @Override
    public void onLocationChanged(Location location) {
        if (location == null || !location.hasAccuracy() || location.getAccuracy() > 45) return;
        long now = System.currentTimeMillis();
        android.content.SharedPreferences prefs = AppState.prefs(this);
        double oldLat = Double.longBitsToDouble(prefs.getLong(AppState.LAST_LAT, Double.doubleToLongBits(Double.NaN)));
        double oldLng = Double.longBitsToDouble(prefs.getLong(AppState.LAST_LNG, Double.doubleToLongBits(Double.NaN)));
        long oldAt = prefs.getLong(AppState.LAST_LOCATION_AT, 0);
        double distanceMeters = prefs.getFloat(AppState.DISTANCE_METERS, 0);

        if (Double.isFinite(oldLat) && Double.isFinite(oldLng) && oldAt > 0) {
            float[] result = new float[1];
            Location.distanceBetween(oldLat, oldLng, location.getLatitude(), location.getLongitude(), result);
            double stepMeters = result[0];
            double elapsedSeconds = Math.max(1, (now - oldAt) / 1000.0);
            double speedKmh = stepMeters / elapsedSeconds * 3.6;
            if (elapsedSeconds <= 120 && stepMeters >= 4 && speedKmh <= 180) {
                distanceMeters += stepMeters;
            } else if (elapsedSeconds <= 120 && speedKmh > 180) {
                saveStatus("Lokasi loncat diabaikan; menunggu GPS stabil");
                updateNotification("Menunggu GPS stabil...");
                return;
            }
        }

        if ("trip".equals(prefs.getString(AppState.RUN_MODE, ""))) {
            saveTripPoint(prefs, location);
        }
        prefs.edit()
                .putLong(AppState.LAST_LAT, Double.doubleToLongBits(location.getLatitude()))
                .putLong(AppState.LAST_LNG, Double.doubleToLongBits(location.getLongitude()))
                .putLong(AppState.LAST_LOCATION_AT, now)
                .putFloat(AppState.LAST_ACCURACY, location.getAccuracy())
                .putFloat(AppState.DISTANCE_METERS, (float) distanceMeters)
                .putString(AppState.LAST_STATUS, "GPS ±" + Math.round(location.getAccuracy()) + " m")
                .apply();
        updateNotification("GPS ±" + Math.round(location.getAccuracy()) + " m");

        if (now - lastSyncAt >= SYNC_INTERVAL_MS) {
            lastSyncAt = now;
            publish(location, distanceMeters, now);
        }
    }

    private void saveTripPoint(android.content.SharedPreferences prefs, Location location) {
        try {
            JSONArray points = new JSONArray(prefs.getString(AppState.ROUTE_POINTS, "[]"));
            JSONArray last = points.optJSONArray(points.length() - 1);
            if (last != null && last.length() >= 2) {
                float[] distance = new float[1];
                Location.distanceBetween(last.getDouble(0), last.getDouble(1),
                        location.getLatitude(), location.getLongitude(), distance);
                if (distance[0] < 5) return;
            }
            if (points.length() >= 500) {
                JSONArray reduced = new JSONArray();
                for (int i = 0; i < points.length(); i += 2) reduced.put(points.opt(i));
                points = reduced;
            }
            points.put(new JSONArray().put(location.getLatitude()).put(location.getLongitude()));
            prefs.edit().putString(AppState.ROUTE_POINTS, points.toString()).apply();
        } catch (JSONException e) {
            saveStatus("Gagal menyimpan titik rute: " + e.getMessage());
        }
    }

    private void publish(Location location, double distanceMeters, long timestamp) {
        if (!syncPending.compareAndSet(false, true)) return;
        databaseExecutor.execute(() -> {
            try {
                long startedAt = AppState.prefs(this).getLong(AppState.STARTED_AT, timestamp);
                FirebaseClient.publishLocation(
                        this,
                        shareCode,
                        AppState.prefs(this).getString(AppState.PROFILE_NAME, ""),
                        location.getLatitude(),
                        location.getLongitude(),
                        location.getAccuracy(),
                        distanceMeters / 1000.0,
                        Math.max(0, (timestamp - startedAt) / 1000),
                        timestamp,
                        true
                );
                AppState.prefs(this).edit()
                        .putLong(AppState.LAST_SYNC_AT, timestamp)
                        .putString(AppState.LAST_STATUS, "Tersinkron ke Firebase • GPS ±"
                                + Math.round(location.getAccuracy()) + " m")
                        .apply();
            } catch (Exception e) {
                saveStatus("Firebase: " + e.getMessage());
            } finally {
                syncPending.set(false);
            }
        });
    }

    private void stopTracking() {
        if (locationManager != null) locationManager.removeUpdates(this);
        android.content.SharedPreferences prefs = AppState.prefs(this);
        prefs.edit().putBoolean(AppState.TRACKING, false).apply();
        double latitude = Double.longBitsToDouble(
                prefs.getLong(AppState.LAST_LAT, Double.doubleToLongBits(Double.NaN)));
        double longitude = Double.longBitsToDouble(
                prefs.getLong(AppState.LAST_LNG, Double.doubleToLongBits(Double.NaN)));
        if (shareCode != null && Double.isFinite(latitude) && Double.isFinite(longitude)) {
            long now = System.currentTimeMillis();
            double distanceKm = prefs.getFloat(AppState.DISTANCE_METERS, 0) / 1000.0;
            long startedAt = prefs.getLong(AppState.STARTED_AT, now);
            databaseExecutor.execute(() -> {
                try {
                    FirebaseClient.publishLocation(
                            this,
                            shareCode,
                            prefs.getString(AppState.PROFILE_NAME, ""),
                            latitude,
                            longitude,
                            prefs.getFloat(AppState.LAST_ACCURACY, 0),
                            distanceKm,
                            Math.max(0, (now - startedAt) / 1000),
                            now,
                            false
                    );
                } catch (Exception e) {
                    saveStatus("Firebase: " + e.getMessage());
                }
            });
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void saveStatus(String status) {
        AppState.prefs(this).edit().putString(AppState.LAST_STATUS, status).apply();
    }

    private void updateNotification(String body) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        if (manager != null) manager.notify(NOTIFICATION_ID, buildNotification(body));
    }

    private Notification buildNotification(String body) {
        Intent openApp = new Intent(this, MainActivity.class);
        PendingIntent openPending = PendingIntent.getActivity(
                this, 0, openApp, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("Argo GPS aktif")
                .setContentText(body + " • Selesaikan dari aplikasi")
                .setContentIntent(openPending)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Pelacakan lokasi Argo", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Menjaga GPS tetap aktif selama perjalanan");
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    @Override
    public void onProviderDisabled(String provider) {
        saveStatus("GPS dimatikan");
    }

    @Override
    public void onProviderEnabled(String provider) {
        saveStatus("GPS aktif; mencari lokasi...");
    }

    @Override
    public void onStatusChanged(String provider, int status, Bundle extras) {}

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        if (locationManager != null) locationManager.removeUpdates(this);
        databaseExecutor.shutdown();
        super.onDestroy();
    }
}
