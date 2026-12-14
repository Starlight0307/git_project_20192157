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

    private void generate() {
        for (int x = 0; x < Config.CHUNK_SIZE_X; x++) {
            for (int z = 0; z < Config.CHUNK_SIZE_Z; z++) {
                int worldX = chunkX * Config.CHUNK_SIZE_X + x;
                int worldZ = chunkZ * Config.CHUNK_SIZE_Z + z;
                int height = terrainHeight(worldX, worldZ);
                boolean beach = height <= Config.SEA_LEVEL + 1;
                for (int y = 0; y < Config.CHUNK_SIZE_Y; y++) {
                    BlockType type = BlockType.AIR;
                    if (y == 0 || (y < 4 && Noise.random01(worldX, y, worldZ) < 0.5f)) {
                        type = BlockType.BEDROCK;
                    } else if (y <= height - 4) {
                        type = BlockType.STONE;
                        float roll = Noise.random01(worldX, y, worldZ);
                        if (y < 110 && roll < 0.012f) type = BlockType.COAL_ORE;
                        else if (y < 64 && roll > 0.993f) type = BlockType.IRON_ORE;
                    } else if (y < height) {
                        type = beach ? BlockType.SAND : BlockType.DIRT;
                    } else if (y == height) {
                        type = beach ? BlockType.SAND : BlockType.GRASS_BLOCK;
                    } else if (y <= Config.SEA_LEVEL) {
                        type = BlockType.WATER;
                    }
                    // [NEW] 동굴: 3차원 노이즈가 0 근처인 얇은 띠를 비워 굴처럼 이어지게 (물 아래·지표 바로 밑은 막음)
                    if (type != BlockType.BEDROCK && type != BlockType.WATER && type != BlockType.AIR
                        && y > 4 && y < height - 3) {
                        float a = Noise.fbm3(worldX * 0.045f, y * 0.07f, worldZ * 0.045f, 2);
                        float b = Noise.fbm3(worldX * 0.045f + 40, y * 0.07f + 40, worldZ * 0.045f + 40, 2);
                        if (a * a + b * b < 0.004f) type = BlockType.AIR;
                    }
                    setBlock(x, y, z, type);
                }
            }
        }
        plantTrees();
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
                if (ground < 0 || getBlock(x, ground, z) != BlockType.GRASS_BLOCK || ground + 9 >= Config.CHUNK_SIZE_Y) continue;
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
