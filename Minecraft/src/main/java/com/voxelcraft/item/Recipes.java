package com.voxelcraft.item;

import java.util.List;
import java.util.Map;

/** [NEW] 모양 제작법. 제작 칸(2×2 또는 3×3)에서 빈 줄·칸을 잘라낸 모양이 같으면 결과를 만든다. */
public final class Recipes {
    private Recipes() {}

    private record Recipe(String[] shape, Map<Character, ItemType> keys, ItemType result, int count) {}

    private static final List<Recipe> ALL = List.of(
        new Recipe(new String[] {"L"}, Map.of('L', ItemType.OAK_LOG), ItemType.OAK_PLANKS, 4),
        new Recipe(new String[] {"P", "P"}, Map.of('P', ItemType.OAK_PLANKS), ItemType.STICK, 4),
        new Recipe(new String[] {"PP", "PP"}, Map.of('P', ItemType.OAK_PLANKS), ItemType.CRAFTING_TABLE, 1),
        new Recipe(new String[] {"C", "S"}, Map.of('C', ItemType.COAL, 'S', ItemType.STICK), ItemType.TORCH, 4),
        new Recipe(new String[] {"PPP", " S ", " S "},
            Map.of('P', ItemType.OAK_PLANKS, 'S', ItemType.STICK), ItemType.WOODEN_PICKAXE, 1),
        new Recipe(new String[] {"CCC", " S ", " S "},
            Map.of('C', ItemType.COBBLESTONE, 'S', ItemType.STICK), ItemType.STONE_PICKAXE, 1),
        // [NEW] 칼: 재료 두 개 위, 막대기 하나 아래
        new Recipe(new String[] {"P", "P", "S"}, Map.of('P', ItemType.OAK_PLANKS, 'S', ItemType.STICK), ItemType.WOODEN_SWORD, 1),
        new Recipe(new String[] {"C", "C", "S"}, Map.of('C', ItemType.COBBLESTONE, 'S', ItemType.STICK), ItemType.STONE_SWORD, 1),
        // [NEW] 화로·상자·침대 (침대 매트리스는 솜털돼지 솜털)
        new Recipe(new String[] {"CCC", "C C", "CCC"}, Map.of('C', ItemType.COBBLESTONE), ItemType.FURNACE, 1),
        new Recipe(new String[] {"PPP", "P P", "PPP"}, Map.of('P', ItemType.OAK_PLANKS), ItemType.CHEST, 1),
        new Recipe(new String[] {"FFF", "PPP"}, Map.of('F', ItemType.FLUFF, 'P', ItemType.OAK_PLANKS), ItemType.BED, 1),
        // [NEW] 철 도구와 갑옷
        new Recipe(new String[] {"III", " S ", " S "}, Map.of('I', ItemType.IRON_INGOT, 'S', ItemType.STICK), ItemType.IRON_PICKAXE, 1),
        new Recipe(new String[] {"I", "I", "S"}, Map.of('I', ItemType.IRON_INGOT, 'S', ItemType.STICK), ItemType.IRON_SWORD, 1),
        new Recipe(new String[] {"III", "I I"}, Map.of('I', ItemType.IRON_INGOT), ItemType.IRON_HELMET, 1),
        new Recipe(new String[] {"I I", "III", "III"}, Map.of('I', ItemType.IRON_INGOT), ItemType.IRON_CHESTPLATE, 1),
        new Recipe(new String[] {"III", "I I", "I I"}, Map.of('I', ItemType.IRON_INGOT), ItemType.IRON_LEGGINGS, 1),
        new Recipe(new String[] {"I I", "I I"}, Map.of('I', ItemType.IRON_INGOT), ItemType.IRON_BOOTS, 1),
        new Recipe(new String[] {"PP", "PP", "PP"}, Map.of('P', ItemType.OAK_PLANKS), ItemType.DOOR, 3),
        // [NEW] 농사
        new Recipe(new String[] {"PP", " S", " S"}, Map.of('P', ItemType.OAK_PLANKS, 'S', ItemType.STICK), ItemType.WOODEN_HOE, 1),
        new Recipe(new String[] {"WWW"}, Map.of('W', ItemType.WHEAT), ItemType.BREAD, 1),
        new Recipe(new String[] {"S S", "SSS", "S S"}, Map.of('S', ItemType.STICK), ItemType.LADDER, 3),
        new Recipe(new String[] {"SSS"}, Map.of('S', ItemType.STONE), ItemType.STONE_SLAB, 6),
        new Recipe(new String[] {"PPP"}, Map.of('P', ItemType.OAK_PLANKS), ItemType.PLANK_SLAB, 6),
        // [NEW] 별철 도구
        new Recipe(new String[] {"GGG", " S ", " S "}, Map.of('G', ItemType.STARSTEEL, 'S', ItemType.STICK), ItemType.STARSTEEL_PICKAXE, 1),
        new Recipe(new String[] {"G", "G", "S"}, Map.of('G', ItemType.STARSTEEL, 'S', ItemType.STICK), ItemType.STARSTEEL_SWORD, 1),
        // [NEW] 활(시위는 솜털을 꼰 실)·화살(조약돌 촉 + 막대 + 솜털 깃)
        new Recipe(new String[] {" SF", "S F", " SF"}, Map.of('S', ItemType.STICK, 'F', ItemType.FLUFF), ItemType.BOW, 1),
        new Recipe(new String[] {"C", "S", "F"}, Map.of('C', ItemType.COBBLESTONE, 'S', ItemType.STICK, 'F', ItemType.FLUFF), ItemType.ARROW, 4)
    );

