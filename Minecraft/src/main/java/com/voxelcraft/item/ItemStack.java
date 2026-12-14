package com.voxelcraft.item;

/** [NEW] 한 칸에 든 아이템 묶음 (종류 + 개수). */
public final class ItemStack {
    private final ItemType type;
    private int count;

    public ItemStack(ItemType type, int count) {
        this.type = type;
        this.count = count;
    }

    public ItemType getType() { return type; }
    public int getCount() { return count; }
    public void setCount(int count) { this.count = count; }
    public boolean isEmpty() { return count <= 0; }

    public ItemStack copyWithCount(int newCount) {
        return new ItemStack(type, newCount);
    }
}
