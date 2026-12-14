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
    STONE_SWORD(20, "돌 칼", null, 23, 0);        // [NEW]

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
        return this == APPLE ? com.voxelcraft.Config.APPLE_FOOD : this == MEAT ? com.voxelcraft.Config.MEAT_FOOD : 0;
    }

    /** [NEW] 이걸 들고 몹을 때릴 때 피해 (맨손 1) */
    public int getAttackDamage() {
        return switch (this) {
            case WOODEN_SWORD -> 4;
            case STONE_SWORD -> 5;
            case STONE_PICKAXE -> 3;
            case WOODEN_PICKAXE -> 2;
            default -> 1;
        };
    }

    public boolean isTool() {
        return pickaxeTier > 0 || this == WOODEN_SWORD || this == STONE_SWORD;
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
            case SAND -> SAND;
            case OAK_LOG -> OAK_LOG;
            case OAK_PLANKS -> OAK_PLANKS;
            case CRAFTING_TABLE -> CRAFTING_TABLE;
            case TORCH -> TORCH;
            default -> null;  // 나뭇잎·유리·기반암·물·공기
        };
    }

    /** [NEW] 이 블록이 곡괭이로 캐야 하는 돌 종류인지 */
    public static boolean needsPickaxe(BlockType block) {
        return block == BlockType.STONE || block == BlockType.COBBLESTONE
            || block == BlockType.COAL_ORE || block == BlockType.IRON_ORE;
    }
}
