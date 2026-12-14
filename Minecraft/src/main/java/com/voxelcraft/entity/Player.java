package com.voxelcraft.entity;

import com.voxelcraft.Config;
import com.voxelcraft.engine.Camera;
import com.voxelcraft.engine.Sound;
import com.voxelcraft.engine.Window;
import com.voxelcraft.item.Inventory;
import com.voxelcraft.item.ItemStack;
import com.voxelcraft.item.ItemType;
import com.voxelcraft.world.BlockType;
import com.voxelcraft.world.World;

import java.util.Random;

import static org.lwjgl.glfw.GLFW.*;

/** [NEW] 카메라 이동, 중력, 축별 AABB 충돌과 블록 상호작용을 담당한다. */
public final class Player {
    private final World world;
    private final Camera camera;
    private final Inventory inventory;
    private final Vitals vitals = new Vitals();  // [NEW] 체력·배고픔
    private final Random random = new Random();
    private float fallStartY;      // [NEW] 공중에 뜬 뒤 가장 높았던 곳 (낙하 피해 계산)
    private float eatSeconds;      // [NEW] 우클릭으로 먹고 있는 시간
    private float velocityY;
    private boolean isOnGround;
    private boolean craftingTableRequested;  // [NEW] 제작대를 우클릭했는지 (Main 이 3×3 제작 창을 엶)
    private boolean leftMouseWasDown;
    private boolean rightMouseWasDown;
    private float miningSeconds;
    private String miningBlockKey = "";
    // [NEW] 팔 동작: 휘두르기 진행(초, 0 이면 쉬는 중), 걸은 거리(흔들림), 캐는 블록·진행도(금 표시)
    private static final float SWING_SECONDS = 0.3f;
    private float swingSeconds;
    // [NEW] 전투: 몹 목록, 다음 공격까지 남은 시간, 맞아서 밀려나는 속도
    private MobManager mobs;
    private float attackCooldown;
    private float knockX;
    private float knockZ;
    private float digSoundSeconds;  // [NEW] 캐는 소리 간격
    private float stepDistance;     // [NEW] 발소리 간격
    // [NEW] W 두 번 눌러 달리기: W 를 뗀 시각, 달리기 잠금(W 를 떼거나 멈추면 풀림)
    private static final double DOUBLE_TAP_SECONDS = 0.3;
    private double lastForwardRelease = -10;
    private boolean forwardWasDown;
    private boolean sprintLatched;
    private boolean sneaking;
    private float eyeDrop;
    private float fovScale = 1.0f;
    private float walkDistance;
    private int[] miningTarget;
    private float miningProgress;

    public Player(World world, Camera camera, Inventory inventory) {
        this.world = world;
        this.camera = camera;
        this.inventory = inventory;
    }

