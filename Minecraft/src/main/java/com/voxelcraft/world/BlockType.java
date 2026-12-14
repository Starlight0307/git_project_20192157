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
    GLASS(15, true, "유리", 0),
    FURNACE(16, false, "화로", 0),          // [NEW]
    FURNACE_LIT(17, false, "화로", 13),     // [NEW] 불이 붙은 화로 (빛남)
    CHEST(18, false, "상자", 0),            // [NEW]
    BED(19, false, "침대", 0),              // [NEW]
    LAVA(20, true, "용암", 15),             // [NEW] 깊은 동굴의 용암 (닿으면 뜨거움)
    TALL_GRASS(21, true, "풀", 0),          // [NEW] 땅 위 장식: X자 그림, 지나갈 수 있음
    RED_FLOWER(22, true, "빨간 꽃", 0),
    YELLOW_FLOWER(23, true, "노란 꽃", 0),
    DOOR_LOWER(24, true, "나무 문", 0),        // [NEW] 문 아래칸 (닫힘)
    DOOR_UPPER(25, true, "나무 문", 0),        // [NEW] 문 위칸 (닫힘)
    DOOR_LOWER_OPEN(26, true, "나무 문", 0),   // [NEW] 열림
    DOOR_UPPER_OPEN(27, true, "나무 문", 0),
    FARMLAND(28, false, "밭", 0),           // [NEW] 괭이로 일군 흙
    WHEAT_0(29, true, "밀 싹", 0),          // [NEW] 밀 4단계
    WHEAT_1(30, true, "밀", 0),
    WHEAT_2(31, true, "밀", 0),
    WHEAT_3(32, true, "다 자란 밀", 0),
    LADDER(33, true, "사다리", 0),           // [NEW] 벽에 붙는 얇은 사다리 (지나가며 오름)
    STONE_SLAB(34, true, "돌 반 블록", 0),    // [NEW] 아래 절반만 찬 블록
    PLANK_SLAB(35, true, "판자 반 블록", 0),
    STARSTEEL_ORE(36, false, "별철 광석", 3),  // [NEW] 깊은 곳의 반짝이는 광석 (희미하게 빛남)
    CACTUS(37, false, "선인장", 0),            // [NEW] 사막: 닿으면 따끔
    SNOWY_GRASS(38, false, "눈 덮인 잔디", 0), // [NEW] 설원 땅
    ICE(39, true, "얼음", 0);                  // [NEW] 설원의 언 바다

    /** 그리는 방식: 꽉 찬 블록 / 구멍 뚫린 블록(잎·유리, 알파 잘라냄) / 반투명(물) / 얇은 막대(횃불) */
    public enum Layer { SOLID, CUTOUT, TRANSLUCENT, TORCH, PLANT, DOOR, SLAB }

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
        return this != AIR && this != WATER && this != TORCH && this != LAVA && !isPlant()
            && this != DOOR_LOWER_OPEN && this != DOOR_UPPER_OPEN && this != LADDER;  // 열린 문·사다리는 지나감
    }

    /** [NEW] 빛을 완전히 막고 옆면을 가리는 꽉 찬 블록 */
    public boolean isOpaque() {
        return isSolid() && !transparent;
    }

    /** [NEW] 빛이 지날 때 더 줄어드는 양 (잎·물은 빛을 조금 먹음) */
    public int getLightCost() {
        return this == OAK_LEAVES || this == WATER ? 2 : 1;  // 용암은 빛을 내므로 1
    }

    /** [NEW] 스스로 내는 빛 (0~15) */
    public int getLightEmission() {
        return lightEmission;
    }

    /** [NEW] 풀·꽃 (X자로 그림, 지나감, 바로 부서짐) */
    public boolean isPlant() {
        return this == TALL_GRASS || this == RED_FLOWER || this == YELLOW_FLOWER || isCrop();
    }

    /** [NEW] 반 블록 (높이 0.5) */
    public boolean isSlab() {
        return this == STONE_SLAB || this == PLANK_SLAB;
    }

    /** [NEW] 밭에서 자라는 작물 */
    public boolean isCrop() {
        return this == WHEAT_0 || this == WHEAT_1 || this == WHEAT_2 || this == WHEAT_3;
    }

    /** [NEW] 문(네 가지 상태 중 하나) */
    public boolean isDoor() {
        return this == DOOR_LOWER || this == DOOR_UPPER || this == DOOR_LOWER_OPEN || this == DOOR_UPPER_OPEN;
    }

    /** [NEW] 블록을 놓을 때 덮어써도 되는 칸 */
    public boolean isReplaceable() {
        return this == AIR || this == WATER || this == TALL_GRASS;
    }

    public Layer getLayer() {
        return switch (this) {
            case OAK_LEAVES, GLASS, ICE -> Layer.CUTOUT;
            case WATER -> Layer.TRANSLUCENT;
            case TORCH -> Layer.TORCH;
            case TALL_GRASS, RED_FLOWER, YELLOW_FLOWER, WHEAT_0, WHEAT_1, WHEAT_2, WHEAT_3 -> Layer.PLANT;
            case DOOR_LOWER, DOOR_UPPER, DOOR_LOWER_OPEN, DOOR_UPPER_OPEN, LADDER -> Layer.DOOR;
            case STONE_SLAB, PLANK_SLAB -> Layer.SLAB;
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
