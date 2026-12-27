/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the BSD-style license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.example.samplestickerapp;

import android.app.Dialog;
import android.os.Bundle;
import android.view.View;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.DialogFragment;

public abstract class BaseActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Every screen in this app (Android 15 / targetSdk 35) draws
        // edge-to-edge by default, meaning content can be drawn behind the
        // status bar and navigation bar unless we explicitly pad for them.
        // Without this, the top of each screen is obscured by the status
        // bar and the bottom-most button/content is obscured by the
        // navigation bar / gesture area.
        Window window = getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);

        // The app's background is light (white), so status/navigation bar
        // icons need to be dark to stay visible against it.
        WindowInsetsControllerCompat insetsController =
                WindowCompat.getInsetsController(window, window.getDecorView());
        insetsController.setAppearanceLightStatusBars(true);
        insetsController.setAppearanceLightNavigationBars(true);
    }

    /**
     * Pads {@code view} so its content is never drawn underneath the status
     * bar or navigation bar, while still letting the app's background
     * extend behind them (so the system bars blend with the app rather than
     * showing as plain black/white bars). Call this on each activity's root
     * content view after {@code setContentView}.
     */
    protected void applySystemBarInsets(@NonNull View view) {
        int initialPaddingLeft = view.getPaddingLeft();
        int initialPaddingTop = view.getPaddingTop();
        int initialPaddingRight = view.getPaddingRight();
        int initialPaddingBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    initialPaddingLeft + systemBars.left,
                    initialPaddingTop + systemBars.top,
                    initialPaddingRight + systemBars.right,
                    initialPaddingBottom + systemBars.bottom
            );
            return insets;
        });
    }

    /**
     * Convenience overload that automatically finds the root view passed to
     * {@code setContentView} (i.e. the single child of the activity's
     * content container) and applies system bar insets to it. Call this
     * right after {@code setContentView} in each activity's
     * {@code onCreate}.
     */
    protected void applySystemBarInsetsToContentView() {
        View content = findViewById(android.R.id.content);
        if (content instanceof android.view.ViewGroup
                && ((android.view.ViewGroup) content).getChildCount() > 0) {
            applySystemBarInsets(((android.view.ViewGroup) content).getChildAt(0));
        }
    }

    /**
     * Like {@link #applySystemBarInsetsToContentView()}, but only pads for
     * the bottom/left/right system bars, leaving the top untouched. Use this
     * on screens that already reserve top (status bar) space themselves via
     * an {@code AppBarLayout android:fitsSystemWindows="true"} + Toolbar -
     * applying top padding again here would double that space.
     */
    protected void applyBottomSystemBarInsetsToContentView() {
        View content = findViewById(android.R.id.content);
        if (!(content instanceof android.view.ViewGroup)
                || ((android.view.ViewGroup) content).getChildCount() == 0) {
            return;
        }

        View rootView = ((android.view.ViewGroup) content).getChildAt(0);

        int initialPaddingLeft = rootView.getPaddingLeft();
        int initialPaddingRight = rootView.getPaddingRight();
        int initialPaddingBottom = rootView.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(rootView, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    initialPaddingLeft + systemBars.left,
                    v.getPaddingTop(),
                    initialPaddingRight + systemBars.right,
                    initialPaddingBottom + systemBars.bottom
            );
            return insets;
        });
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }

    public static final class MessageDialogFragment extends DialogFragment {
        private static final String ARG_TITLE_ID = "title_id";
        private static final String ARG_MESSAGE = "message";

        static DialogFragment newInstance(@StringRes int titleId, String message) {
            DialogFragment fragment = new MessageDialogFragment();
            Bundle arguments = new Bundle();
            arguments.putInt(ARG_TITLE_ID, titleId);
            arguments.putString(ARG_MESSAGE, message);
            fragment.setArguments(arguments);
            return fragment;
        }

        @NonNull
        @Override
        public Dialog onCreateDialog(Bundle savedInstanceState) {
            @StringRes final int title = getArguments().getInt(ARG_TITLE_ID);
            String message = getArguments().getString(ARG_MESSAGE);

            AlertDialog.Builder dialogBuilder = new AlertDialog.Builder(getActivity())
                    .setMessage(message)
                    .setCancelable(true)
                    .setPositiveButton(android.R.string.ok, (dialog, which) -> dismiss());

            if (title != 0) {
                dialogBuilder.setTitle(title);
            }
            return dialogBuilder.create();
        }
    }
}
