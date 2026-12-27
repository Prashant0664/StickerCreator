# StickerNexus — Android WhatsApp Sticker App with Supabase & Cloudinary

## Overview

**StickerNexus** is a feature-rich, high-performance Android application built for WhatsApp stickers. It bridges local sticker creation with cloud streaming by integrating **Supabase** (PostgreSQL database) and **Cloudinary** (CDN for lightning-fast animated and static WebP thumbnails).

---

## Core Features & Functionality

1. **Supabase Cloud Integration**:
   - Stream hundreds of sticker packs dynamically with paginated infinite scroll.
   - Full-text search across pack names and publishers.
2. **Cloudinary Animated Thumbnails**:
   - High-speed CDN delivery for animated and static WebP tray icons (`tray_image_url`).
   - Persistent thumbnail mapping so downloaded and searched packs retain their animated Cloudinary previews.
3. **Animated & Static WebP Support**:
   - Powered by **Fresco** with automatic animation playback (`setAutoPlayAnimations(true)`).
   - Supports both static and animated sticker packs adhering to WhatsApp's strict WASticker constraints.
4. **Duplicate Prevention & List Uniqueness**:
   - Automatic local deduplication: if a remote pack exists locally on your device, the remote listing is silently dropped.
   - Robust pagination race-condition protection preventing duplicate pack entries during fast scrolling.
5. **Manual Pack Creation & Validation**:
   - Create custom sticker packs locally with unique ID and name validation (prevents duplicate pack creation).
   - Automatic **1st-sticker thumbnail fallback** for newly created or custom packs.
6. **WhatsApp WASticker Compliance**:
   - Secure and robust `StickerContentProvider` sharing metadata and assets directly with WhatsApp.

---

## Project Structure

```text
StickerNexus/
├── app/
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── assets/                  # Bundled sample packs (e.g. assets/1)
│       ├── java/com/example/samplestickerapp/
│       │   ├── EntryActivity.java            # Main activity with infinite scroll & search
│       │   ├── StickerPackDetailsActivity.java # Pack preview & sticker grid
│       │   ├── StickerPackManager.java       # Local pack storage & contents.json builder
│       │   ├── PackDownloader.java           # Remote zip downloader & extractor
│       │   ├── SupabaseApiClient.java        # Supabase REST API client
│       │   ├── SupabaseConfig.java           # Supabase URL & Anon Key config
│       │   ├── RemotePackAdapter.java        # RecyclerView adapter with Fresco controllers
│       │   ├── LocalPackAdapter.java         # Local / created packs adapter
│       │   ├── StickerPreviewActivity.java   # Full-screen animated sticker preview
│       │   ├── CreateStickerPackActivity.java # Manual pack creation with uniqueness check
│       │   └── StickerContentProvider.java   # WhatsApp WASticker content provider
│       └── res/
└── scripts/
    ├── generate_thumbnail_updates.py         # Generates SQL updates from CSV
    └── upload_to_supabase.py                 # Uploads metadata & links to Supabase
```

---

## Setup & Configuration

### 1. Supabase Backend Setup
1. Create a project on [Supabase](https://supabase.com).
2. Create the `sticker_packs` table using the SQL schema below:
   ```sql
   CREATE TABLE IF NOT EXISTS sticker_packs (
       id TEXT PRIMARY KEY,
       name TEXT NOT NULL,
       publisher TEXT NOT NULL,
       tags TEXT[] DEFAULT '{}',
       animated BOOLEAN NOT NULL DEFAULT FALSE,
       zip_url TEXT NOT NULL,
       tray_image_url TEXT,
       total_stickers INT NOT NULL DEFAULT 0,
       created_at TIMESTAMPTZ DEFAULT NOW()
   );

   CREATE INDEX IF NOT EXISTS idx_sticker_packs_search ON sticker_packs USING GIN (
       to_tsvector('english', name || ' ' || publisher || ' ' || array_to_string(tags, ' '))
   );
   ```
3. Update your credentials in `SupabaseConfig.java`:
   ```java
   public final class SupabaseConfig {
       public static final String SUPABASE_URL = "https://your-project.supabase.co";
       public static final String SUPABASE_ANON_KEY = "your-anon-key";
       public static final String TABLE_STICKER_PACKS = "sticker_packs";
       public static final int PAGE_SIZE = 6;
   }
   ```

---

## How to Use the App

1. **Browse & Search**: Launch the app to view local and remote sticker packs. Use the search bar to find packs instantly.
2. **Download Remote Packs**: Tap on any remote pack to download it with high priority or scroll down for infinite pagination.
3. **Preview Stickers**: Tap any pack to view its sticker grid, and tap individual stickers for a full-screen animated preview.
4. **Add to WhatsApp**: Tap **"Add to WhatsApp"** on any pack to integrate stickers directly into WhatsApp.
5. **Create Custom Packs**: Create your own packs locally. The app validates name uniqueness and automatically generates animated/static 1st-sticker thumbnails.

---

## Build & Test

Open the project in [Android Studio](https://developer.android.com/studio/) and run:
```bash
./gradlew assembleDebug
```