    /** 제작 칸(size×size, 왼쪽 위부터 줄 순서)에 맞는 결과. 없으면 null */
    public static ItemStack match(ItemStack[] grid, int size) {
        // 아이템이 있는 칸만 감싸는 가장 작은 상자
        int minRow = size, maxRow = -1, minCol = size, maxCol = -1;
        for (int row = 0; row < size; row++) {
            for (int col = 0; col < size; col++) {
                if (grid[row * size + col] != null) {
                    minRow = Math.min(minRow, row);
                    maxRow = Math.max(maxRow, row);
                    minCol = Math.min(minCol, col);
                    maxCol = Math.max(maxCol, col);
                }
            }
        }
        if (maxRow < 0) return null;
        int height = maxRow - minRow + 1;
        int width = maxCol - minCol + 1;
        for (Recipe recipe : ALL) {
            if (recipe.shape().length != height || recipe.shape()[0].length() != width) continue;
            boolean same = true;
            for (int row = 0; row < height && same; row++) {
                for (int col = 0; col < width && same; col++) {
                    char key = recipe.shape()[row].charAt(col);
                    ItemStack cell = grid[(minRow + row) * size + minCol + col];
                    ItemType want = key == ' ' ? null : recipe.keys().get(key);
                    ItemType have = cell == null ? null : cell.getType();
                    same = want == have;
                }
            }
            if (same) return new ItemStack(recipe.result(), recipe.count());
        }
        return null;
    }

    /** [NEW] 간단한 자체 확인: java -cp ... com.voxelcraft.item.Recipes 로 실행 */
    public static void main(String[] arguments) {
        ItemStack[] grid = new ItemStack[9];
        grid[4] = new ItemStack(ItemType.OAK_LOG, 1);
        check(match(grid, 3), ItemType.OAK_PLANKS, 4, "원목 한 개는 어느 칸이든 판자 4개");
        ItemStack[] pick = new ItemStack[9];
        for (int i = 0; i < 3; i++) pick[i] = new ItemStack(ItemType.COBBLESTONE, 1);
        pick[4] = new ItemStack(ItemType.STICK, 1);
        pick[7] = new ItemStack(ItemType.STICK, 1);
        check(match(pick, 3), ItemType.STONE_PICKAXE, 1, "돌 곡괭이");
        ItemStack[] small = new ItemStack[4];
        small[1] = new ItemStack(ItemType.OAK_PLANKS, 1);
        small[3] = new ItemStack(ItemType.OAK_PLANKS, 1);
        check(match(small, 2), ItemType.STICK, 4, "2×2 오른쪽 세로 두 칸 판자 → 막대기");
        small[0] = new ItemStack(ItemType.OAK_PLANKS, 1);
        if (match(small, 2) != null) throw new AssertionError("판자 3개는 제작법 없음");
        ItemStack[] sword = new ItemStack[9];
        sword[1] = new ItemStack(ItemType.COBBLESTONE, 1);
        sword[4] = new ItemStack(ItemType.COBBLESTONE, 1);
        sword[7] = new ItemStack(ItemType.STICK, 1);
        check(match(sword, 3), ItemType.STONE_SWORD, 1, "돌 칼");
        ItemStack[] furnace = new ItemStack[9];
        for (int i = 0; i < 9; i++) if (i != 4) furnace[i] = new ItemStack(ItemType.COBBLESTONE, 1);
        check(match(furnace, 3), ItemType.FURNACE, 1, "화로");
        ItemStack[] boots = new ItemStack[9];
        boots[3] = new ItemStack(ItemType.IRON_INGOT, 1);
        boots[5] = new ItemStack(ItemType.IRON_INGOT, 1);
        boots[6] = new ItemStack(ItemType.IRON_INGOT, 1);
        boots[8] = new ItemStack(ItemType.IRON_INGOT, 1);
        check(match(boots, 3), ItemType.IRON_BOOTS, 1, "철 장화 (아래 두 줄)");
        System.out.println("Recipes self-test OK");
    }

    private static void check(ItemStack result, ItemType type, int count, String message) {
        if (result == null || result.getType() != type || result.getCount() != count) {
            throw new AssertionError(message);
        }
    }
}
