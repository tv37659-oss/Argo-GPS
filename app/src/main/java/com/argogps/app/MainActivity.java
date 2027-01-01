package com.argogps.app;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.NumberFormat;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int LOCATION_PERMISSION_REQUEST = 20;
    private static final int NOTIFICATION_PERMISSION_REQUEST = 21;
    private final Handler handler = new Handler();
    private TextView statusView;
    private TextView distanceView;
    private TextView fareView;
    private TextView codeView;
    private Button toggleButton;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            renderState();
            handler.postDelayed(this, 1_500);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        AppState.getOrCreateShareCode(this);
        buildLayout();
        renderState();
        if (AppState.prefs(this).getBoolean(AppState.TRACKING, false)
                && hasLocationPermission()) {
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

    private void buildLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(22), dp(24), dp(22), dp(24));
        root.setBackgroundColor(Color.rgb(7, 13, 27));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.argo_logo);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        LinearLayout.LayoutParams logoParams = new LinearLayout.LayoutParams(dp(156), dp(156));
        logoParams.bottomMargin = dp(10);
        root.addView(logo, logoParams);

        TextView title = text("Argo GPS", 26, Color.WHITE, true);
        root.addView(title);
        TextView subtitle = text("Pelacakan lokasi perjalanan", 14, Color.rgb(156, 171, 192), false);
        root.addView(subtitle);

        statusView = text("", 14, Color.rgb(34, 211, 109), true);
        statusView.setGravity(Gravity.CENTER);
        statusView.setPadding(0, dp(20), 0, dp(8));
        root.addView(statusView);

        TextView distanceLabel = text("JARAK PERJALANAN", 12, Color.rgb(156, 171, 192), true);
        distanceLabel.setPadding(0, dp(20), 0, dp(2));
        root.addView(distanceLabel);
        distanceView = text("0,00 km", 30, Color.WHITE, true);
        root.addView(distanceView);
        fareView = text("Rp 10.000", 22, Color.rgb(255, 201, 74), true);
        fareView.setPadding(0, dp(5), 0, dp(20));
        root.addView(fareView);

        codeView = text("", 14, Color.rgb(84, 186, 255), true);
        codeView.setPadding(0, dp(12), 0, dp(12));
        root.addView(codeView);

        toggleButton = new Button(this);
        toggleButton.setTextColor(Color.rgb(7, 16, 31));
        toggleButton.setBackgroundTintList(android.content.res.ColorStateList.valueOf(Color.rgb(255, 201, 74)));
        toggleButton.setOnClickListener(v -> onTrackingButton());
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        buttonParams.topMargin = dp(15);
        root.addView(toggleButton, buttonParams);

        TextView note = text(
                "GPS berjalan melalui notifikasi permanen. Jangan paksa berhenti aplikasi jika perjalanan masih berlangsung.",
                12, Color.rgb(156, 171, 192), false);
        note.setGravity(Gravity.CENTER);
        note.setPadding(dp(8), dp(18), dp(8), 0);
        root.addView(note);

        setContentView(root);
    }

    private void onTrackingButton() {
        if (AppState.prefs(this).getBoolean(AppState.TRACKING, false)) {
            stopService(new Intent(this, LocationForegroundService.class)
                    .setAction(LocationForegroundService.ACTION_STOP));
            AppState.prefs(this).edit().putBoolean(AppState.TRACKING, false).apply();
            renderState();
            return;
        }
        if (!hasLocationPermission()) {
            requestPermissions(
                    new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION},
                    LOCATION_PERMISSION_REQUEST
            );
            return;
        }
        requestNotificationPermission();
        AppState.prefs(this).edit()
                .putFloat(AppState.DISTANCE_METERS, 0)
                .putLong(AppState.STARTED_AT, System.currentTimeMillis())
                .putLong(AppState.LAST_LOCATION_AT, 0)
                .putBoolean(AppState.TRACKING, true)
                .apply();
        startTrackingService();
        renderState();
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION_REQUEST);
        }
    }

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void startTrackingService() {
        Intent intent = new Intent(this, LocationForegroundService.class)
                .setAction(LocationForegroundService.ACTION_START)
                .putExtra(LocationForegroundService.EXTRA_CODE, AppState.getOrCreateShareCode(this));
        startForegroundService(intent);
    }

    private void renderState() {
        android.content.SharedPreferences prefs = AppState.prefs(this);
        boolean tracking = prefs.getBoolean(AppState.TRACKING, false);
        double distanceKm = prefs.getFloat(AppState.DISTANCE_METERS, 0) / 1000.0;
        long baseFare = prefs.getLong(AppState.BASE_FARE, 10_000);
        long perKm = prefs.getLong(AppState.PER_KM, 3_000);
        long baseDistanceMeters = perKm > 0 ? baseFare * 1000 / perKm : 0;
        long fare = perKm > 0
                ? Math.round(baseFare + Math.max(0, distanceKm * 1000 - baseDistanceMeters) * perKm / 1000.0)
                : baseFare;
        NumberFormat rupiah = NumberFormat.getIntegerInstance(new Locale("id", "ID"));
        distanceView.setText(String.format(Locale.US, "%.2f km", distanceKm).replace('.', ','));
        fareView.setText("Rp " + rupiah.format(fare));
        codeView.setText("Kode Sharelok Anda: " + AppState.getOrCreateShareCode(this));
        toggleButton.setText(tracking ? "Selesaikan Perjalanan" : "Mulai Perjalanan");
        String status = prefs.getString(AppState.LAST_STATUS, "");
        if (BuildConfig.FIREBASE_WEB_API_KEY.isEmpty()) {
            statusView.setText("Konfigurasi Firebase diperlukan");
            statusView.setTextColor(Color.rgb(241, 67, 78));
        } else if (tracking) {
            statusView.setText(status == null || status.isEmpty() ? "Mencari lokasi GPS..." : status);
            statusView.setTextColor(status != null && status.startsWith("Firebase:")
                    ? Color.rgb(241, 67, 78) : Color.rgb(34, 211, 109));
        } else {
            statusView.setText(status == null || status.isEmpty() ? "GPS siap" : status);
            statusView.setTextColor(Color.rgb(156, 171, 192));
        }
    }

    private TextView text(String value, int sp, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        view.setTextColor(color);
        if (bold) view.setTypeface(null, android.graphics.Typeface.BOLD);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == LOCATION_PERMISSION_REQUEST) {
            boolean granted = false;
            for (int result : grantResults) {
                if (result == PackageManager.PERMISSION_GRANTED) granted = true;
            }
            if (granted) onTrackingButton();
            else {
                AppState.prefs(this).edit().putString(AppState.LAST_STATUS, "Izin lokasi diperlukan").apply();
                renderState();
            }
        }
    }
}
