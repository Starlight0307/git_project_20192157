package com.voxelcraft.entity;

import com.voxelcraft.Config;
import com.voxelcraft.engine.Camera;
import com.voxelcraft.engine.HandRenderer;
import com.voxelcraft.engine.Sound;
import com.voxelcraft.engine.TextureAtlas;
import com.voxelcraft.item.ItemType;
import com.voxelcraft.world.BlockType;
import com.voxelcraft.world.World;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.voxelcraft.engine.TextureAtlas.*;

/**
 * [NEW] 몹 무리 관리: 생기기(솜털돼지는 밝은 풀밭, 어둠방울은 어두운 곳), 생각(돌아다니기·도망·쫓기·공격),
 * 햇빛에 녹기, 멀어지면 사라지기, 맞기·쓰러지면 아이템 주기, 그리기.
 */
public final class MobManager {
    private final World world;
    private final Player player;
    private final List<Mob> mobs = new ArrayList<>();
    private final Random random = new Random();
    private float spawnSeconds;
    private float lastRayDistance;

    public MobManager(World world, Player player) {
        this.world = world;
        this.player = player;
    }

    public List<Mob> getMobs() { return mobs; }

    // ---------- 매 틱 ----------
    public void update(float dt) {
        spawnSeconds -= dt;
        if (spawnSeconds <= 0) {
            spawnSeconds = 1.0f;
            for (int attempt = 0; attempt < 4; attempt++) trySpawn(attempt == 0);
        }
        Vector3f eye = player.getCamera().getPosition();
        float playerFeet = eye.y - Config.PLAYER_HEIGHT;
        for (int i = mobs.size() - 1; i >= 0; i--) {
            Mob mob = mobs.get(i);
            float dx = eye.x - mob.position.x, dz = eye.z - mob.position.z;
            float distance = (float) Math.hypot(dx, dz);
            float despawn = mob.kind == Mob.Kind.GLOOMLING ? 56 : 96;
            if (mob.isGone() || distance > despawn) {
                mobs.remove(i);
                continue;
            }
            // 청크가 아직 안 불러졌으면 멈춰 둠 (허공으로 떨어지지 않게)
            if (!world.isChunkLoaded((int) Math.floor(mob.position.x), (int) Math.floor(mob.position.z))) continue;
            if (mob.isAlive() && distance < 16 && random.nextFloat() < dt / 8) {
                Sound.play(mob.kind == Mob.Kind.PUFFHOG ? Sound.Effect.PUFF_IDLE : Sound.Effect.GLOOM_IDLE,
                    mob.position.x, mob.position.y + 0.5f, mob.position.z, 0.6f);
            }
            if (mob.isAlive()) {
                if (mob.kind == Mob.Kind.PUFFHOG) thinkPuffhog(mob, dt, dx, dz);
                else thinkGloomling(mob, dt, dx, dz, distance, playerFeet);
            }
            boolean wasAlive = mob.isAlive();
            mob.physics(world, dt);
            if (mob.position.y < -10) mob.deathSeconds = 99;  // 세상 밖으로 떨어짐
            if (wasAlive && !mob.isAlive()) giveDrops(mob);
        }
    }

    private void thinkPuffhog(Mob mob, float dt, float dx, float dz) {
        mob.thinkSeconds -= dt;
        if (mob.fleeSeconds > 0) {
            // 맞으면 플레이어 반대쪽으로 빠르게 도망
            mob.fleeSeconds -= dt;
            mob.speedScale = 2.0f;
            if (mob.thinkSeconds <= 0) {
                mob.yaw = (float) Math.atan2(-dz, -dx) + (random.nextFloat() - 0.5f) * 1.2f;
                mob.thinkSeconds = 0.6f;
            }
            face(mob, 1);
            return;
        }
        mob.speedScale = 1;
        if (mob.thinkSeconds <= 0) {
            boolean walk = random.nextFloat() < 0.55f;
            mob.thinkSeconds = 2 + random.nextFloat() * 4;
            if (walk) mob.yaw = random.nextFloat() * (float) Math.PI * 2;
            mob.wantX = walk ? 1 : 0;  // 걷기 표시 (아래 face 가 방향으로 바꿈)
        }
        face(mob, mob.wantX != 0 || mob.wantZ != 0 ? 0.6f : 0);
        // 물에 들어가면 뛰어서 떠 있기
        if (world.getBlock((int) Math.floor(mob.position.x), (int) Math.floor(mob.position.y + 0.3f), (int) Math.floor(mob.position.z)) == BlockType.WATER) {
            mob.velocityY = Math.max(mob.velocityY, 2.5f);
        }
    }

