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

import com.voxelcraft.net.NetSession;
import com.voxelcraft.net.RemotePlayer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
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
    // [NEW] 멀티플레이
    private boolean remote;                         // 손님: 몹은 호스트가 움직이고 여기서는 보이기만
    private Collection<RemotePlayer> others = List.of();  // 호스트: 어둠방울이 쫓을 다른 사람들
    private RemoteHit remoteHit;                    // 호스트: 다른 사람이 맞음 / 손님: 내가 몹을 때림

    public interface RemoteHit {
        void playerHurt(int playerId, int amount, float dirX, float dirZ);
        void mobAttacked(int mobId, int damage, float dirX, float dirZ);
        void giveItem(int playerId, ItemType item, int count, float x, float y, float z);
    }

    private DroppedItems drops;
    private Projectiles projectiles;  // [NEW] 가시쏘개가 쏘는 가시

    public void setProjectiles(Projectiles projectiles) { this.projectiles = projectiles; }

    public void setDrops(DroppedItems drops) { this.drops = drops; }
    public void setRemote(boolean remote) { this.remote = remote; }
    public void setOthers(Collection<RemotePlayer> others) { this.others = others; }
    public void setRemoteHit(RemoteHit remoteHit) { this.remoteHit = remoteHit; }

    /** 호스트: 보낼 몹 목록 */
    public List<NetSession.MobState> snapshot() {
        List<NetSession.MobState> list = new ArrayList<>(mobs.size());
        for (Mob m : mobs) {
            list.add(new NetSession.MobState(m.id, m.kind.ordinal(), m.position.x, m.position.y, m.position.z, m.yaw,
                m.hurtSeconds > 0, m.isAlive() ? -1 : m.deathSeconds));
        }
        return list;
    }

    /** 손님: 받은 몹 목록으로 바꿈 (있던 몹은 목표만 옮김) */
    public void applySnapshot(List<NetSession.MobState> states) {
        Map<Integer, Mob> byId = new HashMap<>();
        for (Mob m : mobs) byId.put(m.id, m);
        List<Mob> next = new ArrayList<>(states.size());
        for (NetSession.MobState s : states) {
            Mob m = byId.get(s.id());
            if (m == null) {
                m = new Mob(s.id(), Mob.Kind.values()[s.kind()], s.x(), s.y(), s.z(), random);
            }
            m.targetX = s.x();
            m.targetY = s.y();
            m.targetZ = s.z();
            float oldX = m.position.x, oldZ = m.position.z;
            m.yaw = s.yaw();
            if (s.hurt() && m.hurtSeconds <= 0) m.hurtSeconds = 0.3f;
            m.deathSeconds = s.death();
            m.onGround = Math.abs(s.y() - m.position.y) < 0.05f;
            m.walkTime += (float) Math.hypot(s.x() - oldX, s.z() - oldZ) * 2;
            next.add(m);
        }
        mobs.clear();
        mobs.addAll(next);
    }

    /** 호스트: 손님이 몹을 때림 */
    public void attackById(int attackerId, int mobId, int damage, float dirX, float dirZ) {
        for (Mob m : mobs) {
            if (m.id == mobId && m.isAlive()) {
                attack(m, damage, new Vector3f(dirX, 0, dirZ));
                m.lastAttacker = attackerId;  // attack() 이 0 으로 적은 것을 덮어씀
            }
        }
    }

    public MobManager(World world, Player player) {
        this.world = world;
        this.player = player;
    }

    public List<Mob> getMobs() { return mobs; }

    /** [NEW] 근처에 싸우려는 몹이 있는지 (잠들 수 있는지 볼 때) */
    public boolean hostileNear(Vector3f eye, float radius) {
        for (Mob m : mobs) {
            if (m.isAlive() && m.kind.hostile && m.position.distance(eye.x, eye.y - Config.PLAYER_HEIGHT, eye.z) < radius) return true;
        }
        return false;
    }

    // ---------- 매 틱 ----------
    public void update(float dt) {
        if (remote) {
            for (Mob m : mobs) {
                float k = Math.min(1, dt * 10);
                m.position.add((m.targetX - m.position.x) * k, (m.targetY - m.position.y) * k, (m.targetZ - m.position.z) * k);
                m.hurtSeconds = Math.max(0, m.hurtSeconds - dt);
            }
            return;
        }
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
            float despawn = mob.kind.hostile ? 56 : 96;
            if (mob.isGone() || distance > despawn) {
                mobs.remove(i);
                continue;
            }
            // 청크가 아직 안 불러졌으면 멈춰 둠 (허공으로 떨어지지 않게)
            if (!world.isChunkLoaded((int) Math.floor(mob.position.x), (int) Math.floor(mob.position.z))) continue;
            if (mob.isAlive() && distance < 16 && random.nextFloat() < dt / 8) {
                Sound.play(switch (mob.kind) {
                        case PUFFHOG -> Sound.Effect.PUFF_IDLE;
                        case GLOOMLING -> Sound.Effect.GLOOM_IDLE;
                        case PEBBLECRAB -> Sound.Effect.CRAB_CLICK;
                        case THORNSPITTER -> Sound.Effect.SPIT;
                    },
                    mob.position.x, mob.position.y + 0.5f, mob.position.z, 0.6f);
            }
            if (mob.isAlive()) {
                switch (mob.kind) {
                    case PUFFHOG -> thinkPuffhog(mob, dt, dx, dz);
                    case GLOOMLING -> thinkGloomling(mob, dt);
                    case PEBBLECRAB -> thinkCrab(mob, dt);
                    case THORNSPITTER -> thinkSpitter(mob, dt);
                }
            }
            mob.physics(world, dt);
            if (mob.position.y < -10) mob.deathSeconds = 99;  // 세상 밖으로 떨어짐
            // [NEW] 용암에 빠진 몹은 탐
            if (mob.isAlive() && world.getBlock((int) Math.floor(mob.position.x), (int) Math.floor(mob.position.y + 0.2f), (int) Math.floor(mob.position.z)) == BlockType.LAVA) {
                mob.burnSeconds += dt;
                if (mob.burnSeconds >= 0.5f) {
                    mob.burnSeconds = 0;
                    mob.health -= 2;
                    mob.hurtSeconds = 0.25f;
                    if (mob.health <= 0) mob.deathSeconds = 0;
                }
            }
            // 쓰러진 뒤 한 번만 (맞는 순간은 update 밖이라 여기서 확인)
            if (!mob.isAlive() && !mob.dropsGiven) {
                mob.dropsGiven = true;
                if (mob.lastAttacker >= 0) giveDrops(mob);  // 햇빛에 녹기만 한 몹은 아이템 없음
            }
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

    private void thinkGloomling(Mob mob, float dt) {
        mob.attackCooldown = Math.max(0, mob.attackCooldown - dt);
        mob.hopCooldown = Math.max(0, mob.hopCooldown - dt);
        // [NEW] 가장 가까운 사람(나 또는 다른 플레이어)을 쫓음
        Vector3f eye = player.getCamera().getPosition();
        float tx = eye.x, tz = eye.z, playerFeet = eye.y - Config.PLAYER_HEIGHT;
        int targetId = -1;
        boolean alive = !player.getVitals().isDead();
        float best = alive ? (float) Math.hypot(tx - mob.position.x, tz - mob.position.z) : Float.MAX_VALUE;
        for (RemotePlayer other : others) {
            if (!other.isVisible()) continue;
            float d = (float) Math.hypot(other.x - mob.position.x, other.z - mob.position.z);
            if (d < best) {
                best = d;
                tx = other.x;
                tz = other.z;
                playerFeet = other.feetY();
                targetId = other.id;
            }
        }
        float dx = tx - mob.position.x, dz = tz - mob.position.z, distance = best;
        boolean chasing = best < 18;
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
                if (targetId < 0) player.hurtBy(Config.GLOOMLING_DAMAGE, dx, dz);
                else if (remoteHit != null) remoteHit.playerHurt(targetId, Config.GLOOMLING_DAMAGE, dx, dz);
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
        burnInSun(mob, dt);
    }

    /** [NEW] 밤 몹(어둠방울·가시쏘개): 햇빛에 닿으면 녹음 */
    private void burnInSun(Mob mob, float dt) {
        // 햇빛에 닿으면 녹음: 1초마다 2 피해
        int bx = (int) Math.floor(mob.position.x), by = (int) Math.floor(mob.position.y + 0.5f), bz = (int) Math.floor(mob.position.z);
        boolean sunlit = world.getDaylight() > 0.55f && world.getSkyLight(bx, by, bz) >= 12 && world.getRain() < 0.5f;  // 비 오면 안 녹음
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

    /** [NEW] 가시쏘개: 가장 가까운 사람과 6~11칸 거리를 두며 2초마다 가시를 쏨 */
    private void thinkSpitter(Mob mob, float dt) {
        mob.attackCooldown = Math.max(0, mob.attackCooldown - dt);
        Vector3f eye = player.getCamera().getPosition();
        float tx = eye.x, tz = eye.z, ty = eye.y - 0.3f;
        float best = player.getVitals().isDead() ? Float.MAX_VALUE : (float) Math.hypot(tx - mob.position.x, tz - mob.position.z);
        for (RemotePlayer other : others) {
            if (!other.isVisible()) continue;
            float d = (float) Math.hypot(other.x - mob.position.x, other.z - mob.position.z);
            if (d < best) { best = d; tx = other.x; tz = other.z; ty = other.y - 0.3f; }
        }
        if (best < 20) {
            mob.yaw = (float) Math.atan2(tz - mob.position.z, tx - mob.position.x);
            face(mob, best > 11 ? 1 : best < 6 ? -0.8f : 0);
            if (best < 16 && mob.attackCooldown <= 0 && projectiles != null) {
                projectiles.shootThorn(new Vector3f(mob.position.x, mob.position.y + 1.3f, mob.position.z), tx, ty, tz, 3);
                mob.attackCooldown = 2.2f;
            }
        } else {
            mob.thinkSeconds -= dt;
            if (mob.thinkSeconds <= 0) {
                mob.thinkSeconds = 2 + random.nextFloat() * 3;
                mob.yaw = random.nextFloat() * (float) Math.PI * 2;
            }
            face(mob, 0.4f);
        }
        burnInSun(mob, dt);
    }

    /** 바라보는 방향으로 strength 만큼 가고 싶어 함 */
    private static void face(Mob mob, float strength) {
        mob.wantX = (float) Math.cos(mob.yaw) * strength;
        mob.wantZ = (float) Math.sin(mob.yaw) * strength;
    }

    /** [NEW] 쓰러진 몹 자리에 아이템을 떨어뜨림 (손님이 잡았으면 그 손님 화면에 떨어짐) */
    private void giveDrops(Mob mob) {
        switch (mob.kind) {
            case PUFFHOG -> {
                drop(mob, ItemType.MEAT, 1 + random.nextInt(2));
                drop(mob, ItemType.FLUFF, 1 + random.nextInt(2));  // [NEW] 침대 재료
                drop(mob, null, 1 + random.nextInt(3));             // 경험치
            }
            case GLOOMLING -> {
                if (random.nextFloat() < 0.6f) drop(mob, ItemType.COAL, 1);
                drop(mob, null, 5);
            }
            case PEBBLECRAB -> {
                drop(mob, ItemType.CRAB_SHELL, 1 + random.nextInt(2));
                drop(mob, null, 3);
            }
            case THORNSPITTER -> {
                if (random.nextFloat() < 0.7f) drop(mob, ItemType.ARROW, 1 + random.nextInt(2));
                drop(mob, ItemType.STICK, 1);
                drop(mob, null, 5);
            }
        }
    }

    /** item == null 이면 경험치 구슬 count 점 */
    private void drop(Mob mob, ItemType item, int count) {
        Vector3f p = mob.position;
        if (mob.lastAttacker > 0 && remoteHit != null) remoteHit.giveItem(mob.lastAttacker, item, count, p.x, p.y + 0.5f, p.z);
        else if (drops != null) {
            if (item == null) drops.spawnXp(count, p.x, p.y + 0.5f, p.z);
            else drops.spawn(item, count, p.x, p.y + 0.5f, p.z);
        }
    }

    /** [NEW] 바위게: 평소엔 옆걸음으로 어슬렁, 맞으면 8초 동안 가장 가까운 사람을 쫓아가 꼬집음 */
    private void thinkCrab(Mob mob, float dt) {
        mob.attackCooldown = Math.max(0, mob.attackCooldown - dt);
        if (mob.fleeSeconds > 0) {  // 게에게 fleeSeconds = 화난 시간
            mob.fleeSeconds -= dt;
            Vector3f eye = player.getCamera().getPosition();
            float tx = eye.x, tz = eye.z;
            int targetId = -1;
            float best = player.getVitals().isDead() ? Float.MAX_VALUE : (float) Math.hypot(tx - mob.position.x, tz - mob.position.z);
            for (RemotePlayer other : others) {
                if (!other.isVisible()) continue;
                float d = (float) Math.hypot(other.x - mob.position.x, other.z - mob.position.z);
                if (d < best) { best = d; tx = other.x; tz = other.z; targetId = other.id; }
            }
            float dx = tx - mob.position.x, dz = tz - mob.position.z;
            mob.yaw = (float) Math.atan2(dz, dx);
            mob.speedScale = 1.3f;
            face(mob, best > 1.0f ? 1 : 0);
            if (best < 1.4f && mob.attackCooldown <= 0) {
                if (targetId < 0) player.hurtBy(2, dx, dz);
                else if (remoteHit != null) remoteHit.playerHurt(targetId, 2, dx, dz);
                mob.attackCooldown = 1.2f;
                Sound.play(Sound.Effect.CRAB_CLICK, mob.position.x, mob.position.y + 0.3f, mob.position.z, 0.8f);
            }
            return;
        }
        mob.speedScale = 0.7f;
        mob.thinkSeconds -= dt;
        if (mob.thinkSeconds <= 0) {
            mob.thinkSeconds = 1.5f + random.nextFloat() * 3;
            mob.yaw = random.nextFloat() * (float) Math.PI * 2;
            mob.wantX = random.nextFloat() < 0.6f ? 1 : 0;
        }
        face(mob, mob.wantX != 0 || mob.wantZ != 0 ? 1 : 0);
    }

    /** [NEW] 몹 저장: 종류·위치·체력 (월드 폴더의 mobs.dat) */
    public void save(java.nio.file.Path file) {
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(java.nio.file.Files.newOutputStream(file))) {
            int alive = 0;
            for (Mob m : mobs) if (m.isAlive()) alive++;
            out.writeInt(alive);
            for (Mob m : mobs) {
                if (!m.isAlive()) continue;
                out.writeByte(m.kind.ordinal());
                out.writeFloat(m.position.x);
                out.writeFloat(m.position.y);
                out.writeFloat(m.position.z);
                out.writeFloat(m.yaw);
                out.writeInt(m.health);
            }
        } catch (java.io.IOException exception) {
            System.err.println("몹 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    public void load(java.nio.file.Path file) {
        if (!java.nio.file.Files.exists(file)) return;
        try (java.io.DataInputStream in = new java.io.DataInputStream(java.nio.file.Files.newInputStream(file))) {
            int count = in.readInt();
            for (int i = 0; i < count; i++) {
                Mob.Kind kind = Mob.Kind.values()[in.readUnsignedByte()];
                Mob m = new Mob(kind, in.readFloat(), in.readFloat(), in.readFloat(), random);
                m.yaw = in.readFloat();
                m.health = in.readInt();
                mobs.add(m);
            }
        } catch (java.io.IOException | RuntimeException exception) {
            System.err.println("몹을 불러오지 못했습니다: " + exception.getMessage());
        }
    }

    // ---------- 생기기 ----------
    private void trySpawn(boolean allowHostile) {
        int puffhogs = 0, gloomlings = 0, crabs = 0, spitters = 0;
        for (Mob mob : mobs) {
            switch (mob.kind) {
                case PUFFHOG -> puffhogs++;
                case GLOOMLING -> gloomlings++;
                case PEBBLECRAB -> crabs++;
                case THORNSPITTER -> spitters++;
            }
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
        if (crabs < Config.MAX_CRABS) {
            // [NEW] 바위게: 물가 모래 위
            int[] spot = randomSpot(eye, 18, 40, true);
            boolean nearWater = spot != null && (world.getBlock(spot[0] + 2, spot[1] - 1, spot[2]) == BlockType.WATER || world.getBlock(spot[0] - 2, spot[1] - 1, spot[2]) == BlockType.WATER
                || world.getBlock(spot[0], spot[1] - 1, spot[2] + 2) == BlockType.WATER || world.getBlock(spot[0], spot[1] - 1, spot[2] - 2) == BlockType.WATER);
            if (nearWater && world.getBlock(spot[0], spot[1] - 1, spot[2]) == BlockType.SAND) spawnNear(Mob.Kind.PEBBLECRAB, spot);  // 사막이 아니라 물가만
        }
        if (allowHostile && spitters < Config.MAX_SPITTERS) {
            int[] spot = randomSpot(eye, 24, 44, random.nextBoolean());
            if (spot != null && world.getBrightness(spot[0], spot[1], spot[2]) < 0.3f && random.nextFloat() < 0.5f) spawnNear(Mob.Kind.THORNSPITTER, spot);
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
        BlockType feet = world.getBlock(x, y, z), head = world.getBlock(x, y + 1, z);
        return !feet.isSolid() && !head.isSolid() && feet != BlockType.WATER && feet != BlockType.LAVA;  // 풀 위에도 생김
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
        if (remote) {
            // 손님: 호스트에게 알리고 소리·빨간 빛만 먼저 보여 줌
            if (remoteHit != null) remoteHit.mobAttacked(mob.id, damage, lookDirection.x, lookDirection.z);
            mob.hurtSeconds = 0.3f;
            Sound.play(Sound.Effect.HIT, mob.position.x, mob.position.y + 0.5f, mob.position.z, 0.8f);
            return;
        }
        if (!mob.hurt(damage, lookDirection.x, lookDirection.z)) return;
        mob.lastAttacker = 0;
        Sound.play(Sound.Effect.HIT, mob.position.x, mob.position.y + 0.5f, mob.position.z, 0.8f);
        Sound.play(mob.kind == Mob.Kind.PUFFHOG ? Sound.Effect.PUFF_HURT : mob.kind == Mob.Kind.GLOOMLING ? Sound.Effect.GLOOM_HURT : Sound.Effect.CRAB_CLICK,
            mob.position.x, mob.position.y + 0.5f, mob.position.z, 0.8f);
        if (mob.kind == Mob.Kind.PUFFHOG) {
            mob.fleeSeconds = 4;   // 도망
            mob.thinkSeconds = 0;
        } else if (mob.kind == Mob.Kind.PEBBLECRAB) {
            mob.fleeSeconds = 8;   // 화남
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
            switch (mob.kind) {
                case PUFFHOG -> addPuffhog(boxes, model, mob);
                case GLOOMLING -> addGloomling(boxes, model, mob);
                case PEBBLECRAB -> addCrab(boxes, model, mob);
                case THORNSPITTER -> addSpitter(boxes, model, mob);
            }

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

    /** [NEW] 가시쏘개: 가는 줄기 몸통 + 둥근 머리(앞 = 입) + 가시. 걸을 때 좌우로 흔들림 */
    private static void addSpitter(HandRenderer boxes, Matrix4f model, Mob mob) {
        float sway = (float) Math.sin(mob.walkTime * 2) * 0.08f;
        Matrix4f body = new Matrix4f(model).rotateX(sway);
        int[] thorn = all(TextureAtlas.THORN_TILE);
        boxes.addBox(body, -0.16f, 0, -0.16f, 0.16f, 0.9f, 0.16f, thorn, false);
        int[] head = all(TextureAtlas.THORN_TILE);
        head[5] = TextureAtlas.SPITTER_FACE_TILE;  // +X = 입
        float puff = mob.attackCooldown > 2.0f ? 0.05f : 0;  // 쏘는 순간 머리가 부풂
        boxes.addBox(body, -0.32f - puff, 0.9f, -0.32f - puff, 0.32f + puff, 1.55f + puff, 0.32f + puff, head, false);
        for (int i = 0; i < 4; i++) {
            Matrix4f spike = new Matrix4f(body).translate(0, 0.35f + (i % 2) * 0.3f, 0).rotateY((float) (i * Math.PI / 2 + 0.4f));
            boxes.addBox(spike, 0.14f, -0.03f, -0.03f, 0.36f, 0.03f, 0.03f, thorn, false);
        }
    }

    /** [NEW] 바위게: 납작한 등딱지 + 앞 집게 두 개 + 양옆 다리 3쌍. 옆걸음이라 몸을 90도 돌려 그림 */
    private static void addCrab(HandRenderer boxes, Matrix4f model, Mob mob) {
        Matrix4f body = new Matrix4f(model).rotateY((float) Math.PI / 2);
        float step = (float) Math.sin(mob.walkTime * 6) * 0.35f;
        int shell = TextureAtlas.CRAB_SHELL_TILE;
        int[] shellAll = all(shell);
        for (int side = -1; side <= 1; side += 2) {
            for (int leg = 0; leg < 3; leg++) {
                float lx = -0.25f + leg * 0.25f;
                float swing = (leg % 2 == 0 ? step : -step) * side;
                Matrix4f l = new Matrix4f(body).translate(lx, 0.25f, side * 0.38f).rotateX(side * (0.9f + swing));
                boxes.addBox(l, -0.04f, -0.3f, -0.04f, 0.04f, 0, 0.04f, shellAll, false);
            }
        }
        int[] top = all(shell);
        top[5] = TextureAtlas.CRAB_FACE_TILE;  // +X = 앞(눈)
        boxes.addBox(body, -0.36f, 0.18f, -0.4f, 0.36f, 0.5f, 0.4f, top, false);
        float pinch = mob.attackCooldown > 0.9f ? 0.25f : 0;  // 꼬집는 순간 집게를 듦
        for (int side = -1; side <= 1; side += 2) {
            Matrix4f claw = new Matrix4f(body).translate(0.4f, 0.32f + pinch, side * 0.22f).rotateZ(pinch);
            boxes.addBox(claw, 0, -0.08f, -0.09f, 0.22f, 0.1f, 0.09f, shellAll, false);
        }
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
