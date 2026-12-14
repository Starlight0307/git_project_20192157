package com.voxelcraft.ui;

import com.voxelcraft.item.Inventory;
import com.voxelcraft.item.ItemStack;
import com.voxelcraft.item.Recipes;
import com.voxelcraft.item.Smelting;
import com.voxelcraft.world.BlockEntities;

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
    // [NEW] 창 종류: 제작(인벤토리·제작대) / 화로 / 상자
    private enum Mode { CRAFT, FURNACE, CHEST }
    private Mode mode = Mode.CRAFT;
    private BlockEntities.Furnace furnace;
    private BlockEntities.Chest chest;

    public InventoryScreen(Inventory inventory) {
        this.inventory = inventory;
    }

    public boolean isOpen() { return open; }

    public void open(int craftingSize) {
        gridSize = craftingSize;
        mode = Mode.CRAFT;
        open = true;
    }

    public void openFurnace(BlockEntities.Furnace furnace) {
        this.furnace = furnace;
        mode = Mode.FURNACE;
        open = true;
    }

    public void openChest(BlockEntities.Chest chest) {
        this.chest = chest;
        mode = Mode.CHEST;
        open = true;
    }

    /** 닫을 때 제작 칸과 마우스에 든 아이템은 인벤토리로 돌려놓는다 */
    public void close() {
        furnace = null;
        chest = null;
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

    // [NEW] 갑옷 4칸 (인벤토리 창 왼쪽 2×2), 화로 3칸, 상자 27칸
    private float[] armorPosition(int slot, int screenWidth, int screenHeight) {
        float left = panelX(screenWidth) + PANEL_PADDING;
        float top = panelY(screenHeight) + PANEL_PADDING + (craftHeight() - (2 * SLOT + GAP)) / 2;
        return new float[] {left + (slot % 2) * (SLOT + GAP), top + (slot / 2) * (SLOT + GAP)};
    }

    private float[] furnacePosition(int which, int screenWidth, int screenHeight) {
        float center = panelX(screenWidth) + panelWidth() / 2;
        float top = panelY(screenHeight) + PANEL_PADDING;
        return switch (which) {
            case 0 -> new float[] {center - 90, top};                                  // 구울 것
            case 1 -> new float[] {center - 90, top + 2 * (SLOT + GAP)};               // 연료
            default -> new float[] {center + 50, top + SLOT + GAP};                     // 결과
        };
    }

    private float[] chestPosition(int slot, int screenWidth, int screenHeight) {
        float left = panelX(screenWidth) + PANEL_PADDING;
        float top = panelY(screenHeight) + PANEL_PADDING;
        return new float[] {left + (slot % 9) * (SLOT + GAP), top + (slot / 9) * (SLOT + GAP)};
    }

    private static boolean inside(float[] position, double mouseX, double mouseY) {
        return mouseX >= position[0] && mouseX < position[0] + SLOT && mouseY >= position[1] && mouseY < position[1] + SLOT;
    }

    // ---------- 클릭 ----------
    /** [NEW] 왼쪽 클릭 = 집기·내려놓기·바꾸기·합치기, 오른쪽 클릭 = 절반 집기·하나만 놓기 */
    public void click(double mouseX, double mouseY, boolean rightButton, int screenWidth, int screenHeight) {
        if (mode == Mode.FURNACE) {
            if (inside(furnacePosition(0, screenWidth, screenHeight), mouseX, mouseY)) { furnace.input = clickSlot(furnace.input, rightButton); return; }
            if (inside(furnacePosition(1, screenWidth, screenHeight), mouseX, mouseY)) { furnace.fuel = clickSlot(furnace.fuel, rightButton); return; }
            if (inside(furnacePosition(2, screenWidth, screenHeight), mouseX, mouseY)) { furnace.output = takeOnly(furnace.output); return; }
        } else if (mode == Mode.CHEST) {
            for (int slot = 0; slot < BlockEntities.CHEST_SIZE; slot++) {
                if (inside(chestPosition(slot, screenWidth, screenHeight), mouseX, mouseY)) {
                    chest.slots[slot] = clickSlot(chest.slots[slot], rightButton);
                    return;
                }
            }
        } else {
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
            if (gridSize == 2) {
                for (int slot = 0; slot < 4; slot++) {
                    if (!inside(armorPosition(slot, screenWidth, screenHeight), mouseX, mouseY)) continue;
                    // 갑옷 칸에는 맞는 갑옷만
                    if (cursor == null || cursor.getType().getArmorSlot() == slot) {
                        ItemStack old = inventory.getArmor(slot);
                        inventory.setArmor(slot, cursor);
                        cursor = old;
                    }
                    return;
                }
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

    /** [NEW] 꺼내기만 되는 칸 (화로 결과) */
    private ItemStack takeOnly(ItemStack slot) {
        if (slot == null) return null;
        if (cursor == null) {
            cursor = slot;
            return null;
        }
        if (cursor.getType() == slot.getType()) {
            int moved = Math.min(slot.getCount(), cursor.getType().getMaxStack() - cursor.getCount());
            cursor.setCount(cursor.getCount() + moved);
            slot.setCount(slot.getCount() - moved);
        }
        return slot.isEmpty() ? null : slot;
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

        if (mode == Mode.CHEST) {
            for (int slot = 0; slot < BlockEntities.CHEST_SIZE; slot++) {
                float[] position = chestPosition(slot, screenWidth, screenHeight);
                drawSlot(hud, position[0], position[1], chest.slots[slot], inside(position, mouseX, mouseY));
            }
        } else if (mode == Mode.FURNACE) {
            drawFurnace(hud, x, y, screenWidth, screenHeight, mouseX, mouseY);
        } else {
            drawCrafting(hud, x, y, screenWidth, screenHeight, mouseX, mouseY);
        }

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

    private void drawArrow(HudRenderer hud, float arrowX, float arrowY, float progress) {
        // 제작 화살표 (자체 모양: 세 칸짜리 막대 + 끝 삼각 계단). progress 만큼 밝게 채움
        hud.rect(arrowX, arrowY - 3, 34, 6, 0x2A3242, 0.9f);
        hud.rect(arrowX, arrowY - 3, 34 * Math.min(1, progress), 6, ACCENT, 0.9f);
        for (int step = 0; step < 4; step++) {
            hud.rect(arrowX + 34 + step * 3, arrowY - 9 + step * 3, 3, 18 - step * 6, progress >= 1 ? ACCENT : 0x2A3242, 0.9f);
        }
    }

    private void drawCrafting(HudRenderer hud, float x, float y, int screenWidth, int screenHeight, double mouseX, double mouseY) {
        for (int cell = 0; cell < gridSize * gridSize; cell++) {
            float[] position = gridPosition(cell, screenWidth, screenHeight);
            drawSlot(hud, position[0], position[1], grid[cell], inside(position, mouseX, mouseY));
        }
        drawArrow(hud, x + panelWidth() / 2 - 26, y + PANEL_PADDING + craftHeight() / 2, 1);
        float[] result = resultPosition(screenWidth, screenHeight);
        drawSlot(hud, result[0], result[1], Recipes.match(grid, gridSize), inside(result, mouseX, mouseY));
        hud.outline(result[0] - 3, result[1] - 3, SLOT + 6, SLOT + 6, 2, ACCENT, 0.7f);
        if (gridSize == 2) {
            // [NEW] 갑옷 칸: 비어 있으면 갑옷 그림을 흐리게
            int[] hints = {58, 59, 60, 61};
            for (int slot = 0; slot < 4; slot++) {
                float[] position = armorPosition(slot, screenWidth, screenHeight);
                drawSlot(hud, position[0], position[1], inventory.getArmor(slot), inside(position, mouseX, mouseY));
                if (inventory.getArmor(slot) == null) hud.icon(position[0] + 8, position[1] + 8, SLOT - 16, hints[slot], 0.25f);
            }
        }
    }

    private void drawFurnace(HudRenderer hud, float x, float y, int screenWidth, int screenHeight, double mouseX, double mouseY) {
        float[][] p = new float[3][];
        ItemStack[] stacks = {furnace.input, furnace.fuel, furnace.output};
        for (int i = 0; i < 3; i++) {
            p[i] = furnacePosition(i, screenWidth, screenHeight);
            drawSlot(hud, p[i][0], p[i][1], stacks[i], inside(p[i], mouseX, mouseY));
        }
        // 불꽃: 남은 연료만큼 높이 (구울 것과 연료 칸 사이)
        float flame = furnace.burnTotal > 0 ? furnace.burnLeft / furnace.burnTotal : 0;
        float fx = p[0][0] + SLOT / 2 - 7, fy = p[0][1] + SLOT + GAP + 4, fh = SLOT - 8;
        hud.rect(fx, fy, 14, fh, 0x2A3242, 0.9f);
        hud.rect(fx, fy + fh * (1 - flame), 14, fh * flame, 0xF59A2E, 0.95f);
        hud.rect(fx + 4, fy + fh * (1 - flame), 6, fh * flame * 0.6f, 0xFFE27A, 0.95f);
        drawArrow(hud, p[0][0] + SLOT + 40, p[2][1] + SLOT / 2, furnace.cookSeconds / Smelting.COOK_SECONDS);
        hud.outline(p[2][0] - 3, p[2][1] - 3, SLOT + 6, SLOT + 6, 2, ACCENT, 0.7f);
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
