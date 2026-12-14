package com.voxelcraft.world;

import com.voxelcraft.Config;
import com.voxelcraft.engine.TextureAtlas;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.util.Arrays;

import static org.lwjgl.opengl.GL11.GL_FLOAT;
import static org.lwjgl.opengl.GL11.GL_TRIANGLES;
import static org.lwjgl.opengl.GL11.glDrawArrays;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.glEnableVertexAttribArray;
import static org.lwjgl.opengl.GL20.glVertexAttribPointer;
import static org.lwjgl.opengl.GL30.*;

/**
 * [NEW] 청크 메쉬: 보이는 면만 모아 두 덩어리(불투명·구멍 블록 / 반투명 물)로 만든다.
 * 꼭짓점마다 모서리 그늘(AO)과 주변 칸 평균 빛(부드러운 조명)을 넣는다.
 * 꼭짓점 = 위치 3 + UV 2 + 모서리 그늘 1 + 햇빛 1 + 블록 빛 1 + 면 방향 번호 1 = 실수 9개.
 */
public final class ChunkMesher {
    private static final int FLOATS = 9;

    // 면 6개: 바깥 방향(법선), 꼭짓점 4개(반시계, 바깥에서 볼 때), 꼭짓점별 UV
    private static final int[][] NORMALS = {{0, 1, 0}, {0, -1, 0}, {0, 0, -1}, {0, 0, 1}, {-1, 0, 0}, {1, 0, 0}};
    private static final int[][][] CORNERS = {
        {{0, 1, 1}, {1, 1, 1}, {1, 1, 0}, {0, 1, 0}},  // 위
        {{0, 0, 0}, {1, 0, 0}, {1, 0, 1}, {0, 0, 1}},  // 아래
        {{1, 0, 0}, {0, 0, 0}, {0, 1, 0}, {1, 1, 0}},  // 북(-Z)
        {{0, 0, 1}, {1, 0, 1}, {1, 1, 1}, {0, 1, 1}},  // 남(+Z)
        {{0, 0, 0}, {0, 0, 1}, {0, 1, 1}, {0, 1, 0}},  // 서(-X)
        {{1, 0, 1}, {1, 0, 0}, {1, 1, 0}, {1, 1, 1}},  // 동(+X)
    };
    private static final float[][] UVS = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
    // 모서리 그늘 0(가장 어두움)~3(트임)
    private static final float[] AO_CURVE = {0.42f, 0.62f, 0.82f, 1.0f};

    private final Chunk chunk;
    private final World world;
    private final int baseX;
    private final int baseZ;

    private final int opaqueVao;
    private final int opaqueVbo;
    private final int opaqueCount;
    private final int waterVao;
    private final int waterVbo;
    private final int waterCount;

    // 실수 배열을 필요할 때 늘리며 채움 (예전 List<Float> 보다 훨씬 빠름)
    private float[] opaque = new float[1 << 15];
    private int opaqueSize;
    private float[] water = new float[1 << 12];
    private int waterSize;

