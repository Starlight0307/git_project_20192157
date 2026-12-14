package com.voxelcraft.item;

import com.voxelcraft.world.BlockType;

/** [NEW] 인벤토리에 들어가는 아이템 종류. 블록 아이템은 놓을 블록을, 도구는 채굴 등급을 가진다. */
public enum ItemType {
    DIRT(1, "흙", BlockType.DIRT, 1, 0),
    GRASS_BLOCK(2, "잔디 블록", BlockType.GRASS_BLOCK, 0, 0),
    STONE(3, "돌", BlockType.STONE, 2, 0),
    COBBLESTONE(4, "조약돌", BlockType.COBBLESTONE, 3, 0),
    SAND(5, "모래", BlockType.SAND, 4, 0),
    OAK_LOG(6, "참나무 원목", BlockType.OAK_LOG, 5, 0),
    OAK_PLANKS(7, "참나무 판자", BlockType.OAK_PLANKS, 7, 0),
    OAK_LEAVES(8, "참나무 나뭇잎", BlockType.OAK_LEAVES, 8, 0),
    IRON_ORE(9, "철 광석", BlockType.IRON_ORE, 10, 0),
    TORCH(10, "횃불", BlockType.TORCH, 11, 0),
    CRAFTING_TABLE(11, "제작대", BlockType.CRAFTING_TABLE, 12, 0),
    GLASS(12, "유리", BlockType.GLASS, 14, 0),
    STICK(13, "막대기", null, 16, 0),
    COAL(14, "석탄", null, 17, 0),
    WOODEN_PICKAXE(15, "나무 곡괭이", null, 18, 1),
    STONE_PICKAXE(16, "돌 곡괭이", null, 19, 2),
    APPLE(17, "사과", null, 20, 0),
    MEAT(18, "솜털돼지 고기", null, 21, 0),       // [NEW]
    WOODEN_SWORD(19, "나무 칼", null, 22, 0),     // [NEW]
    STONE_SWORD(20, "돌 칼", null, 23, 0),        // [NEW]
    FURNACE(21, "화로", BlockType.FURNACE, 49, 0),
    CHEST(22, "상자", BlockType.CHEST, 53, 0),
    BED(23, "침대", BlockType.BED, 56, 0),
    IRON_INGOT(24, "철괴", null, 27, 0),
    COOKED_MEAT(25, "구운 솜털돼지 고기", null, 28, 0),
    IRON_PICKAXE(26, "철 곡괭이", null, 29, 3),
    IRON_SWORD(27, "철 칼", null, 30, 0),
    IRON_HELMET(28, "철 투구", null, 58, 0),
    IRON_CHESTPLATE(29, "철 흉갑", null, 59, 0),
    IRON_LEGGINGS(30, "철 다리 보호대", null, 60, 0),
    IRON_BOOTS(31, "철 장화", null, 61, 0),
    FLUFF(32, "솜털", null, 31, 0),
    CRAB_SHELL(33, "바위게 껍데기", null, 65, 0),
    RED_FLOWER(34, "빨간 꽃", BlockType.RED_FLOWER, 69, 0),
    YELLOW_FLOWER(35, "노란 꽃", BlockType.YELLOW_FLOWER, 70, 0),
    DOOR(36, "나무 문", BlockType.DOOR_LOWER, 71, 0),
    WOODEN_HOE(37, "나무 괭이", null, 74, 0),
    SEEDS(38, "밀 씨앗", BlockType.WHEAT_0, 75, 0),
    WHEAT(39, "밀", null, 76, 0),
    BREAD(40, "빵", null, 77, 0),
    LADDER(41, "사다리", BlockType.LADDER, 83, 0),
    STONE_SLAB(42, "돌 반 블록", BlockType.STONE_SLAB, 2, 0),
    PLANK_SLAB(43, "판자 반 블록", BlockType.PLANK_SLAB, 7, 0),
    STARSTEEL(44, "별철 조각", null, 85, 0),
    STARSTEEL_PICKAXE(45, "별철 곡괭이", null, 86, 4),
    STARSTEEL_SWORD(46, "별철 칼", null, 87, 0),
    BOW(47, "활", null, 88, 0),
    ARROW(48, "화살", null, 89, 0),
    CACTUS(49, "선인장", BlockType.CACTUS, 93, 0);

    private final byte id;
    private final String koreanName;
    private final BlockType block;
    private final int iconTile;
    private final int pickaxeTier;

    ItemType(int id, String koreanName, BlockType block, int iconTile, int pickaxeTier) {
        this.id = (byte) id;
        this.koreanName = koreanName;
        this.block = block;
        this.iconTile = iconTile;
        this.pickaxeTier = pickaxeTier;
    }

