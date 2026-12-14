package com.voxelcraft.net;

import com.voxelcraft.Config;
import com.voxelcraft.engine.HandRenderer;
import com.voxelcraft.engine.TextureAtlas;
import com.voxelcraft.world.World;
import org.joml.Matrix4f;

/**
 * [NEW] 다른 플레이어: 받은 위치(눈 높이 기준)로 부드럽게 따라가며 상자 사람 모양으로 그린다.
 * 모양은 1인칭 팔과 같은 청록 옷 + 피부색 머리, 걸으면 팔다리가 앞뒤로 흔들림.
 */
public final class RemotePlayer {
    public final int id;
    public final String name;
    // 받은 목표 (다른 스레드가 씀)
    private volatile float targetX, targetY, targetZ, targetYaw, targetPitch;
    private volatile boolean hasTarget;
    // 그리는 위치 (main 스레드)
    public float x, y, z, yaw, pitch;
    private float walk;
    private boolean placed;

    public RemotePlayer(int id, String name) {
        this.id = id;
        this.name = name;
    }

    public void setTarget(float x, float y, float z, float yaw, float pitch) {
        targetX = x;
        targetY = y;
        targetZ = z;
        targetYaw = yaw;
        targetPitch = pitch;
        hasTarget = true;
    }

    public boolean isVisible() { return placed; }

    /** 목표 쪽으로 부드럽게 이동 (매 프레임) */
    public void update(float dt) {
        if (!hasTarget) return;
        if (!placed) {
            x = targetX;
            y = targetY;
            z = targetZ;
            yaw = targetYaw;
            placed = true;
        }
        float k = Math.min(1, dt * 12);
        float dx = (targetX - x) * k, dz = (targetZ - z) * k;
        x += dx;
        z += dz;
        y += (targetY - y) * k;
        float dyaw = ((targetYaw - yaw) % 360 + 540) % 360 - 180;  // 가까운 쪽으로 돌기
        yaw += dyaw * k;
        pitch += (targetPitch - pitch) * k;
        walk += (float) Math.hypot(dx, dz) * 2.6f;
    }

    /** 발 위치 */
    public float feetY() {
        return y - Config.PLAYER_HEIGHT;
    }

    public void render(HandRenderer boxes, Matrix4f viewProjection, World world, TextureAtlas atlas) {
        if (!placed) return;
        boxes.begin();
        float swing = (float) Math.sin(walk) * 0.7f;
        // 카메라 yaw: 앞 = (cos, sin). 상자 모델은 +X 가 앞
        Matrix4f body = new Matrix4f().translate(x, feetY(), z).rotateY((float) -Math.toRadians(yaw));
        int skin = TextureAtlas.SKIN_TILE, cloth = TextureAtlas.SLEEVE_TILE, dark = TextureAtlas.GLOOM_TILE;
        int[] skinAll = {skin, skin, skin, skin, skin, skin}, clothAll = {cloth, cloth, cloth, cloth, cloth, cloth},
            darkAll = {dark, dark, dark, dark, dark, dark};
        // 다리 2개 (어두운 바지)
        for (int side = -1; side <= 1; side += 2) {
            Matrix4f leg = new Matrix4f(body).translate(0, 0.75f, side * 0.11f).rotateZ(side * swing);
            boxes.addBox(leg, -0.11f, -0.75f, -0.11f, 0.11f, 0, 0.11f, darkAll, false);
        }
        boxes.addBox(body, -0.14f, 0.75f, -0.24f, 0.14f, 1.4f, 0.24f, clothAll, false);  // 몸통
        // 팔 2개 (소매 + 손)
        for (int side = -1; side <= 1; side += 2) {
            Matrix4f arm = new Matrix4f(body).translate(0, 1.38f, side * 0.34f).rotateZ(-side * swing);
            boxes.addBox(arm, -0.1f, -0.3f, -0.1f, 0.1f, 0.02f, 0.1f, clothAll, false);
            boxes.addBox(arm, -0.09f, -0.62f, -0.09f, 0.09f, -0.3f, 0.09f, skinAll, false);
        }
        // 머리: 위아래로 고개 + 앞(+X)에 눈 두 개
        Matrix4f head = new Matrix4f(body).translate(0, 1.4f, 0).rotateZ((float) Math.toRadians(pitch));
        boxes.addBox(head, -0.22f, 0, -0.22f, 0.22f, 0.44f, 0.22f, skinAll, false);
        boxes.addBox(head, 0.22f, 0.22f, -0.13f, 0.235f, 0.29f, -0.06f, darkAll, false);
        boxes.addBox(head, 0.22f, 0.22f, 0.06f, 0.235f, 0.29f, 0.13f, darkAll, false);
        float light = world.getBrightness((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z));
        boxes.setTint(0, 0, 0, 0);
        boxes.draw(viewProjection, 0.18f + 0.85f * light, atlas);
    }
}
