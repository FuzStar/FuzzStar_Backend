package com.fuzstar.backend.media.pipeline;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.fuzstar.backend.common.exception.BusinessException;

class ImageSanitizerPipelineTest {

    private final ImageSanitizerPipeline pipeline = new ImageSanitizerPipeline();

    @Test
    void shouldReencodeStripMetadataAndApplyWatermark() throws Exception {
        BufferedImage img = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(Color.DARK_GRAY);
        g.fillRect(0, 0, 800, 600);
        g.dispose();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", out);
        byte[] raw = out.toByteArray();

        ImageSanitizerPipeline.SanitizedImage result = pipeline.process(
                raw, 10 * 1024 * 1024L, 4096,
                List.of("image/jpeg", "image/png", "image/webp"),
                1200, 320, 88, true, "FuzzStar · TestFox", 30
        );

        assertThat(result.mimeType()).isEqualTo("image/jpeg");
        assertThat(result.width()).isEqualTo(800);
        assertThat(result.height()).isEqualTo(600);
        assertThat(result.watermarkApplied()).isTrue();
        assertThat(result.sha256()).hasSize(64);
        assertThat(result.displayBytes()).isNotEmpty();
        assertThat(result.thumbBytes()).isNotEmpty();
        assertThat(result.displayBytes()).isNotEqualTo(result.originalBytes());
    }

    @Test
    void shouldRejectOversizedDimensionsBeforeDecode() throws Exception {
        BufferedImage img = new BufferedImage(200, 200, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        assertThatThrownBy(() -> pipeline.process(
                out.toByteArray(), 10 * 1024 * 1024L, 64,
                List.of("image/png"), 64, 32, 80, false, "", 20))
                .isInstanceOf(BusinessException.class);
    }
}