    private void thinkGloomling(Mob mob, float dt, float dx, float dz, float distance, float playerFeet) {
        mob.attackCooldown = Math.max(0, mob.attackCooldown - dt);
        mob.hopCooldown = Math.max(0, mob.hopCooldown - dt);
        boolean alive = !player.getVitals().isDead();
        boolean chasing = alive && distance < 18;
        if (chasing) {
            mob.yaw = (float) Math.atan2(dz, dx);
            // 통통 튀며 다가감: 땅에 있으면 잠깐 멈췄다가 뜀
            face(mob, mob.onGround ? 0.25f : 1);
            if (mob.onGround && mob.hopCooldown <= 0 && distance > 1.0f) {
                mob.velocityY = 6.5f;
                mob.hopCooldown = 0.55f;
                Sound.play(Sound.Effect.GLOOM_HOP, mob.position.x, mob.position.y, mob.position.z, 0.4f);
            }
            float dy = Math.abs(playerFeet - mob.position.y);
            if (distance < 1.3f && dy < 1.6f && mob.attackCooldown <= 0) {
                player.hurtBy(Config.GLOOMLING_DAMAGE, -dx, -dz);
                mob.attackCooldown = 1.3f;
            }
        } else {
            // 플레이어가 멀면 천천히 서성임
            mob.thinkSeconds -= dt;
            if (mob.thinkSeconds <= 0) {
                mob.thinkSeconds = 2 + random.nextFloat() * 3;
                mob.yaw = random.nextFloat() * (float) Math.PI * 2;
            }
            face(mob, 0.3f);
        }
        // 햇빛에 닿으면 녹음: 1초마다 2 피해
        int bx = (int) Math.floor(mob.position.x), by = (int) Math.floor(mob.position.y + 0.5f), bz = (int) Math.floor(mob.position.z);
        boolean sunlit = world.getDaylight() > 0.55f && world.getSkyLight(bx, by, bz) >= 12;
        if (sunlit) {
            mob.burnSeconds += dt;
            if (mob.burnSeconds >= 1) {
                mob.burnSeconds -= 1;
                mob.health -= 2;
                mob.hurtSeconds = 0.25f;
                Sound.play(Sound.Effect.GLOOM_HURT, mob.position.x, mob.position.y + 0.5f, mob.position.z, 0.5f);
                if (mob.health <= 0) mob.deathSeconds = 0;
            }
        } else {
            mob.burnSeconds = 0;
        }
    }

    /** 바라보는 방향으로 strength 만큼 가고 싶어 함 */
    private static void face(Mob mob, float strength) {
        mob.wantX = (float) Math.cos(mob.yaw) * strength;
        mob.wantZ = (float) Math.sin(mob.yaw) * strength;
    }

    // shortcut: 떨어진 아이템을 땅에 놓지 않고 바로 인벤토리로 넣음 — 아이템 엔티티를 만들 때 바꾸기
    private void giveDrops(Mob mob) {
        if (mob.kind == Mob.Kind.PUFFHOG) {
            player.getInventory().add(ItemType.MEAT, 1 + random.nextInt(2));
        } else if (random.nextFloat() < 0.6f) {
            player.getInventory().add(ItemType.COAL, 1);
        }
    }

    // ---------- 생기기 ----------
    private void trySpawn(boolean allowHostile) {
        int puffhogs = 0, gloomlings = 0;
        for (Mob mob : mobs) {
            if (mob.kind == Mob.Kind.PUFFHOG) puffhogs++;
            else gloomlings++;
        }
        Vector3f eye = player.getCamera().getPosition();
        if (puffhogs < Config.MAX_PUFFHOGS) {
            int[] spot = randomSpot(eye, 18, 40, true);
            if (spot != null && world.getBlock(spot[0], spot[1] - 1, spot[2]) == BlockType.GRASS_BLOCK
                && world.getSkyLight(spot[0], spot[1], spot[2]) >= 13) {
                int group = 2 + random.nextInt(2);
                for (int i = 0; i < group && puffhogs + i < Config.MAX_PUFFHOGS; i++) {
                    spawnNear(Mob.Kind.PUFFHOG, spot);
                }
            }
        }
        if (allowHostile && gloomlings < Config.MAX_GLOOMLINGS) {
            int[] spot = randomSpot(eye, 24, 44, random.nextBoolean());
            if (spot != null && world.getBrightness(spot[0], spot[1], spot[2]) < 0.3f) {
                spawnNear(Mob.Kind.GLOOMLING, spot);
            }
        }
    }

