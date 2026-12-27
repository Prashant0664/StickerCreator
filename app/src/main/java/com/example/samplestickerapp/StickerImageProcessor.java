package com.example.samplestickerapp;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.RequiresApi;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Decodes an arbitrary image (png/jpg/webp/gif/animated webp, etc.) picked by the
 * user, normalizes it to a static, square, 512x512 bitmap (center-cropped) and
 * encodes it as a WebP file so it satisfies WhatsApp's sticker requirements.
 */
class StickerImageProcessor {

    static final int STICKER_DIMENSION = 512;
    static final int TRAY_DIMENSION = 96;

    private StickerImageProcessor() {
    }

    /**
     * Reads the image pointed to by {@code sourceUri}, decodes only its first
     * frame if it is an animated image (gif / animated webp), center-crops it to
     * a square and scales it to {@link #STICKER_DIMENSION}x{@link #STICKER_DIMENSION}.
     */
    @NonNull
    static Bitmap decodeToSquareStickerBitmap(
            @NonNull Context context,
            @NonNull Uri sourceUri) throws IOException {

        Bitmap decoded = decodeFirstFrame(context, sourceUri);

        if (decoded == null) {
            throw new IOException("Unable to decode selected image: " + sourceUri);
        }

        Bitmap result = cropAndScaleToStickerSize(decoded);

        if (result != decoded) {
            decoded.recycle();
        }

        return result;
    }

    /**
     * Center-crops {@code source} to a square and scales it to
     * {@link #STICKER_DIMENSION}x{@link #STICKER_DIMENSION}. Shared by both
     * the static sticker pipeline and {@link AnimatedStickerProcessor} so
     * every frame of an animated sticker is normalized identically to a
     * single static sticker image.
     */
    @NonNull
    static Bitmap cropAndScaleToStickerSize(@NonNull Bitmap source) {
        Bitmap square = cropToSquare(source);

        Bitmap scaled = Bitmap.createScaledBitmap(
                square,
                STICKER_DIMENSION,
                STICKER_DIMENSION,
                true
        );

        if (scaled != square && square != source) {
            square.recycle();
        }

        return scaled;
    }

    /**
     * Produces a {@link #TRAY_DIMENSION}x{@link #TRAY_DIMENSION} tray icon from an
     * existing sticker bitmap by center-cropping/scaling it.
     */
    @NonNull
    static Bitmap createTrayBitmapFromSticker(@NonNull Bitmap stickerBitmap) {
        Bitmap square = cropToSquare(stickerBitmap);
        Bitmap scaled = Bitmap.createScaledBitmap(
                square,
                TRAY_DIMENSION,
                TRAY_DIMENSION,
                true
        );
        if (scaled != square && square != stickerBitmap) {
            square.recycle();
        }
        return scaled;
    }

    /**
     * Builds a small placeholder tray icon bitmap (plain colored square) for a
     * newly created pack that has no stickers yet.
     */
    @NonNull
    static Bitmap createPlaceholderTrayBitmap() {
        Bitmap bitmap = Bitmap.createBitmap(
                TRAY_DIMENSION,
                TRAY_DIMENSION,
                Bitmap.Config.ARGB_8888
        );

        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(Color.parseColor("#CCCCCC"));

        return bitmap;
    }

    /** WhatsApp requires static stickers to be <= 100KB. */
    private static final long STATIC_STICKER_MAX_BYTES = 100 * 1024L;

    /** WhatsApp requires the tray icon to be <= 50KB. */
    private static final long TRAY_MAX_BYTES = 50 * 1024L;

    @SuppressWarnings("deprecation")
    static void saveAsWebp(
            @NonNull Bitmap bitmap,
            @NonNull File destination) throws IOException {
        saveAsWebp(bitmap, destination, STATIC_STICKER_MAX_BYTES);
    }

    @SuppressWarnings("deprecation")
    static void saveTrayAsWebp(
            @NonNull Bitmap bitmap,
            @NonNull File destination) throws IOException {
        saveAsWebp(bitmap, destination, TRAY_MAX_BYTES);
    }

