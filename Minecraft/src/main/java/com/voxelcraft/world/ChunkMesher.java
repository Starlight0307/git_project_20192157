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
                    else if (block.getLayer() == BlockType.Layer.PLANT) addPlant(block, x, y, z);
                    else if (block.getLayer() == BlockType.Layer.DOOR) addDoor(block, x, y, z);
                    else if (block.getLayer() == BlockType.Layer.SLAB) addSlab(block, x, y, z);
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
        boolean liquid = isWater || block == BlockType.LAVA;  // [NEW] 용암도 물처럼 맞닿은 면은 숨기고 윗면을 낮춤
        boolean waterTop = liquid && blockAt(x, y + 1, z) != block;
        for (int face = 0; face < 6; face++) {
            int[] n = NORMALS[face];
            BlockType neighbor = blockAt(x + n[0], y + n[1], z + n[2]);
            boolean visible = liquid
                ? neighbor != block && !neighbor.isOpaque()
                : !neighbor.isOpaque() && (neighbor != block || block == BlockType.OAK_LEAVES);  // 잎은 안쪽 면도 그려 빽빽하게
            if (!visible) continue;
            addFace(block, face, x, y, z, isWater, waterTop);
        }
    }

    private void addFace(BlockType block, int face, int x, int y, int z, boolean isWater, boolean waterTop) {
        int[] n = NORMALS[face];
        int tile = tileFor(block, face);
        // [NEW] 화로·상자는 놓을 때 정한 방향에만 앞면 그림
        if (face >= 2 && (block == BlockType.FURNACE || block == BlockType.FURNACE_LIT || block == BlockType.CHEST)) {
            boolean front = world.getBlockEntities().facing(baseX + x, y, baseZ + z) == face;
            tile = tileFor(block, front ? 3 : 2);
        }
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
            corner[o + 5] = isWater || block == BlockType.LAVA ? 1.0f : AO_CURVE[ao[v]];  // 면 방향 명암은 이제 셰이더가 햇빛 방향으로 계산
            corner[o + 6] = skySum / (count * 15f);
            corner[o + 7] = blockSum / (count * 15f);
            corner[o + 8] = block == BlockType.LAVA ? 6 : face;  // 용암은 스스로 빛남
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

    /**
     * [NEW] 풀·꽃: 칸 대각선 두 장을 X 자로 세우고 앞뒤 모두 그림. 칸마다 위치를 살짝 흔들어 줄 맞춰 보이지 않게.
     */
    private void addPlant(BlockType block, int x, int y, int z) {
        int tile = tileFor(block, 0);
        float jx = (Noise.random01(baseX + x, y, baseZ + z) - 0.5f) * 0.3f, jz = (Noise.random01(baseZ + z, y, baseX + x) - 0.5f) * 0.3f;
        float cx = baseX + x + 0.5f + jx, cz = baseZ + z + 0.5f + jz, r = 0.45f, h = block == BlockType.TALL_GRASS ? 0.9f : 0.8f;
        float sky = skyAt(x, y, z) / 15f, light = blockLightAt(x, y, z) / 15f;
        float[][][] planes = {
            {{cx - r, cz - r}, {cx + r, cz + r}},
            {{cx - r, cz + r}, {cx + r, cz - r}},
        };
        for (float[][] p : planes) {
            float[] a = {p[0][0], y, p[0][1]}, b = {p[1][0], y, p[1][1]}, c = {p[1][0], y + h, p[1][1]}, d = {p[0][0], y + h, p[0][1]};
            plantQuad(a, b, c, d, tile, sky, light);
            plantQuad(b, a, d, c, tile, sky, light);  // 뒷면
        }
    }

    /**
     * [NEW] 문: 칸 한쪽 가장자리에 붙은 얇은 판(3/16). 열리면 옆 가장자리로 90도 돌아감.
     * 넓은 두 면은 문 그림, 얇은 가장자리는 판자.
     */
    private void addDoor(BlockType block, int x, int y, int z) {
        int facing = world.getBlockEntities().facing(baseX + x, y, baseZ + z);
        if (block == BlockType.LADDER) {
            addLadder(facing, x, y, z);
            return;
        }
        boolean open = block == BlockType.DOOR_LOWER_OPEN || block == BlockType.DOOR_UPPER_OPEN;
        if (open) facing = switch (facing) { case 2 -> 5; case 5 -> 3; case 3 -> 4; default -> 2; };
        float t = 3 / 16f;
        float x0 = 0, x1 = 1, z0 = 0, z1 = 1;
        switch (facing) {
            case 2 -> z1 = t;
            case 3 -> z0 = 1 - t;
            case 4 -> x1 = t;
            default -> x0 = 1 - t;
        }
        int tile = tileFor(block, 2);
        float sky = skyAt(x, y, z) / 15f, light = blockLightAt(x, y, z) / 15f;
        boolean thinZ = facing == 2 || facing == 3;
        for (int face = 0; face < 6; face++) {
            boolean wide = thinZ ? face == 2 || face == 3 : face == 4 || face == 5;
            boxFace(face, baseX + x + x0, y, baseZ + z + z0, baseX + x + x1, y + 1, baseZ + z + z1, wide ? tile : 7, sky, light);
        }
    }

    /** [NEW] 사다리: 붙은 벽 쪽 가장자리의 아주 얇은 판(1/16), 앞뒤 넓은 면만 (구멍은 그림이 투명) */
    private void addLadder(int facing, int x, int y, int z) {
        float t = 1 / 16f, x0 = 0, x1 = 1, z0 = 0, z1 = 1;
        switch (facing) {
            case 2 -> z1 = t;
            case 3 -> z0 = 1 - t;
            case 4 -> x1 = t;
            default -> x0 = 1 - t;
        }
        float sky = skyAt(x, y, z) / 15f, light = blockLightAt(x, y, z) / 15f;
        int[] faces = facing == 2 || facing == 3 ? new int[] {2, 3} : new int[] {4, 5};
        for (int face : faces) boxFace(face, baseX + x + x0, y, baseZ + z + z0, baseX + x + x1, y + 1, baseZ + z + z1, 83, sky, light);
    }

    /** [NEW] 상자 모양의 면 하나. UV 는 칸 안 위치로 정해 낮은 면(반 블록)에서도 그림이 늘어나지 않음 */
    private void boxFace(int face, float x0, float y0, float z0, float x1, float y1, float z1, int tile, float sky, float light) {
        float ox = (float) Math.floor(x0 + 0.001f), oy = (float) Math.floor(y0 + 0.001f), oz = (float) Math.floor(z0 + 0.001f);
        float[][] p = new float[4][];
        for (int v = 0; v < 4; v++) {
            int[] c = CORNERS[face][v];
            float px = c[0] == 1 ? x1 : x0, py = c[1] == 1 ? y1 : y0, pz = c[2] == 1 ? z1 : z0;
            float lx = px - ox, ly = py - oy, lz = pz - oz;
            float u = face <= 1 ? lx : face <= 3 ? lx : lz;
            float w = face <= 1 ? lz : 1 - ly;
            p[v] = new float[] {px, py, pz, Math.max(0, Math.min(1, u)), Math.max(0, Math.min(1, w))};
        }
        float[] one = new float[FLOATS];
        for (int i : new int[] {0, 1, 2, 0, 2, 3}) {
            float[] uv = tileUv(tile, p[i][3], p[i][4]);
            one[0] = p[i][0];
            one[1] = p[i][1];
            one[2] = p[i][2];
            one[3] = uv[0];
            one[4] = uv[1];
            one[5] = 1f;
            one[6] = sky;
            one[7] = light;
            one[8] = face;
            appendOpaque(one, 0);
        }
    }

    /** [NEW] 반 블록: 아래 절반. 윗면은 늘, 나머지는 옆이 꽉 막히지 않았을 때만 */
    private void addSlab(BlockType block, int x, int y, int z) {
        int tile = tileFor(block, 0);
        float sky = skyAt(x, y, z) / 15f, light = blockLightAt(x, y, z) / 15f;
        for (int face = 0; face < 6; face++) {
            int[] n = NORMALS[face];
            if (face != 0 && blockAt(x + n[0], y + n[1], z + n[2]).isOpaque()) continue;
            if (face >= 2) {
                // 옆면은 그 칸 빛으로 (반 블록 자체 칸은 위쪽이 트여 밝음)
                float s = Math.max(skyAt(x + n[0], y + n[1], z + n[2]), skyAt(x, y, z) - 1) / 15f;
                boxFace(face, baseX + x, y, baseZ + z, baseX + x + 1, y + 0.5f, baseZ + z + 1, tile, s, light);
            } else {
                boxFace(face, baseX + x, y, baseZ + z, baseX + x + 1, y + 0.5f, baseZ + z + 1, tile, sky, light);
            }
        }
    }

    private void plantQuad(float[] a, float[] b, float[] c, float[] d, int tile, float sky, float light) {
        float[][] p = {{a[0], a[1], a[2], 0, 1}, {b[0], b[1], b[2], 1, 1}, {c[0], c[1], c[2], 1, 0}, {d[0], d[1], d[2], 0, 0}};
        float[] one = new float[FLOATS];
        for (int i : new int[] {0, 1, 2, 0, 2, 3}) {
            float[] uv = tileUv(tile, p[i][3], p[i][4]);
            one[0] = p[i][0];
            one[1] = p[i][1];
            one[2] = p[i][2];
            one[3] = uv[0];
            one[4] = uv[1];
            one[5] = 1f;
            one[6] = sky;
            one[7] = light;
            one[8] = 0;  // 윗면처럼 밝게
            appendOpaque(one, 0);
        }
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
            // [NEW] 앞면(문·불구멍)은 facing 으로 따로 고름 — 여기는 손에 든 모양용 기본(남쪽 = 앞)
            case FURNACE -> top || bottom ? 52 : face == 3 ? 49 : 51;
            case FURNACE_LIT -> top || bottom ? 52 : face == 3 ? 50 : 51;
            case CHEST -> top || bottom ? 55 : face == 3 ? 53 : 54;
            case BED -> top ? 56 : bottom ? 7 : 57;
            case LAVA -> 62;
            case DOOR_LOWER, DOOR_LOWER_OPEN -> 72;
            case DOOR_UPPER, DOOR_UPPER_OPEN -> 73;
            case FARMLAND -> top ? 78 : 1;
            case LADDER -> 83;
            case STARSTEEL_ORE -> 84;
            case CACTUS -> top || bottom ? 92 : 93;
            case SNOWY_GRASS -> top ? 94 : bottom ? 1 : 95;
            case ICE -> 96;
            case STONE_SLAB -> 2;
            case PLANK_SLAB -> 7;
            case WHEAT_0 -> 79;
            case WHEAT_1 -> 80;
            case WHEAT_2 -> 81;
            case WHEAT_3 -> 82;
            case TALL_GRASS -> 68;
            case RED_FLOWER -> 69;
            case YELLOW_FLOWER -> 70;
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
