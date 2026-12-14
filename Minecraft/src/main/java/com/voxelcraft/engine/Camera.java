package com.voxelcraft.engine;

import com.voxelcraft.Config;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** [NEW] 플레이어 위치와 마우스 회전값으로 View 행렬을 만든다. */
public final class Camera {
    private final Vector3f position = new Vector3f(8.0f, 70.0f, 8.0f);
    private final Vector3f front = new Vector3f(0.0f, 0.0f, -1.0f);
    private final Vector3f right = new Vector3f(1.0f, 0.0f, 0.0f);
    private final Vector3f up = new Vector3f(0.0f, 1.0f, 0.0f);
    private final Matrix4f viewMatrix = new Matrix4f();
    private final Matrix4f projectionMatrix = new Matrix4f();
    private float yaw = -90.0f;
    private float pitch;
    // [NEW] 보이는 것만 바꾸는 값: 앉으면 눈높이를 낮추고, 달리면 시야각을 넓힘 (몸 위치·충돌은 그대로)
    private float eyeDrop;
    private float fovScale = 1.0f;

    public void setEyeDrop(float value) { eyeDrop = value; }
    public void setFovScale(float value) { fovScale = value; }

    public void updatePosition(float x, float y, float z) {
        position.set(x, y, z);
    }

    public void rotate(float yawDeltaDeg, float pitchDeltaDeg) {
        yaw += yawDeltaDeg * com.voxelcraft.Settings.sensitivity;
        pitch += pitchDeltaDeg * com.voxelcraft.Settings.sensitivity;
        pitch = Math.max(-89.0f, Math.min(89.0f, pitch));
        updateVectors();
    }

    private void updateVectors() {
        float yawRadians = (float) Math.toRadians(yaw);
        float pitchRadians = (float) Math.toRadians(pitch);
        front.set(
            (float) (Math.cos(pitchRadians) * Math.cos(yawRadians)),
            (float) Math.sin(pitchRadians),
            (float) (Math.cos(pitchRadians) * Math.sin(yawRadians))
        ).normalize();
        front.cross(up, right).normalize();
    }

    public Matrix4f getViewMatrix() {
        Vector3f eye = new Vector3f(position.x, position.y - eyeDrop, position.z);
        Vector3f target = new Vector3f(eye).add(front);
        return viewMatrix.setLookAt(eye, target, up);
    }

    public Matrix4f getProjectionMatrix(float aspectRatio) {
        return projectionMatrix.setPerspective(
            (float) Math.toRadians(com.voxelcraft.Settings.fov * fovScale),
            aspectRatio,
            Config.NEAR_PLANE,
            Config.FAR_PLANE
        );
    }

    /** [NEW] 저장한 방향으로 되돌리기 */
    public void setRotation(float yawDeg, float pitchDeg) {
        yaw = yawDeg;
        pitch = Math.max(-89.0f, Math.min(89.0f, pitchDeg));
        updateVectors();
    }

    public Vector3f getPosition() {
        return position;
    }

    public Vector3f getFront() {
        return front;
    }

    public float getYaw() {
        return yaw;
    }

    public float getPitch() {
        return pitch;
    }
}