    public void handleInput(Window window, float deltaSeconds) {
        if (swingSeconds > 0) {
            swingSeconds += deltaSeconds;
            if (swingSeconds >= SWING_SECONDS) swingSeconds = 0;
        }
        if (window.isCursorLocked() && window.isMouseButtonDown(GLFW_MOUSE_BUTTON_LEFT) && swingSeconds == 0) swing();
        if (window.isCursorLocked()) {
            double[] mouseDelta = new double[2];
            window.consumeMouseDelta(mouseDelta);
            // [NEW] 마우스 오른쪽 = 오른쪽으로 돌기, 마우스 위 = 위 보기 (예전엔 둘 다 반대였음)
            camera.rotate((float) mouseDelta[0], (float) -mouseDelta[1]);

            float forwardInput = 0.0f;
            float rightInput = 0.0f;
            if (window.isKeyDown(GLFW_KEY_W)) forwardInput += 1.0f;
            if (window.isKeyDown(GLFW_KEY_S)) forwardInput -= 1.0f;
            if (window.isKeyDown(GLFW_KEY_D)) rightInput += 1.0f;
            if (window.isKeyDown(GLFW_KEY_A)) rightInput -= 1.0f;

            float yawRadians = (float) Math.toRadians(camera.getYaw());
            boolean forwardDown = window.isKeyDown(GLFW_KEY_W);
            double now = glfwGetTime();
            if (forwardDown && !forwardWasDown && now - lastForwardRelease < DOUBLE_TAP_SECONDS) sprintLatched = true;
            if (!forwardDown && forwardWasDown) lastForwardRelease = now;
            if (!forwardDown) sprintLatched = false;
            forwardWasDown = forwardDown;
            sneaking = window.isKeyDown(GLFW_KEY_LEFT_SHIFT) || window.isKeyDown(GLFW_KEY_RIGHT_SHIFT);
            boolean sprinting = (window.isKeyDown(GLFW_KEY_LEFT_CONTROL) || sprintLatched) && !sneaking && vitals.canSprint() && forwardInput > 0;
            if (!vitals.canSprint()) sprintLatched = false;
            // 앉으면 눈이 0.15 내려가고, 달리면 시야가 10% 넓어짐 (부드럽게)
            float blend = Math.min(1, deltaSeconds * 12);
            eyeDrop += ((sneaking ? 0.15f : 0) - eyeDrop) * blend;
            fovScale += ((sprinting ? 1.1f : 1.0f) - fovScale) * blend;
            camera.setEyeDrop(eyeDrop);
            camera.setFovScale(fovScale);
            float speed = sprinting
                ? Config.SPRINT_SPEED
                : sneaking
                    ? Config.SNEAK_SPEED
                    : Config.WALK_SPEED;
            // 앞 = (cos yaw, sin yaw), 오른쪽 = (-sin yaw, cos yaw) — 카메라 오른쪽 벡터(front × up)와 같은 방향
            float moveX = (float) ((Math.cos(yawRadians) * forwardInput - Math.sin(yawRadians) * rightInput) * speed * deltaSeconds);
            float moveZ = (float) ((Math.sin(yawRadians) * forwardInput + Math.cos(yawRadians) * rightInput) * speed * deltaSeconds);
            moveHorizontal(moveX, moveZ);
            if (isOnGround) {
                float moved = (float) Math.hypot(moveX, moveZ);
                walkDistance += moved;
                stepDistance += moved;
                if (stepDistance > 1.7f) {
                    stepDistance = 0;
                    float feet = camera.getPosition().y - Config.PLAYER_HEIGHT - 0.1f;
                    BlockType under = world.getBlock((int) Math.floor(camera.getPosition().x), (int) Math.floor(feet), (int) Math.floor(camera.getPosition().z));
                    if (under.isSolid()) Sound.play(Sound.forBlock(under, 2), camera.getPosition().x, feet, camera.getPosition().z, sneaking ? 0.2f : 0.45f);
                }
            }
            if (sprinting) vitals.addExhaustion((float) Math.hypot(moveX, moveZ) * Config.EXHAUSTION_PER_SPRINT_METER);
        }

        if (window.isCursorLocked()) {
            World.RaycastHit hit = world.raycast(
                camera.getPosition(),
                camera.getFront(),
                Config.REACH_DISTANCE
            );
            // [NEW] 블록보다 가까이 몹이 있으면 블록 대신 몹을 때림 (누르고 있으면 쿨다운마다)
            attackCooldown = Math.max(0, attackCooldown - deltaSeconds);
            Mob targetMob = mobs == null ? null : mobs.raycast(camera.getPosition(), camera.getFront(), Config.REACH_DISTANCE);
            boolean aimingMob = targetMob != null && (hit == null || mobs.getLastRayDistance() < hit.distance());
            if (aimingMob && window.isMouseButtonDown(GLFW_MOUSE_BUTTON_LEFT) && attackCooldown <= 0) {
                ItemStack held = inventory.getSelected();
                int damage = held == null || held.isEmpty() ? 1 : held.getType().getAttackDamage();
                mobs.attack(targetMob, damage, camera.getFront());
                attackCooldown = Config.ATTACK_COOLDOWN_SECONDS;
                swing();
            }
            if (hit != null && !aimingMob) {
                boolean isLeftDown = window.isMouseButtonDown(GLFW_MOUSE_BUTTON_LEFT);
                String blockKey = hit.blockX() + "," + hit.blockY() + "," + hit.blockZ();
                if (isLeftDown) {
                    if (hit.blockType() != BlockType.BEDROCK) {
                        if (!blockKey.equals(miningBlockKey)) {
                            miningBlockKey = blockKey;
                            miningSeconds = 0.0f;
                        }
                        miningSeconds += deltaSeconds;
                        miningTarget = new int[] {hit.blockX(), hit.blockY(), hit.blockZ()};
                        miningProgress = miningSeconds / getMiningSeconds(hit.blockType());
                        digSoundSeconds -= deltaSeconds;
                        if (digSoundSeconds <= 0) {
                            digSoundSeconds = 0.25f;
                            Sound.play(Sound.forBlock(hit.blockType(), 0), hit.blockX() + 0.5f, hit.blockY() + 0.5f, hit.blockZ() + 0.5f, 0.5f);
                        }
                        if (miningSeconds >= getMiningSeconds(hit.blockType())) {
                            world.setBlock(hit.blockX(), hit.blockY(), hit.blockZ(), BlockType.AIR);
                            Sound.play(Sound.forBlock(hit.blockType(), 1), hit.blockX() + 0.5f, hit.blockY() + 0.5f, hit.blockZ() + 0.5f, 0.9f);
                            dropUnsupportedTorches(hit.blockX(), hit.blockY(), hit.blockZ());
                            // [NEW] 부순 블록을 아이템으로 받는다 (곡괭이 등급이 모자라면 없음)
                            ItemType drop = ItemType.dropOf(hit.blockType(), inventory.getHeldPickaxeTier());
                            float cx = hit.blockX() + 0.5f, cy = hit.blockY() + 0.3f, cz = hit.blockZ() + 0.5f;
                            if (drop != null && drops != null) drops.spawn(drop, 1, cx, cy, cz);  // [NEW] 땅에 떨어짐
                            // [NEW] 나뭇잎에서 가끔 사과
                            if (hit.blockType() == BlockType.OAK_LEAVES && random.nextFloat() < Config.APPLE_DROP_CHANCE) {
                                if (drops != null) drops.spawn(ItemType.APPLE, 1, cx, cy, cz);
                            }
                            miningSeconds = 0.0f;
                            miningBlockKey = "";
                            miningTarget = null;
                        }
                    }
                } else {
                    miningSeconds = 0.0f;
                    miningBlockKey = "";
                    miningTarget = null;
                }
                boolean isRightDown = window.isMouseButtonDown(GLFW_MOUSE_BUTTON_RIGHT);
                if (isRightDown && !rightMouseWasDown) {
                    if (hit.blockType() == BlockType.CRAFTING_TABLE) {
                        craftingTableRequested = true;
                    } else if (!holdingFood()) {  // 음식은 놓지 않고 먹음 (updateEating)
                        placeHeldBlock(hit.previousX(), hit.previousY(), hit.previousZ());
                        swing();
                    }
                }
                rightMouseWasDown = isRightDown;
            } else {
                miningTarget = null;
                miningSeconds = 0.0f;
                miningBlockKey = "";
            }
            leftMouseWasDown = window.isMouseButtonDown(GLFW_MOUSE_BUTTON_LEFT);
            updateEating(window.isMouseButtonDown(GLFW_MOUSE_BUTTON_RIGHT), deltaSeconds);

            if (window.isKeyDown(GLFW_KEY_SPACE) && isOnGround) {
                velocityY = Config.JUMP_POWER;
                isOnGround = false;
                vitals.addExhaustion(fovScale > 1.05f ? Config.EXHAUSTION_PER_SPRINT_JUMP : Config.EXHAUSTION_PER_JUMP);
            }
        }
    }

