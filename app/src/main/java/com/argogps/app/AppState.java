package com.argogps.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;
import java.text.NumberFormat;
import java.util.Locale;

final class AppState {
    static final String PREFS = "argo_state";
    static final String TRACKING = "tracking";
    static final String SHARE_CODE = "share_code";
    static final String PROFILE_NAME = "profile_name";
    static final String DISTANCE_METERS = "distance_meters";
    static final String STARTED_AT = "started_at";
    static final String LAST_LAT = "last_lat";
    static final String LAST_LNG = "last_lng";
    static final String LAST_LOCATION_AT = "last_location_at";
    static final String LAST_ACCURACY = "last_accuracy";
    static final String LAST_STATUS = "last_status";
    static final String LAST_SYNC_AT = "last_sync_at";
    static final String BASE_FARE = "base_fare";
    static final String PER_KM = "per_km";
    static final String RUN_MODE = "run_mode";
    static final String HISTORY = "history";
    static final String FRIEND_CODES = "friend_codes";
    static final String ROUTE_POINTS = "route_points";

    private AppState() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String getOrCreateShareCode(Context context) {
        SharedPreferences prefs = prefs(context);
        String code = prefs.getString(SHARE_CODE, "");
        if (code != null && code.matches("\\d{6}")) return code;
        code = String.format("%06d", new SecureRandom().nextInt(1_000_000));
        prefs.edit().putString(SHARE_CODE, code).apply();
        return code;
    }

    static String money(long amount) {
        return "Rp " + NumberFormat.getIntegerInstance(new Locale("id", "ID")).format(amount);
    }

    static long fare(Context context, double distanceKm) {
        SharedPreferences prefs = prefs(context);
        long base = Math.max(0, prefs.getLong(BASE_FARE, 10_000));
        long rate = Math.max(0, prefs.getLong(PER_KM, 3_000));
        return rate == 0 ? base : Math.round(base + Math.max(0, distanceKm - (double) base / rate) * rate);
    }
}
