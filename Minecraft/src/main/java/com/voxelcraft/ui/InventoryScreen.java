package com.voxelcraft.ui;

import com.voxelcraft.item.Inventory;
import com.voxelcraft.item.ItemStack;
import com.voxelcraft.item.Recipes;

/**
 * [NEW] 핫바(평소)와 인벤토리 창(E, 제작대)을 그리고 마우스 클릭을 처리한다.
 * 칸 모양·색은 VoxelCraft 자체 디자인(어두운 남색 판, 둥근 느낌 없이 각진 칸, 청록 강조).
 */
public final class InventoryScreen {
    private static final float SLOT = 40;
    private static final float GAP = 4;
    private static final float PANEL_PADDING = 16;
    private static final int PANEL_COLOR = 0x161B26;
    private static final int SLOT_COLOR = 0x2A3242;
    private static final int SLOT_HOVER = 0x3B465C;
    private static final int ACCENT = 0x3FD0C9;

    private final Inventory inventory;
    private boolean open;
    private int gridSize = 2;          // 2 = 내 인벤토리 제작, 3 = 제작대
    private final ItemStack[] grid = new ItemStack[9];
    private ItemStack cursor;           // 마우스로 집은 아이템

    public InventoryScreen(Inventory inventory) {
        this.inventory = inventory;
    }

    public boolean isOpen() { return open; }

    public void open(int craftingSize) {
        gridSize = craftingSize;
        open = true;
    }

    /** 닫을 때 제작 칸과 마우스에 든 아이템은 인벤토리로 돌려놓는다 */
    public void close() {
        for (int i = 0; i < grid.length; i++) {
            returnToInventory(grid[i]);
            grid[i] = null;
        }
        returnToInventory(cursor);
        cursor = null;
        open = false;
    }

    private void returnToInventory(ItemStack stack) {
        if (stack != null) {
            int left = inventory.add(stack.getType(), stack.getCount());
            if (left > 0) System.err.println("인벤토리가 가득 차서 " + stack.getType().getKoreanName() + " " + left + "개를 버렸습니다.");
        }
    }

    // ---------- 배치 ----------
    private float panelWidth() { return 9 * SLOT + 8 * GAP + PANEL_PADDING * 2; }
    private float craftHeight() { return 3 * SLOT + 2 * GAP; }
    private float panelHeight() { return PANEL_PADDING + craftHeight() + 20 + 3 * (SLOT + GAP) + 12 + SLOT + PANEL_PADDING; }
    private float panelX(int screenWidth) { return (screenWidth - panelWidth()) / 2; }
    private float panelY(int screenHeight) { return (screenHeight - panelHeight()) / 2; }

    /** 인벤토리 칸 위치 (0~8 핫바는 맨 아래 줄, 9~35 는 그 위 세 줄) */
    private float[] slotPosition(int slot, int screenWidth, int screenHeight) {
        float left = panelX(screenWidth) + PANEL_PADDING;
        float bagTop = panelY(screenHeight) + PANEL_PADDING + craftHeight() + 20;
        if (slot < Inventory.HOTBAR_SIZE) {
            return new float[] {left + slot * (SLOT + GAP), bagTop + 3 * (SLOT + GAP) + 12};
        }
        int index = slot - Inventory.HOTBAR_SIZE;
        return new float[] {left + (index % 9) * (SLOT + GAP), bagTop + (index / 9) * (SLOT + GAP)};
    }

    private float[] gridPosition(int cell, int screenWidth, int screenHeight) {
        float gridWidth = gridSize * SLOT + (gridSize - 1) * GAP;
        float left = panelX(screenWidth) + panelWidth() / 2 - gridWidth - 40;
        float top = panelY(screenHeight) + PANEL_PADDING + (craftHeight() - (gridSize * SLOT + (gridSize - 1) * GAP)) / 2;
        return new float[] {left + (cell % gridSize) * (SLOT + GAP), top + (cell / gridSize) * (SLOT + GAP)};
    }

    private float[] resultPosition(int screenWidth, int screenHeight) {
        return new float[] {panelX(screenWidth) + panelWidth() / 2 + 40,
            panelY(screenHeight) + PANEL_PADDING + (craftHeight() - SLOT) / 2};
    }

    private static boolean inside(float[] position, double mouseX, double mouseY) {
        return mouseX >= position[0] && mouseX < position[0] + SLOT && mouseY >= position[1] && mouseY < position[1] + SLOT;
    }

    // ---------- 클릭 ----------
    /** [NEW] 왼쪽 클릭 = 집기·내려놓기·바꾸기·합치기, 오른쪽 클릭 = 절반 집기·하나만 놓기 */
    public void click(double mouseX, double mouseY, boolean rightButton, int screenWidth, int screenHeight) {
        if (inside(resultPosition(screenWidth, screenHeight), mouseX, mouseY)) {
            takeResult();
            return;
        }
        for (int cell = 0; cell < gridSize * gridSize; cell++) {
            if (inside(gridPosition(cell, screenWidth, screenHeight), mouseX, mouseY)) {
                grid[cell] = clickSlot(grid[cell], rightButton);
                return;
            }
        }
        for (int slot = 0; slot < Inventory.SIZE; slot++) {
            if (inside(slotPosition(slot, screenWidth, screenHeight), mouseX, mouseY)) {
                inventory.set(slot, clickSlot(inventory.get(slot), rightButton));
                return;
            }
        }
    }

