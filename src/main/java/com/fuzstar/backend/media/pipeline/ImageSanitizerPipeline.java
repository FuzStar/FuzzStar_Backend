package com.fuzstar.backend.media.pipeline;

import com.fuzstar.backend.common.api.ErrorCode;
import com.fuzstar.backend.common.exception.BusinessException;
import com.fuzstar.backend.common.util.HashUtils;
import net.coobird.thumbnailator.Thumbnails;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.List;

/**
 * Anti-doxxing & anti-theft image pipeline:
 * 1. Magic-byte MIME detection (rejects disguised payloads)
 * 2. Anti pixel-bomb dimension checks
 * 3. Full re-encode into clean BufferedImage -> strips 100% of EXIF/GPS/XMP metadata
 * 4. Optional tiled translucent watermark on display derivative
 */
@Component
public class ImageSanitizerPipeline {

    public SanitizedImage process(byte[] rawBytes,
                                  long maxFileSizeBytes,
                                  int maxDimensionPx,
                                  List<String> allowedMimes,
                                  int displayMaxWidth,
                                  int thumbMaxWidth,
                                  int qualityPercent,
                                  boolean applyWatermark,
                                  String watermarkText,
                                  int watermarkOpacityPercent) {
        if (rawBytes == null || rawBytes.length == 0) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "Empty image payload");
        }
        if (rawBytes.length > maxFileSizeBytes) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Image exceeds configured max size");
        }

        String mime = detectMagicMime(rawBytes);
        if (mime == null || !allowedMimes.contains(mime)) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "Unsupported image MIME: " + mime);
        }

        BufferedImage source;
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(rawBytes))) {
            if (iis == null) {
                throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "Unable to read image stream");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "Unable to decode image");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                // Header-only dimension check BEFORE decoding prevents pixel-bomb OOM.
                long w = reader.getWidth(0);
                long h = reader.getHeight(0);
                if (w <= 0 || h <= 0 || w > maxDimensionPx || h > maxDimensionPx
                        || w * h > (long) maxDimensionPx * maxDimensionPx) {
                    throw new BusinessException(ErrorCode.BAD_REQUEST, "Image dimensions exceed configured limit");
                }
                source = reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (BusinessException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "Corrupt image file");
        }
        if (source == null) {
            throw new BusinessException(ErrorCode.UNSUPPORTED_MEDIA, "Unable to decode image");
        }
        if (source.getWidth() > maxDimensionPx || source.getHeight() > maxDimensionPx
                || (long) source.getWidth() * source.getHeight() > (long) maxDimensionPx * maxDimensionPx) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Image dimensions exceed configured limit");
        }

        // Copy into a brand-new RGB BufferedImage so zero EXIF/GPS/ICC/XMP metadata can survive
        BufferedImage cleanOriginal = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = cleanOriginal.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, source.getWidth(), source.getHeight());
        g.drawImage(source, 0, 0, null);
        g.dispose();

        double quality = Math.max(0.1, Math.min(1.0, qualityPercent / 100.0));
        byte[] originalJpeg = encodeJpeg(cleanOriginal, Math.max(cleanOriginal.getWidth(), 1), quality);

        BufferedImage displayImage = resizeIfNeeded(cleanOriginal, displayMaxWidth);
        if (applyWatermark && watermarkText != null && !watermarkText.isBlank()) {
            applyTiledWatermark(displayImage, watermarkText, watermarkOpacityPercent);
        }
        byte[] displayJpeg = encodeJpeg(displayImage, displayImage.getWidth(), quality);

        BufferedImage thumbImage = resizeIfNeeded(cleanOriginal, thumbMaxWidth);
        byte[] thumbJpeg = encodeJpeg(thumbImage, thumbImage.getWidth(), 0.80);
        String dhash = computeDHash(cleanOriginal);

        return new SanitizedImage(
                "image/jpeg",
                cleanOriginal.getWidth(),
                cleanOriginal.getHeight(),
                HashUtils.sha256Hex(originalJpeg),
                originalJpeg,
                displayJpeg,
                thumbJpeg,
                applyWatermark && watermarkText != null && !watermarkText.isBlank(),
                dhash
        );
    }

    /**
     * Computes a 64-bit difference hash (dHash) encoded as 16 lowercase hex characters.
     */
    public static String computeDHash(BufferedImage image) {
        int w = 9;
        int h = 8;
        BufferedImage gray = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = gray.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(image, 0, 0, w, h, null);
        g.dispose();

        long hash = 0L;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < 8; x++) {
                int left = gray.getRaster().getSample(x, y, 0);
                int right = gray.getRaster().getSample(x + 1, y, 0);
                hash = (hash << 1) | (left > right ? 1L : 0L);
            }
        }
        return String.format("%016x", hash);
    }

    public static int hammingDistance(String a, String b) {
        if (a == null || b == null || a.length() != 16 || b.length() != 16) {
            return 64;
        }
        long x = Long.parseUnsignedLong(a, 16) ^ Long.parseUnsignedLong(b, 16);
        return Long.bitCount(x);
    }

    private BufferedImage resizeIfNeeded(BufferedImage img, int maxWidth) {
        if (img.getWidth() <= maxWidth) {
            BufferedImage copy = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = copy.createGraphics();
            g.drawImage(img, 0, 0, null);
            g.dispose();
            return copy;
        }
        try {
            return Thumbnails.of(img)
                    .width(maxWidth)
                    .keepAspectRatio(true)
                    .asBufferedImage();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to resize image", e);
        }
    }

    private byte[] encodeJpeg(BufferedImage img, int width, double quality) {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Thumbnails.of(img)
                    .size(width, Math.max(1, img.getHeight()))
                    .outputFormat("jpg")
                    .outputQuality(quality)
                    .toOutputStream(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Failed to encode sanitized JPEG", e);
        }
    }

    private void applyTiledWatermark(BufferedImage img, String text, int opacityPercent) {
        float alpha = Math.max(0.05f, Math.min(0.85f, opacityPercent / 100.0f));
        Graphics2D g2d = img.createGraphics();
        g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2d.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        int fontSize = Math.max(16, Math.min(40, img.getWidth() / 36));
        g2d.setFont(new Font(Font.SANS_SERIF, Font.BOLD, fontSize));
        g2d.setColor(new Color(255, 255, 255, Math.round(alpha * 255)));

        AffineTransform orig = g2d.getTransform();
        g2d.rotate(Math.toRadians(-25), img.getWidth() / 2.0, img.getHeight() / 2.0);
        int stepX = Math.max(220, fontSize * text.length());
        int stepY = Math.max(140, fontSize * 5);

        for (int y = -img.getHeight(); y < img.getHeight() * 2; y += stepY) {
            for (int x = -img.getWidth(); x < img.getWidth() * 2; x += stepX) {
                g2d.drawString(text, x, y);
            }
        }
        g2d.setTransform(orig);
        g2d.dispose();
    }

    private String detectMagicMime(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (bytes.length >= 8
                && (bytes[0] & 0xFF) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4E && bytes[3] == 0x47
                && bytes[4] == 0x0D && bytes[5] == 0x0A && bytes[6] == 0x1A && bytes[7] == 0x0A) {
            return "image/png";
        }
        if (bytes.length >= 12
                && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    public record SanitizedImage(
            String mimeType,
            int width,
            int height,
            String sha256,
            byte[] originalBytes,
            byte[] displayBytes,
            byte[] thumbBytes,
            boolean watermarkApplied,
            String dhash
    ) {
        public SanitizedImage(String mimeType, int width, int height, String sha256,
                              byte[] originalBytes, byte[] displayBytes, byte[] thumbBytes,
                              boolean watermarkApplied) {
            this(mimeType, width, height, sha256, originalBytes, displayBytes, thumbBytes, watermarkApplied, "");
        }
    }
}