    public void fixedTick(float deltaSeconds) {
        if (vitals.isDead()) return;
        vitals.tick(deltaSeconds);
        velocityY -= Config.GRAVITY * deltaSeconds;
        moveVertical(velocityY * deltaSeconds);
        if (knockX != 0 || knockZ != 0) {
            moveHorizontal(knockX * deltaSeconds, knockZ * deltaSeconds);
            float decay = (float) Math.exp(-8 * deltaSeconds);
            knockX = Math.abs(knockX) < 0.05f ? 0 : knockX * decay;
            knockZ = Math.abs(knockZ) < 0.05f ? 0 : knockZ * decay;
        }
        // [NEW] 낙하 높이: 땅이나 물에 있으면 지금 높이부터 다시 잼
        float y = camera.getPosition().y;
        BlockType atFeet = world.getBlock((int) Math.floor(camera.getPosition().x),
            (int) Math.floor(y - Config.PLAYER_HEIGHT + 0.1f), (int) Math.floor(camera.getPosition().z));
        if (isOnGround || atFeet == BlockType.WATER) fallStartY = y;
        else fallStartY = Math.max(fallStartY, y);

        world.loadNearbyChunks(
            (int) Math.floor(camera.getPosition().x / 16.0),
            (int) Math.floor(camera.getPosition().z / 16.0)
        );
    }

