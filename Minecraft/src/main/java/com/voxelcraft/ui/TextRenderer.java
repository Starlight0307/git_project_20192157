package com.voxelcraft.ui;

import org.lwjgl.BufferUtils;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.lwjgl.opengl.GL11.*;

/**
 * [NEW] 한글 글자를 화면에 그린다. 글자 줄 하나를 Java 그림(BufferedImage)으로 그려 GL 텍스처로 올리고 기억해 둔다.
 * (AWT 는 창을 띄우지 않는 headless 모드로만 써서 GLFW 와 부딪히지 않음 — Main 에서 java.awt.headless 를 켬)
 */
public final class TextRenderer {
    // [NEW] 운영체제마다 있는 한글 글꼴 (맥: 애플 SD 산돌고딕 Neo, 윈도우: 맑은 고딕)
    private static final String FONT_NAME = System.getProperty("os.name", "").toLowerCase().contains("win") ? "Malgun Gothic"
        : System.getProperty("os.name", "").toLowerCase().contains("mac") ? "Apple SD Gothic Neo" : "SansSerif";
    private static final int MAX_CACHED = 256;

    private record Key(String text, int size, int rgb) {}
    private record Texture(int id, int width, int height) {}

    // 오래 안 쓴 글자 그림부터 지움
    private final Map<Key, Texture> cache = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Texture> eldest) {
            if (size() > MAX_CACHED) {
                glDeleteTextures(eldest.getValue().id());
                return true;
            }
            return false;
        }
    };

    /** 글자를 (x = 가운데, y = 위) 기준으로 그린다. 그림자 포함 */
    public void drawCentered(HudRenderer hud, String text, float centerX, float top, int size, int rgb, float alpha,
                             int screenWidth, int screenHeight) {
        if (text.isEmpty()) return;
        Texture shadow = texture(text, size, 0x000000);
        Texture texture = texture(text, size, rgb);
        // 레티나 화면에서도 또렷하게: 글자 그림은 2배 크기로 만들고 절반으로 그림
        float width = texture.width() / 2f;
        float height = texture.height() / 2f;
        float x = centerX - width / 2;
        hud.drawTexture(shadow.id(), x + 2, top + 2, width, height, alpha * 0.6f, screenWidth, screenHeight);
        hud.drawTexture(texture.id(), x, top, width, height, alpha, screenWidth, screenHeight);
    }

    /** [NEW] 왼쪽 위 기준으로 그린다 */
    public void drawLeft(HudRenderer hud, String text, float left, float top, int size, int rgb, float alpha,
                         int screenWidth, int screenHeight) {
        if (text.isEmpty()) return;
        Texture shadow = texture(text, size, 0x000000);
        Texture texture = texture(text, size, rgb);
        float width = texture.width() / 2f, height = texture.height() / 2f;
        hud.drawTexture(shadow.id(), left + 2, top + 2, width, height, alpha * 0.55f, screenWidth, screenHeight);
        hud.drawTexture(texture.id(), left, top, width, height, alpha, screenWidth, screenHeight);
    }

    /** [NEW] 글자 줄 너비 (화면 좌표) */
    public float width(String text, int size) {
        if (text.isEmpty()) return 0;
        return texture(text, size, 0xFFFFFF).width() / 2f;
    }

    private Texture texture(String text, int size, int rgb) {
        return cache.computeIfAbsent(new Key(text, size, rgb), key -> upload(key.text(), key.size() * 2, key.rgb()));
    }

    private Texture upload(String text, int pixelSize, int rgb) {
        Font font = new Font(FONT_NAME, Font.BOLD, pixelSize);
        BufferedImage measure = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D measureGraphics = measure.createGraphics();
        measureGraphics.setFont(font);
        FontMetrics metrics = measureGraphics.getFontMetrics();
        int width = Math.max(1, metrics.stringWidth(text) + 4);
        int height = metrics.getHeight() + 4;
        measureGraphics.dispose();

        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        graphics.setFont(font);
        graphics.setColor(new Color(rgb));
        graphics.drawString(text, 2, 2 + metrics.getAscent());
        graphics.dispose();

        ByteBuffer pixels = BufferUtils.createByteBuffer(width * height * 4);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int argb = image.getRGB(x, y);
                pixels.put((byte) (argb >> 16)).put((byte) (argb >> 8)).put((byte) argb).put((byte) (argb >>> 24));
            }
        }
        pixels.flip();
        int id = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, id);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        glBindTexture(GL_TEXTURE_2D, 0);
        return new Texture(id, width, height);
    }

    public void cleanup() {
        for (Texture texture : cache.values()) glDeleteTextures(texture.id());
        cache.clear();
    }
}