    private void spawnNear(Mob.Kind kind, int[] spot) {
        float x = spot[0] + 0.5f + (random.nextFloat() - 0.5f) * 2, z = spot[2] + 0.5f + (random.nextFloat() - 0.5f) * 2;
        Mob mob = new Mob(kind, x, spot[1] + 0.2f, z, random);
        mobs.add(mob);
    }

    /** 플레이어 둘레 min~max 거리의 빈 칸 (발 칸, 그 위 칸이 비고 아래가 단단함). surface = 맨 위 땅, 아니면 땅속 동굴 */
    private int[] randomSpot(Vector3f eye, float min, float max, boolean surface) {
        double angle = random.nextDouble() * Math.PI * 2, distance = min + random.nextDouble() * (max - min);
        int x = (int) Math.floor(eye.x + Math.cos(angle) * distance), z = (int) Math.floor(eye.z + Math.sin(angle) * distance);
        if (!world.isChunkLoaded(x, z)) return null;
        if (surface) {
            for (int y = Config.CHUNK_SIZE_Y - 2; y > 1; y--) {
                BlockType below = world.getBlock(x, y - 1, z);
                if (below == BlockType.OAK_LEAVES || below == BlockType.OAK_LOG) continue;  // 나무 밑 땅까지 내려감
                if (below.isSolid()) return isOpen(x, y, z) ? new int[] {x, y, z} : null;
                if (below == BlockType.WATER) return null;
            }
            return null;
        }
        int y = 6 + random.nextInt(Math.max(1, (int) eye.y + 10 - 6));
        for (int i = 0; i < 12 && y > 2; i++, y--) {
            if (world.getBlock(x, y - 1, z).isSolid() && isOpen(x, y, z)) return new int[] {x, y, z};
        }
        return null;
    }

    private boolean isOpen(int x, int y, int z) {
        return world.getBlock(x, y, z) == BlockType.AIR && world.getBlock(x, y + 1, z) == BlockType.AIR;
    }

    // ---------- 전투 ----------
    /** 시선에 가장 가까운 산 몹 (없으면 null). 거리는 getLastRayDistance() */
    public Mob raycast(Vector3f origin, Vector3f direction, float maxDistance) {
        Mob best = null;
        float bestDistance = maxDistance;
        for (Mob mob : mobs) {
            if (!mob.isAlive()) continue;
            float distance = mob.rayDistance(origin, direction, maxDistance);
            if (distance >= 0 && distance < bestDistance) {
                best = mob;
                bestDistance = distance;
            }
        }
        lastRayDistance = bestDistance;
        return best;
    }

    public float getLastRayDistance() { return lastRayDistance; }

    public void attack(Mob mob, int damage, Vector3f lookDirection) {
        if (!mob.hurt(damage, lookDirection.x, lookDirection.z)) return;
        Sound.play(Sound.Effect.HIT, mob.position.x, mob.position.y + 0.5f, mob.position.z, 0.8f);
        Sound.play(mob.kind == Mob.Kind.PUFFHOG ? Sound.Effect.PUFF_HURT : Sound.Effect.GLOOM_HURT,
            mob.position.x, mob.position.y + 0.5f, mob.position.z, 0.8f);
        if (mob.kind == Mob.Kind.PUFFHOG) {
            mob.fleeSeconds = 4;
            mob.thinkSeconds = 0;
        }
    }

