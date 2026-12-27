package com.example.samplestickerapp;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;

import java.io.File;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Manages background downloading of sticker packs in a priority queue.
 * Allows queuing packs as the user scrolls, and boosting priority when a user taps a pack.
 */
public class DownloadQueueManager {

    private static final String TAG = "DownloadQueueManager";
    private static DownloadQueueManager instance;

    private final Context context;
    private final PackDownloader downloader;
    private final BlockingQueue<RemoteStickerPack> queue;
    private final Set<String> processingOrInstalledIds;
    private Thread workerThread;
    private volatile boolean isRunning = false;

    public static synchronized DownloadQueueManager getInstance(@NonNull Context context) {
        if (instance == null) {
            instance = new DownloadQueueManager(context);
        }
        return instance;
    }

    private DownloadQueueManager(@NonNull Context context) {
        this.context = context.getApplicationContext();
        this.downloader = new PackDownloader(this.context);
        this.queue = new LinkedBlockingQueue<>();
        this.processingOrInstalledIds = Collections.synchronizedSet(new HashSet<>());
        startWorker();
    }

    public synchronized void startWorker() {
        if (isRunning) {
            return;
        }
        isRunning = true;
        workerThread = new Thread(() -> {
            while (isRunning) {
                try {
                    RemoteStickerPack pack = queue.take();
                    if (pack != null) {
                        File packDir = new StickerStorage(context).getPackDirectory(pack.id);
                        File packJson = new File(packDir, "pack.json");
                        if (!packJson.exists()) {
                            downloader.downloadAndInstallPack(pack);
                        }
                        processingOrInstalledIds.add(pack.id);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (Exception e) {
                    Log.e(TAG, "Error in download worker loop", e);
                }
            }
        }, "DownloadQueueWorker");
        workerThread.start();
    }

    public void enqueue(@NonNull RemoteStickerPack pack) {
        File packDir = new StickerStorage(context).getPackDirectory(pack.id);
        File packJson = new File(packDir, "pack.json");
        if (packJson.exists() || processingOrInstalledIds.contains(pack.id)) {
            return;
        }

        if (!queue.contains(pack)) {
            queue.offer(pack);
        }
    }

    /**
     * Instantly downloads a pack with high priority (bumped to front of queue),
     * blocking until installed. Used when user clicks an uninstalled pack.
     */
    public boolean downloadImmediately(@NonNull RemoteStickerPack pack) {
        File packDir = new StickerStorage(context).getPackDirectory(pack.id);
        File packJson = new File(packDir, "pack.json");
        if (packJson.exists()) {
            return true;
        }

        boolean success = downloader.downloadAndInstallPack(pack);
        if (success) {
            processingOrInstalledIds.add(pack.id);
        }
        return success;
    }
}
