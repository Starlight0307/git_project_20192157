package com.voxelcraft.entity;

import com.voxelcraft.Config;
import com.voxelcraft.world.World;
import org.joml.Vector3f;

import java.util.Random;

/**
 * [NEW] 몹 한 마리: 위치(발 가운데), 속도, 체력, 맞음·죽음 시간. 움직임과 충돌은 플레이어와 같은 방식(축마다 따로).
 * 행동(돌아다니기·쫓기)은 MobManager 가 정한 "가고 싶은 방향"을 따른다.
 */
public final class Mob {
    public enum Kind {
        PUFFHOG("솜털돼지", 8, 0.9f, 1.0f, 1.6f, false),
        GLOOMLING("어둠방울", 16, 0.8f, 1.15f, 3.0f, true),
        PEBBLECRAB("바위게", 12, 0.9f, 0.6f, 2.2f, false),  // [NEW] 바닷가 게: 건드리면 화내고 꼬집음
        THORNSPITTER("가시쏘개", 14, 0.7f, 1.6f, 2.4f, true);  // [NEW] 밤의 원거리 몹: 거리를 두고 가시를 쏨

        public final String koreanName;
        public final int maxHealth;
        public final float width;
        public final float height;
        public final float speed;
        public final boolean hostile;  // 늘 공격하는지

        Kind(String koreanName, int maxHealth, float width, float height, float speed, boolean hostile) {
            this.hostile = hostile;
            this.koreanName = koreanName;
            this.maxHealth = maxHealth;
            this.width = width;
            this.height = height;
            this.speed = speed;
        }
    }

    private static final float DEATH_SECONDS = 0.7f;

    private static int nextId = 1;
    public final int id;            // [NEW] 멀티플레이에서 같은 몹을 가리키는 번호
    public final Kind kind;
    public float targetX, targetY, targetZ;
    public int lastAttacker = -1;  // [NEW] 마지막으로 때린 사람 번호 (0 = 호스트/혼자 하는 나, -1 = 아무도) — 아이템을 그 사람에게
    public boolean dropsGiven;     // [NEW] 아이템을 이미 줬는지  // [NEW] 손님 화면: 호스트가 보낸 위치로 부드럽게 따라감
    public final Vector3f position = new Vector3f();
    public float yaw;              // 바라보는 방향(라디안), 앞 = (cos, sin)
    public float wantX;            // 가고 싶은 방향 (길이 0~1)
    public float wantZ;
    public float speedScale = 1;   // 도망칠 때 빠르게
    public float velocityY;
    public float knockX;
    public float knockZ;
    public boolean onGround;
    public int health;
    public float hurtSeconds;      // 빨갛게 보이는 시간
    public float invincibleSeconds;
    public float deathSeconds = -1;  // 0 이상이면 쓰러지는 중
    public float walkTime;         // 다리·통통 튀기 그림용
    public float burnSeconds;      // 어둠방울이 햇빛에 녹는 중
    // 생각 상태
    public float thinkSeconds;
    public float fleeSeconds;
    public float attackCooldown;
    public float hopCooldown;

    public Mob(Kind kind, float x, float y, float z, Random random) {
        this(nextId++, kind, x, y, z, random);
    }

    public Mob(int id, Kind kind, float x, float y, float z, Random random) {
        this.id = id;
        this.kind = kind;
        this.health = kind.maxHealth;
        position.set(x, y, z);
        yaw = random.nextFloat() * (float) Math.PI * 2;
    }

    public boolean isAlive() { return deathSeconds < 0; }
    public boolean isGone() { return deathSeconds >= DEATH_SECONDS; }
    public float getDeathProgress() { return Math.max(0, deathSeconds) / DEATH_SECONDS; }

    /** 맞으면 true (무적 시간이면 false) */
    public boolean hurt(int amount, float fromDirX, float fromDirZ) {
        if (!isAlive() || invincibleSeconds > 0) return false;
        health -= amount;
        hurtSeconds = 0.35f;
        invincibleSeconds = 0.4f;
        float length = (float) Math.hypot(fromDirX, fromDirZ);
        if (length > 0.001f) {
            knockX = fromDirX / length * Config.KNOCKBACK_SPEED;
            knockZ = fromDirZ / length * Config.KNOCKBACK_SPEED;
        }
        if (onGround) velocityY = 5.5f;
        if (health <= 0) deathSeconds = 0;
        return true;
    }