    public byte getId() { return id; }
    public String getKoreanName() { return koreanName; }
    /** 놓을 수 있는 블록, 놓을 수 없는 아이템(막대기·도구 등)이면 null */
    public BlockType getBlock() { return block; }
    /** 텍스처 아틀라스 타일 번호 (아이콘) */
    public int getIconTile() { return iconTile; }
    /** 곡괭이 등급: 0 = 곡괭이 아님, 1 = 나무, 2 = 돌 */
    public int getPickaxeTier() { return pickaxeTier; }
    /** [NEW] 먹으면 채워지는 배고픔 (음식이 아니면 0) */
    public int getFoodValue() {
        return switch (this) {
            case APPLE -> com.voxelcraft.Config.APPLE_FOOD;
            case MEAT -> com.voxelcraft.Config.MEAT_FOOD;
            case COOKED_MEAT -> com.voxelcraft.Config.COOKED_MEAT_FOOD;
            case BREAD -> 5;
            default -> 0;
        };
    }

    /** [NEW] 이걸 들고 몹을 때릴 때 피해 (맨손 1) */
    public int getAttackDamage() {
        return switch (this) {
            case WOODEN_SWORD -> 4;
            case STONE_SWORD -> 5;
            case IRON_SWORD -> 6;
            case STARSTEEL_SWORD -> 8;
            case STARSTEEL_PICKAXE -> 5;
            case IRON_PICKAXE -> 4;
            case STONE_PICKAXE -> 3;
            case WOODEN_PICKAXE -> 2;
            default -> 1;
        };
    }

    public boolean isTool() {
        return pickaxeTier > 0 || this == WOODEN_HOE || this == BOW || this == STARSTEEL_SWORD || this == WOODEN_SWORD || this == STONE_SWORD || this == IRON_SWORD || getArmorSlot() >= 0;
    }

    /** [NEW] 갑옷이면 입는 칸 (0 머리, 1 몸, 2 다리, 3 발), 아니면 -1 */
    public int getArmorSlot() {
        return switch (this) {
            case IRON_HELMET -> 0;
            case IRON_CHESTPLATE -> 1;
            case IRON_LEGGINGS -> 2;
            case IRON_BOOTS -> 3;
            default -> -1;
        };
    }

    /** [NEW] 방어 점수 (모두 입으면 15 → 피해 60% 줄임) */
    public int getArmorPoints() {
        return switch (this) {
            case IRON_HELMET, IRON_BOOTS -> 2;
            case IRON_CHESTPLATE -> 6;
            case IRON_LEGGINGS -> 5;
            default -> 0;
        };
    }

    /** 도구는 한 칸에 하나, 나머지는 64개까지 */
    public int getMaxStack() { return isTool() ? 1 : 64; }

    public static ItemType fromId(byte id) {
        for (ItemType type : values()) {
            if (type.id == id) return type;
        }
        return null;
    }

    /** [NEW] 블록을 부쉈을 때 얻는 아이템. 곡괭이 등급이 모자라면 null (아무것도 안 나옴) */
    public static ItemType dropOf(BlockType block, int pickaxeTier) {
        return switch (block) {
            case GRASS_BLOCK, DIRT -> DIRT;
            case STONE, COBBLESTONE -> pickaxeTier >= 1 ? COBBLESTONE : null;
            case COAL_ORE -> pickaxeTier >= 1 ? COAL : null;
            case IRON_ORE -> pickaxeTier >= 2 ? IRON_ORE : null;
            case STARSTEEL_ORE -> pickaxeTier >= 3 ? STARSTEEL : null;  // [NEW] 철 곡괭이 이상
            case SAND -> SAND;
            case OAK_LOG -> OAK_LOG;
            case OAK_PLANKS -> OAK_PLANKS;
            case CRAFTING_TABLE -> CRAFTING_TABLE;
            case FURNACE, FURNACE_LIT -> pickaxeTier >= 1 ? FURNACE : null;
            case CHEST -> CHEST;
            case BED -> BED;
            case RED_FLOWER -> RED_FLOWER;
            case YELLOW_FLOWER -> YELLOW_FLOWER;
            case DOOR_LOWER, DOOR_LOWER_OPEN -> DOOR;
            case FARMLAND -> DIRT;
            case LADDER -> LADDER;
            case CACTUS -> CACTUS;
            case SNOWY_GRASS -> DIRT;
            case STONE_SLAB -> pickaxeTier >= 1 ? STONE_SLAB : null;
            case PLANK_SLAB -> PLANK_SLAB;
            case WHEAT_3 -> WHEAT;                 // 다 자란 밀 (씨앗은 Player 가 따로 더 줌)
            case WHEAT_0, WHEAT_1, WHEAT_2 -> SEEDS;  // 위칸은 아래칸이 같이 부서지며 하나만 줌
            case TORCH -> TORCH;
            default -> null;  // 나뭇잎·유리·기반암·물·공기
        };
    }

    /** [NEW] 이 블록이 곡괭이로 캐야 하는 돌 종류인지 */
    public static boolean needsPickaxe(BlockType block) {
        return block == BlockType.STONE || block == BlockType.COBBLESTONE
            || block == BlockType.COAL_ORE || block == BlockType.IRON_ORE || block == BlockType.STARSTEEL_ORE
            || block == BlockType.FURNACE || block == BlockType.FURNACE_LIT || block == BlockType.STONE_SLAB;
    }
}
