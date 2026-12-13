package com.acme.dedupe.demo;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Random;

/**
 * 演示图片变体生成：在不新增素材的前提下，让每一条商品记录拥有**视觉上可区分**的主图。
 *
 * - 目录商品（同一型号不同规格）：更换拍摄背景色、构图缩放、轻微倾斜并加投影，
 *   模拟“同一型号不同批次补拍”，避免 100 条目录里出现一模一样的图；
 * - 模拟重复商品：在目录图基础上再叠加换背景、换光线、明显倾斜/裁切、噪点与虚化，
 *   模拟“不同人用不同设备重拍”，既保证与库内主图不同，又会让模型置信度下降，
 *   从而产生需要人工复核的真实场景。
 *
 * 仅用于本地演示数据，不参与真实业务逻辑。
 */
final class DemoImages {

    private static final float JPEG_QUALITY = 0.85f;

    /** 背景色：从上到下的渐变，用于模拟不同拍摄背景。 */
    private record Backdrop(Color top, Color bottom) {
        static Backdrop solid(int rgb) {
            Color color = new Color(rgb);
            return new Backdrop(color, color);
        }
    }

    /** 目录商品背景：整体偏浅，像正规商品图。 */
    private static final Backdrop[] CATALOG_BACKDROPS = {
            Backdrop.solid(0xFFFFFF),
            Backdrop.solid(0xF2F6FC),
            Backdrop.solid(0xFFF7E9),
            Backdrop.solid(0xEDF3EF),
            new Backdrop(new Color(0xFAF0F2), new Color(0xF0E2E6))
    };

    private static final double[] CATALOG_SCALES = {0.94, 0.90, 0.88, 0.92, 0.86};
    private static final double[] CATALOG_ANGLES = {0.0, -1.4, 1.7, -0.9, 2.2};
    private static final double[] CATALOG_TINTS = {0.0, 0.035, 0.05, 0.04, 0.065};

    /** 重拍背景：包含浅色、暖色、冷色、木纹色与深色背景，制造更强的外观差异。 */
    private static final Backdrop[] RETAKE_BACKDROPS = {
            Backdrop.solid(0xFFFFFF),
            Backdrop.solid(0xEFE7DA),
            Backdrop.solid(0xE5EEF8),
            Backdrop.solid(0xE8F2E6),
            Backdrop.solid(0xF7E9E1),
            Backdrop.solid(0xDBE2EA),
            new Backdrop(new Color(0xF3E7D5), new Color(0xDDC7A8)),
            new Backdrop(new Color(0x8B6142), new Color(0x5A3B24)),
            new Backdrop(new Color(0x3C424B), new Color(0x1E2329))
    };

    private DemoImages() {
    }

    /** 目录商品变体：同一型号按规格索引更换背景、构图与轻微角度，输出互不相同的文件。 */
    static byte[] catalogVariant(byte[] source, int specIndex, long seed) {
        int index = Math.floorMod(specIndex, CATALOG_SCALES.length);
        return render(source,
                CATALOG_BACKDROPS[index],
                CATALOG_SCALES[index],
                CATALOG_ANGLES[index],
                (index - 2) * 0.008,
                0.0,
                1.0,
                0.0,
                CATALOG_TINTS[index],
                0.0,
                false,
                true,
                seed);
    }

    /** 重复录入的“重拍”图：先还原该商品规格的目录图，再做换背景/换光线/换角度的二次拍摄。 */
    static byte[] similarVariant(byte[] source, int specIndex, long seed) {
        byte[] base = catalogVariant(source, specIndex, seed * 31 + 17);
        Random random = new Random(seed);
        Backdrop backdrop = RETAKE_BACKDROPS[random.nextInt(RETAKE_BACKDROPS.length)];
        double scale = 0.74 + random.nextDouble() * 0.42;
        double angle = (random.nextBoolean() ? 1 : -1) * (2.0 + random.nextDouble() * 4.5);
        double dx = (random.nextDouble() - 0.5) * 0.10;
        double dy = (random.nextDouble() - 0.5) * 0.08;
        double brightness = 0.90 + random.nextDouble() * 0.20;
        double warmth = (random.nextDouble() - 0.5) * 0.10;
        double tint = 0.06 + random.nextDouble() * 0.10;
        double noise = 5.0 + random.nextDouble() * 7.0;
        boolean blur = random.nextDouble() < 0.35;
        return render(base, backdrop, scale, angle, dx, dy, brightness, warmth, tint, noise, blur, true, seed);
    }

