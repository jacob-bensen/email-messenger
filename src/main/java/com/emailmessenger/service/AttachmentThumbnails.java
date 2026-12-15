package com.emailmessenger.service;

import com.emailmessenger.domain.User;
import org.springframework.stereotype.Service;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Small preview images of stored image attachments (docs/API.md §5.27), drawn
 * per request. The website's {@code /attachments/{id}/thumbnail} and the API's
 * {@code /api/v1/attachments/{id}/thumbnail} both serve through here.
 */
@Service
public class AttachmentThumbnails {

    public record Thumbnail(String mimeType, byte[] content) {}

    static final int MAX_EDGE = 320;
    /** Bounds decode memory: a small file can declare huge dimensions. */
    static final long MAX_SOURCE_PIXELS = 50_000_000L;
    private static final Set<String> PREVIEWABLE_TYPES =
            Set.of("image/jpeg", "image/jpg", "image/pjpeg", "image/png", "image/gif", "image/bmp");

    private final AttachmentContentService contents;

    AttachmentThumbnails(AttachmentContentService contents) {
        this.contents = contents;
    }

    /** Whether a thumbnail is offered for a file of this type whose bytes are stored. */
    public static boolean previewable(String mimeType, boolean downloadable) {
        if (!downloadable || mimeType == null) {
            return false;
        }
        String base = mimeType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        return PREVIEWABLE_TYPES.contains(base);
    }

    public Optional<Thumbnail> thumbnail(User owner, Long attachmentId) {
        return contents.download(owner, attachmentId)
                .filter(d -> previewable(d.mimeType(), true))
                .flatMap(d -> render(d.content()));
    }

    /** Empty when the bytes are not an image ImageIO can read, or it is too large. */
    static Optional<Thumbnail> render(byte[] bytes) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            if (in == null) {
                return Optional.empty();
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                return Optional.empty();
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > MAX_SOURCE_PIXELS) {
                    return Optional.empty();
                }
                // Subsample while decoding to about twice the target, then scale smoothly.
                int step = Math.max(1, Math.max(width, height) / (MAX_EDGE * 2));
                ImageReadParam param = reader.getDefaultReadParam();
                param.setSourceSubsampling(step, step, 0, 0);
                return Optional.of(encode(scale(reader.read(0, param))));
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    private static BufferedImage scale(BufferedImage source) {
        int w = source.getWidth();
        int h = source.getHeight();
        double factor = Math.min(1.0, (double) MAX_EDGE / Math.max(w, h));
        int tw = Math.max(1, (int) Math.round(w * factor));
        int th = Math.max(1, (int) Math.round(h * factor));
        boolean alpha = source.getColorModel().hasAlpha();
        BufferedImage out = new BufferedImage(tw, th, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(source, 0, 0, tw, th, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static Thumbnail encode(BufferedImage image) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if (image.getColorModel().hasAlpha()) {
            ImageIO.write(image, "png", bytes);
            return new Thumbnail("image/png", bytes.toByteArray());
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.8f);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return new Thumbnail("image/jpeg", bytes.toByteArray());
    }
}
