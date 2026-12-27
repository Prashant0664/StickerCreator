package com.example.samplestickerapp;

import java.util.ArrayList;
import java.util.List;

public class StickerPackData {

    public String identifier;
    public String name;
    public String publisher;
    public String trayImageFile;
    public String trayImageUrl;

    /**
     * Whether this pack's stickers are animated WebP (true) or static WebP
     * (false). WhatsApp requires every sticker in a pack to match this flag -
     * a pack can never mix static and animated stickers. This is locked in
     * once the pack's first sticker is added (see
     * {@link StickerPackManager#addStickerFromUri}) and cannot change
     * afterwards unless every sticker is removed.
     */
    public boolean animatedStickerPack;

    public List<StickerData> stickers = new ArrayList<>();

    public StickerPackData(
            String identifier,
            String name,
            String publisher,
            String trayImageFile
    ) {
        this.identifier = identifier;
        this.name = name;
        this.publisher = publisher;
        this.trayImageFile = trayImageFile;
    }

    public static class StickerData {

        public String imageFile;
        public List<String> emojis = new ArrayList<>();

        public StickerData(
                String imageFile,
                List<String> emojis
        ) {
            this.imageFile = imageFile;
            this.emojis.addAll(emojis);
        }
    }
}