package com.voxelcraft.item;

/** [NEW] 화로 규칙: 무엇이 무엇으로 구워지는지, 무엇이 몇 초 타는지 */
public final class Smelting {
    private Smelting() {}

    public static final float COOK_SECONDS = 8f;  // 한 개 굽는 시간

    /** 구운 결과 (못 구우면 null) */
    public static ItemType resultOf(ItemType input) {
        return switch (input) {
            case IRON_ORE -> ItemType.IRON_INGOT;
            case MEAT -> ItemType.COOKED_MEAT;
            case SAND -> ItemType.GLASS;
            case COBBLESTONE -> ItemType.STONE;
            case OAK_LOG -> ItemType.COAL;  // 숯
            case CRAB_SHELL -> ItemType.IRON_INGOT;  // [NEW] 바위를 먹고 사는 게의 껍데기에는 철이 들어 있음
            default -> null;
        };
    }

    /** 연료로 타는 시간(초), 연료가 아니면 0 */
    public static float fuelSeconds(ItemType fuel) {
        return switch (fuel) {
            case COAL -> 64f;          // 8개 굽기
            case OAK_LOG, OAK_PLANKS, CRAFTING_TABLE, CHEST -> 12f;
            case STICK -> 4f;
            default -> 0f;
        };
    }

    /** 자체 확인 */
    public static void main(String[] arguments) {
        if (resultOf(ItemType.IRON_ORE) != ItemType.IRON_INGOT) throw new AssertionError("철광석 → 철괴");
        if (fuelSeconds(ItemType.COAL) != 8 * COOK_SECONDS) throw new AssertionError("석탄 하나로 8개");
        if (resultOf(ItemType.STICK) != null || fuelSeconds(ItemType.IRON_INGOT) != 0) throw new AssertionError("아닌 것");
        System.out.println("Smelting self-test OK");
    }
}