    /** [NEW] 손에 든 블록 아이템을 놓고 하나 줄인다. 내 몸이 있는 칸에는 놓지 않는다 */
    private void placeHeldBlock(int x, int y, int z) {
        ItemStack held = inventory.getSelected();
        if (held == null || held.getType().getBlock() == null) return;
        if (world.getBlock(x, y, z) != BlockType.AIR && world.getBlock(x, y, z) != BlockType.WATER) return;
        float half = Config.PLAYER_WIDTH / 2.0f;
        float feet = camera.getPosition().y - Config.PLAYER_HEIGHT;  // 이 프로젝트는 카메라 높이 - 키 = 발 위치로 충돌을 잼
        boolean overlapsBody = x + 1 > camera.getPosition().x - half && x < camera.getPosition().x + half
            && z + 1 > camera.getPosition().z - half && z < camera.getPosition().z + half
            && y + 1 > feet && y < feet + Config.PLAYER_HEIGHT;
        if (overlapsBody && held.getType().getBlock().isSolid()) return;
        if (held.getType().getBlock() == BlockType.TORCH && !world.isTorchSupported(x, y, z)) return;  // [NEW] 허공에는 못 붙임
        world.setBlock(x, y, z, held.getType().getBlock());
        Sound.play(Sound.Effect.PLACE, x + 0.5f, y + 0.5f, z + 0.5f, 0.8f);
        inventory.consumeSelected();
    }

    private boolean holdingFood() {
        ItemStack held = inventory.getSelected();
        return held != null && held.getType().getFoodValue() > 0;
    }

    /** [NEW] 음식을 들고 우클릭을 누르고 있으면 EAT_SECONDS 뒤에 먹는다 (배가 가득이면 못 먹음) */
    private void updateEating(boolean rightDown, float deltaSeconds) {
        if (!rightDown || !holdingFood() || !vitals.canEat()) {
            eatSeconds = 0;
            return;
        }
        eatSeconds += deltaSeconds;
        if (eatSeconds >= Config.EAT_SECONDS) {
            vitals.eat(inventory.getSelected().getType().getFoodValue());
            Sound.play(Sound.Effect.EAT, camera.getPosition().x, camera.getPosition().y, camera.getPosition().z, 0.8f);
            inventory.consumeSelected();
            eatSeconds = 0;
        }
    }

    /** 먹는 중이면 0~1 진행도, 아니면 0 */
    public float getEatProgress() {
        return eatSeconds / Config.EAT_SECONDS;
    }

