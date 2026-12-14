package com.voxelcraft.item;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** [NEW] 플레이어 인벤토리 36칸 (0~8 = 핫바, 9~35 = 가방). 저장·불러오기도 맡는다. */
public final class Inventory {
    public static final int HOTBAR_SIZE = 9;
    public static final int SIZE = 36;

    private final ItemStack[] slots = new ItemStack[SIZE];
    private final ItemStack[] armor = new ItemStack[4];  // [NEW] 0 머리, 1 몸, 2 다리, 3 발
    private int selectedSlot;

    public ItemStack getArmor(int slot) { return armor[slot]; }

    public void setArmor(int slot, ItemStack stack) {
        armor[slot] = stack == null || stack.isEmpty() ? null : stack;
    }

    /** [NEW] 입은 갑옷 방어 점수 합 */
    public int getArmorPoints() {
        int points = 0;
        for (ItemStack piece : armor) if (piece != null) points += piece.getType().getArmorPoints();
        return points;
    }

    public ItemStack get(int slot) { return slots[slot]; }

    public void set(int slot, ItemStack stack) {
        slots[slot] = stack == null || stack.isEmpty() ? null : stack;
    }

    public int getSelectedSlot() { return selectedSlot; }

    public void setSelectedSlot(int slot) {
        selectedSlot = Math.floorMod(slot, HOTBAR_SIZE);
    }

    public ItemStack getSelected() { return slots[selectedSlot]; }

    /** 손에 든 곡괭이 등급 (곡괭이가 아니면 0) */
    public int getHeldPickaxeTier() {
        ItemStack held = getSelected();
        return held == null ? 0 : held.getType().getPickaxeTier();
    }

    /** 손에 든 아이템을 하나 쓴다 (블록 놓기) */
    public void consumeSelected() {
        ItemStack held = getSelected();
        if (held == null) return;
        held.setCount(held.getCount() - 1);
        if (held.isEmpty()) slots[selectedSlot] = null;
    }

    /** [NEW] 그 종류 하나를 꺼내 씀 (화살 등). 없으면 false */
    public boolean removeOne(ItemType type) {
        for (int i = 0; i < SIZE; i++) {
            if (slots[i] != null && slots[i].getType() == type) {
                slots[i].setCount(slots[i].getCount() - 1);
                if (slots[i].isEmpty()) slots[i] = null;
                return true;
            }
        }
        return false;
    }

    /** [NEW] 아이템을 넣는다: 같은 종류 칸부터 채우고 남으면 빈 칸(핫바 먼저). 못 넣은 개수를 돌려준다 */
    public int add(ItemType type, int count) {
        for (int i = 0; i < SIZE && count > 0; i++) {
            ItemStack stack = slots[i];
            if (stack != null && stack.getType() == type && stack.getCount() < type.getMaxStack()) {
                int moved = Math.min(count, type.getMaxStack() - stack.getCount());
                stack.setCount(stack.getCount() + moved);
                count -= moved;
            }
        }
        for (int i = 0; i < SIZE && count > 0; i++) {
            if (slots[i] == null) {
                int moved = Math.min(count, type.getMaxStack());
                slots[i] = new ItemStack(type, moved);
                count -= moved;
            }
        }
        return count;
    }

    public void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(file))) {
                output.writeInt(selectedSlot);
                for (ItemStack stack : slots) {
                    output.writeByte(stack == null ? 0 : stack.getType().getId());
                    output.writeByte(stack == null ? 0 : stack.getCount());
                }
                for (ItemStack piece : armor) output.writeByte(piece == null ? 0 : piece.getType().getId());  // [NEW] 갑옷 (뒤에 붙여 예전 파일도 읽힘)
            }
        } catch (IOException exception) {
            System.err.println("인벤토리 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    public void load(Path file) {
        if (!Files.exists(file)) return;
        try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
            setSelectedSlot(input.readInt());
            for (int i = 0; i < SIZE; i++) {
                ItemType type = ItemType.fromId(input.readByte());
                int count = input.readUnsignedByte();
                slots[i] = type == null || count == 0 ? null : new ItemStack(type, count);
            }
            for (int i = 0; i < armor.length && input.available() > 0; i++) {
                ItemType type = ItemType.fromId(input.readByte());
                armor[i] = type == null ? null : new ItemStack(type, 1);
            }
        } catch (IOException exception) {
            System.err.println("인벤토리 저장 데이터를 읽지 못해 빈 인벤토리로 시작합니다: " + exception.getMessage());
        }
    }
}