    private static byte[] render(byte[] source, Backdrop backdrop, double scale, double angleDegrees,
                                 double dxRatio, double dyRatio, double brightness, double warmth,
                                 double tintAlpha, double noise, boolean blur, boolean shadow, long seed) {
        BufferedImage original = read(source);
        if (original == null) {
            return source;
        }
        int width = original.getWidth();
        int height = original.getHeight();
        BufferedImage canvas = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = canvas.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        paintBackdrop(graphics, width, height, backdrop);

        if (shadow) {
            // 商品下方的柔和投影，模拟不同拍摄台面
            graphics.setColor(new Color(0, 0, 0, 42));
            int shadowWidth = (int) Math.round(width * scale * 0.62);
            int shadowHeight = (int) Math.round(height * 0.045);
            graphics.fillOval((width - shadowWidth) / 2, (int) Math.round(height * 0.84),
                    shadowWidth, shadowHeight);
        }

        AffineTransform transform = new AffineTransform();
        transform.translate(width / 2.0 + dxRatio * width, height / 2.0 + dyRatio * height);
        transform.rotate(Math.toRadians(angleDegrees));
        transform.scale(scale, scale);
        transform.translate(-width / 2.0, -height / 2.0);
        graphics.drawImage(original, transform, null);
        graphics.dispose();

        applyTone(canvas, brightness, warmth, backdrop.top(), tintAlpha, noise, seed);
        if (blur) {
            canvas = blur(canvas);
        }
        return jpeg(canvas);
    }

    private static void paintBackdrop(Graphics2D graphics, int width, int height, Backdrop backdrop) {
        Color top = backdrop.top();
        Color bottom = backdrop.bottom();
        for (int y = 0; y < height; y++) {
            double ratio = height <= 1 ? 0 : (double) y / (height - 1);
            int r = (int) Math.round(top.getRed() + (bottom.getRed() - top.getRed()) * ratio);
            int g = (int) Math.round(top.getGreen() + (bottom.getGreen() - top.getGreen()) * ratio);
            int b = (int) Math.round(top.getBlue() + (bottom.getBlue() - top.getBlue()) * ratio);
            graphics.setColor(new Color(clamp(r), clamp(g), clamp(b)));
            graphics.drawLine(0, y, width, y);
        }
    }

    /** 亮度/色温/背景色偏 + 暗角 + 噪点，模拟不同设备、光线与背景下的实拍。 */
    private static void applyTone(BufferedImage image, double brightness, double warmth,
                                  Color tint, double tintAlpha, double noise, long seed) {
        Random random = new Random(seed * 31 + 7);
        int width = image.getWidth();
        int height = image.getHeight();
        int warmR = (int) Math.round(warmth * 60);
        int warmB = (int) Math.round(-warmth * 60);
        double tintR = tint.getRed();
        double tintG = tint.getGreen();
        double tintB = tint.getBlue();
        double halfWidth = width / 2.0;
        double halfHeight = height / 2.0;
        for (int y = 0; y < height; y++) {
            double ny = (y - halfHeight) / halfHeight;
            for (int x = 0; x < width; x++) {
                int rgb = image.getRGB(x, y);
                double r = ((rgb >> 16) & 0xFF) * brightness + warmR;
                double g = ((rgb >> 8) & 0xFF) * brightness;
                double b = (rgb & 0xFF) * brightness + warmB;
                if (tintAlpha > 0) {
                    r += (tintR - r) * tintAlpha;
                    g += (tintG - g) * tintAlpha;
                    b += (tintB - b) * tintAlpha;
                }
                double nx = (x - halfWidth) / halfWidth;
                double vignette = 1.0 - 0.20 * Math.min(1.0, nx * nx + ny * ny);
                int n = noise > 0 ? (int) Math.round((random.nextDouble() - 0.5) * 2 * noise) : 0;
                r = r * vignette + n;
                g = g * vignette + n;
                b = b * vignette + n;
                image.setRGB(x, y, (clamp((int) Math.round(r)) << 16)
                        | (clamp((int) Math.round(g)) << 8)
                        | clamp((int) Math.round(b)));
            }
        }
    }

    /** 3x3 均值模糊：模拟对焦不准/手持抖动，明显降低模型判断把握。 */
    private static BufferedImage blur(BufferedImage source) {
        int width = source.getWidth();
        int height = source.getHeight();
        BufferedImage result = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int r = 0;
                int g = 0;
                int b = 0;
                int count = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    int py = y + dy;
                    if (py < 0 || py >= height) {
                        continue;
                    }
                    for (int dx = -1; dx <= 1; dx++) {
                        int px = x + dx;
                        if (px < 0 || px >= width) {
                            continue;
                        }
                        int rgb = source.getRGB(px, py);
                        r += (rgb >> 16) & 0xFF;
                        g += (rgb >> 8) & 0xFF;
                        b += rgb & 0xFF;
                        count++;
                    }
                }
                result.setRGB(x, y, ((r / count) << 16) | ((g / count) << 8) | (b / count));
            }
        }
        return result;
    }

    private static int clamp(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static BufferedImage read(byte[] bytes) {
        try (ByteArrayInputStream input = new ByteArrayInputStream(bytes)) {
            return ImageIO.read(input);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] jpeg(BufferedImage image) {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            ImageWriter writer = ImageIO.getImageWritersByFormatName("jpg").next();
            try (ImageOutputStream stream = ImageIO.createImageOutputStream(output)) {
                writer.setOutput(stream);
                ImageWriteParam param = writer.getDefaultWriteParam();
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
                writer.write(null, new IIOImage(image, null, null), param);
            } finally {
                writer.dispose();
            }
            return output.toByteArray();
        } catch (Exception e) {
            throw new IllegalStateException("failed to encode demo image", e);
        }
    }
}
