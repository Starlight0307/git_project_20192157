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
