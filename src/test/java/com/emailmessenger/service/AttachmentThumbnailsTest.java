package com.emailmessenger.service;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

public class AttachmentThumbnailsTest {

    @Test
    void previewableNeedsStoredBytesAndAnImageTypeTheServerCanDraw() {
        assertThat(AttachmentThumbnails.previewable("image/jpeg", true)).isTrue();
        assertThat(AttachmentThumbnails.previewable("IMAGE/PNG; name=a.png", true)).isTrue();
        assertThat(AttachmentThumbnails.previewable("image/gif", true)).isTrue();
        assertThat(AttachmentThumbnails.previewable("image/jpeg", false)).isFalse();
        assertThat(AttachmentThumbnails.previewable("image/svg+xml", true)).isFalse();
        assertThat(AttachmentThumbnails.previewable("image/heic", true)).isFalse();
        assertThat(AttachmentThumbnails.previewable("application/pdf", true)).isFalse();
        assertThat(AttachmentThumbnails.previewable(null, true)).isFalse();
    }

    @Test
    void scalesALargePhotoToFitTheBoxAsJpeg() throws IOException {
        var thumb = AttachmentThumbnails.render(image(1600, 900, BufferedImage.TYPE_INT_RGB, "jpeg")).orElseThrow();

        assertThat(thumb.mimeType()).isEqualTo("image/jpeg");
        BufferedImage out = ImageIO.read(new ByteArrayInputStream(thumb.content()));
        assertThat(out.getWidth()).isEqualTo(AttachmentThumbnails.MAX_EDGE);
        assertThat(out.getHeight()).isEqualTo(180);
    }

    @Test
    void keepsTransparencyAsPngAndNeverScalesUp() throws IOException {
        var thumb = AttachmentThumbnails.render(image(40, 100, BufferedImage.TYPE_INT_ARGB, "png")).orElseThrow();

        assertThat(thumb.mimeType()).isEqualTo("image/png");
        BufferedImage out = ImageIO.read(new ByteArrayInputStream(thumb.content()));
        assertThat(out.getWidth()).isEqualTo(40);
        assertThat(out.getHeight()).isEqualTo(100);
    }

    @Test
    void nonImagesAndBrokenImagesHaveNoThumbnail() throws IOException {
        assertThat(AttachmentThumbnails.render("<svg/>".getBytes(StandardCharsets.UTF_8))).isEmpty();
        byte[] png = image(50, 50, BufferedImage.TYPE_INT_RGB, "png");
        byte[] truncated = java.util.Arrays.copyOf(png, 40);
        assertThat(AttachmentThumbnails.render(truncated)).isEmpty();
        assertThat(AttachmentThumbnails.render(new byte[0])).isEmpty();
    }

    public static byte[] image(int width, int height, int type, String format) throws IOException {
        BufferedImage image = new BufferedImage(width, height, type);
        var g = image.createGraphics();
        g.setColor(java.awt.Color.ORANGE);
        g.fillRect(0, 0, width / 2, height);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }
}