    // ---------- 그리기 ----------
    public void render(HandRenderer boxes, Camera camera, float aspect, TextureAtlas atlas) {
        Matrix4f viewProjection = camera.getProjectionMatrix(aspect).mul(new Matrix4f(camera.getViewMatrix()));
        for (Mob mob : mobs) {
            boxes.begin();
            float death = mob.getDeathProgress();
            Matrix4f model = new Matrix4f().translate(mob.position).rotateY(-mob.yaw);
            if (!mob.isAlive()) model.rotateX((float) Math.toRadians(90 * Math.min(1, death * 1.6f)));  // 옆으로 쓰러짐
            if (mob.kind == Mob.Kind.PUFFHOG) addPuffhog(boxes, model, mob);
            else addGloomling(boxes, model, mob);

            int bx = (int) Math.floor(mob.position.x), by = (int) Math.floor(mob.position.y + 0.5f), bz = (int) Math.floor(mob.position.z);
            float light = world.getBrightness(bx, by, bz);
            float brightness = mob.kind == Mob.Kind.GLOOMLING ? 0.35f + 0.65f * light : 0.18f + 0.85f * light;
            if (mob.hurtSeconds > 0 || !mob.isAlive()) boxes.setTint(0.85f, 0.12f, 0.1f, 0.45f);
            else if (mob.burnSeconds > 0) boxes.setTint(1.0f, 0.55f, 0.15f, 0.25f + 0.2f * (float) Math.sin(mob.burnSeconds * 25));
            else boxes.setTint(0, 0, 0, 0);
            boxes.draw(viewProjection, brightness, atlas);
        }
        boxes.setTint(0, 0, 0, 0);
    }

    private static int[] all(int tile) {
        return new int[] {tile, tile, tile, tile, tile, tile};
    }

    /** 솜털돼지: 둥근 털 몸통 + 털 뭉치, 얼굴(앞 = +X), 분홍 귀·다리 4개가 걸을 때 앞뒤로 흔들림 */
    private static void addPuffhog(HandRenderer boxes, Matrix4f model, Mob mob) {
        float swing = (float) Math.sin(mob.walkTime * 3) * 0.6f;
        float[][] legs = {{0.26f, 0.2f}, {0.26f, -0.2f}, {-0.26f, 0.2f}, {-0.26f, -0.2f}};
        for (int i = 0; i < 4; i++) {
            float angle = (i == 0 || i == 3) ? swing : -swing;
            Matrix4f leg = new Matrix4f(model).translate(legs[i][0], 0.32f, legs[i][1]).rotateZ(angle);
            boxes.addBox(leg, -0.08f, -0.32f, -0.08f, 0.08f, 0, 0.08f, all(PINK_TILE), false);
        }
        float breathe = 1 + 0.02f * (float) Math.sin(mob.walkTime * 1.5 + mob.position.x);
        Matrix4f body = new Matrix4f(model).scale(1, breathe, 1);
        boxes.addBox(body, -0.45f, 0.28f, -0.36f, 0.42f, 0.86f, 0.36f, all(FLUFF_TILE), false);
        boxes.addBox(body, -0.3f, 0.86f, -0.24f, 0.22f, 0.98f, 0.24f, all(FLUFF_TILE), false);   // 등 위 털 뭉치
        boxes.addBox(body, -0.55f, 0.6f, -0.08f, -0.45f, 0.72f, 0.08f, all(FLUFF_TILE), false);  // 꼬리 털
        int[] head = all(FLUFF_TILE);
        head[5] = FLUFF_FACE_TILE;  // +X 면 = 얼굴
        boxes.addBox(model, 0.36f, 0.42f, -0.25f, 0.78f, 0.88f, 0.25f, head, false);
        boxes.addBox(model, 0.5f, 0.88f, 0.13f, 0.6f, 0.98f, 0.23f, all(PINK_TILE), false);
        boxes.addBox(model, 0.5f, 0.88f, -0.23f, 0.6f, 0.98f, -0.13f, all(PINK_TILE), false);
    }

    /** 어둠방울: 아래가 넓은 물방울 모양 3단 + 꼭지. 뛸 때 길쭉, 내려앉을 때 납작 */
    private static void addGloomling(HandRenderer boxes, Matrix4f model, Mob mob) {
        float stretch = mob.onGround ? 0.88f : 1.12f;
        Matrix4f body = new Matrix4f(model).scale(1 / (float) Math.sqrt(stretch), stretch, 1 / (float) Math.sqrt(stretch));
        int[] base = all(GLOOM_TILE);
        base[5] = GLOOM_FACE_TILE;
        boxes.addBox(body, -0.4f, 0, -0.4f, 0.4f, 0.55f, 0.4f, base, false);
        boxes.addBox(body, -0.3f, 0.55f, -0.3f, 0.3f, 0.85f, 0.3f, all(GLOOM_TILE), false);
        boxes.addBox(body, -0.16f, 0.85f, -0.16f, 0.16f, 1.03f, 0.16f, all(GLOOM_TILE), false);
        boxes.addBox(body, -0.12f, 1.03f, -0.06f, 0.0f, 1.15f, 0.06f, all(GLOOM_TILE), false);
    }
}