    /** 칸 하나를 눌렀을 때: 바뀐 칸 내용을 돌려주고 cursor 를 고친다 */
    private ItemStack clickSlot(ItemStack slot, boolean rightButton) {
        if (cursor == null) {
            if (slot == null) return null;
            if (!rightButton) { cursor = slot; return null; }
            int half = (slot.getCount() + 1) / 2;
            cursor = slot.copyWithCount(half);
            slot.setCount(slot.getCount() - half);
            return slot.isEmpty() ? null : slot;
        }
        if (slot == null) {
            if (!rightButton) { ItemStack placed = cursor; cursor = null; return placed; }
            cursor.setCount(cursor.getCount() - 1);
            ItemStack one = cursor.copyWithCount(1);
            if (cursor.isEmpty()) cursor = null;
            return one;
        }
        if (slot.getType() == cursor.getType()) {
            int room = slot.getType().getMaxStack() - slot.getCount();
            int moved = Math.min(room, rightButton ? 1 : cursor.getCount());
            slot.setCount(slot.getCount() + moved);
            cursor.setCount(cursor.getCount() - moved);
            if (cursor.isEmpty()) cursor = null;
            return slot;
        }
        if (rightButton) return slot;
        ItemStack swapped = cursor;
        cursor = slot;
        return swapped;
    }

    /** 결과 칸을 누르면 재료를 하나씩 쓰고 결과를 마우스로 집는다 */
    private void takeResult() {
        ItemStack result = Recipes.match(grid, gridSize);
        if (result == null) return;
        if (cursor != null && (cursor.getType() != result.getType()
            || cursor.getCount() + result.getCount() > result.getType().getMaxStack())) {
            return;
        }
        for (int cell = 0; cell < gridSize * gridSize; cell++) {
            if (grid[cell] != null) {
                grid[cell].setCount(grid[cell].getCount() - 1);
                if (grid[cell].isEmpty()) grid[cell] = null;
            }
        }
        if (cursor == null) cursor = result;
        else cursor.setCount(cursor.getCount() + result.getCount());
    }

    // ---------- 그리기 ----------
    /** 평소 화면 아래 핫바 */
    public void drawHotbar(HudRenderer hud, int screenWidth, int screenHeight) {
        float width = 9 * SLOT + 8 * GAP + 12;
        float x = (screenWidth - width) / 2;
        float y = screenHeight - SLOT - 22;
        hud.rect(x, y, width, SLOT + 12, PANEL_COLOR, 0.78f);
        for (int slot = 0; slot < Inventory.HOTBAR_SIZE; slot++) {
            float slotX = x + 6 + slot * (SLOT + GAP);
            drawSlot(hud, slotX, y + 6, inventory.get(slot), false);
            if (slot == inventory.getSelectedSlot()) {
                hud.outline(slotX - 3, y + 3, SLOT + 6, SLOT + 6, 3, ACCENT, 1.0f);
            }
        }
    }

    /** 인벤토리 창 (열려 있을 때만) */
    public void drawScreen(HudRenderer hud, int screenWidth, int screenHeight, double mouseX, double mouseY) {
        hud.rect(0, 0, screenWidth, screenHeight, 0x000000, 0.45f);
        float x = panelX(screenWidth);
        float y = panelY(screenHeight);
        hud.rect(x, y, panelWidth(), panelHeight(), PANEL_COLOR, 0.96f);
        hud.outline(x, y, panelWidth(), panelHeight(), 2, ACCENT, 0.6f);

        for (int cell = 0; cell < gridSize * gridSize; cell++) {
            float[] position = gridPosition(cell, screenWidth, screenHeight);
            drawSlot(hud, position[0], position[1], grid[cell], inside(position, mouseX, mouseY));
        }
        // 제작 화살표 (자체 모양: 세 칸짜리 막대 + 끝 삼각 계단)
        float arrowX = x + panelWidth() / 2 - 26;
        float arrowY = y + PANEL_PADDING + craftHeight() / 2;
        hud.rect(arrowX, arrowY - 3, 34, 6, ACCENT, 0.9f);
        for (int step = 0; step < 4; step++) {
            hud.rect(arrowX + 34 + step * 3, arrowY - 9 + step * 3, 3, 18 - step * 6, ACCENT, 0.9f);
        }
        float[] result = resultPosition(screenWidth, screenHeight);
        drawSlot(hud, result[0], result[1], Recipes.match(grid, gridSize), inside(result, mouseX, mouseY));
        hud.outline(result[0] - 3, result[1] - 3, SLOT + 6, SLOT + 6, 2, ACCENT, 0.7f);

        for (int slot = 0; slot < Inventory.SIZE; slot++) {
            float[] position = slotPosition(slot, screenWidth, screenHeight);
            drawSlot(hud, position[0], position[1], inventory.get(slot), inside(position, mouseX, mouseY));
            if (slot == inventory.getSelectedSlot()) {
                hud.outline(position[0] - 2, position[1] - 2, SLOT + 4, SLOT + 4, 2, ACCENT, 0.8f);
            }
        }
        if (cursor != null) {
            drawStack(hud, (float) mouseX - SLOT / 2, (float) mouseY - SLOT / 2, cursor);
        }
    }

    private void drawSlot(HudRenderer hud, float x, float y, ItemStack stack, boolean hover) {
        hud.rect(x, y, SLOT, SLOT, hover ? SLOT_HOVER : SLOT_COLOR, 0.95f);
        if (stack != null) drawStack(hud, x, y, stack);
    }

    private void drawStack(HudRenderer hud, float x, float y, ItemStack stack) {
        hud.icon(x + 6, y + 6, SLOT - 12, stack.getType().getIconTile(), 1.0f);
        if (stack.getCount() > 1) {
            hud.numberRightAligned(stack.getCount(), x + SLOT - 3, y + SLOT - 3, 2);
        }
    }
}
