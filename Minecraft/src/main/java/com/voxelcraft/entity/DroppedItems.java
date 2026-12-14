package com.voxelcraft.entity;

import com.voxelcraft.Config;
import com.voxelcraft.engine.Camera;
import com.voxelcraft.engine.HandRenderer;
import com.voxelcraft.engine.Sound;
import com.voxelcraft.engine.TextureAtlas;
import com.voxelcraft.item.ItemType;
import com.voxelcraft.world.BlockType;
import com.voxelcraft.world.ChunkMesher;
import com.voxelcraft.world.World;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * [NEW] 땅에 떨어진 아이템: 튀어나와 떨어지고, 바닥에서 위아래로 떠다니며 돈다.
 * 플레이어가 가까이 오면 끌려가 주워지고(인벤토리가 차면 남음), 5분 지나면 사라진다. 같은 종류끼리 가까우면 합쳐진다.
 */
public final class DroppedItems {
    private static final float PICKUP_DELAY = 0.6f;   // 막 떨어진 것은 잠깐 못 주움 (Q 로 버린 것 바로 다시 줍지 않게)
    private static final float DESPAWN_SECONDS = 300;
    private static final float SIZE = 0.25f;

    private static final class Item {
        final ItemType type;
        int count;
        final Vector3f position = new Vector3f();
        final Vector3f velocity = new Vector3f();
        float age;
        float pickupDelay;
        boolean onGround;
        final float spin;

        Item(ItemType type, int count, float spin) {
            this.type = type;
            this.count = count;
            this.spin = spin;
        }
    }

    private final World world;
    private final Player player;
    private final List<Item> items = new ArrayList<>();
    private final Random random = new Random();
    private float mergeSeconds;

    public DroppedItems(World world, Player player) {
        this.world = world;
        this.player = player;
    }

    /** (x,y,z) 에서 살짝 튀어나오게 떨어뜨림 */
    public void spawn(ItemType type, int count, float x, float y, float z) {
        Item item = new Item(type, count, random.nextFloat() * 360);
        item.position.set(x, y, z);
        item.velocity.set((random.nextFloat() - 0.5f) * 2.4f, 3.5f, (random.nextFloat() - 0.5f) * 2.4f);
        item.pickupDelay = 0.25f;
        items.add(item);
    }

    /** [NEW] 경험치 구슬 (type 없음, count = 점수) */
    public void spawnXp(int points, float x, float y, float z) {
        while (points > 0) {
            int one = Math.min(points, 4);  // 큰 덩어리 대신 작은 구슬 여러 개
            points -= one;
            spawn(null, one, x, y, z);
        }
    }

    /** 눈앞으로 던짐 (Q, 쓰러질 때) */
    public void toss(ItemType type, int count, Vector3f eye, Vector3f direction, float speed) {
        Item item = new Item(type, count, random.nextFloat() * 360);
        item.position.set(eye.x, eye.y - 0.3f, eye.z);
        item.velocity.set(direction).mul(speed).add(0, 1.5f, 0);
        item.pickupDelay = PICKUP_DELAY * 2;
        items.add(item);
    }

    public void update(float dt) {
        Vector3f eye = player.getCamera().getPosition();
        float bodyY = eye.y - Config.PLAYER_HEIGHT + 0.6f;
        boolean canPick = !player.getVitals().isDead();
        for (int i = items.size() - 1; i >= 0; i--) {
            Item item = items.get(i);
            item.age += dt;
            item.pickupDelay -= dt;
            if (item.age > DESPAWN_SECONDS || item.position.y < -10) {
                items.remove(i);
                continue;
            }
            if (!world.isChunkLoaded((int) Math.floor(item.position.x), (int) Math.floor(item.position.z))) continue;
            float dx = eye.x - item.position.x, dy = bodyY - item.position.y, dz = eye.z - item.position.z;
            float distance = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (canPick && item.pickupDelay <= 0 && distance < 1.8f) {
                if (distance < 0.7f && item.type == null) {
                    player.getVitals().addXp(item.count);
                    Sound.play(Sound.Effect.XP, item.position.x, item.position.y, item.position.z, 0.4f);
                    items.remove(i);
                    continue;
                }
                if (distance < 0.7f) {
                    int left = player.getInventory().add(item.type, item.count);
                    if (left < item.count) {
                        Sound.play(Sound.Effect.PICKUP, item.position.x, item.position.y, item.position.z, 0.5f);
                    }
                    item.count = left;
                    if (left == 0) {
                        items.remove(i);
                        continue;
                    }
                    item.pickupDelay = 1;  // 가방이 차면 잠깐 쉬었다 다시
                } else {
                    // 플레이어 쪽으로 끌려감
                    item.velocity.set(dx, dy, dz).normalize().mul(7);
                    item.position.fma(dt, item.velocity);
                    continue;
                }
            }
            physics(item, dt);
            // [NEW] 용암에 빠지면 타서 없어짐
            if (world.getBlock((int) Math.floor(item.position.x), (int) Math.floor(item.position.y), (int) Math.floor(item.position.z)) == BlockType.LAVA) {
                items.remove(i);
            }
        }
        mergeSeconds -= dt;
        if (mergeSeconds <= 0) {
            mergeSeconds = 0.5f;
            merge();
        }
    }

