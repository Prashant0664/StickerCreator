package com.example.samplestickerapp;

import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.os.AsyncTask;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Log;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * App home screen: lists sticker packs with support for metadata lazy-loading,
 * background queue downloads on scroll, and priority click-to-load.
 */
public class EntryActivity extends BaseActivity {

    private static final String TAG = "EntryActivity";
    private static final int REQUEST_CREATE_PACK = 2001;

    private boolean hasLoadedInitialPacks = false;
    private Parcelable savedLayoutState;
    private RecyclerView packRecyclerView;
    private LinearLayoutManager layoutManager;
    private RemotePackAdapter packAdapter;
    private TextView errorMessage;
    private TextView emptyMessage;
    private EditText searchEditText;
    private ProgressBar loadingIndicator;

    private AppPreferences preferences;
    private SupabaseApiClient apiClient;
    private DownloadQueueManager queueManager;

    private int remoteOffset = 0;
    private boolean isLoadingMore = false;
    private boolean hasMoreRemotePacks = true;
    private boolean isSearching = false;
    private String currentSearchQuery = "";

    private final List<RemotePackItem> displayList = new ArrayList<>();

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        setContentView(R.layout.activity_entry);
        applySystemBarInsetsToContentView();

        if (getSupportActionBar() != null) {
            getSupportActionBar().hide();
        }

        preferences = new AppPreferences(this);
        apiClient = new SupabaseApiClient();
        queueManager = DownloadQueueManager.getInstance(this);

        packRecyclerView = findViewById(R.id.pack_recycler_view);
        layoutManager = new LinearLayoutManager(this);
        packRecyclerView.setLayoutManager(layoutManager);

        errorMessage = findViewById(R.id.error_message);
        emptyMessage = findViewById(R.id.empty_message);
        searchEditText = findViewById(R.id.search_edit_text);
        loadingIndicator = findViewById(R.id.loading_indicator);

        packAdapter = new RemotePackAdapter(displayList, this::onPackClicked);
        packRecyclerView.setAdapter(packAdapter);

        Button createPackButton = findViewById(R.id.create_pack_button);
        createPackButton.setOnClickListener(v -> {
            Intent intent = new Intent(EntryActivity.this, CreateStickerPackActivity.class);
            startActivityForResult(intent, REQUEST_CREATE_PACK);
        });

