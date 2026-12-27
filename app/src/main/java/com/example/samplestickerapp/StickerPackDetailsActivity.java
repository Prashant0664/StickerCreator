/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the BSD-style license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.example.samplestickerapp;

import android.content.Intent;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.AsyncTask;
import android.text.format.Formatter;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.facebook.drawee.backends.pipeline.Fresco;
import com.facebook.drawee.interfaces.DraweeController;
import com.facebook.drawee.view.SimpleDraweeView;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Single editable screen for one sticker pack: shows the pack's stickers in a
 * grid (tap to zoom, long-press to delete), lets the user add new stickers
 * (from an image/gif picked on-device, converted to a valid 512x512 WebP),
 * delete the whole pack, and add the pack to WhatsApp.
 */
public class StickerPackDetailsActivity extends AddStickerPackActivity {

    private static final String TAG = "StickerPackDetails";
    private static final int REQUEST_PICK_IMAGE = 3001;

    /**
     * Do not change this value as it is also used by WhatsApp.
     */
    public static final String EXTRA_STICKER_PACK_ID = "sticker_pack_id";
    public static final String EXTRA_STICKER_PACK_AUTHORITY = "sticker_pack_authority";
    public static final String EXTRA_STICKER_PACK_NAME = "sticker_pack_name";

    // Retained for compatibility with StickerPackInfoActivity / the original
    // WhatsApp sample's multi-pack browsing flow (StickerPackListAdapter),
    // which are not part of the primary create/edit flow but are kept in the
    // project and must keep compiling.
    public static final String EXTRA_STICKER_PACK_WEBSITE = "sticker_pack_website";
    public static final String EXTRA_STICKER_PACK_EMAIL = "sticker_pack_email";
    public static final String EXTRA_STICKER_PACK_PRIVACY_POLICY = "sticker_pack_privacy_policy";
    public static final String EXTRA_STICKER_PACK_LICENSE_AGREEMENT = "sticker_pack_license_agreement";
    public static final String EXTRA_STICKER_PACK_TRAY_ICON = "sticker_pack_tray_icon";
    public static final String EXTRA_SHOW_UP_BUTTON = "show_up_button";
    public static final String EXTRA_STICKER_PACK_DATA = "sticker_pack";

    private String packId;
    private StickerPackData pack;

    private RecyclerView recyclerView;
    private GridLayoutManager layoutManager;
    private LocalStickerAdapter stickerAdapter;
    private List<File> stickerFiles;

    private TextView packNameTextView;
    private TextView packPublisherTextView;
    private TextView packSizeTextView;
    private TextView stickerCountLabel;
    private TextView errorMessageView;
    private SimpleDraweeView packTrayIcon;
    private Button addStickerButton;
    private View addToWhatsAppButton;
    private View alreadyAddedText;

