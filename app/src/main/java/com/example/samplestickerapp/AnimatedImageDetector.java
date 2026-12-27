package com.example.samplestickerapp;

import android.content.Context;
import android.net.Uri;
import android.webkit.MimeTypeMap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.aureusapps.android.webpandroid.decoder.WebPDecoder;
import com.aureusapps.android.webpandroid.decoder.WebPInfo;

import java.io.IOException;
import java.io.InputStream;

/**
 * Determines whether a picked image URI is a static image or an animated one
 * (animated GIF or animated WebP) so {@link StickerPackManager} can route it
 * to the correct encoder.
 */
class AnimatedImageDetector {

    private AnimatedImageDetector() {
    }

    enum SourceType {
        STATIC_IMAGE,
        GIF,
        ANIMATED_WEBP
    }

    @NonNull
    static SourceType detect(@NonNull Context context, @NonNull Uri uri) throws IOException {
        String mimeType = resolveMimeType(context, uri);

        if ("image/gif".equals(mimeType)) {
            return SourceType.GIF;
        }

        if ("image/webp".equals(mimeType) || mimeType == null) {
            // Some providers don't report a mime type at all for local
            // files; fall back to sniffing the actual bytes for webp, and
            // further check whether it is specifically an *animated* webp,
            // since static webp must stay on the static sticker pipeline.
            if (isWebp(context, uri) && isAnimatedWebp(context, uri)) {
                return SourceType.ANIMATED_WEBP;
            }
        }

        if (mimeType == null) {
            // Last resort: sniff for a GIF signature directly, in case the
            // picker provided no mime type and the file isn't webp either.
            if (isGif(context, uri)) {
                return SourceType.GIF;
            }
        }

        return SourceType.STATIC_IMAGE;
    }

    @Nullable
    private static String resolveMimeType(@NonNull Context context, @NonNull Uri uri) {
        String type = context.getContentResolver().getType(uri);
        if (type != null) {
            return type;
        }

        String path = uri.getPath();
        if (path == null) {
            return null;
        }

        int dotIndex = path.lastIndexOf('.');
        if (dotIndex < 0) {
            return null;
        }

        String extension = path.substring(dotIndex + 1).toLowerCase();
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
    }

    private static boolean isGif(@NonNull Context context, @NonNull Uri uri) {
        byte[] header = readHeader(context, uri, 6);
        if (header == null || header.length < 6) {
            return false;
        }
        // "GIF87a" or "GIF89a"
        return header[0] == 'G' && header[1] == 'I' && header[2] == 'F'
                && header[3] == '8' && (header[4] == '7' || header[4] == '9') && header[5] == 'a';
    }

    private static boolean isWebp(@NonNull Context context, @NonNull Uri uri) {
        byte[] header = readHeader(context, uri, 12);
        if (header == null || header.length < 12) {
            return false;
        }
        // RIFF????WEBP
        return header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P';
    }

    private static boolean isAnimatedWebp(@NonNull Context context, @NonNull Uri uri) {
        WebPDecoder decoder = new WebPDecoder(context);
        try {
            decoder.setDataSource(uri);
            WebPInfo info = decoder.decodeInfo();
            return info != null && info.getHasAnimation();
        } catch (Exception e) {
            return false;
        } finally {
            decoder.release();
        }
    }

    @Nullable
    private static byte[] readHeader(@NonNull Context context, @NonNull Uri uri, int byteCount) {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) {
                return null;
            }
            byte[] header = new byte[byteCount];
            int totalRead = 0;
            while (totalRead < byteCount) {
                int read = input.read(header, totalRead, byteCount - totalRead);
                if (read < 0) {
                    break;
                }
                totalRead += read;
            }
            return totalRead == byteCount ? header : null;
        } catch (IOException e) {
            return null;
        }
    }
}