    /** 물리: 중력, 가고 싶은 방향 + 밀려나는 힘, 벽에 막히면 한 칸 뛰어오르기 */
    public void physics(World world, float dt) {
        hurtSeconds = Math.max(0, hurtSeconds - dt);
        invincibleSeconds = Math.max(0, invincibleSeconds - dt);
        if (!isAlive()) {
            deathSeconds += dt;
            wantX = wantZ = 0;
        }
        float move = kind.speed * speedScale;
        float dx = (wantX * move + knockX) * dt;
        float dz = (wantZ * move + knockZ) * dt;
        float decay = (float) Math.exp(-8 * dt);
        knockX *= decay;
        knockZ *= decay;

        boolean blocked = false;
        if (dx != 0) {
            if (!collides(world, position.x + dx, position.y + 0.01f, position.z)) position.x += dx;
            else blocked = true;
        }
        if (dz != 0) {
            if (!collides(world, position.x, position.y + 0.01f, position.z + dz)) position.z += dz;
            else blocked = true;
        }
        if (blocked && onGround && (wantX != 0 || wantZ != 0)) velocityY = 8.4f;  // 한 칸 턱 넘기

        velocityY -= Config.GRAVITY * dt;
        float nextY = position.y + velocityY * dt;
        if (collides(world, position.x, nextY, position.z)) {
            if (velocityY < 0) {
                position.y = (float) Math.floor(nextY) + 1;  // 부딪힌 블록 윗면에 서기
                onGround = true;
            }
            velocityY = 0;
        } else {
            position.y = nextY;
            onGround = false;
        }
        if (Math.abs(wantX) + Math.abs(wantZ) > 0.01f) walkTime += dt * move * 2.2f;
    }

    private boolean collides(World world, float x, float feetY, float z) {
        float half = kind.width / 2;
        for (int bx = (int) Math.floor(x - half); bx <= (int) Math.floor(x + half); bx++) {
            for (int by = (int) Math.floor(feetY); by <= (int) Math.floor(feetY + kind.height); by++) {
                for (int bz = (int) Math.floor(z - half); bz <= (int) Math.floor(z + half); bz++) {
                    if (world.getBlock(bx, by, bz).isSolid()) return true;
                }
            }
        }
        return false;
    }

    /** 시선(눈 위치, 방향)이 이 몹 상자에 닿는 거리. 안 닿으면 -1 (슬랩 방식) */
    public float rayDistance(Vector3f origin, Vector3f direction, float maxDistance) {
        float half = kind.width / 2;
        float[] min = {position.x - half, position.y, position.z - half};
        float[] max = {position.x + half, position.y + kind.height, position.z + half};
        float[] o = {origin.x, origin.y, origin.z};
        float[] d = {direction.x, direction.y, direction.z};
        float near = 0, far = maxDistance;
        for (int axis = 0; axis < 3; axis++) {
            if (Math.abs(d[axis]) < 1e-6f) {
                if (o[axis] < min[axis] || o[axis] > max[axis]) return -1;
            } else {
                float t1 = (min[axis] - o[axis]) / d[axis], t2 = (max[axis] - o[axis]) / d[axis];
                near = Math.max(near, Math.min(t1, t2));
                far = Math.min(far, Math.max(t1, t2));
                if (near > far) return -1;
            }
        }
        return near;
    }

    /** [NEW] 자체 확인: 맞기·무적 시간·쓰러짐·시선 맞추기 */
    public static void main(String[] arguments) {
        Mob hog = new Mob(Kind.PUFFHOG, 0, 0, 0, new Random(1));
        if (!hog.hurt(5, 1, 0) || hog.health != 3 || hog.knockX <= 0) throw new AssertionError("첫 타격은 들어가고 밀려남");
        if (hog.hurt(5, 1, 0)) throw new AssertionError("무적 시간에는 안 맞음");
        hog.invincibleSeconds = 0;
        hog.hurt(5, 1, 0);
        if (hog.isAlive()) throw new AssertionError("체력 0 이면 쓰러짐");
        Mob gloom = new Mob(Kind.GLOOMLING, 3, 0, 0, new Random(1));
        float d = gloom.rayDistance(new Vector3f(0, 0.5f, 0), new Vector3f(1, 0, 0), 5);
        if (Math.abs(d - 2.6f) > 0.01f) throw new AssertionError("앞의 몹까지 거리 " + d);
        if (gloom.rayDistance(new Vector3f(0, 0.5f, 0), new Vector3f(-1, 0, 0), 5) >= 0) throw new AssertionError("뒤는 안 맞음");
        if (hog.dropsGiven || hog.lastAttacker != -1) throw new AssertionError("hurt 만으로는 아이템·때린 사람이 정해지지 않음 (MobManager 가 정함)");
        System.out.println("Mob self-test OK");
    }
}
