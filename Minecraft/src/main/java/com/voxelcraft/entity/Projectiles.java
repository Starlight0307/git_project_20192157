package com.voxelcraft.entity;

import com.voxelcraft.Config;
import com.voxelcraft.engine.Camera;
import com.voxelcraft.engine.HandRenderer;
import com.voxelcraft.engine.Sound;
import com.voxelcraft.engine.TextureAtlas;
import com.voxelcraft.item.ItemType;
import com.voxelcraft.net.RemotePlayer;
import com.voxelcraft.world.World;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * [NEW] 날아가는 것들: 플레이어의 화살, 가시쏘개의 가시. 중력으로 휘며 날고, 블록에 박히거나 몸에 맞는다.
 * 플레이어 화살은 박힌 뒤 다가가면 다시 주울 수 있다. 손님 화면의 가시는 호스트가 보낸 위치(ghost)만 그린다.
 */
public final class Projectiles {
    private static final float GRAVITY = 14f;
    private static final float STUCK_SECONDS = 30f;

    private static final class Shot {
        final Vector3f position = new Vector3f();
        final Vector3f velocity = new Vector3f();
        final boolean fromPlayer;
        final int damage;
        float age;
        boolean stuck;

        Shot(boolean fromPlayer, int damage) {
            this.fromPlayer = fromPlayer;
            this.damage = damage;
        }
    }

    private final World world;
    private final Player player;
    private final MobManager mobs;
    private final List<Shot> shots = new ArrayList<>();
    private List<float[]> ghosts = List.of();   // 손님: 호스트의 가시 (x,y,z,vx,vy,vz)
    private Collection<RemotePlayer> others = List.of();
    private MobManager.RemoteHit remoteHit;

    public Projectiles(World world, Player player, MobManager mobs) {
        this.world = world;
        this.player = player;
        this.mobs = mobs;
    }

    public void setOthers(Collection<RemotePlayer> others) { this.others = others; }
    public void setRemoteHit(MobManager.RemoteHit remoteHit) { this.remoteHit = remoteHit; }
    public void setGhosts(List<float[]> ghosts) { this.ghosts = ghosts; }

    /** 플레이어가 쏜 화살 */
    public void shootArrow(Vector3f eye, Vector3f direction, float speed, int damage) {
        Shot shot = new Shot(true, damage);
        shot.position.set(eye).fma(0.4f, direction);
        shot.velocity.set(direction).normalize().mul(speed);
        shots.add(shot);
        Sound.play(Sound.Effect.BOW, eye.x, eye.y, eye.z, 0.7f);
    }

    /** 몹이 쏜 가시 (from → to 를 향해 살짝 위로 던짐) */
    public void shootThorn(Vector3f from, float toX, float toY, float toZ, int damage) {
        Shot shot = new Shot(false, damage);
        shot.position.set(from);
        Vector3f dir = new Vector3f(toX - from.x, toY - from.y, toZ - from.z);
        float distance = dir.length();
        float speed = 16f;
        dir.normalize().mul(speed);
        dir.y += GRAVITY * (distance / speed) * 0.5f;  // 날아가는 동안 떨어질 만큼 미리 위로
        shot.velocity.set(dir);
        shots.add(shot);
        Sound.play(Sound.Effect.SPIT, from.x, from.y, from.z, 0.7f);
    }

    /** 호스트: 보낼 가시 목록 */
    public List<float[]> thornSnapshot() {
        List<float[]> list = new ArrayList<>();
        for (Shot s : shots) {
            if (!s.fromPlayer && !s.stuck) list.add(new float[] {s.position.x, s.position.y, s.position.z, s.velocity.x, s.velocity.y, s.velocity.z});
        }
        return list;
    }

