package com.example.samplestickerapp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.facebook.drawee.backends.pipeline.Fresco;
import com.facebook.drawee.interfaces.DraweeController;
import com.facebook.drawee.view.SimpleDraweeView;
import com.facebook.imagepipeline.request.ImageRequest;

import java.io.File;
import java.util.List;

/**
 * Adapter for rendering both local packs and lazy-loaded remote packs with thumbnail support.
 */
public class RemotePackAdapter extends RecyclerView.Adapter<RemotePackAdapter.ViewHolder> {

    public interface OnPackClickListener {
        void onPackClick(EntryActivity.RemotePackItem item);
    }

    private final List<EntryActivity.RemotePackItem> items;
    private final OnPackClickListener listener;

    public RemotePackAdapter(List<EntryActivity.RemotePackItem> items, OnPackClickListener listener) {
        this.items = items;
        this.listener = listener;
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.local_pack_list_item, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        EntryActivity.RemotePackItem item = items.get(position);
        Context context = holder.itemView.getContext();
        holder.boundPosition = position;

        if (item.isLocal) {
            StickerPackData pack = item.localPack;
            holder.title.setText(pack.name);
            String countLabel = pack.stickers.size() == 1 ? "1 sticker" : pack.stickers.size() + " stickers";
            holder.subtitle.setText(pack.publisher + " • " + countLabel + " (Local)");

            if (pack.trayImageUrl != null && !pack.trayImageUrl.isEmpty()) {
                bindRemoteUrl(holder, pack.trayImageUrl, position);
            } else {
                File trayFile = new StickerStorage(context).getStickerFile(pack.identifier, pack.trayImageFile);
                bindLocalFile(holder, trayFile);
            }
        } else {
            RemoteStickerPack pack = item.remotePack;
            holder.title.setText(pack.name);
            String countLabel = pack.totalStickers == 1 ? "1 sticker" : pack.totalStickers + " stickers";

            File packDir = new StickerStorage(context).getPackDirectory(pack.id);
            File packJson = new File(packDir, "pack.json");
            boolean installed = packJson.exists();

            holder.subtitle.setText(pack.publisher + " • " + countLabel + (installed ? " (Ready)" : " (Tap to download)"));

            if (pack.trayImageUrl != null && !pack.trayImageUrl.isEmpty()) {
                bindRemoteUrl(holder, pack.trayImageUrl, position);
            } else if (installed) {
                File trayFile = new StickerStorage(context).getStickerFile(pack.id, "tray.webp");
                bindLocalFile(holder, trayFile);
            } else {
                holder.trayImageView.setImageDrawable(null);
            }
        }

        holder.itemView.setOnClickListener(v -> listener.onPackClick(item));
    }

    private void bindLocalFile(ViewHolder holder, File trayFile) {
        if (trayFile != null && trayFile.exists()) {
            ImageRequest imageRequest = ImageRequest.fromUri(Uri.fromFile(trayFile));
            DraweeController controller = Fresco.newDraweeControllerBuilder()
                    .setImageRequest(imageRequest)
                    .setAutoPlayAnimations(true)
                    .setOldController(holder.trayImageView.getController())
                    .build();
            holder.trayImageView.setController(controller);
        } else {
            holder.trayImageView.setController(null);
        }
    }

    private void bindRemoteUrl(ViewHolder holder, String url, int expectedPosition) {
        if (holder.boundPosition == expectedPosition && url != null && !url.isEmpty()) {
            ImageRequest imageRequest = ImageRequest.fromUri(Uri.parse(url));
            DraweeController controller = Fresco.newDraweeControllerBuilder()
                    .setImageRequest(imageRequest)
                    .setAutoPlayAnimations(true)
                    .setOldController(holder.trayImageView.getController())
                    .setControllerListener(new com.facebook.drawee.controller.BaseControllerListener<com.facebook.imagepipeline.image.ImageInfo>() {
                        @Override
                        public void onFailure(String id, Throwable throwable) {
                            android.util.Log.e("RemotePackAdapter", "Failed to load Cloudinary/remote thumbnail: " + url, throwable);
                        }
                    })
                    .build();
            holder.trayImageView.setController(controller);
        } else {
            holder.trayImageView.setController(null);
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ViewHolder extends RecyclerView.ViewHolder {
        final SimpleDraweeView trayImageView;
        final TextView title;
        final TextView subtitle;
        int boundPosition = RecyclerView.NO_POSITION;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            trayImageView = itemView.findViewById(R.id.pack_tray_image);
            title = itemView.findViewById(R.id.pack_name);
            subtitle = itemView.findViewById(R.id.pack_subtitle);
        }
    }
}