    private void physics(Item item, float dt) {
        item.velocity.y -= Config.GRAVITY * 0.7f * dt;
        // 블록 안에 끼면 위로 밀어 올림
        if (solid(item.position.x, item.position.y, item.position.z)) {
            item.position.y = (float) Math.floor(item.position.y) + 1.001f;
            item.velocity.y = 0;
        }
        float nx = item.position.x + item.velocity.x * dt;
        if (!solid(nx, item.position.y + 0.05f, item.position.z)) item.position.x = nx;
        else item.velocity.x *= -0.3f;
        float nz = item.position.z + item.velocity.z * dt;
        if (!solid(item.position.x, item.position.y + 0.05f, nz)) item.position.z = nz;
        else item.velocity.z *= -0.3f;
        float ny = item.position.y + item.velocity.y * dt;
        if (solid(item.position.x, ny, item.position.z)) {
            if (item.velocity.y < 0) item.position.y = (float) Math.floor(ny) + 1;
            item.velocity.y = 0;
            item.onGround = true;
        } else {
            item.position.y = ny;
            item.onGround = false;
        }
        float friction = item.onGround ? (float) Math.exp(-8 * dt) : (float) Math.exp(-0.5f * dt);
        item.velocity.x *= friction;
        item.velocity.z *= friction;
    }

    private boolean solid(float x, float y, float z) {
        return world.getBlock((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)).isSolid();
    }

    /** 가까이 있는 같은 아이템 묶기 (바닥이 아이템으로 덮이지 않게) */
    private void merge() {
        for (int a = 0; a < items.size(); a++) {
            Item first = items.get(a);
            for (int b = items.size() - 1; b > a; b--) {
                Item second = items.get(b);
                if (first.type == null || second.type != first.type || first.count + second.count > first.type.getMaxStack()) continue;
                if (first.position.distanceSquared(second.position) < 1.2f) {
                    first.count += second.count;
                    first.age = Math.min(first.age, second.age);
                    items.remove(b);
                }
            }
        }
    }

    // ---------- 그리기 ----------
    public void render(HandRenderer boxes, Camera camera, float aspect, TextureAtlas atlas) {
        if (items.isEmpty()) return;
        Matrix4f viewProjection = camera.getProjectionMatrix(aspect).mul(new Matrix4f(camera.getViewMatrix()));
        float time = (float) org.lwjgl.glfw.GLFW.glfwGetTime();
        boxes.setTint(0, 0, 0, 0);
        for (Item item : items) {
            boxes.begin();
            float bob = (float) Math.sin(time * 2.5f + item.spin) * 0.06f + 0.15f;
            Matrix4f model = new Matrix4f().translate(item.position.x, item.position.y + bob, item.position.z)
                .rotateY((float) Math.toRadians(item.spin + time * 60));
            int copies = item.type == null ? 1 : item.count >= 16 ? 3 : item.count >= 2 ? 2 : 1;  // 여러 개면 겹쳐 보이게
            for (int k = 0; k < copies; k++) {
                Matrix4f one = new Matrix4f(model).translate(k * 0.07f, k * 0.06f, k * -0.05f);
                BlockType block = item.type == null ? null : item.type.getBlock();
                if (item.type == null) {
                    // 경험치 구슬: 작은 빛나는 그림 (늘 카메라 쪽을 대충 보게 두 장)
                    boxes.addQuad(one, -0.12f, -0.12f, 0.24f, 0.24f, 63);
                    boxes.addQuad(new Matrix4f(one).rotateY((float) Math.PI), -0.12f, -0.12f, 0.24f, 0.24f, 63);
                } else if (block != null && block != BlockType.TORCH && !block.isPlant() && block.getLayer() != BlockType.Layer.DOOR) {
                    int[] tiles = new int[6];
                    for (int face = 0; face < 6; face++) tiles[face] = ChunkMesher.tileFor(block, face);
                    boxes.addBox(one, -SIZE / 2, -SIZE / 2, -SIZE / 2, SIZE / 2, SIZE / 2, SIZE / 2, tiles, false);
                } else {
                    // 납작한 그림: 앞뒤 두 장 (한쪽 면만 그려지므로)
                    boxes.addQuad(one, -0.2f, -0.2f, 0.4f, 0.4f, item.type.getIconTile());
                    boxes.addQuad(new Matrix4f(one).rotateY((float) Math.PI), -0.2f, -0.2f, 0.4f, 0.4f, item.type.getIconTile());
                }
            }
            Vector3f p = item.position;
            float light = world.getBrightness((int) Math.floor(p.x), (int) Math.floor(p.y + 0.3f), (int) Math.floor(p.z));
            boxes.draw(viewProjection, item.type == null ? 1.2f : 0.2f + 0.85f * light, atlas);
        }
    }

    // ---------- 저장 ----------
    public void save(Path file) {
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
            int saved = 0;
            for (Item item : items) if (item.type != null) saved++;
            out.writeInt(saved);
            for (Item item : items) {
                if (item.type == null) continue;  // 경험치 구슬은 저장 안 함
                out.writeByte(item.type.getId());
                out.writeInt(item.count);
                out.writeFloat(item.position.x);
                out.writeFloat(item.position.y);
                out.writeFloat(item.position.z);
                out.writeFloat(item.age);
            }
        } catch (IOException exception) {
            System.err.println("떨어진 아이템 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    public void load(Path file) {
        if (!Files.exists(file)) return;
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            int count = in.readInt();
            for (int i = 0; i < count; i++) {
                ItemType type = ItemType.fromId(in.readByte());
                int amount = in.readInt();
                Item item = new Item(type, amount, random.nextFloat() * 360);
                item.position.set(in.readFloat(), in.readFloat(), in.readFloat());
                item.age = in.readFloat();
                if (type != null) items.add(item);
            }
        } catch (IOException | RuntimeException exception) {
            System.err.println("떨어진 아이템을 불러오지 못했습니다: " + exception.getMessage());
        }
    }
}
