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
    private boolean armorRightWasDown;
    private int[] interaction;               // [NEW] 우클릭한 화로·상자·침대 좌표 (Main 이 창을 열거나 잠)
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
            climbing = forwardDown || window.isKeyDown(GLFW_KEY_SPACE);
            boolean sprinting = (window.isKeyDown(GLFW_KEY_LEFT_CONTROL) || sprintLatched) && !sneaking && vitals.canSprint() && forwardInput > 0;
            if (!vitals.canSprint()) sprintLatched = false;
            // 앉으면 눈이 0.15 내려가고, 달리면 시야가 10% 넓어짐 (부드럽게)
            float blend = Math.min(1, deltaSeconds * 12);
            eyeDrop += ((sneaking ? 0.15f : 0) - eyeDrop) * blend;
            fovScale += ((bowCharge > 0 ? 1 - 0.12f * bowCharge : sprinting ? 1.1f : 1.0f) - fovScale) * blend;  // 활을 당기면 살짝 확대
            camera.setEyeDrop(eyeDrop);
            camera.setFovScale(fovScale);
            float lavaSlow = inLava() ? 0.35f : inWater() ? 0.6f : 1;  // [NEW] 용암·물 속은 느림
            float speed = lavaSlow * (sprinting
                ? Config.SPRINT_SPEED
                : sneaking
                    ? Config.SNEAK_SPEED
                    : Config.WALK_SPEED);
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
                            // [NEW] 화로·상자 내용물은 쏟아짐
                            for (ItemStack inside : world.getBlockEntities().remove(hit.blockX(), hit.blockY(), hit.blockZ())) {
                                if (drops != null) drops.spawn(inside.getType(), inside.getCount(), hit.blockX() + 0.5f, hit.blockY() + 0.5f, hit.blockZ() + 0.5f);
                            }
                            world.setBlock(hit.blockX(), hit.blockY(), hit.blockZ(), BlockType.AIR);
                            Sound.play(Sound.forBlock(hit.blockType(), 1), hit.blockX() + 0.5f, hit.blockY() + 0.5f, hit.blockZ() + 0.5f, 0.9f);
                            dropUnsupportedTorches(hit.blockX(), hit.blockY(), hit.blockZ());
                            breakOtherDoorHalf(hit.blockX(), hit.blockY(), hit.blockZ(), hit.blockType());
                            // [NEW] 부순 블록을 아이템으로 받는다 (곡괭이 등급이 모자라면 없음)
                            ItemType drop = ItemType.dropOf(hit.blockType(), inventory.getHeldPickaxeTier());
                            float cx = hit.blockX() + 0.5f, cy = hit.blockY() + 0.3f, cz = hit.blockZ() + 0.5f;
                            if (drop != null && drops != null) drops.spawn(drop, 1, cx, cy, cz);  // [NEW] 땅에 떨어짐
                            if (drop == ItemType.COAL && drops != null) drops.spawnXp(1 + random.nextInt(2), cx, cy, cz);  // [NEW] 석탄 캐면 경험치
                            if (drop == ItemType.STARSTEEL && drops != null) drops.spawnXp(3 + random.nextInt(3), cx, cy, cz);
                            // [NEW] 풀에서 가끔 씨앗, 다 자란 밀은 씨앗도 1~2개
                            if (hit.blockType() == BlockType.TALL_GRASS && random.nextFloat() < 0.15f && drops != null) drops.spawn(ItemType.SEEDS, 1, cx, cy, cz);
                            if (hit.blockType() == BlockType.WHEAT_3 && drops != null) drops.spawn(ItemType.SEEDS, 1 + random.nextInt(2), cx, cy, cz);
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
                    BlockType target = hit.blockType();
                    if (target == BlockType.CRAFTING_TABLE) {
                        craftingTableRequested = true;
                    } else if (holdingHoe() && (target == BlockType.GRASS_BLOCK || target == BlockType.DIRT)
                        && !world.getBlock(hit.blockX(), hit.blockY() + 1, hit.blockZ()).isSolid()) {
                        // [NEW] 괭이로 흙을 갈아 밭으로 (위의 풀은 없어짐)
                        if (world.getBlock(hit.blockX(), hit.blockY() + 1, hit.blockZ()).isPlant()) world.setBlock(hit.blockX(), hit.blockY() + 1, hit.blockZ(), BlockType.AIR);
                        world.setBlock(hit.blockX(), hit.blockY(), hit.blockZ(), BlockType.FARMLAND);
                        Sound.play(Sound.Effect.STEP_SOFT, hit.blockX() + 0.5f, hit.blockY() + 1, hit.blockZ() + 0.5f, 0.9f);
                        swing();
                    } else if (target.isDoor()) {
                        toggleDoor(hit.blockX(), hit.blockY(), hit.blockZ(), target);
                        swing();
                    } else if (target == BlockType.FURNACE || target == BlockType.FURNACE_LIT
                        || target == BlockType.CHEST || target == BlockType.BED) {
                        interaction = new int[] {hit.blockX(), hit.blockY(), hit.blockZ()};
                    } else if (!holdingFood()) {  // 음식은 놓지 않고 먹음 (updateEating)
                        // [NEW] 풀을 가리키면 그 자리에 놓음 (풀은 덮어씀)
                        ItemStack heldNow = inventory.getSelected();
                        if (target == BlockType.TALL_GRASS) placeHeldBlock(hit.blockX(), hit.blockY(), hit.blockZ());
                        else if (target.isSlab() && heldNow != null && heldNow.getType().getBlock() == target && hit.previousY() == hit.blockY() + 1) {
                            // [NEW] 반 블록 위에 같은 반 블록 = 온 블록
                            world.setBlock(hit.blockX(), hit.blockY(), hit.blockZ(), target == BlockType.STONE_SLAB ? BlockType.STONE : BlockType.OAK_PLANKS);
                            Sound.play(Sound.Effect.PLACE, hit.blockX() + 0.5f, hit.blockY() + 0.5f, hit.blockZ() + 0.5f, 0.8f);
                            inventory.consumeSelected();
                        }
                        else placeHeldBlock(hit.previousX(), hit.previousY(), hit.previousZ());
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
            boolean rightNow = window.isMouseButtonDown(GLFW_MOUSE_BUTTON_RIGHT);
            if (rightNow && !armorRightWasDown) equipHeldArmor();  // [NEW] 갑옷 들고 우클릭 = 입기
            updateBow(rightNow, deltaSeconds);
            armorRightWasDown = rightNow;
            updateEating(window.isMouseButtonDown(GLFW_MOUSE_BUTTON_RIGHT), deltaSeconds);

            if (window.isKeyDown(GLFW_KEY_SPACE) && inLava()) velocityY = 2.5f;  // [NEW] 용암에서 허우적 올라오기
            if (window.isKeyDown(GLFW_KEY_SPACE) && inWater()) velocityY = 3.8f;  // [NEW] 헤엄쳐 떠오르기 (물가에서는 뭍으로 올라설 만큼)
            if (window.isKeyDown(GLFW_KEY_SPACE) && isOnGround) {
                velocityY = Config.JUMP_POWER;
                isOnGround = false;
                vitals.addExhaustion(fovScale > 1.05f ? Config.EXHAUSTION_PER_SPRINT_JUMP : Config.EXHAUSTION_PER_JUMP);
            }
        }
    }

    private float lavaSeconds;  // [NEW] 용암 속에 있는 시간 (0.5초마다 피해)

    /** [NEW] 몸(발 또는 허리)이 용암에 있는지 */
    public boolean inLava() {
        return inLiquid(BlockType.LAVA);
    }

    /** [NEW] 몸(발 또는 허리)이 물에 있는지 — 헤엄치기 */
    public boolean inWater() {
        return inLiquid(BlockType.WATER);
    }

    private float bowCharge;          // [NEW] 활 당긴 정도 0~1
    private Projectiles projectiles;

    public void setProjectiles(Projectiles projectiles) { this.projectiles = projectiles; }

    /** [NEW] 활: 우클릭을 누르고 있으면 당기고(1초면 가득), 떼면 화살 하나를 씀. 오래 당길수록 빠르고 셈 */
    private void updateBow(boolean rightDown, float dt) {
        ItemStack held = inventory.getSelected();
        boolean holdingBow = held != null && held.getType() == ItemType.BOW;
        if (holdingBow && rightDown) {
            bowCharge = Math.min(1, bowCharge + dt);
            return;
        }
        if (holdingBow && bowCharge > 0.15f && projectiles != null && inventory.removeOne(ItemType.ARROW)) {
            projectiles.shootArrow(camera.getPosition(), camera.getFront(), 10 + 24 * bowCharge, 2 + Math.round(5 * bowCharge));
            swing();
        }
        bowCharge = 0;
    }

    private boolean climbing;  // [NEW] 사다리에서 오르려 하는지 (handleInput 이 정함)

    /** [NEW] 몸 둘레 0.05 안에 선인장이 있는지 */
    private boolean touchingCactus() {
        org.joml.Vector3f p = camera.getPosition();
        float half = Config.PLAYER_WIDTH / 2 + 0.05f, feet = p.y - Config.PLAYER_HEIGHT;
        for (int bx = (int) Math.floor(p.x - half); bx <= (int) Math.floor(p.x + half); bx++)
            for (int by = (int) Math.floor(feet); by <= (int) Math.floor(feet + Config.PLAYER_HEIGHT - 0.1f); by++)
                for (int bz = (int) Math.floor(p.z - half); bz <= (int) Math.floor(p.z + half); bz++)
                    if (world.getBlock(bx, by, bz) == BlockType.CACTUS) return true;
        return false;
    }

    public boolean onLadder() {
        return inLiquid(BlockType.LADDER);
    }

    private boolean inLiquid(BlockType liquid) {
        org.joml.Vector3f p = camera.getPosition();
        int x = (int) Math.floor(p.x), z = (int) Math.floor(p.z);
        return world.getBlock(x, (int) Math.floor(p.y - Config.PLAYER_HEIGHT + 0.1f), z) == liquid
            || world.getBlock(x, (int) Math.floor(p.y - 0.9f), z) == liquid;
    }

    public void fixedTick(float deltaSeconds) {
        if (vitals.isDead()) return;
        vitals.tick(deltaSeconds);
        if (inLava()) {
            lavaSeconds += deltaSeconds;
            if (lavaSeconds >= 0.5f) {
                lavaSeconds = 0;
                int before = vitals.getHealth();
                vitals.damage(2, true);
                if (vitals.getHealth() < before) Sound.play(Sound.Effect.PLAYER_HURT, camera.getPosition().x, camera.getPosition().y, camera.getPosition().z, 0.8f);
            }
            velocityY = Math.max(velocityY, -2.0f);  // 걸쭉해서 천천히 가라앉음
        } else {
            lavaSeconds = 0.4f;  // 들어가자마자 곧 첫 피해
        }
        if (touchingCactus() && !vitals.isDead()) {
            int before = vitals.getHealth();
            vitals.damage(1, false);  // [NEW] 선인장: 무적 시간마다 하트 반 칸
            if (vitals.getHealth() < before) Sound.play(Sound.Effect.PLAYER_HURT, camera.getPosition().x, camera.getPosition().y, camera.getPosition().z, 0.6f);
        }
        if (onLadder()) {
            // [NEW] 사다리: 앞으로 가거나 스페이스 = 오르기, Shift = 붙어 있기, 그 밖엔 천천히 내려감
            velocityY = climbing ? 3.0f : sneaking ? 0 : Math.max(velocityY, -2.0f);
            fallStartY = camera.getPosition().y;
        }
        if (inWater()) {
            velocityY = Math.max(velocityY, -1.5f);  // [NEW] 물에서는 천천히 가라앉음 (떨어져도 다치지 않음)
            fallStartY = camera.getPosition().y;
        }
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
        if (!world.getBlock(x, y, z).isReplaceable()) return;
        BlockType below = world.getBlock(x, y - 1, z);
        BlockType plant = held.getType().getBlock();
        if (plant.isCrop() && below != BlockType.FARMLAND) return;  // [NEW] 씨앗은 밭에만
        if (plant.isPlant() && !plant.isCrop() && below != BlockType.GRASS_BLOCK && below != BlockType.DIRT) return;  // [NEW] 꽃은 흙·잔디 위에만
        float half = Config.PLAYER_WIDTH / 2.0f;
        float feet = camera.getPosition().y - Config.PLAYER_HEIGHT;  // 이 프로젝트는 카메라 높이 - 키 = 발 위치로 충돌을 잼
        boolean overlapsBody = x + 1 > camera.getPosition().x - half && x < camera.getPosition().x + half
            && z + 1 > camera.getPosition().z - half && z < camera.getPosition().z + half
            && y + 1 > feet && y < feet + Config.PLAYER_HEIGHT;
        if (overlapsBody && held.getType().getBlock().isSolid()) return;
        if (held.getType().getBlock() == BlockType.TORCH && !world.isTorchSupported(x, y, z)) return;  // [NEW] 허공에는 못 붙임
        // [NEW] 화로·상자 앞면은 놓는 사람 쪽을 봄 (블록을 놓기 전에 정해야 처음 그릴 때 맞음)
        BlockType placing = held.getType().getBlock();
        if (placing == BlockType.LADDER) {
            // [NEW] 사다리: 바라보는 쪽 벽에 붙임 (그 벽이 단단해야)
            org.joml.Vector3f f = camera.getFront();
            boolean alongX = Math.abs(f.x) > Math.abs(f.z);
            int wx = alongX ? (f.x > 0 ? 1 : -1) : 0, wz = alongX ? 0 : (f.z > 0 ? 1 : -1);
            if (!world.getBlock(x + wx, y, z + wz).isOpaque()) return;
            byte facing = (byte) (alongX ? (wx > 0 ? 5 : 4) : (wz > 0 ? 3 : 2));
            world.getBlockEntities().setDoorFacing(x, y, z, facing);
            world.setBlock(x, y, z, BlockType.LADDER);
            Sound.play(Sound.Effect.PLACE, x + 0.5f, y + 0.5f, z + 0.5f, 0.8f);
            inventory.consumeSelected();
            return;
        }
        if (placing == BlockType.DOOR_LOWER) {
            // 문: 두 칸 높이, 아래가 단단해야 함. 판은 놓는 사람 쪽 가장자리에
            if (!world.getBlock(x, y + 1, z).isReplaceable() || !below.isSolid() || overlapsBody) return;
            org.joml.Vector3f f = camera.getFront();
            byte facing = (byte) (Math.abs(f.x) > Math.abs(f.z) ? (f.x > 0 ? 4 : 5) : (f.z > 0 ? 2 : 3));
            world.getBlockEntities().setDoorFacing(x, y, z, facing);
            world.getBlockEntities().setDoorFacing(x, y + 1, z, facing);
            world.setBlock(x, y, z, BlockType.DOOR_LOWER);
            world.setBlock(x, y + 1, z, BlockType.DOOR_UPPER);
            Sound.play(Sound.Effect.PLACE, x + 0.5f, y + 1, z + 0.5f, 0.8f);
            inventory.consumeSelected();
            return;
        }
        if (placing == BlockType.FURNACE || placing == BlockType.CHEST) {
            org.joml.Vector3f f = camera.getFront();
            byte facing = (byte) (Math.abs(f.x) > Math.abs(f.z) ? (f.x > 0 ? 4 : 5) : (f.z > 0 ? 2 : 3));
            if (placing == BlockType.FURNACE) world.getBlockEntities().furnace(x, y, z).facing = facing;
            else world.getBlockEntities().chest(x, y, z).facing = facing;
        }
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
        // [NEW] 바로 위의 풀·꽃은 받침을 잃으면 부서짐 (꽃은 아이템으로)
        BlockType above = world.getBlock(x, y + 1, z);
        if (above.isPlant() && !world.getBlock(x, y, z).isSolid()) {
            world.setBlock(x, y + 1, z, BlockType.AIR);
            ItemType flower = ItemType.dropOf(above, 0);
            if (flower != null && drops != null) drops.spawn(flower, 1, x + 0.5f, y + 1.2f, z + 0.5f);
        }
        int[][] around = {{0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int[] d : around) {
            int tx = x + d[0], ty = y + d[1], tz = z + d[2];
            // [NEW] 붙어 있던 벽을 잃은 사다리도 떨어짐
            if (world.getBlock(tx, ty, tz) == BlockType.LADDER) {
                int facing = world.getBlockEntities().facing(tx, ty, tz);
                int wx = facing == 5 ? 1 : facing == 4 ? -1 : 0, wz = facing == 3 ? 1 : facing == 2 ? -1 : 0;
                if (!world.getBlock(tx + wx, ty, tz + wz).isOpaque()) {
                    world.getBlockEntities().remove(tx, ty, tz);
                    world.setBlock(tx, ty, tz, BlockType.AIR);
                    if (drops != null) drops.spawn(ItemType.LADDER, 1, tx + 0.5f, ty + 0.5f, tz + 0.5f);
                }
            }
            if (world.getBlock(tx, ty, tz) == BlockType.TORCH && !world.isTorchSupported(tx, ty, tz)) {
                world.setBlock(tx, ty, tz, BlockType.AIR);
                if (drops != null) drops.spawn(ItemType.TORCH, 1, tx + 0.5f, ty + 0.2f, tz + 0.5f);
            }
        }
    }

    private DroppedItems drops;

    private boolean holdingHoe() {
        ItemStack held = inventory.getSelected();
        return held != null && held.getType() == ItemType.WOODEN_HOE;
    }

    /** [NEW] 문 열고 닫기: 위·아래 칸을 함께 바꿈 */
    private void toggleDoor(int x, int y, int z, BlockType clicked) {
        int lower = clicked == BlockType.DOOR_UPPER || clicked == BlockType.DOOR_UPPER_OPEN ? y - 1 : y;
        boolean open = clicked == BlockType.DOOR_LOWER_OPEN || clicked == BlockType.DOOR_UPPER_OPEN;
        if (open && bodyInDoorway(x, lower, z)) return;  // 문간에 서 있으면 닫히지 않음
        world.setBlock(x, lower, z, open ? BlockType.DOOR_LOWER : BlockType.DOOR_LOWER_OPEN);
        world.setBlock(x, lower + 1, z, open ? BlockType.DOOR_UPPER : BlockType.DOOR_UPPER_OPEN);
        Sound.play(Sound.Effect.DIG_WOOD, x + 0.5f, lower + 1, z + 0.5f, 0.8f);
    }

    private boolean bodyInDoorway(int x, int y, int z) {
        float half = Config.PLAYER_WIDTH / 2.0f, feet = camera.getPosition().y - Config.PLAYER_HEIGHT;
        org.joml.Vector3f p = camera.getPosition();
        return x + 1 > p.x - half && x < p.x + half && z + 1 > p.z - half && z < p.z + half && y + 2 > feet && y < feet + Config.PLAYER_HEIGHT;
    }

    /** [NEW] 문 한 칸을 부수면 나머지 칸도 (위칸을 부쉈으면 문 아이템도 여기서) */
    private void breakOtherDoorHalf(int x, int y, int z, BlockType broken) {
        if (!broken.isDoor()) return;
        boolean upper = broken == BlockType.DOOR_UPPER || broken == BlockType.DOOR_UPPER_OPEN;
        int other = upper ? y - 1 : y + 1;
        if (world.getBlock(x, other, z).isDoor()) {
            world.getBlockEntities().remove(x, other, z);
            world.setBlock(x, other, z, BlockType.AIR);
            if (upper && drops != null) drops.spawn(ItemType.DOOR, 1, x + 0.5f, other + 0.5f, z + 0.5f);
        }
    }

    /** [NEW] 우클릭한 화로·상자·침대 좌표를 한 번 꺼냄 */
    public int[] takeInteraction() {
        int[] value = interaction;
        interaction = null;
        return value;
    }

    /** [NEW] 손에 든 갑옷을 입음 (입고 있던 것은 손으로) */
    private boolean equipHeldArmor() {
        ItemStack held = inventory.getSelected();
        if (held == null || held.getType().getArmorSlot() < 0) return false;
        int slot = held.getType().getArmorSlot();
        ItemStack old = inventory.getArmor(slot);
        inventory.setArmor(slot, held);
        inventory.set(inventory.getSelectedSlot(), old);
        Sound.play(Sound.Effect.PLACE, camera.getPosition().x, camera.getPosition().y, camera.getPosition().z, 0.6f);
        return true;
    }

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
        for (int i = 0; i < 4; i++) {  // 갑옷도
            ItemStack piece = inventory.getArmor(i);
            if (piece != null) drops.spawn(piece.getType(), 1, p.x, p.y - 1.2f, p.z);
            inventory.setArmor(i, null);
        }
        drops.spawnXp(vitals.loseXp(), p.x, p.y - 1.2f, p.z);
    }

    public void setMobs(MobManager mobs) {
        this.mobs = mobs;
    }

    /** [NEW] 몹에게 맞음: 피해 + (dirX, dirZ) 쪽으로 밀려남. 무적 시간이면 아무 일 없음 */
    public void hurtBy(int amount, float dirX, float dirZ) {
        int before = vitals.getHealth();
        // [NEW] 갑옷: 방어 점수 1 마다 피해 4% 줄임 (최소 1)
        amount = Math.max(1, Math.round(amount * (1 - inventory.getArmorPoints() * 0.04f)));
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
    // [NEW] 침대 리스폰 지점 (침대 블록 좌표, 없으면 null)
    private int[] bed;

    public void setBed(int[] bed) { this.bed = bed; }
    public int[] getBed() { return bed; }

    public void respawn() {
        if (bed != null && world.getBlock(bed[0], bed[1], bed[2]) == BlockType.BED) {
            camera.getPosition().set(bed[0] + 0.5f, bed[1] + 1 + Config.PLAYER_HEIGHT + 0.05f, bed[2] + 0.5f);
            velocityY = 0;
            fallStartY = camera.getPosition().y;
        } else {
            bed = null;  // 침대가 부서졌으면 처음 자리
            placeAtSpawn();
        }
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
                case 2 -> 0.6f;
                case 3 -> 0.35f;  // [NEW] 철 곡괭이
                default -> 0.2f;  // [NEW] 별철 곡괭이
            };
        }
        if (blockType.isPlant()) return 0.05f;  // [NEW] 풀·꽃은 바로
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
            float feet = camera.getPosition().y - Config.PLAYER_HEIGHT + 0.05f;
            if (!hasCollision(nextX, feet, camera.getPosition().z) && !wouldFallOffEdge(nextX, camera.getPosition().z)) {
                camera.getPosition().x = nextX;
            } else if (canStepUp(nextX, feet, camera.getPosition().z)) {
                camera.getPosition().x = nextX;
                camera.getPosition().y += 0.5f;
            }
        }
        if (moveZ != 0.0f) {
            float nextZ = camera.getPosition().z + moveZ;
            float feet = camera.getPosition().y - Config.PLAYER_HEIGHT + 0.05f;
            if (!hasCollision(camera.getPosition().x, feet, nextZ) && !wouldFallOffEdge(camera.getPosition().x, nextZ)) {
                camera.getPosition().z = nextZ;
            } else if (canStepUp(camera.getPosition().x, feet, nextZ)) {
                camera.getPosition().z = nextZ;
                camera.getPosition().y += 0.5f;
            }
        }
    }

    /** [NEW] 반 칸 턱(반 블록)은 점프 없이 올라섬. 한 칸짜리 벽은 그대로 막힘 */
    private boolean canStepUp(float x, float feet, float z) {
        return isOnGround && hasCollision(x, feet, z) && !hasCollision(x, feet + 0.51f, z);
    }

    /** [NEW] 발밑 칸들 중 가장 높은 윗면 (반 블록 0.5 · 보통 1) */
    private float surfaceTop(float x, float feet, float z) {
        float half = Config.PLAYER_WIDTH / 2.0f, top = (float) Math.floor(feet) + 1;
        int by = (int) Math.floor(feet);
        boolean any = false;
        float best = 0;
        for (int bx = (int) Math.floor(x - half); bx <= (int) Math.floor(x + half); bx++) {
            for (int bz = (int) Math.floor(z - half); bz <= (int) Math.floor(z + half); bz++) {
                BlockType block = world.getBlock(bx, by, bz);
                if (!block.isSolid()) continue;
                float t = by + (block.isSlab() ? 0.5f : 1f);
                if (!any || t > best) best = t;
                any = true;
            }
        }
        return any ? best : top;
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
                // [NEW] 발을 부딪힌 블록의 윗면에 올린다 (반 블록이면 0.5 높이). 예전엔 아랫면에 맞춰 매번 한 칸씩 땅에 박히다 뚫고 떨어졌음
                float feet = nextY - Config.PLAYER_HEIGHT + 0.05f;
                camera.getPosition().y = surfaceTop(nextX, feet, camera.getPosition().z) + Config.PLAYER_HEIGHT - 0.05f;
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
                    BlockType block = world.getBlock(blockX, blockY, blockZ);
                    if (!block.isSolid()) continue;
                    if (block.isSlab() && feetY >= blockY + 0.5f - 0.0001f) continue;  // [NEW] 반 블록 위쪽 절반은 비어 있음
                    return true;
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