    /** [NEW] 부순 블록에 붙어 있던 횃불(위·옆)이 기댈 곳을 잃으면 떨어져 인벤토리로 */
    private void dropUnsupportedTorches(int x, int y, int z) {
        int[][] around = {{0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int[] d : around) {
            int tx = x + d[0], ty = y + d[1], tz = z + d[2];
            if (world.getBlock(tx, ty, tz) == BlockType.TORCH && !world.isTorchSupported(tx, ty, tz)) {
                world.setBlock(tx, ty, tz, BlockType.AIR);
                if (drops != null) drops.spawn(ItemType.TORCH, 1, tx + 0.5f, ty + 0.2f, tz + 0.5f);
            }
        }
    }

    private DroppedItems drops;

    public void setDrops(DroppedItems drops) {
        this.drops = drops;
    }

    /** [NEW] Q: 들고 있는 아이템 하나를 앞으로 던짐 */
    public void dropHeld() {
        ItemStack held = inventory.getSelected();
        if (held == null || held.isEmpty() || drops == null) return;
        drops.toss(held.getType(), 1, camera.getPosition(), camera.getFront(), 5);
        inventory.consumeSelected();
        swing();
    }

    /** [NEW] 쓰러지면 가방의 모든 아이템이 둘레에 흩어짐 */
    public void scatterInventory() {
        if (drops == null) return;
        org.joml.Vector3f p = camera.getPosition();
        for (int i = 0; i < Inventory.SIZE; i++) {
            ItemStack stack = inventory.get(i);
            if (stack == null || stack.isEmpty()) continue;
            drops.spawn(stack.getType(), stack.getCount(), p.x, p.y - 1.2f, p.z);
            inventory.set(i, null);
        }
    }

    public void setMobs(MobManager mobs) {
        this.mobs = mobs;
    }

    /** [NEW] 몹에게 맞음: 피해 + (dirX, dirZ) 쪽으로 밀려남. 무적 시간이면 아무 일 없음 */
    public void hurtBy(int amount, float dirX, float dirZ) {
        int before = vitals.getHealth();
        vitals.damage(amount, false);
        if (vitals.getHealth() == before) return;
        Sound.play(Sound.Effect.PLAYER_HURT, camera.getPosition().x, camera.getPosition().y, camera.getPosition().z, 0.8f);
        float length = (float) Math.hypot(dirX, dirZ);
        if (length > 0.001f) {
            knockX = dirX / length * Config.KNOCKBACK_SPEED;
            knockZ = dirZ / length * Config.KNOCKBACK_SPEED;
        }
        if (isOnGround) {
            velocityY = 5.0f;
            isOnGround = false;
        }
    }

    /** [NEW] 팔을 한 번 휘두른다 (치기·놓기) */
    public void swing() {
        swingSeconds = 0.0001f;
    }

    /** [NEW] 휘두르기 0~1 (쉬는 중이면 0) */
    public float getSwingProgress() {
        return swingSeconds / SWING_SECONDS;
    }

    public float getWalkDistance() { return walkDistance; }

    /** [NEW] 지금 캐는 블록 좌표(없으면 null)와 0~1 진행도 */
    public int[] getMiningTarget() { return miningTarget; }
    public float getMiningProgress() { return miningProgress; }
    public boolean isOnGround() { return isOnGround; }

    public Vitals getVitals() {
        return vitals;
    }

    /** [NEW] 시작 지점(8, 8) 맨 위 블록 위에 세운다 (물 위면 물 위) */
    public void placeAtSpawn() {
        int top = Config.CHUNK_SIZE_Y - 1;
        while (top > 0 && world.getBlock(8, top, 8) == BlockType.AIR) top--;
        camera.getPosition().set(8.5f, top + 1 + Config.PLAYER_HEIGHT, 8.5f);
        velocityY = 0;
        fallStartY = camera.getPosition().y;
    }

    /** [NEW] 시작 지점에서 다시 시작 (체력·배고픔 가득) */
    public void respawn() {
        placeAtSpawn();
        eatSeconds = 0;
        vitals.reset();
    }

    /** 한 번 읽으면 지움 */
    public boolean takeCraftingTableRequest() {
        boolean requested = craftingTableRequested;
        craftingTableRequested = false;
        return requested;
    }

    private float getMiningSeconds(BlockType blockType) {
        // [NEW] 돌 종류는 곡괭이가 빠름: 맨손 3초, 나무 곡괭이 1초, 돌 곡괭이 0.6초
        if (ItemType.needsPickaxe(blockType)) {
            return switch (inventory.getHeldPickaxeTier()) {
                case 0 -> 3.0f;
                case 1 -> 1.0f;
                default -> 0.6f;
            };
        }
        return switch (blockType) {
            case BEDROCK -> 100.0f;
            case STONE, COAL_ORE, IRON_ORE -> 1.2f;
            case OAK_LOG -> 1.0f;
            case OAK_PLANKS, CRAFTING_TABLE -> 0.8f;
            case GLASS -> 0.25f;
            case OAK_LEAVES -> 0.2f;
            default -> 0.5f;
        };
    }

    private void moveHorizontal(float moveX, float moveZ) {
        if (moveX != 0.0f) {
            float nextX = camera.getPosition().x + moveX;
            if (!hasCollision(nextX, camera.getPosition().y - Config.PLAYER_HEIGHT + 0.05f,
                camera.getPosition().z) && !wouldFallOffEdge(nextX, camera.getPosition().z)) {
                camera.getPosition().x = nextX;
            }
        }
        if (moveZ != 0.0f) {
            float nextZ = camera.getPosition().z + moveZ;
            if (!hasCollision(camera.getPosition().x, camera.getPosition().y - Config.PLAYER_HEIGHT + 0.05f,
                nextZ) && !wouldFallOffEdge(camera.getPosition().x, nextZ)) {
                camera.getPosition().z = nextZ;
            }
        }
    }

    /** [NEW] 앉아서 땅 위에 있을 때 발밑이 비는 곳으로는 걸어가지 않음 (모서리에서 안 떨어짐) */
    private boolean wouldFallOffEdge(float x, float z) {
        if (!sneaking || !isOnGround) return false;
        float feetY = camera.getPosition().y - Config.PLAYER_HEIGHT;
        return !hasCollision(x, feetY - 0.3f, z);
    }

    private void moveVertical(float moveY) {
        // 중력과 점프는 Y축만 별도로 검사해 바닥과 천장을 정확히 처리한다.
        float nextX = camera.getPosition().x;
        float nextY = camera.getPosition().y + moveY;
        if (moveY < 0.0f) {
            if (hasCollision(nextX, nextY - Config.PLAYER_HEIGHT + 0.05f, camera.getPosition().z)) {
                // [NEW] 발을 부딪힌 블록의 윗면(아래 칸 + 1)에 올린다. 예전엔 아랫면에 맞춰 매번 한 칸씩 땅에 박히다 뚫고 떨어졌음
                camera.getPosition().y = (float) (Math.floor(nextY - Config.PLAYER_HEIGHT + 0.05f) + 1 + Config.PLAYER_HEIGHT - 0.05f);
                velocityY = 0.0f;
                if (!isOnGround) {
                    int fall = Vitals.fallDamage(fallStartY - camera.getPosition().y);
                    vitals.damage(fall, false);
                    if (fall > 0) Sound.play(Sound.Effect.PLAYER_HURT, camera.getPosition().x, camera.getPosition().y, camera.getPosition().z, 0.8f);
                }  // [NEW] 착지 순간 낙하 피해
                isOnGround = true;
                return;
            }
            isOnGround = false;
        } else if (moveY > 0.0f
            && hasCollision(nextX, nextY - Config.PLAYER_HEIGHT + 0.05f, camera.getPosition().z)) {
            velocityY = 0.0f;
            return;
        }
        camera.getPosition().x = nextX;
        camera.getPosition().y = nextY;
    }

    private boolean hasCollision(float x, float feetY, float z) {
        float halfWidth = Config.PLAYER_WIDTH / 2.0f;
        int minX = (int) Math.floor(x - halfWidth);
        int maxX = (int) Math.floor(x + halfWidth);
        int minY = (int) Math.floor(feetY);
        int maxY = (int) Math.floor(feetY + Config.PLAYER_HEIGHT);
        int minZ = (int) Math.floor(z - halfWidth);
        int maxZ = (int) Math.floor(z + halfWidth);
        for (int blockX = minX; blockX <= maxX; blockX++) {
            for (int blockY = minY; blockY <= maxY; blockY++) {
                for (int blockZ = minZ; blockZ <= maxZ; blockZ++) {
                    if (world.getBlock(blockX, blockY, blockZ).isSolid()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    public Camera getCamera() {
        return camera;
    }

    public Inventory getInventory() {
        return inventory;
    }
}
