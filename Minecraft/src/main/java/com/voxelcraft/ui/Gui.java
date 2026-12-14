package com.voxelcraft.ui;

import com.voxelcraft.engine.TextureAtlas;

import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.glfw.GLFW.*;

/**
 * [NEW] 메뉴용 즉시 그리기 UI: 매 프레임 button()/textField()/slider() 를 부르면 그리면서 클릭도 알려 준다.
 * 모양은 VoxelCraft 자체 픽셀 디자인 — 남색 판, 2px 입체 테두리(위·왼쪽 밝게, 아래·오른쪽 어둡게), 청록 강조.
 */
public final class Gui {
    // 팔레트
    public static final int INK = 0x0A0D14;        // 바깥 선
    public static final int FILL = 0x26303F;       // 버튼 바탕
    public static final int FILL_HOVER = 0x30455A;
    public static final int LIGHT = 0x46566F;      // 위·왼쪽 빛 테두리
    public static final int DARK = 0x141921;       // 아래·오른쪽 그늘 테두리
    public static final int ACCENT = 0x3FD0C9;     // 청록 강조
    public static final int TEXT = 0xF2F5FA;
    public static final int TEXT_DIM = 0x8F9AAD;
    public static final int PANEL = 0x111620;

    private final HudRenderer hud;
    private final TextRenderer text;
    private record TextCommand(String text, float x, float y, int size, int rgb, float alpha, boolean centered) {}
    private final List<TextCommand> texts = new ArrayList<>();

    private int screenWidth;
    private int screenHeight;
    private double mouseX;
    private double mouseY;
    private boolean clicked;       // 이번 프레임에 왼쪽 버튼을 눌렀는지
    private boolean mouseDown;     // 누르고 있는지 (슬라이더 끌기)
    private List<Integer> keys = List.of();
    private String chars = "";
    private String focused = "";   // 글자 입력 중인 칸
    private String dragging = "";  // 끌고 있는 슬라이더
    private boolean consumedClick;

    public Gui(HudRenderer hud, TextRenderer text) {
        this.hud = hud;
        this.text = text;
    }

    public HudRenderer hud() { return hud; }
    public int width() { return screenWidth; }
    public int height() { return screenHeight; }

    public void begin(int screenWidth, int screenHeight, double mouseX, double mouseY, boolean clicked,
                      boolean mouseDown, List<Integer> keys, String chars) {
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        this.clicked = clicked;
        this.mouseDown = mouseDown;
        this.keys = keys;
        this.chars = chars;
        this.consumedClick = false;
        if (!mouseDown) dragging = "";
        texts.clear();
        hud.begin();
    }

    /** 사각형 다 그린 뒤 글자를 맨 위에 그린다 */
    public void end(TextureAtlas atlas) {
        hud.end(screenWidth, screenHeight, atlas);
        for (TextCommand c : texts) {
            if (c.centered()) text.drawCentered(hud, c.text(), c.x(), c.y(), c.size(), c.rgb(), c.alpha(), screenWidth, screenHeight);
            else text.drawLeft(hud, c.text(), c.x(), c.y(), c.size(), c.rgb(), c.alpha(), screenWidth, screenHeight);
        }
        // 다른 곳을 누르면 글자 칸 선택 풀기
        if (clicked && !consumedClick) focused = "";
    }

    public boolean pressed(int key) {
        return keys.contains(key);
    }

