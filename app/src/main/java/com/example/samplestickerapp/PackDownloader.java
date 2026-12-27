package com.example.samplestickerapp;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Handles downloading pack zip archives from Google Drive / direct URLs,
 * safely extracting them into local pack storage, ensuring pack.json is
 * present, and synchronizing with StickerPackManager.
 */
public class PackDownloader {

    private static final String TAG = "PackDownloader";
    private static final int MAX_REDIRECTS = 6;
    private static final int BUFFER_SIZE = 8192;
    private static final int TIMEOUT_MS = 30000;

    private final Context context;
    private final StickerStorage storage;
    private final StickerPackManager packManager;

    public PackDownloader(@NonNull Context context) {
        this.context = context.getApplicationContext();
        this.storage = new StickerStorage(this.context);
        this.packManager = new StickerPackManager(this.context);
    }

    /**
     * Downloads and installs a single remote sticker pack into local storage.
     * Skips download if the pack is already installed locally.
     *
     * @return true if successfully installed or already installed; false on failure.
     */
    public boolean downloadAndInstallPack(@NonNull RemoteStickerPack remotePack) {
        File packDirectory = storage.getPackDirectory(remotePack.id);
        File packJson = new File(packDirectory, "pack.json");

        if (packJson.exists()) {
            return true;
        }

        File tempZip = null;
        try {
            tempZip = File.createTempFile("pack_" + remotePack.id + "_", ".zip", context.getCacheDir());

            boolean downloaded = downloadFileWithRedirects(remotePack.zipUrl, tempZip);
            if (!downloaded || !tempZip.exists() || tempZip.length() == 0) {
                Log.e(TAG, "Failed to download zip for pack: " + remotePack.id);
                return false;
            }

            extractZipToDirectory(tempZip, packDirectory);

            ensurePackJsonExists(packDirectory, remotePack);

            packManager.rebuildContentsFile();

            return true;

        } catch (Exception e) {
            Log.e(TAG, "Error installing pack: " + remotePack.id, e);
            return false;
        } finally {
            if (tempZip != null && tempZip.exists()) {
                tempZip.delete();
            }
        }
    }

    /**
     * Downloads a file following HTTP 301/302/303/307 redirects (common with Google Drive links).
     */
    private boolean downloadFileWithRedirects(String urlString, File destination) {
        String currentUrl = urlString;
        int redirects = 0;

        while (redirects < MAX_REDIRECTS) {
            HttpURLConnection connection = null;
            try {
                URL url = new URL(currentUrl);
                connection = (HttpURLConnection) url.openConnection();
                connection.setConnectTimeout(TIMEOUT_MS);
                connection.setReadTimeout(TIMEOUT_MS);
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "StickerCreator/1.0");

                int status = connection.getResponseCode();
                if (status == HttpURLConnection.HTTP_MOVED_TEMP
                        || status == HttpURLConnection.HTTP_MOVED_PERM
                        || status == HttpURLConnection.HTTP_SEE_OTHER
                        || status == 307) {

                    String location = connection.getHeaderField("Location");
                    if (location != null && !location.isEmpty()) {
                        currentUrl = location;
                        redirects++;
                        continue;
                    }
                }

                if (status >= 200 && status < 300) {
                    try (InputStream input = new BufferedInputStream(connection.getInputStream(), BUFFER_SIZE);
                         FileOutputStream output = new FileOutputStream(destination)) {
                        byte[] buffer = new byte[BUFFER_SIZE];
                        int count;
                        while ((count = input.read(buffer)) != -1) {
                            output.write(buffer, 0, count);
                        }
                        output.flush();
                        return true;
                    }
                } else {
                    Log.e(TAG, "HTTP error " + status + " while downloading " + currentUrl);
                    return false;
                }

            } catch (Exception e) {
                Log.e(TAG, "Download failed for " + currentUrl, e);
                return false;
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }

        Log.e(TAG, "Too many redirects for URL: " + urlString);
        return false;
    }

