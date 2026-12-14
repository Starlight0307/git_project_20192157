package com.voxelcraft.ui;

import com.voxelcraft.Config;
import com.voxelcraft.entity.Player;
import com.voxelcraft.entity.Vitals;
import com.voxelcraft.item.ItemStack;

/** [NEW] 핫바 위 체력(하트)·배고픔(빵) 줄, 든 아이템 이름, 먹는 중 막대, 맞았을 때 붉은 화면, 쓰러짐 화면. */
public final class StatusHud {
    // 하트 9×8 (# = 색, o = 밝은 점)
    // [NEW] 방패 (갑옷 점수 2 마다 하나)
    private static final String[] SHIELD = {
        "#########",
        "#oo#####.",
        "#o#######",
        "#########",
        ".#######.",
        ".#######.",
        "..#####..",
        "...###...",
    };
    private static final String[] HEART = {
        ".##...##.",
        "#oo#.####",
        "#o#######",
        "#########",
        ".#######.",
        "..#####..",
        "...###...",
        "....#....",
    };
    // 반 하트: 왼쪽 네 칸 반만
    private static final String[] HEART_LEFT = leftHalf(HEART, 5);
    // 배고픔 아이콘: 빵 덩어리 9×7 (자체 디자인)
    private static final String[] BREAD = {
        "..#####..",
        ".#ooooo#.",
        "#ooo#ooo#",
        "#########",
        "#########",
        "#########",
        ".#######.",
    };
    private static final String[] BREAD_RIGHT = rightHalf(BREAD, 4);
    private static final float PIXEL = 2;
    private static final float ICON_STEP = 20;

    private final TextRenderer text = new TextRenderer();
    private String lastItemName = "";
    private float itemNameSeconds;

    private static String[] leftHalf(String[] rows, int width) {
        String[] out = new String[rows.length];
        for (int i = 0; i < rows.length; i++) out[i] = rows[i].substring(0, width) + ".".repeat(rows[i].length() - width);
        return out;
    }

    private static String[] rightHalf(String[] rows, int from) {
        String[] out = new String[rows.length];
        for (int i = 0; i < rows.length; i++) out[i] = ".".repeat(from) + rows[i].substring(from);
        return out;
    }

    /** 든 아이템이 바뀌면 이름을 잠깐 보여 줌 */
    public void update(Player player, float deltaSeconds) {
        ItemStack held = player.getInventory().getSelected();
        String name = held == null ? "" : held.getType().getKoreanName();
        if (!name.equals(lastItemName)) {
            lastItemName = name;
            itemNameSeconds = name.isEmpty() ? 0 : 2.0f;
        }
        itemNameSeconds = Math.max(0, itemNameSeconds - deltaSeconds);
    }

    /** 사각형·아이콘 (hud.begin~end 사이에 부름) */
    public void drawBars(HudRenderer hud, Player player, int screenWidth, int screenHeight) {
        Vitals vitals = player.getVitals();
        if (vitals.getHurtFlash() > 0) {
            hud.rect(0, 0, screenWidth, screenHeight, 0xB01818, 0.35f * vitals.getHurtFlash());
        }
        float hotbarWidth = 9 * 40 + 8 * 4 + 12;
        float left = (screenWidth - hotbarWidth) / 2;
        float right = left + hotbarWidth;
        float y = screenHeight - 40 - 22 - 22;
        // 체력 4 이하면 하트가 살짝 떨림
        boolean shaking = vitals.getHealth() <= 4;
        for (int i = 0; i < Config.MAX_HEALTH / 2; i++) {
            float x = left + i * ICON_STEP;
            float shake = shaking ? (float) Math.sin(System.nanoTime() / 6e7 + i) : 0;
            hud.bitmap(HEART, x, y + shake, PIXEL, 0x3A1E22, 0x3A1E22, 0.9f);
            int value = vitals.getHealth() - i * 2;
            if (value >= 2) hud.bitmap(HEART, x, y + shake, PIXEL, 0xE0303C, 0xFF9AA2, 1);
            else if (value == 1) hud.bitmap(HEART_LEFT, x, y + shake, PIXEL, 0xE0303C, 0xFF9AA2, 1);
        }
        for (int i = 0; i < Config.MAX_HUNGER / 2; i++) {
            float x = right - (i + 1) * ICON_STEP + 2;
            hud.bitmap(BREAD, x, y + 1, PIXEL, 0x3A2A18, 0x3A2A18, 0.9f);
            int value = vitals.getHunger() - i * 2;
            if (value >= 2) hud.bitmap(BREAD, x, y + 1, PIXEL, 0xC4843C, 0xF0C27A, 1);
            else if (value == 1) hud.bitmap(BREAD_RIGHT, x, y + 1, PIXEL, 0xC4843C, 0xF0C27A, 1);
        }
        // [NEW] 경험치 막대 (핫바 바로 위) + 레벨 숫자
        Vitals v = vitals;
        float barY = screenHeight - 40 - 22 - 7;
        hud.rect(left, barY, hotbarWidth, 4, 0x10160C, 0.85f);
        hud.rect(left, barY, hotbarWidth * v.getXpProgress(), 4, 0x8FE24A, 0.95f);
        if (v.getLevel() > 0) hud.numberRightAligned(v.getLevel(), screenWidth / 2f + 5, barY - 2, 2);
        // [NEW] 갑옷: 하트 줄 위에 방패
        int armor = player.getInventory().getArmorPoints();
        for (int i = 0; i < (armor + 1) / 2; i++) {
            hud.bitmap(SHIELD, left + i * ICON_STEP, y - 20, PIXEL, 0xB8BCC6, 0xF2F4F8, armor - i * 2 >= 2 ? 1 : 0.55f);
        }
        float eat = player.getEatProgress();
        if (eat > 0) {
            float barWidth = 120;
            float barX = (screenWidth - barWidth) / 2;
            hud.rect(barX, y - 16, barWidth, 6, 0x161B26, 0.85f);
            hud.rect(barX, y - 16, barWidth * Math.min(1, eat), 6, 0x3FD0C9, 1);
        }
        if (vitals.isDead()) {
            hud.rect(0, 0, screenWidth, screenHeight, 0x400808, 0.7f);
        }
    }

    /** 글자 (hud.end 다음에 부름) */
    public void drawText(HudRenderer hud, Player player, int screenWidth, int screenHeight) {
        if (player.getVitals().isDead()) {
            text.drawCentered(hud, "쓰러졌어요", screenWidth / 2f, screenHeight / 2f - 70, 44, 0xFFE0E0, 1, screenWidth, screenHeight);
            text.drawCentered(hud, "클릭하거나 R 키를 누르면 시작 지점에서 다시 시작해요", screenWidth / 2f, screenHeight / 2f + 10, 18,
                0xFFFFFF, 0.9f, screenWidth, screenHeight);
            return;
        }
        if (itemNameSeconds > 0) {
            float alpha = Math.min(1, itemNameSeconds / 0.5f);
            text.drawCentered(hud, lastItemName, screenWidth / 2f, screenHeight - 40 - 22 - 22 - 34, 16, 0xFFFFFF, alpha,
                screenWidth, screenHeight);
        }
    }

    public void cleanup() {
        text.cleanup();
    }
}