    /**
     * Encodes {@code bitmap} as WebP, progressively lowering the quality
     * setting if needed so the resulting file stays under {@code maxBytes} —
     * WhatsApp rejects stickers/tray icons above fixed size limits.
     */
    @SuppressWarnings("deprecation")
    private static void saveAsWebp(
            @NonNull Bitmap bitmap,
            @NonNull File destination,
            long maxBytes) throws IOException {

        Bitmap.CompressFormat format = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                ? Bitmap.CompressFormat.WEBP_LOSSY
                : Bitmap.CompressFormat.WEBP;

        int[] qualitySteps = {90, 75, 60, 45, 30, 15};

        byte[] lastAttempt = null;

        for (int quality : qualitySteps) {
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            if (!bitmap.compress(format, quality, buffer)) {
                throw new IOException("Unable to encode bitmap as WebP: " + destination);
            }
            lastAttempt = buffer.toByteArray();
            if (lastAttempt.length <= maxBytes) {
                break;
            }
        }

        try (FileOutputStream output = new FileOutputStream(destination)) {
            output.write(lastAttempt);
        }
    }

    @NonNull
    private static Bitmap cropToSquare(@NonNull Bitmap source) {
        int width = source.getWidth();
        int height = source.getHeight();

        if (width == height) {
            return source;
        }

        int size = Math.min(width, height);
        int x = (width - size) / 2;
        int y = (height - size) / 2;

        return Bitmap.createBitmap(source, x, y, size, size);
    }

    private static Bitmap decodeFirstFrame(
            @NonNull Context context,
            @NonNull Uri sourceUri) throws IOException {

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return decodeFirstFrameWithImageDecoder(context, sourceUri);
        }

        return decodeWithBitmapFactory(context, sourceUri);
    }

    @RequiresApi(Build.VERSION_CODES.P)
    private static Bitmap decodeFirstFrameWithImageDecoder(
            @NonNull Context context,
            @NonNull Uri sourceUri) throws IOException {

        ImageDecoder.Source source =
                ImageDecoder.createSource(context.getContentResolver(), sourceUri);

        // Decoding to a plain Bitmap (rather than an AnimatedImageDrawable) only
        // ever yields the first frame, which is exactly what WhatsApp requires
        // for a static sticker pack. We also downsample during decode (rather
        // than decoding at full camera resolution and scaling down afterwards)
        // since the final output is only ever STICKER_DIMENSION x
        // STICKER_DIMENSION - this avoids large transient memory spikes/OOMs
        // when a user adds many high-resolution photos in one batch.
        Bitmap bitmap = ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);

            int sourceWidth = info.getSize().getWidth();
            int sourceHeight = info.getSize().getHeight();
            int largestDimension = Math.max(sourceWidth, sourceHeight);

            if (largestDimension > STICKER_DIMENSION) {
                double scale = (double) STICKER_DIMENSION / largestDimension;
                int targetWidth = Math.max(1, (int) Math.round(sourceWidth * scale));
                int targetHeight = Math.max(1, (int) Math.round(sourceHeight * scale));
                decoder.setTargetSize(targetWidth, targetHeight);
            }
        });

        return bitmap.copy(Bitmap.Config.ARGB_8888, true);
    }

    private static Bitmap decodeWithBitmapFactory(
            @NonNull Context context,
            @NonNull Uri sourceUri) throws IOException {

        ContentResolver resolver = context.getContentResolver();

        // First pass: decode only the bounds to compute a downsampling factor,
        // so we never load a full-resolution camera photo into memory just to
        // immediately scale it down to 512x512.
        BitmapFactory.Options boundsOptions = new BitmapFactory.Options();
        boundsOptions.inJustDecodeBounds = true;
        try (InputStream boundsInput = resolver.openInputStream(sourceUri)) {
            if (boundsInput == null) {
                throw new FileNotFoundException("Unable to open: " + sourceUri);
            }
            BitmapFactory.decodeStream(boundsInput, null, boundsOptions);
        }

        BitmapFactory.Options decodeOptions = new BitmapFactory.Options();
        decodeOptions.inSampleSize = calculateInSampleSize(
                boundsOptions.outWidth,
                boundsOptions.outHeight,
                STICKER_DIMENSION
        );

        try (InputStream input = resolver.openInputStream(sourceUri)) {
            if (input == null) {
                throw new FileNotFoundException("Unable to open: " + sourceUri);
            }

            Bitmap bitmap = BitmapFactory.decodeStream(input, null, decodeOptions);

            if (bitmap == null) {
                throw new IOException("Unsupported or corrupt image: " + sourceUri);
            }

            return bitmap;
        }
    }

    private static int calculateInSampleSize(int sourceWidth, int sourceHeight, int targetSize) {
        int inSampleSize = 1;

        if (sourceWidth <= 0 || sourceHeight <= 0) {
            return inSampleSize;
        }

        int largestDimension = Math.max(sourceWidth, sourceHeight);

        while ((largestDimension / (inSampleSize * 2)) >= targetSize) {
            inSampleSize *= 2;
        }

        return inSampleSize;
    }
}
