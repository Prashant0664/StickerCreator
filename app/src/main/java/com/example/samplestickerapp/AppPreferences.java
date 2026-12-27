package com.example.samplestickerapp;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

/**
 * Manages persisted user preferences such as the download strategy chosen at setup
 * and sync metadata.
 */
public class AppPreferences {

    private static final String PREFS_NAME = "sticker_app_prefs";

    public static final String MODE_UNSET = "UNSET";
    public static final String MODE_ALL = "ALL";
    public static final String MODE_SCROLL = "SCROLL";

    private static final String KEY_DOWNLOAD_MODE = "download_mode";
    private static final String KEY_ALL_DOWNLOADED = "all_downloaded";

    private final SharedPreferences preferences;

    public AppPreferences(@NonNull Context context) {
        this.preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    @NonNull
    public String getDownloadMode() {
        return preferences.getString(KEY_DOWNLOAD_MODE, MODE_UNSET);
    }

    public void setDownloadMode(@NonNull String mode) {
        preferences.edit().putString(KEY_DOWNLOAD_MODE, mode).apply();
    }

    public boolean isAllDownloaded() {
        return preferences.getBoolean(KEY_ALL_DOWNLOADED, false);
    }

    public void setAllDownloaded(boolean allDownloaded) {
        preferences.edit().putBoolean(KEY_ALL_DOWNLOADED, allDownloaded).apply();
    }
}
