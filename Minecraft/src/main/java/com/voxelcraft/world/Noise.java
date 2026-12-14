package com.voxelcraft.world;

/** [NEW] 지형용 값 노이즈(value noise)와 여러 겹 합치기(fbm). 같은 씨앗·좌표면 늘 같은 값. */
public final class Noise {
    private Noise() {}

    private static long seed = 20192157L;  // [NEW] 월드마다 다른 씨앗 (월드를 열 때 정함)

    public static void setSeed(long value) {
        seed = value;
    }

    public static long getSeed() {
        return seed;
    }

    private static float hash(int x, int y, int z) {
        long h = seed;
        h ^= x * 0x9E3779B97F4A7C15L;
        h = Long.rotateLeft(h, 27) * 0xC2B2AE3D27D4EB4FL;
        h ^= y * 0x165667B19E3779F9L;
        h = Long.rotateLeft(h, 31) * 0x9E3779B97F4A7C15L;
        h ^= z * 0x27D4EB2F165667C5L;
        h ^= h >>> 29;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 32;
        return (h & 0xFFFFFF) / (float) 0xFFFFFF * 2f - 1f;  // -1 ~ 1
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    public static float noise2(float x, float z) {
        int x0 = (int) Math.floor(x), z0 = (int) Math.floor(z);
        float tx = smooth(x - x0), tz = smooth(z - z0);
        float a = lerp(hash(x0, 0, z0), hash(x0 + 1, 0, z0), tx);
        float b = lerp(hash(x0, 0, z0 + 1), hash(x0 + 1, 0, z0 + 1), tx);
        return lerp(a, b, tz);
    }

    public static float noise3(float x, float y, float z) {
        int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), z0 = (int) Math.floor(z);
        float tx = smooth(x - x0), ty = smooth(y - y0), tz = smooth(z - z0);
        float c00 = lerp(hash(x0, y0, z0), hash(x0 + 1, y0, z0), tx);
        float c10 = lerp(hash(x0, y0 + 1, z0), hash(x0 + 1, y0 + 1, z0), tx);
        float c01 = lerp(hash(x0, y0, z0 + 1), hash(x0 + 1, y0, z0 + 1), tx);
        float c11 = lerp(hash(x0, y0 + 1, z0 + 1), hash(x0 + 1, y0 + 1, z0 + 1), tx);
        return lerp(lerp(c00, c10, ty), lerp(c01, c11, ty), tz);
    }

    /** 여러 크기의 노이즈를 겹쳐 자연스러운 굴곡 (-1 ~ 1 근처) */
    public static float fbm2(float x, float z, int octaves) {
        float sum = 0, amplitude = 1, total = 0;
        for (int i = 0; i < octaves; i++) {
            sum += noise2(x, z) * amplitude;
            total += amplitude;
            x *= 2.03f;
            z *= 2.03f;
            amplitude *= 0.5f;
        }
        return sum / total;
    }

    public static float fbm3(float x, float y, float z, int octaves) {
        float sum = 0, amplitude = 1, total = 0;
        for (int i = 0; i < octaves; i++) {
            sum += noise3(x, y, z) * amplitude;
            total += amplitude;
            x *= 2.01f;
            y *= 2.01f;
            z *= 2.01f;
            amplitude *= 0.5f;
        }
        return sum / total;
    }

    /** 0 ~ 1 사이 좌표 해시 (광석·나무 자리 등 무작위 배치) */
    public static float random01(int x, int y, int z) {
        return (hash(x * 7 + 3, y * 13 + 5, z * 11 + 1) + 1f) * 0.5f;
    }
}
