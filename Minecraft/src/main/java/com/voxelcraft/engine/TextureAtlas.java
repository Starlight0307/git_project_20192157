package com.voxelcraft.engine;

import com.voxelcraft.world.Noise;
import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;
import java.util.Random;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL12.GL_TEXTURE_MAX_LEVEL;
import static org.lwjgl.opengl.GL30.*;

/**
 * [NEW] 원작 에셋 없이 32px 타일 아틀라스를 코드로 그린다 (16×16 타일, 512px).
 * 0~15 블록, 16~23 아이템 아이콘, 24~ 블록 추가 면(잔디 옆면·제작대 윗면).
 */
public final class TextureAtlas {
    public static final int TILE_COUNT = 16;
    public static final int TILE_SIZE = 32;
    public static final int ATLAS_SIZE = TILE_COUNT * TILE_SIZE;
    private static final int LAST_TILE = 26;
    public static final int TORCH_MODEL_TILE = 26;  // [NEW] 3D 횃불용 꽉 찬 그림 (위 불꽃, 아래 나무)
    public static final int CRACK_TILE = 32;     // [NEW] 32~41: 블록 금 10단계
    public static final int CRACK_STAGES = 10;
    public static final int SKIN_TILE = 42;      // [NEW] 손 피부
    public static final int SLEEVE_TILE = 43;    // [NEW] 소매 천
    // [NEW] 몹 그림 (자체 디자인)
    public static final int FLUFF_TILE = 44;       // 솜털돼지 털
    public static final int FLUFF_FACE_TILE = 45;  // 솜털돼지 얼굴
    public static final int PINK_TILE = 46;        // 솜털돼지 맨살 (다리·귀)
    public static final int GLOOM_TILE = 47;       // 어둠방울 몸
    public static final int GLOOM_FACE_TILE = 48;  // 어둠방울 눈

    private final int textureId;

    public TextureAtlas() {
        textureId = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, textureId);

