package com.example.samplestickerapp;

import android.annotation.SuppressLint;
import android.content.Context;

import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class StickerPackManager {

    private final Context context;
    private final StickerStorage storage;
    private static final String TAG = "StickerFlow";
    public StickerPackManager(Context context) {
        this.context = context.getApplicationContext();
        this.storage = new StickerStorage(this.context);
    }

    public File getPackDirectory(String packId) {
        return storage.getPackDirectory(packId);
    }

    public File getStickerFile(
            String packId,
            String fileName
    ) {
        return storage.getStickerFile(packId, fileName);
    }

    public File getContentsFile() {
        return storage.getContentsFile();
    }

    public static final int MAX_STICKERS_PER_PACK = 30;
    public static final int MIN_STICKERS_PER_PACK = 3;

    public void createPack(
            String identifier,
            String name,
            String publisher
    ) throws IOException {

        File packDirectory =
                storage.getPackDirectory(identifier);

        File packJson =
                new File(packDirectory, "pack.json");

        if (packJson.exists()) {
            throw new IOException(
                    "Sticker pack already exists: " + identifier
            );
        }

        StickerPackData pack =
                new StickerPackData(
                        identifier,
                        name,
                        publisher,
                        "tray.webp"
                );

        savePack(pack);

        // Generate a placeholder tray icon immediately so the pack directory
        // always has a valid tray image, even before the first sticker is added.
        File trayFile = storage.getStickerFile(identifier, pack.trayImageFile);
        android.graphics.Bitmap placeholder = StickerImageProcessor.createPlaceholderTrayBitmap();
        try {
            StickerImageProcessor.saveTrayAsWebp(placeholder, trayFile);
        } finally {
            placeholder.recycle();
        }
    }

    /**
     * Returns the pack with the given identifier, or {@code null} if it does
     * not exist.
     */
    public StickerPackData getPack(String packId) throws Exception {
        File packJson = new File(storage.getPackDirectory(packId), "pack.json");
        if (!packJson.exists()) {
            return null;
        }
        return loadPack(packJson);
    }

    @SuppressLint("NewApi")
    public void savePack(
            StickerPackData pack
    ) throws IOException {

        File packDirectory =
                storage.getPackDirectory(pack.identifier);

        File packJson =
                new File(packDirectory, "pack.json");

        JSONObject json = new JSONObject();

        try {
            json.put("identifier", pack.identifier);
            json.put("name", pack.name);
            json.put("publisher", pack.publisher);
            json.put("tray_image_file", pack.trayImageFile);
            json.put("animated_sticker_pack", pack.animatedStickerPack);

            JSONArray stickers = new JSONArray();

            for (StickerPackData.StickerData sticker :
                    pack.stickers) {

                JSONObject stickerJson = new JSONObject();

                stickerJson.put(
                        "image_file",
                        sticker.imageFile
                );

                JSONArray emojis = new JSONArray();

                for (String emoji : sticker.emojis) {
                    emojis.put(emoji);
                }

                stickerJson.put("emojis", emojis);

                stickers.put(stickerJson);
            }

            json.put("stickers", stickers);

        } catch (JSONException e) {
            throw new IOException(
                    "Unable to create pack JSON",
                    e
            );
        }

        try (
                FileOutputStream output =
                        new FileOutputStream(packJson)
        ) {
            try {
                output.write(
                        json.toString(2)
                                .getBytes("UTF-8")
                );
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }
    public List<StickerPackData> getAllPacks() throws Exception {
        List<StickerPackData> packs = new ArrayList<>();

        File root = storage.getRootDirectory();

        File[] directories = root.listFiles(File::isDirectory);

        if (directories == null) {
            return packs;
        }

        for (File directory : directories) {

            File packJson =
                    new File(directory, "pack.json");

            if (!packJson.exists()) {
                continue;
            }

            StickerPackData pack = loadPack(packJson);

            // Note: packs with 0 stickers are intentionally included so that a
            // newly created pack remains visible and reachable in the pack
            // list until the user adds its first sticker.
            packs.add(pack);
        }

        return packs;
    }
    private StickerPackData loadPack(
            File packJson
    ) throws Exception {

        String content;

        try {
            content = readFileAsString(packJson);
//            System.out.println(content);

        } catch (Exception e) {
            throw new Exception(
                    "Unable to read " + packJson,
                    e
            );
        }

        try {
            JSONObject json =
                    new JSONObject(content);

            StickerPackData pack =
                    new StickerPackData(
                            json.getString("identifier"),
                            json.getString("name"),
                            json.getString("publisher"),
                            json.getString("tray_image_file")
                    );

            pack.animatedStickerPack = json.optBoolean("animated_sticker_pack", false);
            pack.trayImageUrl = json.optString("tray_image_url", null);

            JSONArray stickers =
                    json.optJSONArray("stickers");

            if (stickers != null) {

                for (int i = 0;
                     i < stickers.length();
                     i++) {

                    JSONObject stickerJson =
                            stickers.getJSONObject(i);

                    String imageFile =
                            stickerJson.getString("image_file");

                    List<String> emojis =
                            new ArrayList<>();

                    JSONArray emojiArray =
                            stickerJson.optJSONArray("emojis");

                    if (emojiArray != null) {

                        for (int j = 0;
                             j < emojiArray.length();
                             j++) {

                            emojis.add(
                                    emojiArray.getString(j)
                            );
                        }
                    }

                    pack.stickers.add(
                            new StickerPackData.StickerData(
                                    imageFile,
                                    emojis
                            )
                    );
                }
            }

            return pack;

        } catch (Exception e) {
            System.out.println(e);
            throw new IOException(
                    "Invalid pack.json: " + packJson,
                    e
            );
        }
    }

    private static String readFileAsString(File file) throws IOException {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        try (java.io.FileInputStream input = new java.io.FileInputStream(file)) {
            byte[] chunk = new byte[8192];
            int length;
            while ((length = input.read(chunk)) != -1) {
                buffer.write(chunk, 0, length);
            }
        }
        return new String(buffer.toByteArray(), "UTF-8");
    }
    public void deleteSticker(
            String packId,
            String fileName) throws IOException {

        File packDirectory =
                getPackDirectory(packId);

        File stickerFile =
                new File(packDirectory, fileName);

        if (stickerFile.exists()
                && !stickerFile.delete()) {

            throw new IOException(
                    "Unable to delete sticker: "
                            + fileName
            );
        }

        removeStickerMetadata(
                packId,
                fileName
        );
    }
    private void removeStickerMetadata(
            String packId,
            String fileName
    ) throws IOException {

        File packJson =
                new File(
                        storage.getPackDirectory(packId),
                        "pack.json"
                );

        StickerPackData pack;

        try {
            pack = loadPack(packJson);
        } catch (Exception e) {
            throw new IOException(
                    "Unable to load pack before deleting sticker",
                    e
            );
        }

        boolean removed = false;

        for (int i = pack.stickers.size() - 1; i >= 0; i--) {

            StickerPackData.StickerData sticker =
                    pack.stickers.get(i);

            if (fileName.equals(sticker.imageFile)) {
                pack.stickers.remove(i);
                removed = true;
                break;
            }
        }

        if (!removed) {
            throw new IOException(
                    "Sticker metadata not found: "
                            + fileName
            );
        }

        savePack(pack);

        try {
            rebuildContentsFile();
        } catch (Exception e) {
            throw new IOException(
                    "Unable to rebuild contents.json",
                    e
            );
        }

    }

    public void rebuildContentsFile()
            throws Exception {
        android.util.Log.d(
                "StickerPackManager",
                "rebuildContentsFile() CALLED"
        );

        List<StickerPackData> packs = getAllPacks();

        android.util.Log.d(
                "StickerPackManager",
                "Found packs: " + packs.size()
        );

        JSONArray stickerPacks =
                new JSONArray();

        for (StickerPackData pack : packs) {

            if (pack.stickers.size() < MIN_STICKERS_PER_PACK
                    || pack.stickers.size() > MAX_STICKERS_PER_PACK) {
                // WhatsApp requires every pack listed in contents.json to have
                // between 3 and 30 stickers inclusive. A pack that is still a
                // draft / work in progress (< 3 stickers) must not be included
                // in contents.json; otherwise WhatsApp and StickerPackValidator
                // will fail validation for all packs.
                continue;
            }

            android.util.Log.d(
                    "StickerPackManager",
                    "Pack: " + pack.identifier
                            + " / " + pack.name
            );
            JSONObject json =
                    new JSONObject();

            try {
                json.put(
                        "identifier",
                        pack.identifier
                );

                json.put(
                        "name",
                        pack.name
                );

                json.put(
                        "publisher",
                        pack.publisher
                );

                json.put(
                        "tray_image_file",
                        pack.trayImageFile
                );

                json.put(
                        "animated_sticker_pack",
                        pack.animatedStickerPack
                );

                json.put(
                        "image_data_version",
                        "1"
                );

                json.put(
                        "avoid_cache",
                        false
                );

                json.put(
                        "publisher_email",
                        ""
                );

                json.put(
                        "publisher_website",
                        ""
                );

                json.put(
                        "privacy_policy_website",
                        ""
                );

                json.put(
                        "license_agreement_website",
                        ""
                );

                JSONArray stickers =
                        new JSONArray();

                for (StickerPackData.StickerData sticker :
                        pack.stickers) {

                    JSONObject stickerJson =
                            new JSONObject();

                    stickerJson.put(
                            "image_file",
                            sticker.imageFile
                    );

                    JSONArray emojis =
                            new JSONArray();

                    for (String emoji :
                            sticker.emojis) {

                        emojis.put(emoji);
                    }

                    stickerJson.put(
                            "emojis",
                            emojis
                    );

                    stickers.put(stickerJson);
                }

                json.put(
                        "stickers",
                        stickers
                );

                stickerPacks.put(json);

            } catch (JSONException e) {

                throw new IOException(
                        "Unable to generate pack metadata",
                        e
                );
            }
        }

        JSONObject root =
                new JSONObject();

        try {
            root.put(
                    "android_play_store_link",
                    ""
            );

            root.put(
                    "ios_app_store_link",
                    ""
            );

            root.put(
                    "sticker_packs",
                    stickerPacks
            );

        } catch (JSONException e) {

            throw new IOException(
                    "Unable to generate contents.json",
                    e
            );
        }

        File contentsFile =
                storage.getContentsFile();

        android.util.Log.d(
                "StickerPackManager",
                "Writing contents to: "
                        + contentsFile.getAbsolutePath()
        );
        try (
                FileOutputStream output =
                        new FileOutputStream(contentsFile)
        ) {
            try {
                output.write(
                        root.toString(2)
                                .getBytes("UTF-8")
                );

            } catch (Exception e) {
                System.out.println(e);
                throw new RuntimeException(e);
            }

        }
        android.util.Log.d(
                "StickerPackManager",
                "contents.json written successfully"
        );
    }
    /**
     * Decodes the image/gif/animated-webp pointed to by {@code sourceUri},
     * converts it into a valid 512x512 WebP sticker (static or animated,
     * matching the source), stores it in the pack directory, and updates
     * pack.json + contents.json. If this is the pack's first sticker, the
     * pack's static/animated type is locked in from it, and its tray icon is
     * generated from it.
     *
     * @throws IllegalStateException if the pack already has
     *                                {@link #MAX_STICKERS_PER_PACK} stickers,
     *                                or if {@code sourceUri}'s type (static
     *                                vs. animated) does not match the type
     *                                this pack was locked to by its first
     *                                sticker.
     */
    public void addStickerFromUri(
            String packId,
            android.net.Uri sourceUri,
            List<String> emojis
    ) throws Exception {

        File packJson = new File(storage.getPackDirectory(packId), "pack.json");
        StickerPackData pack = loadPack(packJson);

        if (pack.stickers.size() >= MAX_STICKERS_PER_PACK) {
            throw new IllegalStateException(
                    "This pack already has the maximum of "
                            + MAX_STICKERS_PER_PACK
                            + " stickers"
            );
        }

        AnimatedImageDetector.SourceType sourceType =
                AnimatedImageDetector.detect(context, sourceUri);
        boolean isAnimatedSource = sourceType != AnimatedImageDetector.SourceType.STATIC_IMAGE;
        Log.d(TAG, "addStickerFromUri: packId=" + packId + " sourceType=" + sourceType + " isAnimated=" + isAnimatedSource);
        if (pack.stickers.isEmpty()) {
            // First sticker locks in the pack's type - WhatsApp never allows
            // a pack to mix static and animated stickers.
            pack.animatedStickerPack = isAnimatedSource;
        } else if (pack.animatedStickerPack != isAnimatedSource) {
            throw new IllegalStateException(
                    pack.animatedStickerPack
                            ? "This pack only accepts animated stickers (GIF or animated WebP), because its first sticker was animated."
                            : "This pack only accepts static stickers, because its first sticker was static. Create a new pack to add animated stickers."
            );
        }

        int stickerNumber = pack.stickers.size() + 1;
        String fileName = String.format("sticker_%03d.webp", stickerNumber);

        File destination = storage.getStickerFile(packId, fileName);
        while (destination.exists()) {
            stickerNumber++;
            fileName = String.format("sticker_%03d.webp", stickerNumber);
            destination = storage.getStickerFile(packId, fileName);
        }

        boolean isFirstSticker = pack.stickers.isEmpty();
        android.graphics.Bitmap previewBitmap = null;

        try {
            if (isAnimatedSource) {
                AnimatedStickerProcessor.convertToAnimatedWebp(
                        context, sourceUri, sourceType, destination
                );

                if (isFirstSticker) {
                    previewBitmap = AnimatedStickerProcessor.decodeFirstFrameForPreview(
                            context, sourceUri, sourceType
                    );
                }

            } else {
                android.graphics.Bitmap stickerBitmap =
                        StickerImageProcessor.decodeToSquareStickerBitmap(context, sourceUri);

                StickerImageProcessor.saveAsWebp(stickerBitmap, destination);

                if (isFirstSticker) {
                    previewBitmap = stickerBitmap;
                } else {
                    stickerBitmap.recycle();
                }
            }

            pack.stickers.add(
                    new StickerPackData.StickerData(fileName, emojis)
            );

            if (previewBitmap != null) {
                updateTrayIcon(packId, pack, previewBitmap);
            }

            savePack(pack);
            rebuildContentsFile();

        } finally {
            if (previewBitmap != null) {
                previewBitmap.recycle();
            }
        }
    }

    private void updateTrayIcon(
            String packId,
            StickerPackData pack,
            android.graphics.Bitmap stickerBitmap
    ) throws IOException {

        android.graphics.Bitmap trayBitmap =
                StickerImageProcessor.createTrayBitmapFromSticker(stickerBitmap);

        try {
            File trayFile = storage.getStickerFile(packId, pack.trayImageFile);
            StickerImageProcessor.saveTrayAsWebp(trayBitmap, trayFile);
        } finally {
            trayBitmap.recycle();
        }
    }

    public void deletePack(String packId) throws IOException {

        File packDirectory =
                storage.getPackDirectory(packId);

        if (!packDirectory.exists()) {
            throw new IOException(
                    "Sticker pack does not exist: " + packId
            );
        }

        deleteDirectory(packDirectory);

        try {
            rebuildContentsFile();
        } catch (Exception e) {
            throw new IOException(
                    "Pack deleted, but contents.json could not be rebuilt",
                    e
            );
        }
    }

    /**
     * One-time import of the sample sticker pack bundled in {@code assets/1}
     * into managed storage, so it shows up alongside user-created packs. Does
     * nothing if the pack has already been imported.
     */
    public void importBundledSamplePackIfNeeded() {
        try {
            File packDirectory = storage.getPackDirectory("1");
            File packJson = new File(packDirectory, "pack.json");

            if (packJson.exists()) {
                return;
            }

            String[] assetFiles = context.getAssets().list("1");
            if (assetFiles == null) {
                return;
            }

            StickerPackData pack = new StickerPackData(
                    "1",
                    "My Stickers",
                    "Me",
                    "tray.webp"
            );

            for (String assetFileName : assetFiles) {
                if (!assetFileName.endsWith(".webp")) {
                    continue;
                }

                File destination = storage.getStickerFile("1", assetFileName);
                try (
                        java.io.InputStream input =
                                context.getAssets().open("1/" + assetFileName);
                        FileOutputStream output = new FileOutputStream(destination)
                ) {
                    byte[] buffer = new byte[8192];
                    int length;
                    while ((length = input.read(buffer)) > 0) {
                        output.write(buffer, 0, length);
                    }
                }

                pack.stickers.add(new StickerPackData.StickerData(
                        assetFileName,
                        Arrays.asList("\uD83D\uDE00")
                ));
            }

            // Convert the bundled tray.png into a tray.webp so it is served the
            // same way as every other pack's tray icon.
            android.graphics.Bitmap trayBitmap;
            try (java.io.InputStream trayInput = context.getAssets().open("1/tray.png")) {
                trayBitmap = android.graphics.BitmapFactory.decodeStream(trayInput);
            }

            if (trayBitmap != null) {
                try {
                    File trayDestination = storage.getStickerFile("1", pack.trayImageFile);
                    StickerImageProcessor.saveTrayAsWebp(trayBitmap, trayDestination);
                } finally {
                    trayBitmap.recycle();
                }
            }

            if (!pack.stickers.isEmpty()) {
                savePack(pack);
                rebuildContentsFile();
            }

        } catch (Exception e) {
            android.util.Log.e(
                    "StickerPackManager",
                    "Unable to import bundled sample pack",
                    e
            );
        }
    }

    private void deleteDirectory(File directory)
            throws IOException {

        File[] files = directory.listFiles();

        if (files != null) {

            for (File file : files) {

                if (file.isDirectory()) {

                    deleteDirectory(file);

                } else if (!file.delete()) {

                    throw new IOException(
                            "Unable to delete file: "
                                    + file.getAbsolutePath()
                    );
                }
            }
        }

        if (!directory.delete()) {

            throw new IOException(
                    "Unable to delete directory: "
                            + directory.getAbsolutePath()
            );
        }
    }



}