    public ChunkMesher(Chunk chunk, World world) {
        this.chunk = chunk;
        this.world = world;
        this.baseX = chunk.getChunkX() * 16;
        this.baseZ = chunk.getChunkZ() * 16;
        byte[] blocks = chunk.getBlocks();
        for (int y = 0; y < Config.CHUNK_SIZE_Y; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockType block = BlockType.fromId(blocks[Chunk.index(x, y, z)]);
                    if (block == BlockType.AIR) continue;
                    if (block.getLayer() == BlockType.Layer.TORCH) addTorch(x, y, z);
                    else addBlockFaces(block, x, y, z);
                }
            }
        }
        opaqueVao = glGenVertexArrays();
        opaqueVbo = glGenBuffers();
        opaqueCount = upload(opaqueVao, opaqueVbo, opaque, opaqueSize);
        waterVao = glGenVertexArrays();
        waterVbo = glGenBuffers();
        waterCount = upload(waterVao, waterVbo, water, waterSize);
        opaque = null;
        water = null;
    }

    private static int upload(int vao, int vbo, float[] data, int size) {
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        FloatBuffer buffer = MemoryUtil.memAllocFloat(Math.max(1, size));
        buffer.put(data, 0, size).flip();
        glBufferData(GL_ARRAY_BUFFER, buffer, GL_STATIC_DRAW);
        MemoryUtil.memFree(buffer);
        int stride = FLOATS * Float.BYTES;
        glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(1, 2, GL_FLOAT, false, stride, 3L * Float.BYTES);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(2, 1, GL_FLOAT, false, stride, 5L * Float.BYTES);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(3, 1, GL_FLOAT, false, stride, 6L * Float.BYTES);
        glEnableVertexAttribArray(3);
        glVertexAttribPointer(4, 1, GL_FLOAT, false, stride, 7L * Float.BYTES);
        glEnableVertexAttribArray(4);
        glVertexAttribPointer(5, 1, GL_FLOAT, false, stride, 8L * Float.BYTES);
        glEnableVertexAttribArray(5);
        glBindVertexArray(0);
        return size / FLOATS;
    }

    // ---------- 칸 조회 (청크 안은 배열에서 바로, 밖은 World 에서) ----------
    private BlockType blockAt(int x, int y, int z) {
        if (y < 0) return BlockType.BEDROCK;
        if (y >= Config.CHUNK_SIZE_Y) return BlockType.AIR;
        if (x >= 0 && x < 16 && z >= 0 && z < 16) return BlockType.fromId(chunk.getBlocks()[Chunk.index(x, y, z)]);
        return world.getBlock(baseX + x, y, baseZ + z);
    }

    private int skyAt(int x, int y, int z) {
        if (y >= Config.CHUNK_SIZE_Y) return 15;
        if (y < 0) return 0;
        if (x >= 0 && x < 16 && z >= 0 && z < 16) return chunk.getSkyLight()[Chunk.index(x, y, z)];
        return world.getSkyLight(baseX + x, y, baseZ + z);
    }

    private int blockLightAt(int x, int y, int z) {
        if (y < 0 || y >= Config.CHUNK_SIZE_Y) return 0;
        if (x >= 0 && x < 16 && z >= 0 && z < 16) return chunk.getBlockLight()[Chunk.index(x, y, z)];
        return world.getBlockLight(baseX + x, y, baseZ + z);
    }

    // ---------- 블록 면 ----------
    private void addBlockFaces(BlockType block, int x, int y, int z) {
        boolean isWater = block == BlockType.WATER;
        boolean waterTop = isWater && blockAt(x, y + 1, z) != BlockType.WATER;
        for (int face = 0; face < 6; face++) {
            int[] n = NORMALS[face];
            BlockType neighbor = blockAt(x + n[0], y + n[1], z + n[2]);
            boolean visible = isWater
                ? neighbor != BlockType.WATER && !neighbor.isOpaque()
                : !neighbor.isOpaque() && (neighbor != block || block == BlockType.OAK_LEAVES);  // 잎은 안쪽 면도 그려 빽빽하게
            if (!visible) continue;
            addFace(block, face, x, y, z, isWater, waterTop);
        }
    }

    private void addFace(BlockType block, int face, int x, int y, int z, boolean isWater, boolean waterTop) {
        int[] n = NORMALS[face];
        int tile = tileFor(block, face);
        float[] corner = new float[4 * FLOATS];
        int[] ao = new int[4];
        // 바깥 칸(면 앞)을 기준으로 두 옆 축
        int ox = x + n[0], oy = y + n[1], oz = z + n[2];
        int axisA = n[0] != 0 ? 1 : 0;          // 법선이 X면 Y·Z, 아니면 X 와 나머지
        int axisB = n[2] != 0 ? 1 : 2;
        if (n[1] != 0) { axisA = 0; axisB = 2; }
        for (int v = 0; v < 4; v++) {
            int[] c = CORNERS[face][v];
            int[] sideA = new int[3];
            int[] sideB = new int[3];
            sideA[axisA] = c[axisA] == 1 ? 1 : -1;
            sideB[axisB] = c[axisB] == 1 ? 1 : -1;
            BlockType a = blockAt(ox + sideA[0], oy + sideA[1], oz + sideA[2]);
            BlockType b = blockAt(ox + sideB[0], oy + sideB[1], oz + sideB[2]);
            BlockType ab = blockAt(ox + sideA[0] + sideB[0], oy + sideA[1] + sideB[1], oz + sideA[2] + sideB[2]);
            boolean aSolid = a.isOpaque(), bSolid = b.isOpaque(), abSolid = ab.isOpaque();
            ao[v] = aSolid && bSolid ? 0 : 3 - ((aSolid ? 1 : 0) + (bSolid ? 1 : 0) + (abSolid ? 1 : 0));
            // 부드러운 조명: 면 앞 칸 + 트인 이웃 칸들의 빛 평균
            int skySum = skyAt(ox, oy, oz), blockSum = blockLightAt(ox, oy, oz), count = 1;
            if (!aSolid) { skySum += skyAt(ox + sideA[0], oy + sideA[1], oz + sideA[2]); blockSum += blockLightAt(ox + sideA[0], oy + sideA[1], oz + sideA[2]); count++; }
            if (!bSolid) { skySum += skyAt(ox + sideB[0], oy + sideB[1], oz + sideB[2]); blockSum += blockLightAt(ox + sideB[0], oy + sideB[1], oz + sideB[2]); count++; }
            if (!abSolid && !(aSolid && bSolid)) {
                skySum += skyAt(ox + sideA[0] + sideB[0], oy + sideA[1] + sideB[1], oz + sideA[2] + sideB[2]);
                blockSum += blockLightAt(ox + sideA[0] + sideB[0], oy + sideA[1] + sideB[1], oz + sideA[2] + sideB[2]);
                count++;
            }
            float px = baseX + x + c[0];
            float py = y + c[1];
            float pz = baseZ + z + c[2];
            if (waterTop && c[1] == 1) py -= 0.125f;  // 물 맨 윗면은 살짝 낮게
            float[] uv = tileUv(tile, UVS[v][0], UVS[v][1]);
            int o = v * FLOATS;
            corner[o] = px;
            corner[o + 1] = py;
            corner[o + 2] = pz;
            corner[o + 3] = uv[0];
            corner[o + 4] = uv[1];
            corner[o + 5] = isWater ? 1.0f : AO_CURVE[ao[v]];  // 면 방향 명암은 이제 셰이더가 햇빛 방향으로 계산
            corner[o + 6] = skySum / (count * 15f);
            corner[o + 7] = blockSum / (count * 15f);
            corner[o + 8] = face;
        }
        // 그늘이 대각선으로 고르게 보이도록 삼각형 나누는 방향을 고름
        boolean flip = ao[0] + ao[2] < ao[1] + ao[3];
        int[] order = flip ? new int[] {1, 2, 3, 1, 3, 0} : new int[] {0, 1, 2, 0, 2, 3};
        for (int i : order) {
            if (isWater) appendWater(corner, i * FLOATS);
            else appendOpaque(corner, i * FLOATS);
        }
    }

    // ---------- 횃불: 가운데 얇은 막대 ----------
    /**
     * [NEW] 횃불: 가는 막대(빛 받는 나무) + 위쪽 불씨 덩어리(스스로 빛남).
     * 아래가 단단하면 곧게 서고, 아니면 붙은 벽 쪽 아래에서 시작해 벽 반대쪽으로 기운다.
     * 그림은 꽉 찬(투명 없는) 횃불 전용 타일 26 을 써서 멀리서도 깨지지 않음.
     */
    private void addTorch(int x, int y, int z) {
        float leanX = 0, leanZ = 0;
        if (!blockAt(x, y - 1, z).isSolid()) {
            int[][] sides = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
            for (int[] side : sides) {
                if (blockAt(x + side[0], y, z + side[1]).isSolid()) {
                    leanX = side[0];
                    leanZ = side[1];
                    break;
                }
            }
        }
        boolean wall = leanX != 0 || leanZ != 0;
        float sky = skyAt(x, y, z) / 15f;
        float[] torch = {baseX + x + 0.5f, wall ? y + 0.22f : y, baseZ + z + 0.5f, leanX, leanZ,
            wall ? 0.44f : 0, wall ? 0.16f : 0};
        float stick = 1 / 16f, ember = 1.35f / 16f;
        // 막대: 타일 아래쪽 나무 부분, 불씨: 위쪽 불꽃 부분
        torchBox(torch, 0, 1, stick, 0.42f, 1f, 0.58f, 0.52f, false, sky);
        torchBox(torch, 1, 1.28f, ember, 0.38f, 0.42f, 0.62f, 0.1f, true, sky);
    }

    /** 기운 막대 상자 한 개. h 는 막대 길이(10/16) 비율, 바닥 → 위로 갈수록 벽에서 멀어짐 */
    private void torchBox(float[] t, float h0, float h1, float half, float u0, float vBottom, float u1, float vTop,
                          boolean glow, float sky) {
        float length = 10 / 16f;
        float[][] c = new float[8][];
        int index = 0;
        for (float h : new float[] {h0, h1}) {
            float off = t[5] + (t[6] - t[5]) * h;
            float px = t[0] + t[3] * off, pz = t[2] + t[4] * off, py = t[1] + h * length;
            c[index++] = new float[] {px - half, py, pz - half};
            c[index++] = new float[] {px + half, py, pz - half};
            c[index++] = new float[] {px + half, py, pz + half};
            c[index++] = new float[] {px - half, py, pz + half};
        }
        // 0..3 아래 (-,-)(+,-)(+,+)(-,+), 4..7 위
        int[][] faces = {{1, 0, 4, 5, 2}, {3, 2, 6, 7, 3}, {0, 3, 7, 4, 4}, {2, 1, 5, 6, 5}};
        for (int[] f : faces) {
            float[] a = c[f[0]], b = c[f[1]], cc = c[f[2]], d = c[f[3]];
            torchQuad(a, b, cc, d, u0, vBottom, u1, vTop, glow ? 6 : f[4], sky);
        }
        torchQuad(c[7], c[6], c[5], c[4], u0, vTop, u1, vTop + (u1 - u0), glow ? 6 : 0, sky);
        if (glow) torchQuad(c[0], c[1], c[2], c[3], u0, vTop, u1, vTop + (u1 - u0), 6, sky);
    }

    private void torchQuad(float[] a, float[] b, float[] c, float[] d, float u0, float v0, float u1, float v1, int face, float sky) {
        float[][] p = {{a[0], a[1], a[2], u0, v0}, {b[0], b[1], b[2], u1, v0}, {c[0], c[1], c[2], u1, v1}, {d[0], d[1], d[2], u0, v1}};
        float[] one = new float[FLOATS];
        for (int i : new int[] {0, 1, 2, 0, 2, 3}) {
            float[] uv = tileUv(TextureAtlas.TORCH_MODEL_TILE, p[i][3], p[i][4]);
            one[0] = p[i][0];
            one[1] = p[i][1];
            one[2] = p[i][2];
            one[3] = uv[0];
            one[4] = uv[1];
            one[5] = 1f;
            one[6] = sky;
            one[7] = 1f;
            one[8] = face;  // 6 = 스스로 빛남, 그 밖에는 보통 면처럼 빛을 받음
            appendOpaque(one, 0);
        }
    }


    private void appendOpaque(float[] source, int offset) {
        if (opaqueSize + FLOATS > opaque.length) opaque = Arrays.copyOf(opaque, opaque.length * 2);
        System.arraycopy(source, offset, opaque, opaqueSize, FLOATS);
        opaqueSize += FLOATS;
    }

    private void appendWater(float[] source, int offset) {
        if (waterSize + FLOATS > water.length) water = Arrays.copyOf(water, water.length * 2);
        System.arraycopy(source, offset, water, waterSize, FLOATS);
        waterSize += FLOATS;
    }

    /** 아틀라스 타일 안의 (u, v) 0~1 을 아틀라스 좌표로 (가장자리 번짐 막으려 살짝 안쪽) */
    public static float[] tileUv(int tile, float u, float v) {
        int column = tile % TextureAtlas.TILE_COUNT;
        int row = tile / TextureAtlas.TILE_COUNT;
        float size = TextureAtlas.TILE_SIZE;
        float inset = 0.02f;
        float px = column * size + inset + u * (size - inset * 2);
        float py = row * size + inset + v * (size - inset * 2);
        return new float[] {px / TextureAtlas.ATLAS_SIZE, py / TextureAtlas.ATLAS_SIZE};
    }

    /** [NEW] 블록·면 방향별 타일 번호 (0 위, 1 아래, 2~5 옆) */
    public static int tileFor(BlockType block, int face) {
        boolean top = face == 0, bottom = face == 1;
        return switch (block) {
            case GRASS_BLOCK -> top ? 0 : bottom ? 1 : 24;
            case DIRT -> 1;
            case STONE -> 2;
            case COBBLESTONE -> 3;
            case SAND -> 4;
            case OAK_LOG -> top || bottom ? 6 : 5;
            case OAK_PLANKS -> 7;
            case OAK_LEAVES -> 8;
            case COAL_ORE -> 9;
            case IRON_ORE -> 10;
            case TORCH -> 11;
            case CRAFTING_TABLE -> top ? 25 : bottom ? 7 : 12;
            case WATER -> 13;
            case GLASS -> 14;
            default -> 15;
        };
    }

    public void renderOpaque() {
        if (opaqueCount == 0) return;
        glBindVertexArray(opaqueVao);
        glDrawArrays(GL_TRIANGLES, 0, opaqueCount);
        glBindVertexArray(0);
    }

    public void renderTranslucent() {
        if (waterCount == 0) return;
        glBindVertexArray(waterVao);
        glDrawArrays(GL_TRIANGLES, 0, waterCount);
        glBindVertexArray(0);
    }

    public void cleanup() {
        glDeleteBuffers(opaqueVbo);
        glDeleteVertexArrays(opaqueVao);
        glDeleteBuffers(waterVbo);
        glDeleteVertexArrays(waterVao);
    }
}
