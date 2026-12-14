package com.voxelcraft.world;

import com.voxelcraft.Config;

/** [NEW] 하나의 청크는 16*256*16 원시 바이트 배열로 블록과 빛(햇빛·블록 빛)을 저장한다. */
public final class Chunk {
    public static final int VOLUME = Config.CHUNK_SIZE_X * Config.CHUNK_SIZE_Y * Config.CHUNK_SIZE_Z;

    private final int chunkX;
    private final int chunkZ;
    private final byte[] blocks = new byte[VOLUME];
    private final byte[] skyLight = new byte[VOLUME];    // [NEW] 0~15
    private final byte[] blockLight = new byte[VOLUME];  // [NEW] 0~15 (횃불 등)

    public Chunk(int chunkX, int chunkZ) {
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        generate();
    }

    /** [NEW] 지형 높이: 넓은 언덕 + 가끔 솟은 산 */
    public static int terrainHeight(int worldX, int worldZ) {
        float hills = Noise.fbm2(worldX * 0.006f, worldZ * 0.006f, 4);
        float mountains = Math.max(0, Noise.fbm2(worldX * 0.003f + 100, worldZ * 0.003f - 50, 3) - 0.1f);
        int height = (int) (Config.SEA_LEVEL + 4 + hills * 16 + mountains * mountains * 140);
        return Math.max(8, Math.min(Config.CHUNK_SIZE_Y - 20, height));
    }

    /** [NEW] 기온 -1(추움)~1(더움): 아주 큰 노이즈라 수백 칸에 걸쳐 사막·숲·설원이 바뀜. 높은 산은 더 추움 */
    public static float temperature(int worldX, int worldZ) {
        float t = Noise.fbm2(worldX * 0.0025f + 700, worldZ * 0.0025f - 300, 2) * 1.6f;
        int height = terrainHeight(worldX, worldZ);
        return t - Math.max(0, height - Config.SEA_LEVEL - 40) * 0.02f;
    }

    public static boolean isDesert(int worldX, int worldZ) { return temperature(worldX, worldZ) > 0.35f; }
    public static boolean isSnowy(int worldX, int worldZ) { return temperature(worldX, worldZ) < -0.35f; }

    private void generate() {
        for (int x = 0; x < Config.CHUNK_SIZE_X; x++) {
            for (int z = 0; z < Config.CHUNK_SIZE_Z; z++) {
                int worldX = chunkX * Config.CHUNK_SIZE_X + x;
                int worldZ = chunkZ * Config.CHUNK_SIZE_Z + z;
                int height = terrainHeight(worldX, worldZ);
                boolean beach = height <= Config.SEA_LEVEL + 1;
                boolean desert = isDesert(worldX, worldZ), snowy = !desert && isSnowy(worldX, worldZ);
                if (snowy) beach = false;  // 설원 바닷가는 모래 대신 눈
                for (int y = 0; y < Config.CHUNK_SIZE_Y; y++) {
                    BlockType type = BlockType.AIR;
                    if (y == 0 || (y < 4 && Noise.random01(worldX, y, worldZ) < 0.5f)) {
                        type = BlockType.BEDROCK;
                    } else if (y <= height - 4) {
                        type = BlockType.STONE;
                        float roll = Noise.random01(worldX, y, worldZ);
                        if (y < 110 && roll < 0.012f) type = BlockType.COAL_ORE;
                        else if (y < 64 && roll > 0.993f) type = BlockType.IRON_ORE;
                        else if (y < 16 && roll > 0.9885f && roll <= 0.993f && Noise.random01(worldX, y + 500, worldZ) < 0.25f) type = BlockType.STARSTEEL_ORE;  // [NEW] 깊은 곳 드물게
                    } else if (y < height) {
                        type = beach || desert ? BlockType.SAND : BlockType.DIRT;
                    } else if (y == height) {
                        type = beach || desert ? BlockType.SAND : snowy ? BlockType.SNOWY_GRASS : BlockType.GRASS_BLOCK;
                    } else if (y <= Config.SEA_LEVEL) {
                        type = snowy && y == Config.SEA_LEVEL ? BlockType.ICE : BlockType.WATER;  // [NEW] 설원 바다는 위가 얼음
                    }
                    // [NEW] 동굴: 3차원 노이즈가 0 근처인 얇은 띠를 비워 굴처럼 이어지게 (물 아래·지표 바로 밑은 막음)
                    if (type != BlockType.BEDROCK && type != BlockType.WATER && type != BlockType.AIR
                        && y > 4 && y < height - 3) {
                        float a = Noise.fbm3(worldX * 0.045f, y * 0.07f, worldZ * 0.045f, 2);
                        float b = Noise.fbm3(worldX * 0.045f + 40, y * 0.07f + 40, worldZ * 0.045f + 40, 2);
                        if (a * a + b * b < 0.004f) type = y <= 10 ? BlockType.LAVA : BlockType.AIR;  // [NEW] 깊은 굴은 용암으로 참
                    }
                    setBlock(x, y, z, type);
                }
            }
        }
        plantTrees();
        plantFlowers();
    }

