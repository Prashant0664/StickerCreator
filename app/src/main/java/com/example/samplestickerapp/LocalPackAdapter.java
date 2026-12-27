package com.example.samplestickerapp;

import android.content.Context;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.facebook.drawee.backends.pipeline.Fresco;
import com.facebook.drawee.interfaces.DraweeController;
import com.facebook.drawee.view.SimpleDraweeView;

import java.io.File;
import java.util.List;

public class LocalPackAdapter
        extends RecyclerView.Adapter<LocalPackAdapter.ViewHolder> {

    public interface OnPackClickListener {
        void onPackClick(StickerPackData pack);
    }

    private final List<StickerPackData> packs;
    private final OnPackClickListener listener;

    public LocalPackAdapter(
            List<StickerPackData> packs,
            OnPackClickListener listener) {

        this.packs = packs;
        this.listener = listener;
    }

    public void updatePacks(List<StickerPackData> newPacks) {
        this.packs.clear();
        this.packs.addAll(newPacks);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(
            @NonNull ViewGroup parent,
            int viewType) {

        View view =
                LayoutInflater.from(parent.getContext())
                        .inflate(
                                R.layout.local_pack_list_item,
                                parent,
                                false
                        );

        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(
            @NonNull ViewHolder holder,
            int position) {

        StickerPackData pack = packs.get(position);
        Context context = holder.itemView.getContext();

        holder.title.setText(pack.name);

        String stickerCountLabel = pack.stickers.size() == 1
                ? "1 sticker"
                : pack.stickers.size() + " stickers";

        holder.subtitle.setText(pack.publisher + " • " + stickerCountLabel);

        File trayFile = new StickerStorage(context)
                .getStickerFile(pack.identifier, pack.trayImageFile);

        // For animated packs, use the 1st sticker file directly so the thumbnail animates,
        // or fall back to 1st sticker if tray image doesn't exist.
        if ((!trayFile.exists() || pack.animatedStickerPack) && pack.stickers != null && !pack.stickers.isEmpty()) {
            File firstStickerFile = new StickerStorage(context)
                    .getStickerFile(pack.identifier, pack.stickers.get(0).imageFile);
            if (firstStickerFile.exists()) {
                trayFile = firstStickerFile;
            }
        }

        if (trayFile.exists()) {
            DraweeController controller = Fresco.newDraweeControllerBuilder()
                    .setUri(Uri.fromFile(trayFile))
                    .setAutoPlayAnimations(true)
                    .setOldController(holder.trayImage.getController())
                    .build();
            holder.trayImage.setController(controller);
        } else {
            holder.trayImage.setController(null);
        }

        holder.itemView.setOnClickListener(
                v -> listener.onPackClick(pack)
        );
    }

    @Override
    public int getItemCount() {
        return packs.size();
    }

    static class ViewHolder
            extends RecyclerView.ViewHolder {

        final SimpleDraweeView trayImage;
        final TextView title;
        final TextView subtitle;

        ViewHolder(@NonNull View itemView) {
            super(itemView);

            trayImage = itemView.findViewById(R.id.pack_tray_image);
            title = itemView.findViewById(R.id.pack_name);
            subtitle = itemView.findViewById(R.id.pack_subtitle);
        }
    }
}
