/*
 * Copyright (c) Meta Platforms, Inc. and affiliates.
 * All rights reserved.
 *
 * This source code is licensed under the BSD-style license found in the
 * LICENSE file in the root directory of this source tree.
 */

package com.example.samplestickerapp;

import android.app.Application;

import com.facebook.drawee.backends.pipeline.Fresco;

public class StickerApplication extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        Fresco.initialize(this);

        // Make the bundled sample pack (assets/1) available in managed storage
        // the first time the app runs, so users have an example pack to look
        // at alongside any packs they create themselves.
        StickerPackManager manager = new StickerPackManager(this);
        manager.importBundledSamplePackIfNeeded();
        try {
            manager.rebuildContentsFile();
        } catch (Exception e) {
            android.util.Log.e("StickerApplication", "Unable to rebuild contents.json on startup", e);
        }
    }
}