    /** [NEW] 잔디 위 풀(군데군데 무리 지어)과 드문 꽃밭 */
    private void plantFlowers() {
        for (int x = 0; x < Config.CHUNK_SIZE_X; x++) {
            for (int z = 0; z < Config.CHUNK_SIZE_Z; z++) {
                int worldX = chunkX * Config.CHUNK_SIZE_X + x;
                int worldZ = chunkZ * Config.CHUNK_SIZE_Z + z;
                int ground = topSolid(x, z);
                if (ground >= 0 && ground + 4 < Config.CHUNK_SIZE_Y && getBlock(x, ground, z) == BlockType.SAND
                    && ground > Config.SEA_LEVEL + 1 && isDesert(worldX, worldZ) && Noise.random01(worldX, 903, worldZ) < 0.006f) {
                    // [NEW] 사막 선인장 1~3칸
                    int tall = 1 + (int) (Noise.random01(worldX, 904, worldZ) * 3);
                    for (int dy = 1; dy <= tall; dy++) setBlock(x, ground + dy, z, BlockType.CACTUS);
                    continue;
                }
                if (ground < 0 || ground + 1 >= Config.CHUNK_SIZE_Y || getBlock(x, ground, z) != BlockType.GRASS_BLOCK) continue;
                if (getBlock(x, ground + 1, z) != BlockType.AIR) continue;
                float meadow = Noise.fbm2(worldX * 0.03f + 90, worldZ * 0.03f + 90, 2);  // 풀이 많은 곳·적은 곳
                float roll = Noise.random01(worldX, 901, worldZ);
                if (roll < 0.012f + Math.max(0, meadow) * 0.02f) {
                    setBlock(x, ground + 1, z, Noise.random01(worldX, 902, worldZ) < 0.5f ? BlockType.RED_FLOWER : BlockType.YELLOW_FLOWER);
                } else if (roll < 0.08f + Math.max(0, meadow) * 0.35f) {
                    setBlock(x, ground + 1, z, BlockType.TALL_GRASS);
                }
            }
        }
    }

    /**
     * [NEW] 잔디 위에 나무를 심는다. 같은 좌표면 늘 같은 자리에 생기도록 좌표 해시로 정하고,
     * 잎이 옆 청크로 넘어가지 않게 청크 가장자리 2칸 안쪽에만 심는다.
     */
    private void plantTrees() {
        for (int x = 2; x < Config.CHUNK_SIZE_X - 2; x++) {
            for (int z = 2; z < Config.CHUNK_SIZE_Z - 2; z++) {
                int worldX = chunkX * Config.CHUNK_SIZE_X + x;
                int worldZ = chunkZ * Config.CHUNK_SIZE_Z + z;
                // 숲은 노이즈로 모여 있게: 숲 지수가 높은 곳일수록 나무가 많음
                float forest = Noise.fbm2(worldX * 0.01f + 300, worldZ * 0.01f + 300, 2);
                float chance = 0.004f + Math.max(0, forest) * 0.05f;
                if (Noise.random01(worldX, 777, worldZ) > chance) continue;
                int ground = topSolid(x, z);
                BlockType groundType = ground < 0 ? BlockType.AIR : getBlock(x, ground, z);
                if ((groundType != BlockType.GRASS_BLOCK && groundType != BlockType.SNOWY_GRASS) || ground + 9 >= Config.CHUNK_SIZE_Y) continue;
                if (hasLogNearby(x, ground + 1, z)) continue;  // 나무끼리 붙지 않게
                int trunk = 4 + (int) (Noise.random01(worldX, 778, worldZ) * 3);
                setBlock(x, ground, z, BlockType.DIRT);
                for (int y = 1; y <= trunk; y++) setBlock(x, ground + y, z, BlockType.OAK_LOG);
                int top = ground + trunk;
                for (int dy = -2; dy <= 1; dy++) {
                    int radius = dy >= 0 ? 1 : 2;
                    for (int dx = -radius; dx <= radius; dx++) {
                        for (int dz = -radius; dz <= radius; dz++) {
                            boolean corner = Math.abs(dx) == radius && Math.abs(dz) == radius;
                            // 모서리는 반쯤만 채워 둥글게
                            if (corner && Noise.random01(worldX + dx, top + dy, worldZ + dz) < 0.6f) continue;
                            if (getBlock(x + dx, top + dy, z + dz) != BlockType.AIR) continue;
                            setBlock(x + dx, top + dy, z + dz, BlockType.OAK_LEAVES);
                        }
                    }
                }
                setBlock(x, top + 2, z, BlockType.OAK_LEAVES);
            }
        }
    }

    private int topSolid(int x, int z) {
        for (int y = Config.CHUNK_SIZE_Y - 1; y >= 0; y--) {
            BlockType type = getBlock(x, y, z);
            if (type != BlockType.AIR && type != BlockType.OAK_LEAVES) return type == BlockType.WATER ? -1 : y;
        }
        return -1;
    }

    private boolean hasLogNearby(int x, int y, int z) {
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (getBlock(x + dx, y, z + dz) == BlockType.OAK_LOG) return true;
            }
        }
        return false;
    }

    public byte[] getBlocks() {
        return blocks;
    }

    public byte[] getSkyLight() {
        return skyLight;
    }

    public byte[] getBlockLight() {
        return blockLight;
    }

    public int getChunkX() {
        return chunkX;
    }

    public int getChunkZ() {
        return chunkZ;
    }

    public static int index(int x, int y, int z) {
        return x + z * Config.CHUNK_SIZE_X + y * Config.CHUNK_SIZE_X * Config.CHUNK_SIZE_Z;
    }

    public int getIndex(int x, int y, int z) {
        return index(x, y, z);
    }

    public BlockType getBlock(int x, int y, int z) {
        if (x < 0 || x >= Config.CHUNK_SIZE_X
            || z < 0 || z >= Config.CHUNK_SIZE_Z
            || y < 0 || y >= Config.CHUNK_SIZE_Y) {
            return BlockType.AIR;
        }
        return BlockType.fromId(blocks[index(x, y, z)]);
    }

    public void setBlock(int x, int y, int z, BlockType type) {
        if (x >= 0 && x < Config.CHUNK_SIZE_X
            && z >= 0 && z < Config.CHUNK_SIZE_Z
            && y >= 0 && y < Config.CHUNK_SIZE_Y) {
            blocks[index(x, y, z)] = type.getId();
        }
    }
}