    private boolean hover(float x, float y, float w, float h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    // ---------- 그리기 도우미 ----------
    /** 입체 상자: 바깥 선 1 + 위·왼쪽 빛 2 + 아래·오른쪽 그늘 2 */
    public void bevel(float x, float y, float w, float h, int fill, int light, int dark, boolean sunken) {
        hud.rect(x, y, w, h, INK, 1);
        hud.rect(x + 1, y + 1, w - 2, h - 2, sunken ? dark : light, 1);
        hud.rect(x + 3, y + 3, w - 4, h - 4, sunken ? light : dark, 1);
        hud.rect(x + 3, y + 3, w - 6, h - 6, fill, 1);
    }

    public void panel(float x, float y, float w, float h) {
        hud.rect(x + 4, y + 6, w, h, 0x000000, 0.35f);  // 그림자
        bevel(x, y, w, h, PANEL, 0x2A3446, 0x07090D, false);
        hud.rect(x + 3, y + 3, w - 6, 2, ACCENT, 0.55f);  // 위쪽 청록 선
    }

    public void label(String value, float x, float y, int size, int rgb, boolean centered) {
        texts.add(new TextCommand(value, x, y, size, rgb, 1, centered));
    }

    public void label(String value, float x, float y, int size, int rgb, float alpha, boolean centered) {
        texts.add(new TextCommand(value, x, y, size, rgb, alpha, centered));
    }

    public float textWidth(String value, int size) {
        return text.width(value, size);
    }

    // ---------- 부품 ----------
    /** 버튼. 눌리면 true */
    public boolean button(String labelText, float x, float y, float w, float h, boolean enabled) {
        boolean over = enabled && hover(x, y, w, h);
        boolean down = over && mouseDown;
        if (!enabled) {
            bevel(x, y, w, h, 0x1A1F29, 0x262D3A, 0x0E1117, false);
        } else if (down) {
            bevel(x, y, w, h, 0x1E2A38, LIGHT, DARK, true);
        } else {
            bevel(x, y, w, h, over ? FILL_HOVER : FILL, over ? 0x5A7290 : LIGHT, DARK, false);
            if (over) hud.rect(x + 3, y + 3, w - 6, 2, ACCENT, 0.9f);
        }
        int size = 16;
        label(labelText, x + w / 2, y + (h - size * 1.45f) / 2 + (down ? 2 : 0), size, enabled ? (over ? 0xFFFFFF : TEXT) : 0x5D6677, true);
        if (enabled && clicked && over) {
            consumedClick = true;
            com.voxelcraft.engine.Sound.playUi(com.voxelcraft.engine.Sound.Effect.CLICK);
            return true;
        }
        return false;
    }

    /** 글자 입력 칸. 바뀐 글자를 돌려준다 */
    public String textField(String id, String value, float x, float y, float w, float h, String placeholder, int maxLength) {
        boolean over = hover(x, y, w, h);
        if (clicked && over) {
            focused = id;
            consumedClick = true;
        }
        boolean active = focused.equals(id);
        hud.rect(x, y, w, h, INK, 1);
        hud.rect(x + 1, y + 1, w - 2, h - 2, active ? ACCENT : 0x3A4558, 1);
        hud.rect(x + 2, y + 2, w - 4, h - 4, 0x0B0F16, 1);
        String result = value;
        if (active) {
            for (int key : keys) {
                if (key == GLFW_KEY_BACKSPACE && !result.isEmpty()) result = result.substring(0, result.length() - 1);
            }
            for (char c : chars.toCharArray()) {
                if (result.length() < maxLength && c >= 32) result += c;
            }
        }
        int size = 16;
        float textTop = y + (h - size * 1.45f) / 2;
        if (result.isEmpty() && !active) label(placeholder, x + 10, textTop, size, 0x5D6677, false);
        else label(result, x + 10, textTop, size, TEXT, false);
        // 깜빡이는 글자 커서
        if (active && (System.nanoTime() / 500_000_000L) % 2 == 0) {
            float cursorX = x + 10 + text.width(result, size) + 1;
            hud.rect(Math.min(cursorX, x + w - 6), y + 8, 2, h - 16, ACCENT, 1);
        }
        return result;
    }

    public boolean isFocused(String id) {
        return focused.equals(id);
    }

    public void focus(String id) {
        focused = id;
    }

    /** 슬라이더. 값(min~max)을 돌려준다. text = 손잡이 위에 보일 글자 */
    public float slider(String id, String caption, float value, float min, float max, float x, float y, float w, float h) {
        boolean over = hover(x, y, w, h);
        if (clicked && over) {
            dragging = id;
            consumedClick = true;
        }
        if (dragging.equals(id) && mouseDown) {
            float t = (float) Math.max(0, Math.min(1, (mouseX - x - 6) / (w - 12)));
            value = min + t * (max - min);
        }
        bevel(x, y, w, h, 0x161C26, DARK, LIGHT, true);
        float t = (value - min) / (max - min);
        hud.rect(x + 3, y + 3, (w - 6) * t, h - 6, 0x1F5C63, 0.9f);   // 채운 쪽
        float knobX = x + 3 + (w - 6 - 12) * t;
        bevel(knobX, y + 1, 12, h - 2, over || dragging.equals(id) ? FILL_HOVER : FILL, 0x6A82A0, DARK, false);
        int size = 15;
        label(caption, x + w / 2, y + (h - size * 1.45f) / 2, size, TEXT, true);
        return value;
    }

    /** 목록 한 줄 (고를 수 있는 칸). 눌리면 true */
    public boolean listRow(String title, String subtitle, float x, float y, float w, float h, boolean selected) {
        boolean over = hover(x, y, w, h);
        hud.rect(x, y, w, h, selected ? 0x1D3B44 : over ? 0x1B2230 : 0x141A24, 1);
        if (selected) {
            hud.rect(x, y, 3, h, ACCENT, 1);
            hud.outline(x, y, w, h, 1, ACCENT, 0.7f);
        }
        label(title, x + 16, y + 8, 17, TEXT, false);
        label(subtitle, x + 16, y + h - 26, 13, TEXT_DIM, false);
        if (clicked && over) {
            consumedClick = true;
            return true;
        }
        return false;
    }
}
