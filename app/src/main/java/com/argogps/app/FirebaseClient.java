package com.argogps.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

final class FirebaseClient {
    private static final String TOKEN_PREFS = "firebase_auth";
    private static final String ACCESS_TOKEN = "access_token";
    private static final String REFRESH_TOKEN = "refresh_token";
    private static final String TOKEN_EXPIRY = "token_expiry";
    private static final int CONNECT_TIMEOUT_MS = 12_000;
    private static final int READ_TIMEOUT_MS = 12_000;

    private FirebaseClient() {}

    static void publishLocation(
            Context context,
            String code,
            String name,
            double latitude,
            double longitude,
            float accuracy,
            double distanceKm,
            long durationSeconds,
            long updatedAt,
            boolean running
    ) throws Exception {
        String token = getIdToken(context);
        String ownerUid = getUid(context);
        if (ownerUid.isEmpty()) throw new IOException("Firebase Anonymous Auth belum memiliki UID");
        JSONObject doc = new JSONObject();
        doc.put("type", "presence");
        doc.put("code", code);
        doc.put("ownerUid", ownerUid);
        doc.put("name", name);
        doc.put("lat", latitude);
        doc.put("lng", longitude);
        doc.put("accuracy", accuracy);
        doc.put("distanceKm", distanceKm);
        doc.put("durationSec", durationSeconds);
        doc.put("updatedAt", updatedAt);
        doc.put("expiresAt", updatedAt + 180L * 24 * 60 * 60 * 1000);
        doc.put("ttlDays", 180);
        doc.put("running", running);

        String databaseUrl = BuildConfig.FIREBASE_DATABASE_URL.replaceAll("/+$", "");
        String encodedToken = URLEncoder.encode(token, StandardCharsets.UTF_8.name());
        URL url = new URL(databaseUrl + "/shares/" + code + ".json?auth=" + encodedToken);
        request(url, "PUT", doc.toString());
    }

    static JSONObject getPresence(Context context, String code) throws Exception {
        if (code == null || !code.matches("\\d{6}")) {
            throw new IOException("Kode Sharelok harus 6 digit");
        }
        String token = URLEncoder.encode(getIdToken(context), StandardCharsets.UTF_8.name());
        String databaseUrl = BuildConfig.FIREBASE_DATABASE_URL.replaceAll("/+$", "");
        URL url = new URL(databaseUrl + "/shares/" + code + ".json?auth=" + token);
        String response = request(url, "GET", null);
        if (response.isEmpty() || "null".equals(response)) return null;
        return new JSONObject(response);
    }

    private static String getIdToken(Context context) throws Exception {
        if (BuildConfig.FIREBASE_WEB_API_KEY.isEmpty()) {
            throw new IOException("Tambahkan FIREBASE_WEB_API_KEY di local.properties");
        }
        SharedPreferences prefs = context.getSharedPreferences(TOKEN_PREFS, Context.MODE_PRIVATE);
        String cached = prefs.getString(ACCESS_TOKEN, "");
        long expiry = prefs.getLong(TOKEN_EXPIRY, 0);
        if (cached != null && !cached.isEmpty() && expiry > System.currentTimeMillis() + 300_000) {
            return cached;
        }

        String refreshToken = prefs.getString(REFRESH_TOKEN, "");
        if (refreshToken != null && !refreshToken.isEmpty()) {
            try {
                JSONObject refreshed = postJson(
                        "https://securetoken.googleapis.com/v1/token?key=" + BuildConfig.FIREBASE_WEB_API_KEY,
                        "grant_type=refresh_token&refresh_token="
                                + URLEncoder.encode(refreshToken, StandardCharsets.UTF_8.name()),
                        "application/x-www-form-urlencoded"
                );
                String token = refreshed.optString("id_token", "");
                if (!token.isEmpty()) {
                    long seconds = refreshed.optLong("expires_in", 3600);
                    prefs.edit()
                            .putString(ACCESS_TOKEN, token)
                            .putString(REFRESH_TOKEN, refreshed.optString("refresh_token", refreshToken))
                            .putLong(TOKEN_EXPIRY, System.currentTimeMillis() + seconds * 1000)
                            .apply();
                    return token;
                }
            } catch (IOException e) {
                throw new IOException("Gagal memperbarui sesi Firebase: " + e.getMessage(), e);
            }
        }

        JSONObject signup = new JSONObject();
        signup.put("returnSecureToken", true);
        JSONObject response = postJson(
                "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=" + BuildConfig.FIREBASE_WEB_API_KEY,
                signup.toString(),
                "application/json"
        );
        String token = response.optString("idToken", "");
        if (token.isEmpty()) throw new IOException("Firebase Anonymous Auth tidak mengembalikan token");
        long seconds = Long.parseLong(response.optString("expiresIn", "3600"));
        prefs.edit()
                .putString(ACCESS_TOKEN, token)
                .putString(REFRESH_TOKEN, response.optString("refreshToken", ""))
                .putString("uid", response.optString("localId", ""))
                .putLong(TOKEN_EXPIRY, System.currentTimeMillis() + seconds * 1000)
                .apply();
        return token;
    }

    static String getUid(Context context) {
        return context.getSharedPreferences(TOKEN_PREFS, Context.MODE_PRIVATE).getString("uid", "");
    }

    private static JSONObject postJson(String endpoint, String body, String contentType) throws Exception {
        URL url = new URL(endpoint);
        String response = request(url, "POST", body, contentType);
        return new JSONObject(response);
    }

    private static String request(URL url, String method, String body) throws Exception {
        return request(url, method, body, "application/json");
    }

    private static String request(URL url, String method, String body, String contentType) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Content-Type", contentType);
            if (body != null) {
                connection.setDoOutput(true);
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(bytes);
                }
            }

            int status = connection.getResponseCode();
            InputStream stream = status >= 200 && status < 300
                    ? connection.getInputStream()
                    : connection.getErrorStream();
            String response = readFully(stream);
            if (status < 200 || status >= 300) {
                throw new IOException("Firebase HTTP " + status + ": " + response);
            }
            return response;
        } finally {
            connection.disconnect();
        }
    }

    private static String readFully(InputStream stream) throws IOException {
        if (stream == null) return "";
        StringBuilder result = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) result.append(line);
        }
        return result.toString();
    }
}
