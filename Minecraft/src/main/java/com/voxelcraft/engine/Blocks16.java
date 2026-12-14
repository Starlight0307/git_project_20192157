package com.voxelcraft.engine;

/**
 * [NEW] 블록 텍스처를 16×16 픽셀아트로 그린다 (아틀라스에서 2배로 키워 32px 칸에 들어감).
 * 조화롭게 보이도록 지킨 규칙:
 *  - 블록마다 색은 4~5개만, 이웃한 색끼리 밝기 차이를 작게 (얼룩이 튀지 않게)
 *  - 빛은 늘 왼쪽 위에서: 돌·판자·광석의 윗·왼쪽 가장자리는 밝게, 아래·오른쪽은 어둡게
 *  - 모든 무늬는 16 으로 감싸서 블록끼리 이어 붙여도 경계가 안 보임
 * 원작 그림을 따라 그린 것이 아니라 규칙으로 새로 만든 무늬다.
 */
final class Blocks16 {
    private Blocks16() {}

    private static final int[] CLEAR = {0, 0, 0, 0};

    // 팔레트: 어두운 → 밝은
    private static final int[] GRASS = {0x4B7733, 0x56853A, 0x619241, 0x6C9E48, 0x79AA52};
    private static final int[] DIRT = {0x664630, 0x735038, 0x7F5A40, 0x8B6448, 0x976F52};
    private static final int[] STONE = {0x6B6B6B, 0x777777, 0x828282, 0x8C8C8C, 0x979797};
    private static final int[] COBBLE = {0x4A4A4A, 0x6A6A6A, 0x7A7A7A, 0x898989, 0xA2A2A2};
    private static final int[] SAND = {0xCDBA86, 0xD5C28F, 0xDCC998, 0xE2D0A0, 0xE9D8AA};
    private static final int[] BARK = {0x45311E, 0x523b25, 0x5F452C, 0x6C5034};
    private static final int[] RINGS = {0x8F6E44, 0xA07C4E, 0xB08B5A, 0xBE9966};
    private static final int[] PLANK = {0x6E4F31, 0x86643D, 0x937046, 0x9F7B4F, 0xAC8759};
    private static final int[] LEAF = {0x2D561E, 0x386525, 0x43742C, 0x4F8334, 0x5C923D};
    private static final int[] BEDROCK = {0x262626, 0x3B3B3B, 0x525252, 0x6C6C6C};

    /** 이 클래스가 그리는 블록 타일이면 색, 아니면 null */
    static int[] pixel(int tile, int x, int y) {
        return switch (tile) {
            case 0 -> grassTop(x, y);
            case 1 -> dirt(x, y);
            case 2 -> stone(x, y, 2);
            case 3 -> cobble(x, y);
            case 4 -> sand(x, y);
            case 5 -> logSide(x, y);
            case 6 -> logTop(x, y);
            case 7 -> planks(x, y);
            case 8 -> leaves(x, y);
            case 9 -> ore(x, y, 9, 0x2A2A2A, 0x1A1A1A, 0x4A4A4A);
            case 10 -> ore(x, y, 10, 0xD2A887, 0xA8785A, 0xEACBB2);
            case 12 -> craftingSide(x, y);
            case 14 -> glass(x, y);
            case 15 -> bedrock(x, y);
            case 24 -> grassSide(x, y);
            case 25 -> craftingTop(x, y);
            case 49 -> furnaceFront(x, y, false);
            case 50 -> furnaceFront(x, y, true);
            case 51 -> furnaceSide(x, y);
            case 52 -> furnaceTop(x, y);
            case 53 -> chestFront(x, y);
            case 54 -> chestSide(x, y);
            case 55 -> chestTop(x, y);
            case 56 -> bedTop(x, y);
            case 57 -> bedSide(x, y);
            case 62 -> lava(x, y);
            case 78 -> farmland(x, y);
            case 84 -> starsteelOre(x, y);
            case 90 -> thorn(x, y);
            case 92 -> cactusTop(x, y);
            case 93 -> cactusSide(x, y);
            case 94 -> snow(x, y);
            case 95 -> snowySide(x, y);
            case 96 -> ice(x, y);
            case 91 -> spitterFace(x, y);
            case 72 -> door(x, y, false);
            case 73 -> door(x, y, true);
            case 66 -> crabShell(x, y);
            case 67 -> crabFace(x, y);
            default -> null;
        };
    }