        // 텍스처 무늬는 월드 씨앗과 상관없이 늘 같게
        long worldSeed = Noise.getSeed();
        Noise.setSeed(20192157L);
        ByteBuffer pixels = BufferUtils.createByteBuffer(ATLAS_SIZE * ATLAS_SIZE * 4);
        for (int atlasY = 0; atlasY < ATLAS_SIZE; atlasY++) {
            for (int atlasX = 0; atlasX < ATLAS_SIZE; atlasX++) {
                int tile = (atlasY / TILE_SIZE) * TILE_COUNT + atlasX / TILE_SIZE;
                int[] c = tile <= LAST_TILE || (tile >= CRACK_TILE && tile <= GLOOM_FACE_TILE) ? pixel(tile, atlasX % TILE_SIZE, atlasY % TILE_SIZE) : CLEAR;
                pixels.put((byte) clamp(c[0])).put((byte) clamp(c[1])).put((byte) clamp(c[2])).put((byte) c[3]);
            }
        }
        pixels.flip();
        Noise.setSeed(worldSeed);
        // 멀리 있는 블록이 반짝이지 않게 작은 사본(밉맵)을 쓰되, 이웃 타일과 섞이지 않게 3단계까지만
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 3);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, ATLAS_SIZE, ATLAS_SIZE, 0, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
        glGenerateMipmap(GL_TEXTURE_2D);
        // [NEW] 비스듬히 보이는 땅도 흐려지지 않게 (지원하는 GPU 에서)
        if (org.lwjgl.opengl.GL.getCapabilities().GL_EXT_texture_filter_anisotropic) {
            float max = glGetFloat(org.lwjgl.opengl.EXTTextureFilterAnisotropic.GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT);
            glTexParameterf(GL_TEXTURE_2D, org.lwjgl.opengl.EXTTextureFilterAnisotropic.GL_TEXTURE_MAX_ANISOTROPY_EXT, Math.min(8f, max));
        }
        glBindTexture(GL_TEXTURE_2D, 0);
    }

    private static final int[] CLEAR = {0, 0, 0, 0};

    // ---------- 도우미 ----------
    private static int[] rgb(double r, double g, double b) {
        return new int[] {(int) r, (int) g, (int) b, 255};
    }

    private static int[] shade(int[] c, double f) {
        return new int[] {(int) (c[0] * f), (int) (c[1] * f), (int) (c[2] * f), c[3]};
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    /** 타일 안 좌표의 0~1 값 (타일마다 다른 무늬) */
    private static float rnd(int tile, int x, int y) {
        return Noise.random01(tile * 97 + x, y, tile * 31);
    }

    /** 타일 안에서 이어지는 부드러운 노이즈 (주기 32 로 감싸 타일 경계가 이어짐) */
    private static float smooth(int tile, int x, int y, float scale) {
        float a = Noise.fbm2(x * scale + tile * 17.3f, y * scale + tile * 5.1f, 3);
        float b = Noise.fbm2((x - 32) * scale + tile * 17.3f, y * scale + tile * 5.1f, 3);
        float c = Noise.fbm2(x * scale + tile * 17.3f, (y - 32) * scale + tile * 5.1f, 3);
        float d = Noise.fbm2((x - 32) * scale + tile * 17.3f, (y - 32) * scale + tile * 5.1f, 3);
        float tx = x / 32f, ty = y / 32f;
        return (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty;
    }

    // ---------- 타일 ----------
    private static int[] pixel(int tile, int x, int y) {
        int[] crisp = Blocks16.pixel(tile, x / 2, y / 2);  // [NEW] 블록은 16px 픽셀아트를 2배로 (또렷하고 조화롭게)
        if (crisp != null) return crisp;
        return switch (tile) {
            case 0 -> grass(tile, x, y);
            case 1 -> dirt(tile, x, y);
            case 2 -> stone(tile, x, y);
            case 3 -> cobblestone(x, y);
            case 4 -> pick(SAND, tone(tile, x, y, 0.9f));
            case 5 -> logSide(tile, x, y);
            case 6 -> logTop(tile, x, y);
            case 7 -> planks(tile, x, y);
            case 8 -> leaves(tile, x, y);
            case 9 -> ore(tile, x, y, rgb(36, 34, 38), rgb(70, 68, 74));
            case 10 -> ore(tile, x, y, rgb(214, 170, 128), rgb(168, 116, 80));
            case 11 -> torch(x, y);
            case 12 -> craftingSide(tile, x, y);
            case 13 -> {
                // 물: 잔잔한 물결 줄무늬 (밝은 줄은 가늘게)
                float wave = (float) Math.sin(x * 0.4 + y * 0.18 + smooth(tile, x, y, 0.12f) * 4);
                yield wave > 0.9 ? hex(0x7FA9E6) : pick(WATER, tone(tile, x, y, 0.6f));
            }
            case 14 -> glass(x, y);
            case 15 -> pick(BEDROCK, tone(tile, x, y, 1.4f));
            case 24 -> grassSide(x, y);
            case 25 -> craftingTop(x, y);
            case 26 -> torchModel(x, y);
            case 42 -> pick(SKIN, tone(tile, x, y, 0.5f));
            case 44 -> fluff(x, y);
            case 45 -> puffFace(x, y);
            case 46 -> pick(PINK, tone(tile, x, y, 0.6f));
            case 47 -> gloom(x, y);
            case 48 -> gloomFace(x, y);
            case 43 -> (y % 8 == 0) ? hex(0x1D6E6A) : pick(SLEEVE, tone(tile, x, y, 0.8f));
            case 32, 33, 34, 35, 36, 37, 38, 39, 40, 41 -> crack(tile - CRACK_TILE, x, y);
            default -> item(tile, x / 2, y / 2);  // 아이템은 16px 그림을 2배로
        };
    }

    // ---------- 팔레트 (어두운 → 밝은 순). 색을 몇 가지로만 써서 깔끔한 픽셀아트 느낌 ----------
    private static final int[] GRASS = {0x3A6626, 0x46752C, 0x528433, 0x5E923A, 0x6CA043};  // 형광 연두 대신 차분한 풀색
    private static final int[] DIRT = {0x5A3E27, 0x6A4A30, 0x785538, 0x866142, 0x946D4C};
    private static final int[] STONE = {0x5E5F63, 0x6C6D71, 0x7A7B7F, 0x88898D, 0x96979A};
    private static final int[] SAND = {0xC8B07A, 0xD5BE88, 0xDFC994, 0xE7D3A0, 0xEFDDAD};
    private static final int[] BARK = {0x3F2C19, 0x4D3720, 0x5B4227, 0x6A4D2F, 0x775837};
    private static final int[] RINGS = {0x8E653A, 0xA27748, 0xB48755, 0xC39663, 0xCFA36F};
    private static final int[] PLANK = {0x86603A, 0x976D43, 0xA67A4C, 0xB38755, 0xBF935F};
    private static final int[] LEAF = {0x23461A, 0x2C5620, 0x356527, 0x3F742E, 0x4B8437};
    private static final int[] WATER = {0x2A58AE, 0x3264BC, 0x3A70C8, 0x447CD2, 0x5088DA};
    private static final int[] FLUFF = {0xCDBBA3, 0xDCCDB7, 0xE7DAC7, 0xF1E7D7, 0xFAF3E8};
    private static final int[] PINK = {0xC9787F, 0xD6868C, 0xE0949A, 0xE9A3A8, 0xF0B2B6};
    private static final int[] GLOOM = {0x170F2B, 0x1E1538, 0x271C47, 0x302456, 0x3B2D66};
    private static final int[] SKIN = {0xB57E5C, 0xC28A67, 0xCC9672, 0xD6A27E, 0xDEAD8A};
    private static final int[] SLEEVE = {0x1F7C77, 0x248A84, 0x2A9790, 0x31A39C, 0x38AFA8};
    private static final int[] BEDROCK = {0x262628, 0x343437, 0x434346, 0x535357, 0x666669};

    // [NEW] 솜털: 동글동글한 털 뭉치(4px 원)가 엇갈려 놓인 무늬
    private static int[] fluff(int x, int y) {
        int cx = (x + (y / 6 % 2) * 3) % 6 - 3, cy = y % 6 - 3;
        float curl = 1 - (cx * cx + cy * cy) / 12f;
        return pick(FLUFF, Math.max(0, Math.min(0.999f, 0.35f + curl * 0.45f + (rnd(44, x, y) - 0.5f) * 0.3f)));
    }

    private static int[] puffFace(int x, int y) {
        if (y >= 11 && y <= 14 && ((x >= 7 && x <= 9) || (x >= 22 && x <= 24))) return y == 11 && (x == 8 || x == 23) ? hex(0xFFFFFF) : hex(0x1B1416);
        if (x >= 10 && x <= 21 && y >= 18 && y <= 26) {  // 분홍 코
            if (y >= 21 && y <= 23 && (x == 13 || x == 14 || x == 17 || x == 18)) return hex(0x8C4048);
            return pick(PINK, tone(46, x, y, 0.4f));
        }
        if (y >= 16 && y <= 17 && (x <= 6 || x >= 25)) return hex(0xF0A8B0);  // 볼 홍조
        return fluff(x, y);
    }

    private static int[] gloom(int x, int y) {
        if (rnd(47, x, y) > 0.975f) return hex(0x6E5CC0);  // 반짝이는 점
        return pick(GLOOM, tone(47, x, y, 1.1f));
    }

    private static int[] gloomFace(int x, int y) {
        boolean leftEye = x >= 7 && x <= 12 && y >= 10 && y <= 16, rightEye = x >= 19 && x <= 24 && y >= 10 && y <= 16;
        if (leftEye || rightEye) {
            int cx = leftEye ? 10 : 21;
            return (x == cx && y >= 12 && y <= 14) ? hex(0xFFFFFF) : hex(0x5FE8E0);
        }
        if (y == 22 && x >= 11 && x <= 20) return hex(0x0A0614);
        if (y == 23 && (x == 11 || x == 20)) return hex(0x0A0614);
        return gloom(x, y);
    }

    // [NEW] 금: 가운데서 뻗는 가지 6개가 단계마다 길어짐 (모든 단계가 같은 길을 써서 자연스럽게 자람)
    private static boolean[][] crackMasks;

    private static int[] crack(int stage, int x, int y) {
        if (crackMasks == null) {
            crackMasks = new boolean[CRACK_STAGES][TILE_SIZE * TILE_SIZE];
            java.util.Random random = new java.util.Random(7);
            int[][] pathX = new int[6][40], pathY = new int[6][40];
            for (int b = 0; b < 6; b++) {
                double angle = b * Math.PI / 3 + random.nextDouble() * 0.6, px = 16, py = 16;
                for (int i = 0; i < 40; i++) {
                    angle += (random.nextDouble() - 0.5) * 0.9;
                    px += Math.cos(angle) * 0.8;
                    py += Math.sin(angle) * 0.8;
                    pathX[b][i] = (int) px;
                    pathY[b][i] = (int) py;
                }
            }
            for (int s = 0; s < CRACK_STAGES; s++) {
                int length = 4 + s * 4;
                for (int b = 0; b < 6; b++) {
                    for (int i = 0; i < Math.min(length - b * 2, 40); i++) {
                        int cx = Math.floorMod(pathX[b][i], TILE_SIZE), cy = Math.floorMod(pathY[b][i], TILE_SIZE);
                        crackMasks[s][cy * TILE_SIZE + cx] = true;
                    }
                }
            }
        }
        if (crackMasks[stage][y * TILE_SIZE + x]) return new int[] {20, 18, 16, 215};
        // 금 둘레를 살짝 어둡게
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                int nx = x + dx, ny = y + dy;
                if (nx >= 0 && ny >= 0 && nx < TILE_SIZE && ny < TILE_SIZE && crackMasks[stage][ny * TILE_SIZE + nx]) return new int[] {0, 0, 0, 70};
            }
        }
        return CLEAR;
    }

    private static int[] hex(int rgb) {
        return new int[] {(rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, 255};
    }

    /** -1~1 값을 팔레트 칸으로 (가운데 색이 가장 많이 나오게) */
    private static int[] pick(int[] palette, float value) {
        float t = Math.max(0, Math.min(0.999f, value * 0.5f + 0.5f));
        return hex(palette[(int) (t * palette.length)]);
    }

    /**
     * 덩어리 무늬 값: 큰 굴곡 + 2~3픽셀 크기 덩어리 (픽셀 하나하나 무작위가 아니라 뭉쳐 보이게).
     * contrast 가 클수록 밝고 어두운 덩어리가 또렷함
     */
    private static float tone(int tile, int x, int y, float contrast) {
        float large = smooth(tile, x, y, 0.09f);
        float clusters = smooth(tile + 200, x, y, 0.42f);
        return (large * 0.9f + clusters * 1.1f) * contrast;
    }

    private static int[] grass(int tile, int x, int y) {
        // [NEW] 바탕 얼룩 + 세로 3px 풀잎 획 (끝은 밝고 뿌리는 어둡게)
        float v = tone(tile, x, y, 0.85f);
        float blade = rnd(tile + 100, x, y / 3);
        if (blade > 0.8f) v += y % 3 == 0 ? 0.55f : 0.25f;
        else if (blade < 0.14f) v -= 0.45f;
        return pick(GRASS, v);  // pick 은 −1~1 값을 받음
    }

    private static int[] dirt(int tile, int x, int y) {
        float v = tone(tile, x, y, 1.1f);
        // 작은 돌멩이: 드문 2픽셀 덩어리, 밝은 윗점 + 어두운 아랫점
        float pebble = Noise.noise2(x * 0.5f + 911, y * 0.5f + 37);
        if (pebble > 0.62f) return hex(0xA08066);
        if (pebble > 0.55f) return hex(0x5A3E27);
        return pick(DIRT, v);
    }

    private static int[] grassSide(int x, int y) {
        // 위쪽 풀 테두리: 2~3칸 너비로 깊이가 바뀌고 군데군데 아래로 처짐
        float edge = Noise.noise2(x * 0.35f + 51, 3) * 2.5f;
        int depth = (int) (6 + edge + (Noise.noise2(x * 0.9f + 7, 9) > 0.45f ? 2 : 0));
        if (y < depth) return grass(0, x, y);
        if (y == depth) return hex(0x3B7424);  // 풀과 흙 사이 짙은 선
        return dirt(1, x, y);
    }

    private static int[] stone(int tile, int x, int y) {
        float v = tone(tile, x, y, 0.95f);
        float crack = Math.abs(smooth(tile + 50, x, y, 0.07f));
        if (crack < 0.018f) return hex(0x56575B);  // 가끔 가는 균열
        return pick(STONE, v);
    }

    /** 조약돌: 둥근 돌 조각(보로노이 칸)마다 색을 정하고, 위 왼쪽은 밝게·아래 오른쪽은 어둡게 + 틈 */
    private static int[] cobblestone(int x, int y) {
        Random random = new Random(303);
        float best = Float.MAX_VALUE, second = Float.MAX_VALUE;
        int cell = 0;
        float bestDx = 0, bestDy = 0;
        for (int i = 0; i < 10; i++) {
            float cx = random.nextFloat() * 32, cy = random.nextFloat() * 32;
            for (int wx = -1; wx <= 1; wx++) {
                for (int wy = -1; wy <= 1; wy++) {
                    float dx = x - (cx + wx * 32), dy = y - (cy + wy * 32);
                    float d = (float) Math.sqrt(dx * dx + dy * dy);
                    if (d < best) { second = best; best = d; cell = i; bestDx = dx; bestDy = dy; }
                    else if (d < second) second = d;
                }
            }
        }
        if (second - best < 1.5f) return hex(0x46474B);
        int toneIndex = 1 + (cell * 7) % 3;
        if (second - best < 3f && bestDx + bestDy > 0) toneIndex--;      // 아래 오른쪽 가장자리 그늘
        else if (second - best < 3f && bestDx + bestDy < 0) toneIndex++; // 위 왼쪽 가장자리 빛
        return hex(STONE[Math.max(0, Math.min(STONE.length - 1, toneIndex))]);
    }

    private static int[] logSide(int tile, int x, int y) {
        // 세로 껍질 골: 칸마다 이어지는 세로 줄 + 위아래로 흔들림
        float ridge = (float) Math.sin(x * 0.85 + Noise.noise2(x * 0.3f, y * 0.12f + tile) * 2.2);
        float v = ridge * 0.9f + smooth(tile, x, y, 0.15f) * 0.6f;
        return pick(BARK, v);
    }

    private static int[] logTop(int tile, int x, int y) {
        float dx = x - 15.5f, dy = y - 15.5f;
        float r = (float) Math.sqrt(dx * dx + dy * dy);
        if (r > 14.5f) return logSide(5, x, y);   // 바깥 껍질
        if (r > 13.5f) return hex(0x6A4D2F);
        float ring = (float) Math.sin(r * 1.3f + Noise.noise2(x * 0.2f, y * 0.2f) * 1.5f);
        return pick(RINGS, ring * 0.8f + 0.2f);
    }

    private static int[] planks(int tile, int x, int y) {
        int board = y / 8;
        int seamX = (board * 11 + 3) % 32;
        // 판자마다 색이 조금 다르고 가로 나뭇결
        float grain = Noise.noise2(x * 0.12f + board * 9, y * 1.1f) * 0.9f;
        float v = grain + (board % 2 == 0 ? 0.25f : -0.1f);
        if (y % 8 == 7) return hex(0x6E4D2C);                       // 가로 이음새
        if (x == seamX) return hex(0x6E4D2C);                       // 세로 이음새
        if (y % 8 == 0) return hex(PLANK[PLANK.length - 1]);        // 판자 윗모서리 빛
        return pick(PLANK, v);
    }

    private static int[] leaves(int tile, int x, int y) {
        // 잎 덩어리: 작은 잎 모양들이 겹친 느낌 (밝은 잎 윗면, 어두운 틈). 구멍은 드물게
        // [NEW] 잎 뭉치 사이로 틈이 보이고, 뭉치 윗가장자리는 밝게·아랫가장자리는 어둡게 (입체감)
        if (leafAt(tile, x, y) < 0) return CLEAR;
        float v = leafAt(tile, x, y) * 0.8f - 0.3f + (rnd(tile, x, y) - 0.5f) * 0.45f;
        if (leafAt(tile, x, y - 1) < 0) v += 0.65f;
        if (leafAt(tile, x, y + 1) < 0) v -= 0.6f;
        return pick(LEAF, v);
    }

    private static float leafAt(int tile, int x, int y) {
        x = Math.floorMod(x, TILE_SIZE);
        y = Math.floorMod(y, TILE_SIZE);
        float clump = smooth(tile, x, y, 0.3f);
        float detail = Noise.noise2(x * 0.5f + 13, y * 0.5f + 29);
        return clump * 1.5f + detail * 0.25f + 0.32f;
    }

    private static int[] ore(int tile, int x, int y, int[] color, int[] edge) {
        int[] stone = stone(2, x, y);
        Random random = new Random(tile * 11);
        for (int i = 0; i < 7; i++) {
            float cx = 4 + random.nextFloat() * 24, cy = 4 + random.nextFloat() * 24, radius = 1.6f + random.nextFloat() * 1.6f;
            float dx = x - cx, dy = y - cy;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < radius) return dx + dy < -radius * 0.5f ? shade(color, 1.3) : color;
            if (d < radius + 0.9f) return edge;
        }
        return stone;
    }

    // [NEW] 투명한 곳이 없어 밉맵(멀리서 줄인 그림)에서도 횃불이 사라지지 않음
    private static int[] torchModel(int x, int y) {
        if (y < 14) {
            float heat = 1 - y / 14f;                       // 위로 갈수록 뜨거움
            float center = 1 - Math.abs(x - 15.5f) / 16f;   // 가운데가 밝음
            float v = heat * 0.6f + center * 0.5f + (rnd(26, x, y) - 0.5f) * 0.12f;
            return v > 0.85f ? hex(0xFFF7CF) : v > 0.62f ? hex(0xFFD461) : v > 0.42f ? hex(0xF59A2E) : hex(0xC8561C);
        }
        if (y < 18) return (x + y) % 3 == 0 ? hex(0x2B1E14) : hex(0x3D2A1A);  // 그을린 끝
        int[] wood = x % 8 == 0 ? hex(0x6B4524) : x % 8 == 7 ? hex(0x9C6C3C) : hex(0x86592F);
        return rnd(27, x, y) > 0.92f ? shade(wood, 0.82) : wood;
    }

    private static int[] torch(int x, int y) {
        if (x >= 14 && x <= 17 && y >= 12) {
            double f = x == 14 ? 1.15 : x == 17 ? 0.75 : 1;
            return shade(rgb(140, 96, 52), f);
        }
        if (x >= 13 && x <= 18 && y >= 4 && y <= 11) {
            float dx = x - 15.5f, dy = (y - 9) * 0.8f;
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < 1.4) return rgb(255, 246, 190);
            if (d < 2.4) return rgb(255, 196, 70);
            if (d < 3.2) return rgb(240, 120, 30);
        }
        return CLEAR;
    }

    private static int[] glass(int x, int y) {
        if (x == 0 || y == 0 || x == 31 || y == 31) return rgb(214, 232, 240);
        if (x == 1 || y == 1) return rgb(180, 204, 216);
        // 비스듬한 빛 줄 두 개
        if ((x + y == 12 || x + y == 13) && x > 3 && y > 3) return rgb(236, 246, 252);
        if (x + y == 18 && x > 5 && y > 5) return rgb(236, 246, 252);
        return CLEAR;
    }

    private static int[] craftingSide(int tile, int x, int y) {
        int[] wood = planks(7, x, y);
        if (x < 2 || x > 29 || y < 2 || y > 29) return shade(wood, 0.6);        // 테두리
        if (y >= 6 && y <= 20 && (x == 8 || x == 9)) return rgb(120, 122, 128); // 걸린 망치 자루·쇠
        if (y >= 6 && y <= 8 && x >= 5 && x <= 12) return rgb(150, 152, 158);
        if (y >= 8 && y <= 22 && x >= 20 && x <= 23 && (y % 3 != 0 || x == 20)) return rgb(150, 152, 158);  // 톱날
        return shade(wood, 0.9);
    }

    private static int[] craftingTop(int x, int y) {
        int[] wood = planks(7, x, y);
        if (x < 2 || x > 29 || y < 2 || y > 29) return shade(wood, 0.6);
        if (x == 11 || x == 21 || y == 11 || y == 21) return shade(wood, 0.55);  // 3×3 칸 선
        return shade(wood, 1.05);
    }

    // ---------- 아이템 (16px 그림) ----------
    private static int[] item(int tile, int x, int y) {
        int noise = (int) ((rnd(tile, x, y) - 0.5) * 16);
        boolean handle = x >= 2 && x <= 11 && (x + y == 15 || x + y == 16);
        int[] wood = rgb(150 + noise, 104 + noise, 58 + noise);
        return switch (tile) {
            case 16 -> x >= 3 && x <= 12 && (x + y == 15 || x + y == 16) ? wood : CLEAR;  // 막대기
            case 17 -> {  // 석탄: 울퉁불퉁한 덩어리
                int dx = x - 8, dy = y - 8;
                boolean lump = dx * dx + dy * dy * 1.4 <= 26 + (noise % 5);
                yield lump ? (dx + dy < -3 ? rgb(92, 90, 98) : rgb(46 + noise, 44 + noise, 50 + noise)) : CLEAR;
            }
            case 18, 19 -> {  // 곡괭이: 위쪽 굽은 머리 + 대각선 손잡이
                boolean head = (y == 2 && x >= 5 && x <= 13) || (y == 3 && x >= 4 && x <= 14)
                    || (y >= 4 && y <= 6 && (x == 3 || x == 4 || x == 14 || x == 13))
                    || (y >= 7 && y <= 8 && (x == 3 || x == 14));
                if (head) yield tile == 18 ? rgb(178 + noise, 132 + noise, 80 + noise) : rgb(132 + noise, 132 + noise, 136 + noise);
                yield handle && y >= 4 ? wood : CLEAR;
            }
            case 20 -> {  // 사과
                int dx = x - 8, dy = y - 9;
                if (x == 8 && (y == 2 || y == 3)) yield rgb(110, 72, 36);
                if ((x == 9 || x == 10) && y == 3 || x == 10 && y == 2) yield rgb(70, 150, 60);
                if (dx * dx + dy * dy > 30 || (y == 4 && Math.abs(dx) < 2)) yield CLEAR;
                if (dx == -3 && dy == -2 || dx == -2 && dy == -3) yield rgb(255, 190, 180);
                yield rgb(196 + dy * 3, 36, 40);
            }
            case 21 -> {  // 고기: 분홍 살코기 + 흰 줄무늬 + 뼈 끝
                if ((x == 12 || x == 13) && (y == 3 || y == 4) || x == 11 && y == 5) yield rgb(236, 230, 214);
                int dx = x - 7, dy = y - 9;
                if (dx * dx * 0.8 + dy * dy > 22 || x + y < 7) yield CLEAR;
                if ((x * 3 + y * 2) % 7 == 0) yield rgb(240, 196, 190);
                yield rgb(206 + noise, 84 + noise, 90 + noise);
            }
            case 22, 23 -> {  // 칼: 대각선 날 + 가로 손잡이 막이 + 손잡이
                boolean blade = x >= 5 && x <= 13 && (x + y == 16 || x + y == 17) && y >= 2;
                boolean tip = x == 13 && y == 2 || x == 14 && y == 2;
                boolean guard = (x + y == 14 || x + y == 15) && x >= 3 && x <= 7 && y >= 8 && y <= 12 && Math.abs(x - y + 6) <= 2;
                boolean grip = x >= 2 && x <= 4 && (x + y == 16 || x + y == 17);
                int[] metal = tile == 22 ? rgb(184 + noise, 140 + noise, 86 + noise) : rgb(150 + noise, 150 + noise, 156 + noise);
                if (blade || tip) yield x + y == 16 ? shade(metal, 1.15) : metal;
                if (guard) yield rgb(96, 70, 40);
                yield grip ? wood : CLEAR;
            }
            default -> CLEAR;
        };
    }

    public void bind() {
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, textureId);
    }

    public void cleanup() {
        glDeleteTextures(textureId);
    }
}
