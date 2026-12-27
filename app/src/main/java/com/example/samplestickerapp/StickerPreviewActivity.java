package com.example.samplestickerapp;

import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.facebook.drawee.backends.pipeline.Fresco;
import com.facebook.drawee.interfaces.DraweeController;
import com.facebook.drawee.view.SimpleDraweeView;

import java.io.File;

/**
 * Full-screen zoomed preview of a single sticker, with an option to delete it.
 * Requires both {@link #EXTRA_STICKER_PACK_ID} and
 * {@link #EXTRA_STICKER_FILE_NAME} so it can operate on any pack (not just a
 * hardcoded one).
 */
public class StickerPreviewActivity extends BaseActivity {

    public static final String EXTRA_STICKER_PACK_ID = "sticker_pack_id_for_preview";
    public static final String EXTRA_STICKER_FILE_NAME = "sticker_file_name_for_preview";

    private String packId;
    private File stickerFile;

    @Override
    protected void onCreate(
            @Nullable Bundle savedInstanceState) {

        super.onCreate(savedInstanceState);

        setContentView(
                R.layout.activity_sticker_preview
        );
        applySystemBarInsetsToContentView();

        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }

        packId = getIntent().getStringExtra(EXTRA_STICKER_PACK_ID);
        String fileName = getIntent().getStringExtra(EXTRA_STICKER_FILE_NAME);

        if (packId == null || fileName == null) {
            finish();
            return;
        }

        stickerFile = new StickerStorage(this).getStickerFile(packId, fileName);

        if (!stickerFile.exists()) {
            finish();
            return;
        }

        SimpleDraweeView previewImage =
                findViewById(
                        R.id.preview_image
                );

        DraweeController controller = Fresco.newDraweeControllerBuilder()
                .setUri(Uri.fromFile(stickerFile))
                .setAutoPlayAnimations(true)
                .build();
        previewImage.setController(controller);

        findViewById(
                R.id.back_button
        ).setOnClickListener(
                v -> finish()
        );

        Button deleteButton =
                findViewById(
                        R.id.delete_button
                );

        deleteButton.setOnClickListener(
                v -> confirmDelete()
        );
    }

    private void confirmDelete() {

        AlertDialog dialog =
                new AlertDialog.Builder(this)
                        .setTitle("Delete sticker?")
                        .setMessage(
                                stickerFile.getName()
                        )
                        .setNegativeButton(
                                "Cancel",
                                null
                        )
                        .setPositiveButton(
                                "Delete",
                                (dialogInterface, which) ->
                                        deleteSticker()
                        )
                        .create();

        dialog.setOnShowListener(
                dialogInterface -> {

                    @SuppressWarnings("deprecation")
                    int textColor =
                            getResources().getColor(
                                    android.R.color.black
                            );

                    android.widget.TextView message =
                            dialog.findViewById(
                                    android.R.id.message
                            );

                    if (message != null) {
                        message.setTextColor(
                                textColor
                        );
                    }

                    dialog.getButton(
                            AlertDialog.BUTTON_NEGATIVE
                    ).setTextColor(textColor);

                    dialog.getButton(
                            AlertDialog.BUTTON_POSITIVE
                    ).setTextColor(textColor);
                }
        );

        dialog.show();
    }

    private void deleteSticker() {

        try {

            StickerPackManager manager =
                    new StickerPackManager(this);

            manager.deleteSticker(
                    packId,
                    stickerFile.getName()
            );

            setResult(RESULT_OK);
            finish();

        } catch (Exception e) {

            android.util.Log.e(
                    "LUCKY_STICKERS",
                    "Failed to delete sticker",
                    e
            );
        }
    }
}
