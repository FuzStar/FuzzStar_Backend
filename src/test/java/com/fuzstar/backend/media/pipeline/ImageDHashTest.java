package com.fuzstar.backend.media.pipeline;

import org.junit.jupiter.api.Test;

import java.awt.*;
import java.awt.image.BufferedImage;

import static org.assertj.core.api.Assertions.assertThat;

class ImageDHashTest {

    @Test
    void similarImagesShouldHaveSmallHammingDistance() {
        BufferedImage img1 = new BufferedImage(128, 128, BufferedImage.TYPE_INT_RGB);
        Graphics2D g1 = img1.createGraphics();
        g1.setPaint(new GradientPaint(0, 0, Color.BLACK, 128, 0, Color.WHITE));
        g1.fillRect(0, 0, 128, 128);
        g1.dispose();

        BufferedImage img2 = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = img2.createGraphics();
        g2.setPaint(new GradientPaint(0, 0, new Color(5, 5, 5), 64, 0, new Color(250, 250, 250)));
        g2.fillRect(0, 0, 64, 64);
        g2.dispose();

        String h1 = ImageSanitizerPipeline.computeDHash(img1);
        String h2 = ImageSanitizerPipeline.computeDHash(img2);

        assertThat(h1).matches("^[0-9a-f]{16}$");
        assertThat(h2).matches("^[0-9a-f]{16}$");
        assertThat(ImageSanitizerPipeline.hammingDistance(h1, h2)).isLessThanOrEqualTo(4);
    }

    @Test
    void flippedGradientShouldHaveLargeHammingDistance() {
        BufferedImage leftToRight = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
        Graphics2D g1 = leftToRight.createGraphics();
        g1.setPaint(new GradientPaint(0, 0, Color.BLACK, 64, 0, Color.WHITE));
        g1.fillRect(0, 0, 64, 64);
        g1.dispose();

        BufferedImage rightToLeft = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = rightToLeft.createGraphics();
        g2.setPaint(new GradientPaint(0, 0, Color.WHITE, 64, 0, Color.BLACK));
        g2.fillRect(0, 0, 64, 64);
        g2.dispose();

        String h1 = ImageSanitizerPipeline.computeDHash(leftToRight);
        String h2 = ImageSanitizerPipeline.computeDHash(rightToLeft);
        assertThat(ImageSanitizerPipeline.hammingDistance(h1, h2)).isGreaterThan(32);
    }
}
