package com.voxelcraft;

/** [NEW] 모든 게임 수치를 한곳에서 관리한다. */
public final class Config {
    private Config() {}

    public static final int WINDOW_WIDTH = 1280;
    public static final int WINDOW_HEIGHT = 720;
    public static final String WINDOW_TITLE = "VoxelCraft";
    public static final float FOV_DEG = 70.0f;
    public static final float NEAR_PLANE = 0.05f;
    public static final float FAR_PLANE = 512.0f;

    public static final int CHUNK_SIZE_X = 16;
    public static final int CHUNK_SIZE_Y = 256;
    public static final int CHUNK_SIZE_Z = 16;
    public static final int SEA_LEVEL = 62;
    public static final int RENDER_DISTANCE = 5;
    public static final int TICKS_PER_SECOND = 20;
    public static final int DAY_LENGTH_TICKS = 24000;

    public static final float PLAYER_WIDTH = 0.6f;
    public static final float PLAYER_HEIGHT = 1.8f;
    public static final float PLAYER_EYE_HEIGHT = 1.62f;
    public static final float SNEAK_HEIGHT = 1.5f;
    public static final float WALK_SPEED = 4.317f;
    public static final float SPRINT_SPEED = 5.612f;
    public static final float SNEAK_SPEED = 1.3f;
    public static final float GRAVITY = 28.0f;
    public static final float JUMP_POWER = 8.4f;
    public static final float REACH_DISTANCE = 4.5f;
    public static final float MOUSE_SENSITIVITY = 0.1f;

    public static final int MAX_HEALTH = 20;
    public static final int MAX_HUNGER = 20;
    public static final float INVINCIBLE_SECONDS = 0.5f;

    // [NEW] 체력·배고픔
    public static final float SAFE_FALL_DISTANCE = 3.0f;      // 이 높이까지는 떨어져도 괜찮음
    public static final float EXHAUSTION_PER_HUNGER = 4.0f;   // 피로가 이만큼 쌓이면 배고픔 1 감소
    public static final float EXHAUSTION_PER_SECOND = 0.008f; // 가만히 있어도 쌓이는 피로 (약 8분에 배고픔 1)
    public static final float EXHAUSTION_PER_SPRINT_METER = 0.1f;
    public static final float EXHAUSTION_PER_JUMP = 0.05f;
    public static final float EXHAUSTION_PER_SPRINT_JUMP = 0.2f;
    public static final float EXHAUSTION_PER_REGEN = 1.0f;    // 체력 1 회복할 때 드는 피로
    public static final float REGEN_INTERVAL_SECONDS = 4.0f;  // 회복·굶주림 피해 간격
    public static final int REGEN_MIN_HUNGER = 18;            // 이 이상이면 체력 회복
    public static final int SPRINT_MIN_HUNGER = 6;            // 이 이하면 달리기 불가
    public static final float EAT_SECONDS = 1.6f;             // 우클릭을 이만큼 누르고 있으면 먹음
    public static final int APPLE_FOOD = 4;
    // [NEW] 몹·전투
    public static final int MEAT_FOOD = 3;           // 날고기는 조금만
    public static final int COOKED_MEAT_FOOD = 8;    // [NEW] 화로에 구우면 든든
    public static final int MAX_PUFFHOGS = 8;
    public static final int MAX_GLOOMLINGS = 4;
    public static final int MAX_CRABS = 4;
    public static final int MAX_SPITTERS = 3;
    public static final int GLOOMLING_DAMAGE = 2;
    public static final float ATTACK_COOLDOWN_SECONDS = 0.45f;
    public static final float KNOCKBACK_SPEED = 7.0f;
    public static final float APPLE_DROP_CHANCE = 0.12f;      // 나뭇잎을 부술 때 사과가 나올 확률
}