        setupSearch();
        setupScrollPagination();
        checkInitialSetup();
    }

    private void checkInitialSetup() {
        if (!SupabaseConfig.isConfigured()) {
            loadLocalPacksOnly();
            return;
        }

        String mode = preferences.getDownloadMode();
        if (AppPreferences.MODE_UNSET.equals(mode)) {
            showSetupDialog();
        } else {
            loadInitialPacks();
        }
    }

    private void showSetupDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Sticker Collection Setup")
                .setMessage("Would you like to download all sticker packs upfront, or load metadata and download packs as you scroll?")
                .setCancelable(false)
                .setPositiveButton("Download All", (dialog, which) -> {
                    preferences.setDownloadMode(AppPreferences.MODE_ALL);
                    startDownloadAll();
                })
                .setNegativeButton("Load As You Scroll", (dialog, which) -> {
                    preferences.setDownloadMode(AppPreferences.MODE_SCROLL);
                    loadInitialPacks();
                })
                .show();
    }

    private void setupSearch() {
        searchEditText.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch(searchEditText.getText().toString());
                return true;
            }
            return false;
        });

        searchEditText.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String query = s.toString().trim();
                if (query.isEmpty() && isSearching) {
                    isSearching = false;
                    currentSearchQuery = "";
                    loadInitialPacks();
                } else if (!query.isEmpty()) {
                    performSearch(query);
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void setupScrollPagination() {
        packRecyclerView.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                super.onScrolled(recyclerView, dx, dy);

                if (dy <= 0 || isSearching || isLoadingMore || !hasMoreRemotePacks) {
                    return;
                }

                int visibleItemCount = layoutManager.getChildCount();
                int totalItemCount = layoutManager.getItemCount();
                int firstVisibleItemPosition = layoutManager.findFirstVisibleItemPosition();

                if ((visibleItemCount + firstVisibleItemPosition) >= totalItemCount - 2
                        && firstVisibleItemPosition >= 0) {
                    loadNextRemoteBatch();
                }
            }
        });
    }

    @Override
    protected void onResume() {
//        super.onResume();
//        if (!isSearching) {
//            loadInitialPacks();
//        }
        super.onResume();
        if (!hasLoadedInitialPacks) {
            return;
        }
        if (!isSearching && !displayList.isEmpty()) {
            refreshLocalPackStatusInPlace();
            packAdapter.notifyDataSetChanged();
            if (savedLayoutState != null && layoutManager != null) {
                layoutManager.onRestoreInstanceState(savedLayoutState);
            }
        }
    }

    private void refreshLocalPackStatusInPlace() {
        try {
            StickerPackManager manager = new StickerPackManager(this);
            List<StickerPackData> localPacks = manager.getAllPacks();
            Collections.sort(localPacks, (a, b) -> a.name.compareToIgnoreCase(b.name));

            List<RemotePackItem> merged = new ArrayList<>(localPacks.size() + displayList.size());
            for (StickerPackData p : localPacks) {
                merged.add(new RemotePackItem(p));
            }
            for (RemotePackItem item : displayList) {
                if (!item.isLocal) {
                    merged.add(item);
                }
            }
            displayList.clear();
            displayList.addAll(merged);
        } catch (Exception e) {
            Log.e(TAG, "Failed to refresh local packs", e);
        }
    }

    private void loadLocalPacksOnly() {
        try {
            StickerPackManager manager = new StickerPackManager(this);
            List<StickerPackData> localPacks = manager.getAllPacks();
            displayList.clear();
            for (StickerPackData p : localPacks) {
                displayList.add(new RemotePackItem(p));
            }
            packAdapter.notifyDataSetChanged();
            emptyMessage.setVisibility(displayList.isEmpty() ? View.VISIBLE : View.GONE);
        } catch (Exception e) {
            Log.e(TAG, "Failed to load local packs", e);
        }
    }

    private void loadInitialPacks() {
        remoteOffset = 0;
        hasMoreRemotePacks = true;
        displayList.clear();

        // 1. Load local packs first (pinned at top)
        try {
            StickerPackManager manager = new StickerPackManager(this);
            List<StickerPackData> localPacks = manager.getAllPacks();
            Collections.sort(localPacks, (a, b) -> a.name.compareToIgnoreCase(b.name));
            for (StickerPackData p : localPacks) {
                displayList.add(new RemotePackItem(p));
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to load local packs", e);
        }

        packAdapter.notifyDataSetChanged();
        emptyMessage.setVisibility(displayList.isEmpty() ? View.VISIBLE : View.GONE);

        // 2. Fetch first batch of remote metadata
        if (SupabaseConfig.isConfigured()) {
            loadNextRemoteBatch();
        }
    }

    private void loadNextRemoteBatch() {
        if (isLoadingMore || !hasMoreRemotePacks || !SupabaseConfig.isConfigured()) {
            return;
        }
        isLoadingMore = true;
        new LoadRemoteMetadataTask(this, remoteOffset, SupabaseConfig.PAGE_SIZE * 2).execute();
    }

    private void performSearch(String query) {
        isSearching = true;
        currentSearchQuery = query.toLowerCase();

        // Filter local packs
        displayList.clear();
        try {
            StickerPackManager manager = new StickerPackManager(this);
            for (StickerPackData p : manager.getAllPacks()) {
                if (p.name.toLowerCase().contains(currentSearchQuery) || p.publisher.toLowerCase().contains(currentSearchQuery)) {
                    displayList.add(new RemotePackItem(p));
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Search local failed", e);
        }
        packAdapter.notifyDataSetChanged();

        if (SupabaseConfig.isConfigured()) {
            new SearchRemoteMetadataTask(this, query).execute();
        }
    }
    @Override
    protected void onPause() {
        super.onPause();
        if (layoutManager != null) {
            savedLayoutState = layoutManager.onSaveInstanceState();
        }
    }

    private void onPackClicked(RemotePackItem item) {
        if (item.isLocal) {
            openPack(item.localPack.identifier);
            return;
        }

        // Remote pack: check if installed locally
        File packDir = new StickerStorage(this).getPackDirectory(item.remotePack.id);
        File packJson = new File(packDir, "pack.json");

        if (packJson.exists()) {
            openPack(item.remotePack.id);
        } else {
            // Priority click-to-load: download immediately with high priority
            new PriorityDownloadTask(this, item.remotePack).execute();
        }
    }

    private void openPack(String packId) {
        Intent intent = new Intent(this, StickerPackDetailsActivity.class);
        intent.putExtra(StickerPackDetailsActivity.EXTRA_STICKER_PACK_ID, packId);
        startActivity(intent);
    }

    private void startDownloadAll() {
        new DownloadAllTask(this).execute();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_CREATE_PACK && resultCode == RESULT_OK) {
            loadInitialPacks();
        }
    }

    // ==========================================
    // DATA ITEM WRAPPER FOR ADAPTER
    // ==========================================
    public static class RemotePackItem {
        public boolean isLocal;
        public StickerPackData localPack;
        public RemoteStickerPack remotePack;

        public RemotePackItem(StickerPackData localPack) {
            this.isLocal = true;
            this.localPack = localPack;
        }

        public RemotePackItem(RemoteStickerPack remotePack) {
            this.isLocal = false;
            this.remotePack = remotePack;
        }
    }

    // ==========================================
    // ASYNC TASKS
    // ==========================================

    private static class LoadRemoteMetadataTask extends AsyncTask<Void, Void, List<RemoteStickerPack>> {
        private final WeakReference<EntryActivity> activityRef;
        private final int offset;
        private final int limit;

        LoadRemoteMetadataTask(EntryActivity activity, int offset, int limit) {
            this.activityRef = new WeakReference<>(activity);
            this.offset = offset;
            this.limit = limit;
        }

        @Override
        protected void onPreExecute() {
            EntryActivity activity = activityRef.get();
            if (activity != null) {
                activity.isLoadingMore = true;
                activity.loadingIndicator.setVisibility(View.VISIBLE);
            }
        }

        @Override
        protected List<RemoteStickerPack> doInBackground(Void... voids) {
            EntryActivity activity = activityRef.get();
            if (activity == null) {
                return Collections.emptyList();
            }
            return activity.apiClient.fetchPacks(limit, offset);
        }

        @Override
        protected void onPostExecute(List<RemoteStickerPack> batch) {
            EntryActivity activity = activityRef.get();
            if (activity == null) {
                return;
            }

            activity.isLoadingMore = false;
            activity.loadingIndicator.setVisibility(View.GONE);

            if (batch.isEmpty() || batch.size() < limit) {
                activity.hasMoreRemotePacks = false;
            }

            activity.remoteOffset += batch.size();

            java.util.Set<String> existingIds = new java.util.HashSet<>();
            try {
                StickerPackManager manager = new StickerPackManager(activity);
                for (StickerPackData p : manager.getAllPacks()) {
                    existingIds.add(p.identifier);
                }
            } catch (Exception ignored) {}

            for (RemotePackItem item : activity.displayList) {
                if (!item.isLocal && item.remotePack != null) {
                    existingIds.add(item.remotePack.id);
                }
            }

            for (RemoteStickerPack pack : batch) {
                if (!existingIds.contains(pack.id)) {
                    existingIds.add(pack.id);
                    activity.displayList.add(new RemotePackItem(pack));
                    activity.queueManager.enqueue(pack);
                }
            }

            activity.packAdapter.notifyDataSetChanged();
            activity.emptyMessage.setVisibility(activity.displayList.isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private static class SearchRemoteMetadataTask extends AsyncTask<Void, Void, List<RemoteStickerPack>> {
        private final WeakReference<EntryActivity> activityRef;
        private final String query;

        SearchRemoteMetadataTask(EntryActivity activity, String query) {
            this.activityRef = new WeakReference<>(activity);
            this.query = query;
        }

        @Override
        protected void onPreExecute() {
            EntryActivity activity = activityRef.get();
            if (activity != null) {
                activity.loadingIndicator.setVisibility(View.VISIBLE);
            }
        }

        @Override
        protected List<RemoteStickerPack> doInBackground(Void... voids) {
            EntryActivity activity = activityRef.get();
            if (activity == null) {
                return Collections.emptyList();
            }
            return activity.apiClient.searchPacks(query, 15, 0);
        }

        @Override
        protected void onPostExecute(List<RemoteStickerPack> results) {
            EntryActivity activity = activityRef.get();
            if (activity == null) {
                return;
            }

            activity.loadingIndicator.setVisibility(View.GONE);

            java.util.Set<String> existingIds = new java.util.HashSet<>();
            try {
                StickerPackManager manager = new StickerPackManager(activity);
                for (StickerPackData p : manager.getAllPacks()) {
                    existingIds.add(p.identifier);
                }
            } catch (Exception ignored) {}

            for (RemotePackItem item : activity.displayList) {
                if (!item.isLocal && item.remotePack != null) {
                    existingIds.add(item.remotePack.id);
                }
            }

            for (RemoteStickerPack pack : results) {
                if (!existingIds.contains(pack.id)) {
                    existingIds.add(pack.id);
                    activity.displayList.add(new RemotePackItem(pack));
                    activity.queueManager.enqueue(pack);
                }
            }
            activity.packAdapter.notifyDataSetChanged();
        }
    }

    private static class PriorityDownloadTask extends AsyncTask<Void, Void, Boolean> {
        private final WeakReference<EntryActivity> activityRef;
        private final RemoteStickerPack pack;
        private ProgressDialog progressDialog;

        PriorityDownloadTask(EntryActivity activity, RemoteStickerPack pack) {
            this.activityRef = new WeakReference<>(activity);
            this.pack = pack;
        }

        @Override
        protected void onPreExecute() {
            EntryActivity activity = activityRef.get();
            if (activity != null) {
                progressDialog = new ProgressDialog(activity);
                progressDialog.setTitle("Downloading Pack");
                progressDialog.setMessage("Downloading " + pack.name + "...");
                progressDialog.setCancelable(false);
                progressDialog.show();
            }
        }

        @Override
        protected Boolean doInBackground(Void... voids) {
            EntryActivity activity = activityRef.get();
            if (activity == null) {
                return false;
            }
            return activity.queueManager.downloadImmediately(pack);
        }

        @Override
        protected void onPostExecute(Boolean success) {
            if (progressDialog != null && progressDialog.isShowing()) {
                progressDialog.dismiss();
            }
            EntryActivity activity = activityRef.get();
            if (activity != null) {
                if (success) {
                    activity.openPack(pack.id);
                } else {
                    Toast.makeText(activity, "Failed to download sticker pack", Toast.LENGTH_SHORT).show();
                }
            }
        }
    }

    private static class DownloadAllTask extends AsyncTask<Void, String, Integer> {
        private final WeakReference<EntryActivity> activityRef;
        private ProgressDialog progressDialog;

        DownloadAllTask(EntryActivity activity) {
            this.activityRef = new WeakReference<>(activity);
        }

        @Override
        protected void onPreExecute() {
            EntryActivity activity = activityRef.get();
            if (activity != null) {
                progressDialog = new ProgressDialog(activity);
                progressDialog.setTitle("Downloading All Stickers");
                progressDialog.setMessage("Fetching list...");
                progressDialog.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
                progressDialog.setCancelable(false);
                progressDialog.show();
            }
        }

        @Override
        protected Integer doInBackground(Void... voids) {
            EntryActivity activity = activityRef.get();
            if (activity == null) {
                return 0;
            }
            List<RemoteStickerPack> remotePacks = activity.apiClient.fetchAllPacks();
            if (remotePacks.isEmpty()) {
                return 0;
            }
            if (progressDialog != null) {
                progressDialog.setMax(remotePacks.size());
            }
            int count = 0;
            for (int i = 0; i < remotePacks.size(); i++) {
                RemoteStickerPack p = remotePacks.get(i);
                publishProgress(String.valueOf(i + 1), String.valueOf(remotePacks.size()), p.name);
                if (activity.queueManager.downloadImmediately(p)) {
                    count++;
                }
            }
            return count;
        }

        @Override
        protected void onProgressUpdate(String... values) {
            if (progressDialog != null && values.length >= 3) {
                progressDialog.setProgress(Integer.parseInt(values[0]));
                progressDialog.setMessage("Downloading " + values[2] + " (" + values[0] + "/" + values[1] + ")...");
            }
        }

        @Override
        protected void onPostExecute(Integer count) {
            if (progressDialog != null && progressDialog.isShowing()) {
                progressDialog.dismiss();
            }
            EntryActivity activity = activityRef.get();
            if (activity != null) {
                activity.preferences.setAllDownloaded(true);
                activity.loadInitialPacks();
                Toast.makeText(activity, "Downloaded " + count + " packs", Toast.LENGTH_LONG).show();
            }
        }
    }
}