    private WhiteListCheckAsyncTask whiteListCheckAsyncTask;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_sticker_pack_details);

        // This screen uses its own Toolbar (set below) instead of the
        // framework ActionBar, because the AppBarLayout wrapping it already
        // reserves space for the status bar via fitsSystemWindows="true".
        // Applying top inset padding again here would push the header
        // (tray icon / pack name) down twice, re-creating the overlap this
        // is meant to fix.
        applyBottomSystemBarInsetsToContentView();

        androidx.appcompat.widget.Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        toolbar.setNavigationOnClickListener(v -> onSupportNavigateUp());

        packId = getIntent().getStringExtra(EXTRA_STICKER_PACK_ID);

        if (packId == null) {
            Toast.makeText(this, "Missing sticker pack id", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        packNameTextView = findViewById(R.id.pack_name);
        packPublisherTextView = findViewById(R.id.author);
        packTrayIcon = findViewById(R.id.tray_image);
        packSizeTextView = findViewById(R.id.pack_size);
        stickerCountLabel = findViewById(R.id.sticker_count_label);
        errorMessageView = findViewById(R.id.error_message);

        addToWhatsAppButton = findViewById(R.id.add_to_whatsapp_button);
        alreadyAddedText = findViewById(R.id.already_added_text);
        addStickerButton = findViewById(R.id.add_sticker_button);
        View deletePackButton = findViewById(R.id.delete_pack_button);

        layoutManager = new GridLayoutManager(this, 3);
        recyclerView = findViewById(R.id.sticker_list);
        recyclerView.setLayoutManager(layoutManager);

        addStickerButton.setOnClickListener(v -> onAddStickerClicked());
        deletePackButton.setOnClickListener(v -> confirmDeletePack());
        addToWhatsAppButton.setOnClickListener(v -> onAddToWhatsAppClicked());

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        loadPack();
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (pack != null) {
            whiteListCheckAsyncTask = new WhiteListCheckAsyncTask(this);
            whiteListCheckAsyncTask.execute(packId);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (whiteListCheckAsyncTask != null && !whiteListCheckAsyncTask.isCancelled()) {
            whiteListCheckAsyncTask.cancel(true);
        }
    }

    private void loadPack() {
        try {
            StickerPackManager manager = new StickerPackManager(this);
            pack = manager.getPack(packId);

            if (pack == null) {
                Toast.makeText(this, "Sticker pack not found", Toast.LENGTH_LONG).show();
                finish();
                return;
            }

            bindPackHeader();
            bindStickerGrid();

            if (getSupportActionBar() != null) {
                getSupportActionBar().setTitle(pack.name);
            }

        } catch (Exception e) {
            Log.e(TAG, "Unable to load sticker pack: " + packId, e);
            Toast.makeText(this, "Unable to load sticker pack", Toast.LENGTH_LONG).show();
            finish();
        }
    }

    private void bindPackHeader() {
        packNameTextView.setText(pack.name);
        packPublisherTextView.setText(pack.publisher);

        File trayFile = new StickerStorage(this).getStickerFile(pack.identifier, pack.trayImageFile);
        if (trayFile.exists()) {
            DraweeController controller = Fresco.newDraweeControllerBuilder()
                    .setUri(Uri.fromFile(trayFile))
                    .setAutoPlayAnimations(true)
                    .build();
            packTrayIcon.setController(controller);
        }

        long totalSize = 0;
        File packDirectory = new StickerPackManager(this).getPackDirectory(pack.identifier);
        File[] files = packDirectory.listFiles();
        if (files != null) {
            for (File file : files) {
                totalSize += file.length();
            }
        }
        packSizeTextView.setText(Formatter.formatShortFileSize(this, totalSize));
    }

    private void bindStickerGrid() {
        File packDirectory = new StickerPackManager(this).getPackDirectory(pack.identifier);

        stickerFiles = new ArrayList<>();
        for (StickerPackData.StickerData sticker : pack.stickers) {
            stickerFiles.add(new File(packDirectory, sticker.imageFile));
        }

        stickerAdapter = new LocalStickerAdapter(
                stickerFiles,
                this::openStickerPreview,
                this::confirmDeleteSticker
        );

        recyclerView.setAdapter(stickerAdapter);

        updateStickerCountLabel();
    }

    private void updateStickerCountLabel() {
        int count = pack.stickers.size();
        String typeLabel = count == 0
                ? ""
                : (pack.animatedStickerPack ? " (animated)" : " (static)");
        stickerCountLabel.setText(
                count + " / " + StickerPackManager.MAX_STICKERS_PER_PACK
                        + " stickers" + typeLabel + " • tap to preview, hold to delete"
        );
        addStickerButton.setEnabled(count < StickerPackManager.MAX_STICKERS_PER_PACK);
    }

    private void openStickerPreview(File stickerFile) {
        Intent intent = new Intent(this, StickerPreviewActivity.class);
        intent.putExtra(StickerPreviewActivity.EXTRA_STICKER_PACK_ID, pack.identifier);
        intent.putExtra(StickerPreviewActivity.EXTRA_STICKER_FILE_NAME, stickerFile.getName());
        startActivity(intent);
    }

    private void confirmDeleteSticker(File stickerFile) {
        new AlertDialog.Builder(this)
                .setTitle("Delete sticker?")
                .setMessage(stickerFile.getName())
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> deleteSticker(stickerFile))
                .show();
    }

    private void deleteSticker(File stickerFile) {
        try {
            StickerPackManager manager = new StickerPackManager(this);
            manager.deleteSticker(pack.identifier, stickerFile.getName());
            loadPack();
        } catch (Exception e) {
            Log.e(TAG, "Failed to delete sticker", e);
            showError(e.getMessage());
        }
    }

    private void onAddStickerClicked() {
        if (pack.stickers.size() >= StickerPackManager.MAX_STICKERS_PER_PACK) {
            showError(
                    "This pack already has the maximum of "
                            + StickerPackManager.MAX_STICKERS_PER_PACK
                            + " stickers"
            );
            return;
        }

        hideError();

        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        try {
            startActivityForResult(intent, REQUEST_PICK_IMAGE);
        } catch (Exception e) {
            Log.e(TAG, "Unable to launch image picker", e);
            showError("Unable to open image picker");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode != REQUEST_PICK_IMAGE || resultCode != RESULT_OK || data == null) {
            return;
        }

        List<Uri> uris = new ArrayList<>();

        android.content.ClipData clipData =
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.JELLY_BEAN
                        ? data.getClipData()
                        : null;

        if (clipData != null) {
            // User selected multiple images: they come back as ClipData items.
            for (int i = 0; i < clipData.getItemCount(); i++) {
                Uri uri = clipData.getItemAt(i).getUri();
                if (uri != null) {
                    uris.add(uri);
                }
            }
        } else if (data.getData() != null) {
            // User selected a single image.
            uris.add(data.getData());
        }

        if (uris.isEmpty()) {
            return;
        }

        int remainingSlots = StickerPackManager.MAX_STICKERS_PER_PACK - pack.stickers.size();
        if (uris.size() > remainingSlots) {
            showError(
                    "Only " + remainingSlots + " of the " + uris.size()
                            + " selected images were added (pack limit is "
                            + StickerPackManager.MAX_STICKERS_PER_PACK + " stickers)."
            );
            uris = uris.subList(0, Math.max(remainingSlots, 0));
        }

        if (uris.isEmpty()) {
            return;
        }

        new AddStickersTask(this, uris).execute();
    }

    private void onStickersAdded(int addedCount, @Nullable String errorMessage) {
        if (errorMessage != null) {
            showError(
                    addedCount > 0
                            ? addedCount + " sticker(s) added. " + errorMessage
                            : errorMessage
            );
        }
        if (addedCount > 0) {
            loadPack();
        }
    }

    private void onAddToWhatsAppClicked() {
        hideError();
        new ValidateAndAddTask(this).execute();
    }

    private void confirmDeletePack() {
        new AlertDialog.Builder(this)
                .setTitle("Delete sticker pack?")
                .setMessage("Delete \"" + pack.name + "\" and all of its stickers?")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (dialog, which) -> deletePack())
                .show();
    }

    private void deletePack() {
        try {
            StickerPackManager manager = new StickerPackManager(this);
            manager.deletePack(pack.identifier);
            finish();
        } catch (Exception e) {
            Log.e(TAG, "Failed to delete sticker pack", e);
            new AlertDialog.Builder(this)
                    .setTitle("Unable to delete pack")
                    .setMessage(e.getMessage() != null ? e.getMessage() : "Unknown error")
                    .setPositiveButton(android.R.string.ok, null)
                    .show();
        }
    }

    private void showError(@Nullable String message) {
        errorMessageView.setText(message != null ? message : "Unknown error");
        errorMessageView.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        errorMessageView.setVisibility(View.GONE);
    }

    private void updateAddUI(boolean isWhitelisted) {
        if (isWhitelisted) {
            addToWhatsAppButton.setVisibility(View.GONE);
            alreadyAddedText.setVisibility(View.VISIBLE);
        } else {
            addToWhatsAppButton.setVisibility(View.VISIBLE);
            alreadyAddedText.setVisibility(View.GONE);
        }
    }

    /**
     * Decodes/crops/encodes each picked image off the UI thread and adds it
     * to the pack via {@link StickerPackManager#addStickerFromUri}. Keeps
     * going if an individual image fails (e.g. corrupt file) and reports a
     * summary at the end instead of aborting the whole batch.
     */
    private static class AddStickersTask extends AsyncTask<Void, Void, AddStickersTask.Result> {
        private final WeakReference<StickerPackDetailsActivity> activityRef;
        private final List<Uri> sourceUris;

        AddStickersTask(StickerPackDetailsActivity activity, List<Uri> sourceUris) {
            this.activityRef = new WeakReference<>(activity);
            this.sourceUris = sourceUris;
        }

        static class Result {
            int addedCount;
            String errorMessage;
        }

        @Override
        protected Result doInBackground(Void... voids) {
            Result result = new Result();

            StickerPackDetailsActivity activity = activityRef.get();
            if (activity == null) {
                return result;
            }

            StickerPackManager manager = new StickerPackManager(activity);
            List<String> failures = new ArrayList<>();

            for (Uri sourceUri : sourceUris) {
                try {
                    manager.addStickerFromUri(
                            activity.pack.identifier,
                            sourceUri,
                            Arrays.asList("\uD83D\uDE00")
                    );
                    result.addedCount++;
                } catch (Throwable t) {
                    // Catching Throwable (not just Exception) matters here:
                    // decoding a large/corrupt image can throw
                    // OutOfMemoryError, which must not silently kill the rest
                    // of the batch (or be swallowed without the user ever
                    // finding out why nothing was added).
                    Log.e(TAG, "Failed to add sticker from " + sourceUri, t);
                    failures.add(t.getMessage() != null ? t.getMessage() : "Unable to add sticker");
                }
            }

            if (!failures.isEmpty()) {
                boolean allSameMessage = true;
                for (String failure : failures) {
                    if (!failure.equals(failures.get(0))) {
                        allSameMessage = false;
                        break;
                    }
                }

                if (allSameMessage) {
                    // e.g. every image was rejected for the same reason (most
                    // commonly a static/animated type mismatch with the
                    // pack) - show that reason directly instead of a vague
                    // count.
                    result.errorMessage = failures.get(0);
                } else {
                    result.errorMessage = failures.size() == 1
                            ? failures.get(0)
                            : failures.size() + " image(s) could not be added.";
                }
            }

            return result;
        }

        @Override
        protected void onPostExecute(Result result) {
            StickerPackDetailsActivity activity = activityRef.get();
            if (activity != null) {
                activity.onStickersAdded(result.addedCount, result.errorMessage);
            }
        }
    }

    /**
     * Runs the official WhatsApp sticker pack validation (via the content
     * provider) off the UI thread before attempting to add the pack to
     * WhatsApp, so an invalid pack (e.g. fewer than 3 stickers) shows a clear
     * in-app message instead of letting WhatsApp reject it silently.
     */
    private static class ValidateAndAddTask extends AsyncTask<Void, Void, String> {
        private final WeakReference<StickerPackDetailsActivity> activityRef;

        ValidateAndAddTask(StickerPackDetailsActivity activity) {
            this.activityRef = new WeakReference<>(activity);
        }

        @Override
        protected String doInBackground(Void... voids) {
            StickerPackDetailsActivity activity = activityRef.get();
            if (activity == null) {
                return null;
            }
            try {
                if (activity.pack.stickers.size() < StickerPackManager.MIN_STICKERS_PER_PACK) {
                    return "Add at least " + StickerPackManager.MIN_STICKERS_PER_PACK
                            + " stickers before adding this pack to WhatsApp.";
                }

                new StickerPackManager(activity).rebuildContentsFile();

                StickerPack stickerPack = StickerPackLoader.fetchSingleStickerPack(activity, activity.pack.identifier);
                if (stickerPack != null) {
                    return null;
                }
                return "Unable to find sticker pack: " + activity.pack.identifier;
            } catch (Exception e) {
                Log.e(TAG, "Sticker pack failed validation", e);
                return e.getMessage() != null ? e.getMessage() : "Sticker pack is not valid";
            }
        }

        @Override
        protected void onPostExecute(String errorMessage) {
            StickerPackDetailsActivity activity = activityRef.get();
            if (activity == null) {
                return;
            }
            if (errorMessage != null) {
                activity.showError(errorMessage);
                return;
            }
            activity.addStickerPackToWhatsApp(activity.pack.identifier, activity.pack.name);
        }
    }

    private static class WhiteListCheckAsyncTask extends AsyncTask<String, Void, Boolean> {
        private final WeakReference<StickerPackDetailsActivity> activityRef;

        WhiteListCheckAsyncTask(StickerPackDetailsActivity activity) {
            this.activityRef = new WeakReference<>(activity);
        }

        @Override
        protected Boolean doInBackground(String... packIds) {
            StickerPackDetailsActivity activity = activityRef.get();
            if (activity == null) {
                return false;
            }
            return WhitelistCheck.isWhitelisted(activity, packIds[0]);
        }

        @Override
        protected void onPostExecute(Boolean isWhitelisted) {
            StickerPackDetailsActivity activity = activityRef.get();
            if (activity != null) {
                activity.updateAddUI(isWhitelisted);
            }
        }
    }
}
