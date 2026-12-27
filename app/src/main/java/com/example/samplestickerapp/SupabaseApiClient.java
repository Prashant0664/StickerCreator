package com.example.samplestickerapp;

import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Communicates with the Supabase PostgREST API to fetch and search sticker packs.
 */
public class SupabaseApiClient {

    private static final String TAG = "SupabaseApiClient";
    private static final int TIMEOUT_MS = 15000;

    /**
     * Fetch a paginated page of sticker packs.
     */
    @NonNull
    public List<RemoteStickerPack> fetchPacks(int limit, int offset) {
        if (!SupabaseConfig.isConfigured()) {
            Log.w(TAG, "Supabase credentials are not configured.");
            return Collections.emptyList();
        }

        String endpoint = SupabaseConfig.SUPABASE_URL + "/rest/v1/" + SupabaseConfig.TABLE_STICKER_PACKS
                + "?select=*"
                + "&order=created_at.desc"
                + "&limit=" + limit
                + "&offset=" + offset;

        return executeGetRequest(endpoint);
    }

    /**
     * Search sticker packs matching a query string across name or publisher.
     */
    @NonNull
    public List<RemoteStickerPack> searchPacks(@NonNull String query, int limit, int offset) {
        if (!SupabaseConfig.isConfigured()) {
            Log.w(TAG, "Supabase credentials are not configured.");
            return Collections.emptyList();
        }

        String trimmed = query.trim();
        if (trimmed.isEmpty()) {
            return Collections.emptyList();
        }

        String likePattern = Uri.encode("*" + trimmed + "*");
        String normalizedTag = trimmed.toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");
        String tagsContains = Uri.encode("{\"" + normalizedTag + "\"}");

        String endpoint = SupabaseConfig.SUPABASE_URL + "/rest/v1/" + SupabaseConfig.TABLE_STICKER_PACKS
                + "?select=*"
                + "&or=(name.ilike." + likePattern
                + ",publisher.ilike." + likePattern
                + ",tags.cs." + tagsContains + ")"
                + "&order=name.asc"
                + "&limit=" + limit
                + "&offset=" + offset;

        return executeGetRequest(endpoint);
    }

    /**
     * Fetch all remote sticker pack records for the "Download All" flow.
     */
    @NonNull
    public List<RemoteStickerPack> fetchAllPacks() {
        if (!SupabaseConfig.isConfigured()) {
            Log.w(TAG, "Supabase credentials are not configured.");
            return Collections.emptyList();
        }

        String endpoint = SupabaseConfig.SUPABASE_URL + "/rest/v1/" + SupabaseConfig.TABLE_STICKER_PACKS
                + "?select=*"
                + "&order=created_at.desc"
                + "&limit=1000";

        return executeGetRequest(endpoint);
    }

    @NonNull
    private List<RemoteStickerPack> executeGetRequest(String urlString) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlString);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setRequestProperty("apikey", SupabaseConfig.SUPABASE_ANON_KEY);
            if (!SupabaseConfig.SUPABASE_ANON_KEY.startsWith("sb_publishable_") && !SupabaseConfig.SUPABASE_ANON_KEY.startsWith("sb_secret_")) {
                connection.setRequestProperty("Authorization", "Bearer " + SupabaseConfig.SUPABASE_ANON_KEY);
            }
            connection.setRequestProperty("Accept", "application/json");

            int responseCode = connection.getResponseCode();
            if (responseCode < 200 || responseCode >= 300) {
                Log.e(TAG, "Supabase HTTP error code: " + responseCode + " for " + urlString);
                return Collections.emptyList();
            }

            StringBuilder builder = new StringBuilder();
            try (InputStream in = connection.getInputStream();
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    builder.append(line);
                }
            }

            JSONArray array = new JSONArray(builder.toString());
            List<RemoteStickerPack> list = new ArrayList<>(array.length());
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                RemoteStickerPack pack = RemoteStickerPack.fromJson(obj);
                if (pack != null) {
                    list.add(pack);
                }
            }
            return list;

        } catch (Exception e) {
            Log.e(TAG, "Failed to query Supabase: " + urlString, e);
            return Collections.emptyList();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
