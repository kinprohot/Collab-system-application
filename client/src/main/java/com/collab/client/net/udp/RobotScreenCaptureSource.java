package com.collab.client.net.udp;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.AWTException;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * Captures the primary display via {@link Robot}, downscales to keep UDP fragmentation compact, and encodes JPEG.
 */
public final class RobotScreenCaptureSource implements ScreenCaptureSource {

    private static final int MAX_WIDTH = 960;
    private final Robot robot;

    public RobotScreenCaptureSource() throws AWTException {
        this.robot = new Robot();
    }

    @Override
    public byte[] captureJpeg(float quality) throws IOException {
        Rectangle screen = new Rectangle(Toolkit.getDefaultToolkit().getScreenSize());
        BufferedImage raw = robot.createScreenCapture(screen);
        BufferedImage scaled = scaleIfNeeded(raw);
        return encodeJpeg(scaled, quality);
    }

    public static byte[] encodeJpeg(BufferedImage image, float quality) throws IOException {
        float clamped = Math.max(0.25f, Math.min(quality, 0.90f));
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) {
            throw new IOException("No JPEG ImageWriter available");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(clamped);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }

    private static BufferedImage scaleIfNeeded(BufferedImage src) {
        if (src.getWidth() <= MAX_WIDTH) {
            return src;
        }
        double ratio = (double) MAX_WIDTH / src.getWidth();
        int targetW = MAX_WIDTH;
        int targetH = Math.max(1, (int) Math.round(src.getHeight() * ratio));
        BufferedImage dst = new BufferedImage(targetW, targetH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, targetW, targetH, null);
        } finally {
            g.dispose();
        }
        return dst;
    }
}