    public void update(float dt) {
        Vector3f eye = player.getCamera().getPosition();
        for (int i = shots.size() - 1; i >= 0; i--) {
            Shot s = shots.get(i);
            s.age += dt;
            if (s.stuck) {
                // 박힌 화살 줍기
                if (s.fromPlayer && s.age > 0.5f && s.position.distance(eye.x, eye.y - 1.0f, eye.z) < 1.5f
                    && player.getInventory().add(ItemType.ARROW, 1) == 0) {
                    Sound.play(Sound.Effect.PICKUP, s.position.x, s.position.y, s.position.z, 0.5f);
                    shots.remove(i);
                } else if (s.age > STUCK_SECONDS) {
                    shots.remove(i);
                }
                continue;
            }
            if (s.age > 10 || s.position.y < -10) {
                shots.remove(i);
                continue;
            }
            s.velocity.y -= GRAVITY * dt;
            // 빠르면 칸을 건너뛰지 않게 잘게 나눠 움직임
            Vector3f step = new Vector3f(s.velocity).mul(dt);
            int pieces = Math.max(1, (int) Math.ceil(step.length() / 0.25f));
            step.div(pieces);
            boolean gone = false;
            for (int k = 0; k < pieces && !gone; k++) {
                Vector3f dir = new Vector3f(step).normalize();
                float len = step.length();
                if (s.fromPlayer) {
                    Mob hit = mobs.raycast(s.position, dir, len);
                    if (hit != null) {
                        mobs.attack(hit, s.damage, s.velocity);
                        gone = true;
                        break;
                    }
                } else if (hitsPlayers(s)) {
                    gone = true;
                    break;
                }
                s.position.add(step);
                if (world.getBlock((int) Math.floor(s.position.x), (int) Math.floor(s.position.y), (int) Math.floor(s.position.z)).isSolid()) {
                    s.position.sub(step);
                    s.stuck = true;
                    s.age = 0;
                    if (!s.fromPlayer) gone = true;  // 가시는 부서짐
                    break;
                }
            }
            if (gone) shots.remove(i);
        }
    }

    /** 가시가 나 또는 다른 플레이어 몸에 닿았는지 (닿으면 피해) */
    private boolean hitsPlayers(Shot s) {
        Vector3f eye = player.getCamera().getPosition();
        if (!player.getVitals().isDead() && insideBody(s.position, eye.x, eye.y - Config.PLAYER_HEIGHT, eye.z)) {
            player.hurtBy(s.damage, s.velocity.x, s.velocity.z);
            return true;
        }
        for (RemotePlayer other : others) {
            if (other.isVisible() && insideBody(s.position, other.x, other.feetY(), other.z)) {
                if (remoteHit != null) remoteHit.playerHurt(other.id, s.damage, s.velocity.x, s.velocity.z);
                return true;
            }
        }
        return false;
    }

    private static boolean insideBody(Vector3f p, float x, float feet, float z) {
        float half = Config.PLAYER_WIDTH / 2 + 0.1f;
        return Math.abs(p.x - x) < half && Math.abs(p.z - z) < half && p.y > feet && p.y < feet + Config.PLAYER_HEIGHT;
    }

    // ---------- 그리기: 날아가는 방향으로 누운 가는 막대 ----------
    public void render(HandRenderer boxes, Camera camera, float aspect, TextureAtlas atlas) {
        if (shots.isEmpty() && ghosts.isEmpty()) return;
        Matrix4f viewProjection = camera.getProjectionMatrix(aspect).mul(new Matrix4f(camera.getViewMatrix()));
        boxes.setTint(0, 0, 0, 0);
        float light = world.getDaylight() * 0.8f + 0.2f;
        boxes.begin();
        int queued = 0;
        List<float[]> all = new ArrayList<>(ghosts);
        for (Shot s : shots) all.add(new float[] {s.position.x, s.position.y, s.position.z, s.velocity.x, s.velocity.y, s.velocity.z, s.fromPlayer ? 1 : 0});
        for (float[] g : all) {
            Vector3f p = new Vector3f(g[0], g[1], g[2]), v = new Vector3f(g[3], g[4], g[5]);
            addShot(boxes, p, v, g.length > 6 && g[6] > 0, v);
            if (++queued == 14) {  // 한 번에 그릴 수 있는 상자 수를 넘지 않게 나눠 그림
                boxes.draw(viewProjection, light, atlas);
                boxes.begin();
                queued = 0;
            }
        }
        boxes.draw(viewProjection, light, atlas);
    }

    private static void addShot(HandRenderer boxes, Vector3f p, Vector3f v, boolean arrow, Vector3f facing) {
        float yaw = (float) Math.atan2(facing.x, facing.z);
        float pitch = (float) Math.atan2(facing.y, Math.hypot(facing.x, facing.z));
        Matrix4f model = new Matrix4f().translate(p).rotateY(yaw).rotateX(-pitch);
        int tile = arrow ? 7 : TextureAtlas.THORN_TILE;
        int[] tiles = {tile, tile, tile, tile, tile, tile};
        float half = arrow ? 0.03f : 0.06f, length = arrow ? 0.5f : 0.3f;
        boxes.addBox(model, -half, -half, -length, half, half, 0.05f, tiles, false);
        if (arrow) {
            int[] tip = {2, 2, 2, 2, 2, 2};  // 돌 화살촉
            boxes.addBox(model, -0.05f, -0.05f, 0.05f, 0.05f, 0.05f, 0.15f, tip, false);
        }
    }
}