    // ---------- 도우미 ----------
    /** 0~1 난수, 좌표는 16 으로 감쌈 */
    private static float h(int salt, int x, int y) {
        long v = salt * 0x9E3779B97F4A7C15L + (x & 15) * 0xC2B2AE3D27D4EB4FL + (y & 15) * 0x165667B19E3779F9L;
        v ^= v >>> 31;
        v *= 0xBF58476D1CE4E5B9L;
        v ^= v >>> 29;
        return (v >>> 40) / (float) (1L << 24);
    }

    private static int[] c(int rgb) {
        return new int[] {(rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255, 255};
    }

    /** 0~1 값을 팔레트 칸으로 */
    private static int[] pick(int[] palette, float v) {
        int i = (int) (Math.max(0, Math.min(0.999f, v)) * palette.length);
        return c(palette[i]);
    }

    /** 가운데로 몰린 무늬 값: 대부분 중간 색, 가끔 밝고 어두움 (얼룩이 덜 튐) */
    private static float soft(int salt, int x, int y) {
        return (h(salt, x, y) + h(salt + 1, x, y) + h(salt + 7, x >> 1, y >> 1)) / 3f;
    }

    // ---------- 블록 ----------
    private static int[] grassTop(int x, int y) {
        float v = soft(1, x, y);
        if (h(2, x, y) > 0.9f) v += 0.25f;  // 햇빛 받은 풀잎 끝
        return pick(GRASS, (v - 0.2f) * 1.6f);
    }

    private static int[] dirt(int x, int y) {
        if (h(12, x, y) > 0.94f) return c(0xA08A70);        // 작은 돌멩이
        if (h(12, x, y - 1) > 0.94f) return c(0x5A3E2A);    // 돌멩이 아래 그늘
        return pick(DIRT, (soft(11, x, y) - 0.2f) * 1.6f);
    }

    private static int[] grassSide(int x, int y) {
        // 위 2~4줄은 풀, 군데군데 아래로 흘러내림
        int depth = 3 + (h(21, x, 0) > 0.45f ? 1 : 0) + (h(22, x, 0) > 0.8f ? 1 : 0);
        if (y < depth) return pick(GRASS, y == depth - 1 ? 0.15f : (soft(23, x, y) - 0.1f) * 1.5f);
        return dirt(x, y);
    }

    private static int[] stone(int x, int y, int salt) {
        float v = 0.55f * h(salt * 13, x >> 1, y >> 1) + 0.45f * h(salt * 13 + 1, x, y);
        if (h(salt * 13 + 2, x, y) > 0.96f) v = 0.05f;      // 작은 틈
        return pick(STONE, (v - 0.15f) * 1.4f);
    }

    private static final int[][] COBBLE_POINTS = new int[8][];
    static {
        for (int i = 0; i < COBBLE_POINTS.length; i++) {
            COBBLE_POINTS[i] = new int[] {(int) (h(31, i, 0) * 16), (int) (h(32, i, 0) * 16)};
        }
    }

    /** 조약돌: 둥근 돌(보로노이 칸) 사이에 어두운 틈, 돌마다 윗·왼쪽 밝고 아래·오른쪽 어둡게 */
    private static int[] cobble(int x, int y) {
        if (cobbleEdge(x, y)) return c(COBBLE[0]);
        int cell = cobbleCell(x, y);
        boolean lit = cobbleEdge(x - 1, y) || cobbleEdge(x, y - 1);
        boolean dark = cobbleEdge(x + 1, y) || cobbleEdge(x, y + 1);
        int base = 1 + (int) (h(33, cell, 0) * 2.99f);  // 돌마다 1~3
        if (lit) return c(COBBLE[4]);
        if (dark) return c(COBBLE[Math.max(1, base - 1)]);
        return c(COBBLE[h(34, x, y) > 0.85f ? Math.min(3, base + 1) : base]);
    }

    private static float wrapDistance(int x, int y, int[] p) {
        int dx = Math.abs(((x & 15) - p[0])), dy = Math.abs(((y & 15) - p[1]));
        dx = Math.min(dx, 16 - dx);
        dy = Math.min(dy, 16 - dy);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private static int cobbleCell(int x, int y) {
        int best = 0;
        float bestD = Float.MAX_VALUE;
        for (int i = 0; i < COBBLE_POINTS.length; i++) {
            float d = wrapDistance(x, y, COBBLE_POINTS[i]);
            if (d < bestD) {
                bestD = d;
                best = i;
            }
        }
        return best;
    }

    private static boolean cobbleEdge(int x, int y) {
        float first = Float.MAX_VALUE, second = Float.MAX_VALUE;
        for (int[] p : COBBLE_POINTS) {
            float d = wrapDistance(x, y, p);
            if (d < first) {
                second = first;
                first = d;
            } else if (d < second) {
                second = d;
            }
        }
        return second - first < 0.55f;
    }

    private static int[] sand(int x, int y) {
        float v = soft(41, x, y);
        if (h(42, x, y) > 0.95f) v -= 0.3f;  // 드문 어두운 알갱이
        return pick(SAND, (v - 0.25f) * 1.8f);
    }

    /** 나무껍질: 세로 줄무늬 + 깊은 홈 */
    private static int[] logSide(int x, int y) {
        float column = h(51, x, 0);
        float v = 0.6f * column + 0.4f * h(52, x, y >> 2);
        if ((x % 4 == 1) && h(53, x, y >> 1) > 0.3f) v = 0.02f;
        return pick(BARK, v);
    }

    /** 원목 단면: 네모난 나이테 + 바깥 껍질 */
    private static int[] logTop(int x, int y) {
        if (x == 0 || y == 0 || x == 15 || y == 15) return pick(BARK, h(61, x, y) * 0.8f + 0.1f);
        float d = Math.max(Math.abs(x - 7.5f), Math.abs(y - 7.5f));
        int ring = (int) d;
        if (ring == 0) return c(RINGS[3]);
        float v = ring % 2 == 0 ? 0.65f : 0.35f;
        if (h(62, x, y) > 0.85f) v -= 0.2f;
        return pick(RINGS, v);
    }

    /** 판자: 4줄 널빤지, 줄마다 이음매 위치가 다르고 윗줄은 살짝 밝게 */
    private static int[] planks(int x, int y) {
        int board = y / 4, row = y % 4;
        if (row == 3) return c(PLANK[0]);                 // 널빤지 사이 틈
        int joint = (board * 7 + 3) % 16;
        if (x == joint) return c(PLANK[0]);               // 이음매
        if (x == (joint + 1) % 16) return c(PLANK[1]);    // 이음매 옆 그늘
        int level = 2;
        if (row == 0) level = 3;
        if (h(71, x >> 1, y) > 0.75f) level++;
        if (h(72, x, y) > 0.9f) level--;
        return c(PLANK[Math.max(1, Math.min(4, level))]);
    }

    private static int[] leaves(int x, int y) {
        float v = 0.5f * h(81, x, y) + 0.5f * h(82, x >> 1, y >> 1);
        if (h(83, x, y) < 0.1f) return CLEAR;             // 잎 사이 틈
        if (h(83, x - 1, y - 1) < 0.1f) v += 0.25f;        // 틈 오른쪽 아래 잎은 밝게 (빛이 들어옴)
        return pick(LEAF, v);
    }

    /** 광석: 돌 바탕에 2~3픽셀 덩어리 4개, 덩어리마다 윗·왼쪽 밝음 */
    private static int[] ore(int x, int y, int salt, int mid, int dark, int light) {
        int[][] spots = {{2, 2}, {9, 1}, {5, 7}, {11, 9}, {2, 12}, {8, 13}};
        for (int i = 0; i < spots.length; i++) {
            int dx = x - spots[i][0], dy = y - spots[i][1];
            // 3×3 덩어리에서 모서리 하나씩 깎아 둥글게
            boolean inside = dx >= 0 && dx <= 2 && dy >= 0 && dy <= 2 && !(dx == (i % 2) * 2 && dy == ((i / 2) % 2) * 2);
            if (inside) {
                if (dx == 0 || dy == 0) return c(light);
                if (dx == 2 || dy == 2) return c(dark);
                return c(mid);
            }
        }
        return stone(x, y, salt);
    }

    private static int[] bedrock(int x, int y) {
        return pick(BEDROCK, 0.5f * h(91, x, y) + 0.5f * h(92, x >> 1, y >> 1));
    }

    private static int[] glass(int x, int y) {
        if (x == 0 || y == 0) return c(0xE6F4F6);
        if (x == 15 || y == 15) return c(0xA9C4CA);
        if ((x - y == 4 && x >= 5 && x <= 9) || (x - y == 6 && x >= 8 && x <= 10)) return new int[] {255, 255, 255, 190};
        return CLEAR;
    }

    // ---------- [NEW] 화로: 매끈한 돌 테두리 + 앞면 불구멍 ----------
    private static int[] furnaceSide(int x, int y) {
        if (y == 0 || x == 0) return c(COBBLE[4]);
        if (y == 15 || x == 15) return c(COBBLE[1]);
        if (y == 1 || y == 14) return c(COBBLE[2]);
        return stone(x, y, 5);
    }

    private static int[] furnaceTop(int x, int y) {
        if (x == 0 || y == 0 || x == 15 || y == 15) return c(COBBLE[1]);
        if (x == 1 || y == 1) return c(COBBLE[4]);
        return stone(x, y, 6);
    }

    private static int[] furnaceFront(int x, int y, boolean lit) {
        if (y >= 3 && y <= 4 && x >= 5 && x <= 10) return c(0x2A2A2A);          // 위쪽 바람구멍
        if (x >= 4 && x <= 11 && y >= 8 && y <= 13) {
            if (y == 8 || x == 4) return c(0x1A1A1A);                            // 구멍 안쪽 그늘
            if (!lit) return c(0x262626);
            float heat = (y - 8) / 5f + h(111, x, y) * 0.5f;                     // 아래로 갈수록 뜨거움
            return c(heat > 1.1f ? 0xFFE27A : heat > 0.8f ? 0xFFAA33 : heat > 0.5f ? 0xE0641C : 0x5A1E0C);
        }
        if (y == 7 && x >= 3 && x <= 12) return c(COBBLE[4]);                    // 구멍 위 턱 (밝음)
        if (y == 14 && x >= 3 && x <= 12) return c(COBBLE[1]);
        return furnaceSide(x, y);
    }

    // ---------- [NEW] 상자: 판자 + 어두운 테 + 뚜껑 선 + 쇠 모서리 ----------
    private static int[] chestSide(int x, int y) {
        boolean corner = (x <= 1 || x >= 14) && (y <= 1 || y >= 14);
        if (corner) return c(x <= 1 && y <= 1 ? 0xC9C9C9 : 0x8C8C8C);
        if (x == 0 || x == 15 || y == 0 || y == 15) return c(PLANK[0]);
        if (y == 5) return c(PLANK[0]);                                         // 뚜껑 이음선
        if (y == 4) return c(PLANK[4]);
        return c(PLANK[(h(121, x >> 1, y) > 0.7f ? 3 : 2)]);
    }

    private static int[] chestFront(int x, int y) {
        if (x >= 7 && x <= 8 && y >= 4 && y <= 7) return c(y == 4 ? 0xE6E6E6 : y == 7 ? 0x7A7A7A : 0xBDBDBD);  // 자물쇠
        if ((x == 6 || x == 9) && y >= 4 && y <= 7) return c(0x3A2A1A);
        return chestSide(x, y);
    }

    private static int[] chestTop(int x, int y) {
        if (x == 0 || x == 15 || y == 0 || y == 15) return c(PLANK[0]);
        if (x == 1 || y == 1) return c(PLANK[4]);
        return c(PLANK[(h(122, x, y >> 1) > 0.75f ? 3 : 2)]);
    }

    // ---------- [NEW] 침대: 흰 베개 + 청록 이불(바느질 무늬), 옆은 이불 끝 + 나무 틀 ----------
    private static final int[] BLANKET = {0x1F6E6A, 0x26807B, 0x2E918B, 0x38A29B};

    private static int[] bedTop(int x, int y) {
        if (x == 0 || x == 15) return c(PLANK[1]);
        if (y <= 4) {                                                            // 베개
            if (y == 0 || y == 4 || x == 1 || x == 14) return c(0xC9C2B2);
            return c(y == 1 ? 0xFBF8F0 : 0xEDE7DA);
        }
        if ((x + y) % 4 == 0) return c(BLANKET[3]);                              // 바느질 마름모
        return c(BLANKET[y == 5 ? 0 : (h(131, x, y) > 0.8f ? 1 : 2)]);
    }

    private static int[] bedSide(int x, int y) {
        if (y <= 5) return c(BLANKET[y == 0 ? 3 : y == 5 ? 0 : 2]);             // 이불이 옆으로 늘어짐
        if (y <= 10) return c(y == 6 ? PLANK[4] : y == 10 ? PLANK[0] : PLANK[2]); // 나무 틀
        if (x <= 2 || x >= 13) return c(x == 0 || x == 13 ? PLANK[3] : PLANK[1]); // 다리
        return c(0x2B2017);                                                      // 침대 밑 그늘
    }

    // ---------- [NEW] 용암: 뜨거운 덩어리 사이로 밝은 줄기 ----------
    private static final int[] LAVA = {0xA8320C, 0xC94916, 0xE8691F, 0xFF922F, 0xFFC45A};

    private static int[] lava(int x, int y) {
        float v = soft(141, x, y);
        if (h(142, x, y) > 0.9f || h(142, x - 1, y) > 0.9f) v += 0.3f;
        return pick(LAVA, (v - 0.2f) * 1.6f);
    }

    // ---------- [NEW] 바위게: 청회색 등딱지(판 무늬) / 앞면에 자루 눈 ----------
    private static final int[] SHELL = {0x45505A, 0x55626C, 0x66737C, 0x77858D, 0x8C9AA1};

    private static int[] crabShell(int x, int y) {
        boolean seam = (x % 6 == 0) || (y % 6 == 0);
        if (seam) return c(SHELL[0]);
        boolean lit = x % 6 == 1 || y % 6 == 1;
        return c(SHELL[lit ? 4 : (h(151, x, y) > 0.7f ? 3 : 2)]);
    }

    private static int[] crabFace(int x, int y) {
        if ((x == 4 || x == 11) && y >= 3 && y <= 6) return c(y == 3 ? 0xF2F2F2 : 0x111111);  // 눈
        if (y >= 10 && y <= 11 && x >= 5 && x <= 10) return c(0x2A1E1E);                         // 입
        return crabShell(x, y);
    }

    /** [NEW] 별철 광석: 돌 바탕에 청록·보라 별 모양 반짝이 (십자 4픽셀 + 가운데 흰 점) */
    private static int[] starsteelOre(int x, int y) {
        int[][] stars = {{3, 3}, {11, 2}, {7, 8}, {13, 11}, {3, 12}};
        for (int i = 0; i < stars.length; i++) {
            int dx = Math.abs(x - stars[i][0]), dy = Math.abs(y - stars[i][1]);
            if (dx == 0 && dy == 0) return c(0xF2FFFF);
            if (dx + dy == 1) return c(i % 2 == 0 ? 0x5FE6E0 : 0xA58CFF);
            if (dx == 1 && dy == 1) return c(i % 2 == 0 ? 0x2E8C9A : 0x5E4AB0);
        }
        return stone(x, y, 84);
    }

    // ---------- [NEW] 사막·설원 ----------
    private static int[] cactusSide(int x, int y) {
        if (x == 0 || x == 15) return c(0x1F4A1C);                                   // 세로 골 그늘
        if ((x == 4 || x == 11) && y % 4 == 1) return c(0xE8E8C0);                    // 가시
        return c(x == 1 || x == 2 ? 0x6FA84A : h(191, x, y >> 2) > 0.7f ? 0x4E8A38 : 0x3F7A2E);
    }

    private static int[] cactusTop(int x, int y) {
        float d = Math.max(Math.abs(x - 7.5f), Math.abs(y - 7.5f));
        if (d > 6.5f) return c(0x2E6428);
        return c(d < 2 ? 0x8CC060 : (x + y) % 5 == 0 ? 0xE8E8C0 : 0x5E9C42);
    }

    private static final int[] SNOW = {0xD8E2EC, 0xE4ECF3, 0xEEF3F8, 0xF7FAFC};

    private static int[] snow(int x, int y) {
        return pick(SNOW, soft(201, x, y) * 1.3f - 0.1f);
    }

    private static int[] snowySide(int x, int y) {
        int depth = 3 + (h(202, x, 0) > 0.5f ? 1 : 0) + (h(203, x, 0) > 0.85f ? 1 : 0);
        if (y < depth) return y == depth - 1 ? c(0xC4D0DC) : snow(x, y);
        return dirt(x, y);
    }

    private static int[] ice(int x, int y) {
        if ((x - y == 3 || x - y == 4) && x > 5 && x < 13) return c(0xE6F4FF);         // 반짝이는 금
        if (x + y == 18 && x > 6 && x < 14) return c(0x9CC4EE);
        return c(h(204, x >> 1, y >> 1) > 0.6f ? 0xA8CCF0 : 0x8FB8E6);
    }

    /** [NEW] 가시쏘개: 짙은 초록 줄기 껍질에 밝은 가시 점 */
    private static int[] thorn(int x, int y) {
        if ((x * 5 + y * 3) % 9 == 0) return c(0xD9E8A0);       // 가시 끝
        if ((x * 5 + y * 3) % 9 == 1) return c(0x2C4A1E);       // 가시 그늘
        return c(x % 4 == 0 ? 0x2F5A22 : h(181, x, y) > 0.7f ? 0x4C8434 : 0x3E7029);
    }

    private static int[] spitterFace(int x, int y) {
        if (y >= 9 && y <= 12 && x >= 5 && x <= 10) return c(y == 9 ? 0x1A0A0A : 0x4A1414);   // 둥근 입
        if (y >= 4 && y <= 6 && (x == 4 || x == 11)) return c(y == 4 ? 0xFFF4B0 : 0xE0B020);   // 노란 눈
        return thorn(x, y);
    }

    /** [NEW] 밭: 어둡고 촉촉한 흙에 가로 고랑 4줄 */
    private static int[] farmland(int x, int y) {
        if (y % 4 == 0) return c(0x3E2A1A);                      // 고랑 그늘
        if (y % 4 == 1) return c(h(171, x, y) > 0.6f ? 0x6E4C32 : 0x5E412B);  // 이랑 윗면 (밝음)
        return c(h(172, x, y) > 0.8f ? 0x553A26 : 0x4A3322);
    }

    /** [NEW] 나무 문: 테두리 + 세로 널빤지. 위칸엔 네 칸 창(투명), 아래칸엔 쇠 손잡이 */
    private static int[] door(int x, int y, boolean upper) {
        if (x == 0 || x == 15 || (upper && y == 0) || (!upper && y == 15)) return c(PLANK[0]);
        if (x == 1 || (upper && y == 1)) return c(PLANK[4]);
        if (upper && x >= 3 && x <= 12 && y >= 3 && y <= 10) {
            if (x == 7 || x == 8 || y == 6 || y == 7) return c(PLANK[1]);  // 창살
            return CLEAR;                                               // 유리 없는 창
        }
        if (!upper && x >= 11 && x <= 12 && y >= 2 && y <= 4) return c(y == 2 ? 0xD6D6D6 : 0x8A8A8A);  // 손잡이
        if (x % 5 == 0) return c(PLANK[1]);                                                          // 널빤지 사이
        return c(PLANK[h(161, x, y >> 2) > 0.7f ? 3 : 2]);
    }

    private static int[] craftingTop(int x, int y) {
        if (x == 0 || y == 0 || x == 15 || y == 15) return c(PLANK[0]);
        if (x == 1 || y == 1) return c(PLANK[4]);
        if (x == 5 || x == 10 || y == 5 || y == 10) return c(PLANK[1]);  // 3×3 칸 줄
        return planks(x, y);
    }

    /** 제작대 옆: 두꺼운 윗판, 네 다리, 가운데 망치와 톱 그림 */
    private static int[] craftingSide(int x, int y) {
        if (y == 0) return c(PLANK[4]);
        if (y <= 2) return c(y == 2 ? PLANK[0] : PLANK[2]);
        if (x <= 1 || x >= 14) return c(x == 0 || x == 14 ? PLANK[1] : PLANK[0]);  // 다리
        // 망치: 머리(회색) + 손잡이
        if (y >= 5 && y <= 6 && x >= 3 && x <= 6) return c(y == 5 ? 0xB4B4B4 : 0x7A7A7A);
        if (x == 5 && y >= 7 && y <= 12) return c(0x5A3F25);
        // 톱: 날(회색, 아래 톱니) + 손잡이
        if (x >= 9 && x <= 12 && y >= 5 && y <= 10) {
            if (x == 12 && y % 2 == 0) return planks(x, y);
            return c(x == 9 ? 0xC4C4C4 : 0x8E8E8E);
        }
        if (x >= 9 && x <= 11 && y == 11) return c(0x5A3F25);
        return c(h(101, x, y) > 0.8f ? PLANK[1] : PLANK[2]);
    }
}
