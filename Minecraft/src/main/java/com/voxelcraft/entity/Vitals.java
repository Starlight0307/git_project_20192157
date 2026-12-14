package com.voxelcraft.entity;

import com.voxelcraft.Config;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * [NEW] 체력·배고픔 계산 (화면·입력과 분리해서 혼자 시험할 수 있게).
 * 피로도(exhaustion)가 4 쌓일 때마다 배고픔 1 감소. 배고픔이 많으면 체력 회복, 0이면 체력 감소.
 */
public final class Vitals {
    private int health = Config.MAX_HEALTH;
    private int hunger = Config.MAX_HUNGER;
    private float exhaustion;
    private float regenTimer;
    private float invincibleTimer;
    private float hurtFlash;  // 맞았을 때 화면이 붉어지는 정도 (1 → 0)
    // [NEW] 경험치: 레벨과 이번 레벨에서 모은 점수
    private int level;
    private int xp;

    public int getLevel() { return level; }
    /** 다음 레벨까지 채운 비율 0~1 */
    public float getXpProgress() { return xp / (float) xpToNext(level); }
    public static int xpToNext(int level) { return 7 + level * 2; }

    public void addXp(int points) {
        xp += points;
        while (xp >= xpToNext(level)) {
            xp -= xpToNext(level);
            level++;
        }
    }

    /** 쓰러질 때 흘리는 경험치 (가진 것의 일부) 를 돌려주고 모두 잃음 */
    public int loseXp() {
        int total = xp;
        for (int l = 0; l < level; l++) total += xpToNext(l);
        level = 0;
        xp = 0;
        return Math.min(100, total / 2);
    }

    public int getHealth() { return health; }
    public int getHunger() { return hunger; }
    public boolean isDead() { return health <= 0; }
    public float getHurtFlash() { return hurtFlash; }
    public boolean canSprint() { return hunger > Config.SPRINT_MIN_HUNGER; }
    public boolean canEat() { return hunger < Config.MAX_HUNGER; }

    /** 매 고정 틱마다: 시간 흐름에 따른 피로, 회복·굶주림 */
    public void tick(float seconds) {
        if (isDead()) return;
        invincibleTimer = Math.max(0, invincibleTimer - seconds);
        hurtFlash = Math.max(0, hurtFlash - seconds * 2.5f);
        addExhaustion(seconds * Config.EXHAUSTION_PER_SECOND);
        regenTimer += seconds;
        if (regenTimer >= Config.REGEN_INTERVAL_SECONDS) {
            regenTimer = 0;
            if (hunger >= Config.REGEN_MIN_HUNGER && health < Config.MAX_HEALTH) {
                health++;
                addExhaustion(Config.EXHAUSTION_PER_REGEN);
            } else if (hunger == 0) {
                damage(1, true);
            }
        }
    }

    public void addExhaustion(float amount) {
        exhaustion += amount;
        while (exhaustion >= Config.EXHAUSTION_PER_HUNGER) {
            exhaustion -= Config.EXHAUSTION_PER_HUNGER;
            hunger = Math.max(0, hunger - 1);
        }
    }

    /** 피해. 무적 시간 중이면 무시 (굶주림은 무적 무시) */
    public void damage(int amount, boolean ignoreInvincible) {
        if (amount <= 0 || isDead() || (!ignoreInvincible && invincibleTimer > 0)) return;
        health = Math.max(0, health - amount);
        invincibleTimer = Config.INVINCIBLE_SECONDS;
        hurtFlash = 1;
    }

    /** [NEW] 떨어진 높이(블록)에 따른 낙하 피해: 3칸까지는 괜찮고 그 위로 한 칸마다 1 */
    public static int fallDamage(float fallDistance) {
        return (int) Math.max(0, Math.floor(fallDistance - Config.SAFE_FALL_DISTANCE));
    }

    public void eat(int food) {
        hunger = Math.min(Config.MAX_HUNGER, hunger + food);
    }

    public void reset() {
        health = Config.MAX_HEALTH;
        hunger = Config.MAX_HUNGER;
        exhaustion = 0;
        regenTimer = 0;
        invincibleTimer = Config.INVINCIBLE_SECONDS;
        hurtFlash = 0;
    }

    public void save(Path file) {
        try {
            Files.createDirectories(file.getParent());
            try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(file))) {
                output.writeInt(health);
                output.writeInt(hunger);
                output.writeFloat(exhaustion);
                output.writeInt(level);  // [NEW] 뒤에 붙여 예전 파일도 읽힘
                output.writeInt(xp);
            }
        } catch (IOException exception) {
            System.err.println("체력·배고픔 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    public void load(Path file) {
        if (!Files.exists(file)) return;
        try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
            health = Math.max(1, Math.min(Config.MAX_HEALTH, input.readInt()));  // 쓰러진 채 저장됐으면 1로
            hunger = Math.max(0, Math.min(Config.MAX_HUNGER, input.readInt()));
            exhaustion = input.readFloat();
            if (input.available() >= 8) {
                level = input.readInt();
                xp = input.readInt();
            }
        } catch (IOException exception) {
            System.err.println("체력·배고픔 저장 데이터를 읽지 못해 가득 찬 상태로 시작합니다: " + exception.getMessage());
        }
    }

    /** [NEW] 자체 확인: java -cp build/classes/java/main com.voxelcraft.entity.Vitals */
    public static void main(String[] arguments) {
        check(fallDamage(3.0f) == 0 && fallDamage(3.9f) == 0 && fallDamage(4.0f) == 1 && fallDamage(10.5f) == 7, "낙하 피해");
        Vitals v = new Vitals();
        v.damage(5, false);
        check(v.getHealth() == 15, "피해");
        v.damage(5, false);
        check(v.getHealth() == 15, "무적 시간 중엔 피해 없음");
        for (int i = 0; i < 20 * 5; i++) v.tick(0.05f);  // 5초
        check(v.getHealth() == 16, "배부르면 회복: " + v.getHealth());
        v.addExhaustion(Config.EXHAUSTION_PER_HUNGER * 25);
        check(v.getHunger() == 0 && !v.canSprint(), "배고픔 0, 달리기 불가");
        int before = v.getHealth();
        for (int i = 0; i < 20 * 5; i++) v.tick(0.05f);
        check(v.getHealth() == before - 1, "굶주리면 체력 감소");
        v.eat(4);
        check(v.getHunger() == 4, "먹기");
        v.damage(100, true);
        check(v.isDead(), "쓰러짐");
        v.reset();
        check(v.getHealth() == Config.MAX_HEALTH && v.getHunger() == Config.MAX_HUNGER, "다시 시작");
        Vitals xpCheck = new Vitals();
        xpCheck.addXp(7 + 9 + 1);
        if (xpCheck.getLevel() != 2 || xpCheck.xp != 1) throw new AssertionError("경험치 7 → 레벨1, 9 더 → 레벨2, 1 남음");
        System.out.println("Vitals self-test OK");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
