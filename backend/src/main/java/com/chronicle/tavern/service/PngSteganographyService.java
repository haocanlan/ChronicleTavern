package com.chronicle.tavern.service;

import com.chronicle.tavern.common.BusinessException;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.CRC32;

@Service
public class PngSteganographyService {

    private static final byte[] PNG_SIGNATURE = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private static final String INVALID_PNG_CHARA_MSG = "PNG 图片中未找到有效的 SillyTavern V2 (tEXt/chara) 角色卡数据";

    public boolean hasPngSignature(byte[] bytes) {
        if (bytes == null || bytes.length < PNG_SIGNATURE.length) {
            return false;
        }
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (bytes[i] != PNG_SIGNATURE[i]) {
                return false;
            }
        }
        return true;
    }

    public boolean isValidPng(byte[] bytes) {
        if (!hasPngSignature(bytes) || bytes.length < PNG_SIGNATURE.length + 12) {
            return false;
        }
        int offset = PNG_SIGNATURE.length;
        while (offset < bytes.length) {
            if (offset + 8 > bytes.length) {
                return false;
            }
            int length = readIntBE(bytes, offset);
            String type = new String(bytes, offset + 4, 4, StandardCharsets.ISO_8859_1);
            int dataOffset = offset + 8;
            int remainingBytes = bytes.length - dataOffset;
            if (length < 0 || length > remainingBytes - 4) {
                return false;
            }
            if ("IEND".equals(type)) {
                return true;
            }
            offset = dataOffset + length + 4;
        }
        return false;
    }

    public String extractCharaJson(byte[] pngBytes) {
        if (!hasPngSignature(pngBytes) || pngBytes.length < PNG_SIGNATURE.length + 12) {
            throw BusinessException.badRequest(INVALID_PNG_CHARA_MSG);
        }

        int offset = PNG_SIGNATURE.length;
        while (offset < pngBytes.length) {
            if (offset + 8 > pngBytes.length) {
                throw BusinessException.badRequest(INVALID_PNG_CHARA_MSG);
            }
            int length = readIntBE(pngBytes, offset);
            String type = new String(pngBytes, offset + 4, 4, StandardCharsets.ISO_8859_1);
            int dataOffset = offset + 8;
            int remainingBytes = pngBytes.length - dataOffset;
            if (length < 0 || length > remainingBytes - 4) {
                throw BusinessException.badRequest(INVALID_PNG_CHARA_MSG);
            }

            if ("tEXt".equals(type)) {
                int dataEnd = dataOffset + length;
                int sepIndex = -1;
                for (int i = dataOffset; i < dataEnd; i++) {
                    if (pngBytes[i] == 0x00) {
                        sepIndex = i;
                        break;
                    }
                }
                if (sepIndex > dataOffset) {
                    String keyword = new String(pngBytes, dataOffset, sepIndex - dataOffset, StandardCharsets.ISO_8859_1);
                    if ("chara".equals(keyword)) {
                        String base64Payload = new String(
                                pngBytes,
                                sepIndex + 1,
                                dataEnd - (sepIndex + 1),
                                StandardCharsets.ISO_8859_1
                        );
                        if (base64Payload.isBlank()) {
                            throw BusinessException.badRequest(INVALID_PNG_CHARA_MSG);
                        }
                        try {
                            byte[] decoded = Base64.getMimeDecoder().decode(base64Payload);
                            return new String(decoded, StandardCharsets.UTF_8);
                        } catch (IllegalArgumentException ex) {
                            throw BusinessException.badRequest(INVALID_PNG_CHARA_MSG);
                        }
                    }
                }
            }

            offset = dataOffset + length + 4;
            if ("IEND".equals(type)) {
                break;
            }
        }

        throw BusinessException.badRequest(INVALID_PNG_CHARA_MSG);
    }

    public byte[] embedCharaJson(byte[] carrierPngBytes, String v2Json) {
        byte[] source = isValidPng(carrierPngBytes) ? carrierPngBytes : createDefaultTavernCrestPng();

        byte[] keywordBytes = "chara".getBytes(StandardCharsets.ISO_8859_1);
        byte[] encodedJson = Base64.getEncoder().encode(v2Json.getBytes(StandardCharsets.UTF_8));
        byte[] tEXtPayload = new byte[keywordBytes.length + 1 + encodedJson.length];
        System.arraycopy(keywordBytes, 0, tEXtPayload, 0, keywordBytes.length);
        tEXtPayload[keywordBytes.length] = 0x00;
        System.arraycopy(encodedJson, 0, tEXtPayload, keywordBytes.length + 1, encodedJson.length);

        byte[] tEXtType = "tEXt".getBytes(StandardCharsets.ISO_8859_1);
        CRC32 crc32 = new CRC32();
        crc32.update(tEXtType);
        crc32.update(tEXtPayload);
        int tEXtCrc = (int) crc32.getValue();

        ByteArrayOutputStream out = new ByteArrayOutputStream(source.length + tEXtPayload.length + 16);
        try {
            out.write(PNG_SIGNATURE);

            int offset = PNG_SIGNATURE.length;
            boolean embedded = false;
            while (offset < source.length) {
                int length = readIntBE(source, offset);
                String type = new String(source, offset + 4, 4, StandardCharsets.ISO_8859_1);
                int dataOffset = offset + 8;
                int chunkEnd = dataOffset + length + 4;

                if ("tEXt".equals(type) && isCharaTextChunk(source, dataOffset, length)) {
                    offset = chunkEnd;
                    continue;
                }

                if ("IEND".equals(type)) {
                    writeChunk(out, tEXtType, tEXtPayload, tEXtCrc);
                    out.write(source, offset, chunkEnd - offset);
                    embedded = true;
                    break;
                }

                out.write(source, offset, chunkEnd - offset);
                offset = chunkEnd;
            }

            if (!embedded) {
                writeChunk(out, tEXtType, tEXtPayload, tEXtCrc);
                byte[] iendType = "IEND".getBytes(StandardCharsets.ISO_8859_1);
                CRC32 iendCrc = new CRC32();
                iendCrc.update(iendType);
                writeChunk(out, iendType, new byte[0], (int) iendCrc.getValue());
            }
        } catch (IOException ex) {
            throw new IllegalStateException("生成 SillyTavern V2 PNG 失败", ex);
        }

        return out.toByteArray();
    }

    public byte[] toPngBytesOrNull(byte[] imageBytes) {
        if (imageBytes == null || imageBytes.length == 0) {
            return null;
        }
        if (isValidPng(imageBytes)) {
            return imageBytes;
        }
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(imageBytes));
            if (image == null) {
                return null;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(image, "png", out)) {
                return null;
            }
            byte[] png = out.toByteArray();
            return isValidPng(png) ? png : null;
        } catch (Exception ex) {
            return null;
        }
    }

    public byte[] createDefaultTavernCrestPng() {
        final int size = 256;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

            g.setPaint(new GradientPaint(0, 0, new Color(0x2B, 0x1B, 0x12), size, size, new Color(0x13, 0x0C, 0x08)));
            g.fillRect(0, 0, size, size);

            RadialGradientPaint warmGlow = new RadialGradientPaint(
                    new Point2D.Float(128, 122), 118f,
                    new float[]{0f, 0.7f, 1f},
                    new Color[]{new Color(0xD9, 0x8F, 0x3A, 115), new Color(0x9C, 0x5B, 0x22, 35), new Color(0, 0, 0, 0)}
            );
            g.setPaint(warmGlow);
            g.fillRect(0, 0, size, size);

            Color amberGold = new Color(0xE6, 0xB3, 0x5C);
            g.setColor(new Color(0xE6, 0xB3, 0x5C, 90));
            g.setStroke(new BasicStroke(2f));
            g.drawRoundRect(12, 12, size - 24, size - 24, 28, 28);

            g.setColor(amberGold);
            g.setStroke(new BasicStroke(3f));
            g.drawOval(28, 28, size - 56, size - 56);

            // Tavern crest shield
            Path2D crest = new Path2D.Float();
            crest.moveTo(86, 74);
            crest.lineTo(170, 74);
            crest.lineTo(170, 134);
            crest.curveTo(170, 166, 128, 190, 128, 194);
            crest.curveTo(128, 190, 86, 166, 86, 134);
            crest.closePath();

            g.setPaint(new GradientPaint(86, 74, new Color(0x52, 0x32, 0x1B), 170, 190, new Color(0x28, 0x16, 0x0B)));
            g.fill(crest);
            g.setColor(amberGold);
            g.setStroke(new BasicStroke(3.5f));
            g.draw(crest);

            // Tavern lantern / flame motif inside crest
            g.setColor(new Color(0xFF, 0xDE, 0x8C));
            g.fillOval(112, 106, 32, 42);
            g.setColor(new Color(0xFF, 0xF5, 0xCF));
            g.fillOval(120, 118, 16, 20);
            g.setColor(amberGold);
            g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawRoundRect(108, 102, 40, 50, 10, 10);
            g.drawLine(104, 102, 152, 102);
            g.drawLine(104, 152, 152, 152);
            g.drawArc(118, 88, 20, 18, 0, 180);
        } finally {
            g.dispose();
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            if (!ImageIO.write(img, "png", out)) {
                throw new IllegalStateException("无法生成默认 PNG 徽章图");
            }
        } catch (IOException ex) {
            throw new IllegalStateException("无法生成默认 PNG 徽章图", ex);
        }
        return out.toByteArray();
    }

    private boolean isCharaTextChunk(byte[] bytes, int dataOffset, int length) {
        int end = dataOffset + length;
        for (int i = dataOffset; i < end; i++) {
            if (bytes[i] == 0x00) {
                if (i - dataOffset != 5) {
                    return false;
                }
                String keyword = new String(bytes, dataOffset, 5, StandardCharsets.ISO_8859_1);
                return "chara".equals(keyword);
            }
        }
        return false;
    }

    private int readIntBE(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 24)
                | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8)
                | (bytes[offset + 3] & 0xFF);
    }

    private void writeChunk(ByteArrayOutputStream out, byte[] type, byte[] payload, int crc) throws IOException {
        writeIntBE(out, payload.length);
        out.write(type);
        if (payload.length > 0) {
            out.write(payload);
        }
        writeIntBE(out, crc);
    }

    private void writeIntBE(ByteArrayOutputStream out, int value) {
        out.write((value >>> 24) & 0xFF);
        out.write((value >>> 16) & 0xFF);
        out.write((value >>> 8) & 0xFF);
        out.write(value & 0xFF);
    }
}