    /**
     * Safely unzips an archive into the target directory, preventing Zip Slip path traversal.
     */
    private void extractZipToDirectory(File zipFile, File targetDir) throws IOException {
        if (!targetDir.exists()) {
            targetDir.mkdirs();
        }

        String targetCanonical = targetDir.getCanonicalPath();

        try (ZipInputStream zis = new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile)))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String entryName = entry.getName();

                // If zip contains a root folder prefix (e.g. "pack_01/sticker_01.webp"), strip it
                // if it's the only top folder to keep files directly inside packDirectory.
                int lastSlash = entryName.lastIndexOf('/');
                String fileName = lastSlash >= 0 ? entryName.substring(lastSlash + 1) : entryName;

                if (entry.isDirectory() || fileName.isEmpty()) {
                    continue;
                }

                File destinationFile = new File(targetDir, fileName);
                if (!destinationFile.getCanonicalPath().startsWith(targetCanonical)) {
                    throw new SecurityException("Zip Slip path traversal blocked: " + entryName);
                }

                try (FileOutputStream fos = new FileOutputStream(destinationFile)) {
                    byte[] buffer = new byte[BUFFER_SIZE];
                    int len;
                    while ((len = zis.read(buffer)) > 0) {
                        fos.write(buffer, 0, len);
                    }
                }
                zis.closeEntry();
            }
        }
    }

    /**
     * Ensures pack.json exists in the pack directory. If the zip did not contain one,
     * this creates a valid pack.json from the remote pack metadata and extracted files.
     */
    private void ensurePackJsonExists(File packDirectory, RemoteStickerPack remotePack) {
        File packJson = new File(packDirectory, "pack.json");
        if (packJson.exists()) {
            return;
        }

        File[] files = packDirectory.listFiles();
        if (files == null || files.length == 0) {
            return;
        }

        List<File> stickerFiles = new ArrayList<>();
        File trayFile = null;

        for (File f : files) {
            String name = f.getName().toLowerCase();
            if (name.equals("tray.webp") || name.equals("tray.png")) {
                trayFile = f;
            } else if (name.endsWith(".webp")) {
                stickerFiles.add(f);
            }
        }

        Collections.sort(stickerFiles, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));

        String trayFileName = trayFile != null ? trayFile.getName() : "tray.webp";

        // If tray icon is missing, generate one from the first sticker
        if (trayFile == null && !stickerFiles.isEmpty()) {
            try {
                android.graphics.Bitmap firstSticker = android.graphics.BitmapFactory.decodeFile(stickerFiles.get(0).getAbsolutePath());
                if (firstSticker != null) {
                    android.graphics.Bitmap trayBitmap = StickerImageProcessor.createTrayBitmapFromSticker(firstSticker);
                    File newTray = new File(packDirectory, "tray.webp");
                    StickerImageProcessor.saveTrayAsWebp(trayBitmap, newTray);
                    trayBitmap.recycle();
                    firstSticker.recycle();
                    trayFileName = "tray.webp";
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed to generate missing tray icon for " + remotePack.id, e);
            }
        }

        try {
            JSONObject root = new JSONObject();
            root.put("identifier", remotePack.id);
            root.put("name", remotePack.name);
            root.put("publisher", remotePack.publisher);
            root.put("tray_image_file", trayFileName);
            root.put("animated_sticker_pack", remotePack.animated);
            if (remotePack.trayImageUrl != null && !remotePack.trayImageUrl.isEmpty()) {
                root.put("tray_image_url", remotePack.trayImageUrl);
            }

            JSONArray stickers = new JSONArray();
            for (File stickerFile : stickerFiles) {
                JSONObject s = new JSONObject();
                s.put("image_file", stickerFile.getName());
                JSONArray emojis = new JSONArray();
                emojis.put("\uD83D\uDE00");
                s.put("emojis", emojis);
                stickers.put(s);
            }
            root.put("stickers", stickers);

            try (FileOutputStream fos = new FileOutputStream(packJson)) {
                fos.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
            }

        } catch (Exception e) {
            Log.e(TAG, "Failed to create pack.json for " + remotePack.id, e);
        }
    }
}
