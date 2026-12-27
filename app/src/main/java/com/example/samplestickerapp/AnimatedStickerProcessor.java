package com.example.samplestickerapp;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;

import androidx.annotation.NonNull;

import com.aureusapps.android.webpandroid.decoder.FrameDecodeResult;
import com.aureusapps.android.webpandroid.decoder.WebPDecoder;
import com.aureusapps.android.webpandroid.decoder.WebPInfo;
import com.aureusapps.android.webpandroid.encoder.WebPAnimEncoder;
import com.aureusapps.android.webpandroid.encoder.WebPAnimEncoderOptions;
import com.aureusapps.android.webpandroid.encoder.WebPConfig;
import com.aureusapps.android.webpandroid.encoder.WebPMuxAnimParams;
import com.aureusapps.android.webpandroid.encoder.WebPPreset;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Decodes an animated GIF or animated WebP picked by the user into
 * individual frames, normalizes every frame to 512x512 (matching
 * {@link StickerImageProcessor}'s static pipeline), and re-encodes them as a
 * single animated WebP file that satisfies WhatsApp's constraints:
 * <ul>
 *     <li>512x512 dimensions</li>
 *     <li>&lt;= 500KB file size</li>
 *     <li>&gt;= 8ms per frame</li>
 *     <li>&lt;= 10s total animation duration</li>
 * </ul>
 */
class AnimatedStickerProcessor {

    private static final String TAG = "AnimatedStickerProcessor";

    /** WhatsApp requires animated stickers to be <= 500KB. */
    private static final long ANIMATED_STICKER_MAX_BYTES = 500 * 1024L;

    /** WhatsApp requires each animated sticker frame to last >= 8ms. */
    private static final long MIN_FRAME_DURATION_MS = 8L;

    /** WhatsApp requires the total animation duration to be <= 10s. */
    private static final long MAX_TOTAL_DURATION_MS = 10_000L;

    /** Fixed sampling interval used when stepping through a GIF via Movie,
     * which (unlike animated WebP) does not expose individual frame
     * boundaries - only "render whatever is showing at time T". */
    private static final long GIF_SAMPLE_INTERVAL_MS = 100L;

    private AnimatedStickerProcessor() {
    }

    private static class Frame {
        final Bitmap bitmap;
        final long timestampMs;

        Frame(Bitmap bitmap, long timestampMs) {
            this.bitmap = bitmap;
            this.timestampMs = timestampMs;
        }
    }

    /**
     * Decodes, normalizes, and re-encodes {@code sourceUri} as an animated
     * WebP file at {@code destination}.
     *
     * @param sourceType either {@link AnimatedImageDetector.SourceType#GIF}
     *                   or {@link AnimatedImageDetector.SourceType#ANIMATED_WEBP}.
     */
    static void convertToAnimatedWebp(
            @NonNull Context context,
            @NonNull Uri sourceUri,
            @NonNull AnimatedImageDetector.SourceType sourceType,
            @NonNull File destination) throws IOException {

        List<Frame> frames = sourceType == AnimatedImageDetector.SourceType.GIF
                ? extractGifFrames(context, sourceUri)
                : extractAnimatedWebpFrames(context, sourceUri);

        if (frames.isEmpty()) {
            throw new IOException("No frames could be extracted from: " + sourceUri);
        }

        try {
            frames = normalizeTimestamps(frames);
            encode(context, frames, destination);
        } finally {
            for (Frame frame : frames) {
                frame.bitmap.recycle();
            }
        }
    }

    /**
     * Produces a single representative frame (the first frame) for use as a
     * tray icon / preview thumbnail, already cropped square - callers scale
     * it to the tray size themselves via {@link StickerImageProcessor}.
     */
    @NonNull
    static Bitmap decodeFirstFrameForPreview(
            @NonNull Context context,
            @NonNull Uri sourceUri,
            @NonNull AnimatedImageDetector.SourceType sourceType) throws IOException {

        List<Frame> frames = sourceType == AnimatedImageDetector.SourceType.GIF
                ? extractGifFrames(context, sourceUri)
                : extractAnimatedWebpFrames(context, sourceUri);

        if (frames.isEmpty()) {
            throw new IOException("No frames could be extracted from: " + sourceUri);
        }

        Bitmap first = frames.get(0).bitmap;

        // Recycle every other frame; the caller owns `first` now.
        for (int i = 1; i < frames.size(); i++) {
            frames.get(i).bitmap.recycle();
        }

        return first;
    }

    @NonNull
    @SuppressWarnings("deprecation")
    private static List<Frame> extractGifFrames(
            @NonNull Context context,
            @NonNull Uri sourceUri) throws IOException {

        byte[] gifBytes = readAllBytes(context, sourceUri);

        android.graphics.Movie movie = android.graphics.Movie.decodeByteArray(gifBytes, 0, gifBytes.length);
        if (movie == null) {
            throw new IOException("Unable to decode GIF: " + sourceUri);
        }

        int duration = movie.duration();
        if (duration <= 0) {
            // Some single-frame or malformed GIFs report 0 duration; treat
            // as a single static frame.
            duration = (int) GIF_SAMPLE_INTERVAL_MS;
        }

        int movieWidth = movie.width();
        int movieHeight = movie.height();

        List<Frame> frames = new ArrayList<>();

        for (long timeMs = 0; timeMs < duration; timeMs += GIF_SAMPLE_INTERVAL_MS) {
            movie.setTime((int) timeMs);

            Bitmap frameBitmap = Bitmap.createBitmap(movieWidth, movieHeight, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(frameBitmap);
            movie.draw(canvas, 0, 0);

            Bitmap normalized = StickerImageProcessor.cropAndScaleToStickerSize(frameBitmap);
            if (normalized != frameBitmap) {
                frameBitmap.recycle();
            }

            frames.add(new Frame(normalized, timeMs));
        }

        return frames;
    }

    @NonNull
    private static List<Frame> extractAnimatedWebpFrames(
            @NonNull Context context,
            @NonNull Uri sourceUri) throws IOException {

        WebPDecoder decoder = new WebPDecoder(context);
        List<Frame> frames = new ArrayList<>();

        try {
            decoder.setDataSource(sourceUri);

            WebPInfo info = decoder.decodeInfo();
            if (info == null) {
                throw new IOException("Unable to read WebP info: " + sourceUri);
            }

            while (decoder.hasNextFrame()) {
                FrameDecodeResult result = decoder.decodeNextFrame();
                Bitmap rawFrame = result.getFrame();
                if (rawFrame == null) {
                    break;
                }

                Bitmap normalized = StickerImageProcessor.cropAndScaleToStickerSize(rawFrame);
                if (normalized == rawFrame) {
                    // cropAndScaleToStickerSize returns rawFrame as-is if it is
                    // already STICKER_DIMENSION x STICKER_DIMENSION. Because
                    // WebPDecoder reuses the same internal bitmap buffer across
                    // frames, we must make an independent copy for this frame.
                    normalized = rawFrame.copy(Bitmap.Config.ARGB_8888, true);
                }

                frames.add(new Frame(normalized, result.getTimestamp()));
            }

        } catch (IOException e) {
            for (Frame frame : frames) {
                frame.bitmap.recycle();
            }
            throw e;
        } catch (Exception e) {
            for (Frame frame : frames) {
                frame.bitmap.recycle();
            }
            throw new IOException("Unable to decode animated WebP: " + sourceUri, e);
        } finally {
            decoder.release();
        }

        return frames;
    }

    /**
     * Ensures frame timestamps satisfy WhatsApp's constraints: every frame
     * must last at least {@link #MIN_FRAME_DURATION_MS}, and the whole
     * animation must not exceed {@link #MAX_TOTAL_DURATION_MS}. Frames closer
     * together than the minimum are merged (the later one dropped); if the
     * total duration still exceeds the max after that, every timestamp is
     * scaled down proportionally.
     */
    @NonNull
    private static List<Frame> normalizeTimestamps(@NonNull List<Frame> frames) {
        List<Frame> merged = new ArrayList<>();
        long lastTimestamp = -MIN_FRAME_DURATION_MS;

        for (Frame frame : frames) {
            if (frame.timestampMs - lastTimestamp < MIN_FRAME_DURATION_MS) {
                // Too close to the previous frame to satisfy the minimum
                // frame duration; drop it rather than violate the rule.
                frame.bitmap.recycle();
                continue;
            }
            merged.add(frame);
            lastTimestamp = frame.timestampMs;
        }

        if (merged.isEmpty()) {
            // Every frame got merged away (e.g. an extremely short
            // animation); keep at least the first original frame.
            merged.add(frames.get(0));
        }

        long totalDuration = merged.get(merged.size() - 1).timestampMs + MIN_FRAME_DURATION_MS;

        if (totalDuration <= MAX_TOTAL_DURATION_MS) {
            return merged;
        }

        double scale = (double) MAX_TOTAL_DURATION_MS / totalDuration;
        List<Frame> scaled = new ArrayList<>(merged.size());
        long previousScaledTimestamp = -MIN_FRAME_DURATION_MS;

        for (Frame frame : merged) {
            long scaledTimestamp = Math.round(frame.timestampMs * scale);
            if (scaledTimestamp - previousScaledTimestamp < MIN_FRAME_DURATION_MS) {
                scaledTimestamp = previousScaledTimestamp + MIN_FRAME_DURATION_MS;
            }
            scaled.add(new Frame(frame.bitmap, scaledTimestamp));
            previousScaledTimestamp = scaledTimestamp;
        }

        return scaled;
    }

    private static void encode(
            @NonNull Context context,
            @NonNull List<Frame> frames,
            @NonNull File destination) throws IOException {

        int width = frames.get(0).bitmap.getWidth();
        int height = frames.get(0).bitmap.getHeight();

        long finalTimestamp = frames.get(frames.size() - 1).timestampMs + MIN_FRAME_DURATION_MS;

        float[] qualitySteps = {80f, 65f, 50f, 35f, 20f};

        IOException lastFailure = null;

        for (float quality : qualitySteps) {
            if (destination.exists() && !destination.delete()) {
                throw new IOException("Unable to overwrite: " + destination);
            }

            WebPAnimEncoder encoder = new WebPAnimEncoder(
                    context,
                    width,
                    height,
                    new WebPAnimEncoderOptions(
                            true,
                            null,
                            null,
                            null,
                            null,
                            new WebPMuxAnimParams(null, 0)
                    )
            );

            try {
                encoder.configure(
                        new WebPConfig(
                                WebPConfig.COMPRESSION_LOSSY,
                                quality,
                                null, null, null, null, null, null, null, null,
                                null, null, null, null, null, null, null, null,
                                null, null, null, null, null, null, null, null,
                                null, null
                        ),
                        WebPPreset.WEBP_PRESET_PICTURE
                );

                for (Frame frame : frames) {
                    encoder.addFrame(frame.timestampMs, frame.bitmap);
                }

                File tempFile = new File(destination.getParentFile(), destination.getName() + ".tmp");
                encoder.assemble(finalTimestamp, Uri.fromFile(tempFile));

                if (tempFile.length() <= ANIMATED_STICKER_MAX_BYTES) {
                    if (!tempFile.renameTo(destination)) {
                        throw new IOException("Unable to finalize animated sticker file: " + destination);
                    }
                    return;
                }

                // Over the size limit at this quality; try a lower one.
                tempFile.delete();
                lastFailure = new IOException(
                        "Animated sticker exceeds 500KB even at lowest quality setting"
                );

            } catch (IOException e) {
                lastFailure = e;
            } catch (Exception e) {
                lastFailure = new IOException("Failed to encode animated WebP", e);
            } finally {
                encoder.release();
            }
        }

        throw lastFailure != null
                ? lastFailure
                : new IOException("Unable to encode animated sticker: " + destination);
    }

    private static byte[] readAllBytes(@NonNull Context context, @NonNull Uri uri) throws IOException {
        try (java.io.InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) {
                throw new IOException("Unable to open: " + uri);
            }
            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
            byte[] chunk = new byte[16384];
            int read;
            while ((read = input.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        }
    }
}
