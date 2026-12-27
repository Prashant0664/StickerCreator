package com.example.samplestickerapp;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Data model representing a sticker pack record in the Supabase PostgreSQL database.
 */
public class RemoteStickerPack {

    public final String id;
    public final String name;
    public final String publisher;
    public final List<String> tags;
    public final boolean animated;
    public final String zipUrl;
    public final String trayImageUrl;
    public final int totalStickers;

    public RemoteStickerPack(
            @NonNull String id,
            @NonNull String name,
            @NonNull String publisher,
            @NonNull List<String> tags,
            boolean animated,
            @NonNull String zipUrl,
            @Nullable String trayImageUrl,
            int totalStickers
    ) {
        this.id = id;
        this.name = name;
        this.publisher = publisher;
        this.tags = tags;
        this.animated = animated;
        this.zipUrl = zipUrl;
        this.trayImageUrl = trayImageUrl;
        this.totalStickers = totalStickers;
    }

    @Nullable
    public static RemoteStickerPack fromJson(@NonNull JSONObject json) {
        try {
            String id = json.getString("id");
            String name = json.getString("name");
            String publisher = json.optString("publisher", "Admin");
            boolean animated = json.optBoolean("animated", false);
            String zipUrl = json.getString("zip_url");
            String trayImageUrl = json.optString("tray_image_url", null);
            int totalStickers = json.optInt("total_stickers", 0);

            List<String> tags = new ArrayList<>();
            JSONArray tagsArray = json.optJSONArray("tags");
            if (tagsArray != null) {
                for (int i = 0; i < tagsArray.length(); i++) {
                    tags.add(tagsArray.getString(i));
                }
            }

            return new RemoteStickerPack(id, name, publisher, tags, animated, zipUrl, trayImageUrl, totalStickers);
        } catch (Exception e) {
            return null;
        }
    }
}
