package com.voxelcraft.world;

/** [NEW] 블록 종류와 기본 규칙(통과·빛·그리는 방식)을 미리 정해 둔다. */
public enum BlockType {
    AIR(0, true, "공기", 0),
    BEDROCK(1, false, "기반암", 0),
    STONE(2, false, "돌", 0),
    COBBLESTONE(3, false, "조약돌", 0),
    DIRT(4, false, "흙", 0),
    GRASS_BLOCK(5, false, "잔디 블록", 0),
    SAND(6, false, "모래", 0),
    OAK_LOG(7, false, "참나무 원목", 0),
    OAK_PLANKS(8, false, "참나무 판자", 0),
    OAK_LEAVES(9, true, "참나무 나뭇잎", 0),
    COAL_ORE(10, false, "석탄 광석", 0),
    IRON_ORE(11, false, "철 광석", 0),
    TORCH(12, true, "횃불", 14),
    CRAFTING_TABLE(13, false, "제작대", 0),
    WATER(14, true, "물", 0),
    GLASS(15, true, "유리", 0);

    /** 그리는 방식: 꽉 찬 블록 / 구멍 뚫린 블록(잎·유리, 알파 잘라냄) / 반투명(물) / 얇은 막대(횃불) */
    public enum Layer { SOLID, CUTOUT, TRANSLUCENT, TORCH }

    private static final BlockType[] BY_ID = new BlockType[256];
    static {
        for (BlockType type : values()) BY_ID[type.id & 255] = type;
    }

    private final byte id;
    private final boolean transparent;
    private final String koreanName;
    private final int lightEmission;

    BlockType(int id, boolean transparent, String koreanName, int lightEmission) {
        this.id = (byte) id;
        this.transparent = transparent;
        this.koreanName = koreanName;
        this.lightEmission = lightEmission;
    }

    public byte getId() {
        return id;
    }

    public boolean isTransparent() {
        return transparent;
    }

    public boolean isSolid() {
        return this != AIR && this != WATER && this != TORCH;
    }

    /** [NEW] 빛을 완전히 막고 옆면을 가리는 꽉 찬 블록 */
    public boolean isOpaque() {
        return isSolid() && !transparent;
    }

    /** [NEW] 빛이 지날 때 더 줄어드는 양 (잎·물은 빛을 조금 먹음) */
    public int getLightCost() {
        return this == OAK_LEAVES || this == WATER ? 2 : 1;
    }

    /** [NEW] 스스로 내는 빛 (0~15) */
    public int getLightEmission() {
        return lightEmission;
    }

    public Layer getLayer() {
        return switch (this) {
            case OAK_LEAVES, GLASS -> Layer.CUTOUT;
            case WATER -> Layer.TRANSLUCENT;
            case TORCH -> Layer.TORCH;
            default -> Layer.SOLID;
        };
    }

    public String getKoreanName() {
        return koreanName;
    }

    public static BlockType fromId(byte id) {
        BlockType type = BY_ID[id & 255];
        return type == null ? AIR : type;
    }
}
