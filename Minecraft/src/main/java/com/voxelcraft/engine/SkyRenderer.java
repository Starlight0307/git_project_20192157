package com.voxelcraft.engine;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL30.*;

/**
 * [NEW] 하루 시간에 맞춰 하늘색(낮·노을·밤)·해 방향·블록 빛 색·안개색을 계산하고 하늘을 그린다.
 * 하늘은 화면 가득 삼각형 하나에 셰이더로 그린다 (해·달·별·구름 포함).
 */
public final class SkyRenderer {
    private final Shader shader = Shader.createSkyShader();
    private final int emptyVao = glGenVertexArrays();

    private final Vector3f sunDirection = new Vector3f();
    private final Vector3f zenith = new Vector3f();
    private final Vector3f horizon = new Vector3f();
    private final Vector3f blockTint = new Vector3f();
    private final Vector3f lightDirection = new Vector3f();  // [NEW] 그림자·직사광 방향 (낮 해, 밤 달)
    private final Vector3f lightColor = new Vector3f();
    private final Vector3f skyAmbient = new Vector3f();
    private float night;

    private static final Vector3f DAY_ZENITH = new Vector3f(0.28f, 0.52f, 0.94f);
    private static final Vector3f DAY_HORIZON = new Vector3f(0.70f, 0.83f, 0.97f);
    private static final Vector3f SUNSET_HORIZON = new Vector3f(0.98f, 0.56f, 0.32f);
    private static final Vector3f SUNSET_ZENITH = new Vector3f(0.26f, 0.32f, 0.62f);
    private static final Vector3f NIGHT_ZENITH = new Vector3f(0.006f, 0.010f, 0.035f);
    private static final Vector3f NIGHT_HORIZON = new Vector3f(0.030f, 0.045f, 0.095f);

    private static float smoothstep(float a, float b, float x) {
        float t = Math.max(0, Math.min(1, (x - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }

    /** dayFraction: 0 해 뜰 때, 0.25 정오, 0.5 해 질 때, 0.75 자정 */
    public void update(float dayFraction) {
        double angle = dayFraction * Math.PI * 2;
        sunDirection.set((float) Math.cos(angle), (float) Math.sin(angle), 0.25f).normalize();
        float sunHeight = (float) Math.sin(angle);
        float day = smoothstep(-0.18f, 0.3f, sunHeight);
        float sunset = (float) Math.exp(-sunHeight * sunHeight / 0.025) * smoothstep(-0.3f, 0.0f, sunHeight);
        night = 1 - smoothstep(-0.25f, 0.05f, sunHeight);

        new Vector3f(NIGHT_HORIZON).lerp(DAY_HORIZON, day, horizon).lerp(SUNSET_HORIZON, sunset * 0.75f);
        new Vector3f(NIGHT_ZENITH).lerp(DAY_ZENITH, day, zenith).lerp(SUNSET_ZENITH, sunset * 0.5f);
        // 블록에 비치는 햇빛 색: 밤엔 푸르스름, 노을엔 주황빛
        new Vector3f(0.55f, 0.62f, 0.95f).lerp(new Vector3f(1, 1, 1), day, blockTint).lerp(new Vector3f(1.0f, 0.78f, 0.6f), sunset * 0.5f);
        // [NEW] 직사광: 해가 지평선 위면 해, 아니면 달. 해 질 녘엔 주황으로 약해지고 밤엔 달빛이 희미하게
        boolean sunUp = sunHeight > -0.04f;
        lightDirection.set(sunUp ? sunDirection : new Vector3f(sunDirection).negate());
        float sunStrength = smoothstep(-0.04f, 0.25f, sunHeight);
        new Vector3f(1.0f, 0.93f, 0.82f).lerp(new Vector3f(1.0f, 0.55f, 0.28f), sunset).mul(1.6f * sunStrength, lightColor);  // [NEW] 2.0 은 한낮이 너무 하얗게 떠서 낮춤
        if (!sunUp) lightColor.set(0.10f, 0.13f, 0.24f).mul(smoothstep(0.0f, 0.3f, -sunHeight));
        new Vector3f(0.035f, 0.045f, 0.09f).lerp(new Vector3f(0.42f, 0.52f, 0.72f), day, skyAmbient).lerp(new Vector3f(0.5f, 0.38f, 0.34f), sunset * 0.4f);
    }

    public void render(Camera camera, float aspect, float timeSeconds) {
        Matrix4f inverseProjection = new Matrix4f(camera.getProjectionMatrix(aspect)).invert();
        Matrix4f inverseViewRotation = new Matrix4f().setLookAt(new Vector3f(), camera.getFront(), new Vector3f(0, 1, 0)).invert();
        glDepthMask(false);
        glDisable(GL_DEPTH_TEST);
        shader.bind();
        shader.setMatrix4("inverseProjection", inverseProjection);
        shader.setMatrix4("inverseViewRotation", inverseViewRotation);
        shader.setVec3("sunDirection", sunDirection.x, sunDirection.y, sunDirection.z);
        shader.setVec3("zenithColor", zenith.x, zenith.y, zenith.z);
        shader.setVec3("horizonColor", horizon.x, horizon.y, horizon.z);
        shader.setFloat("night", night);
        shader.setFloat("time", timeSeconds);
        Vector3f p = camera.getPosition();
        shader.setVec3("cameraPos", p.x, p.y, p.z);
        glBindVertexArray(emptyVao);
        glDrawArrays(GL_TRIANGLES, 0, 3);
        glBindVertexArray(0);
        shader.unbind();
        glEnable(GL_DEPTH_TEST);
        glDepthMask(true);
    }

    public Vector3f getHorizon() { return horizon; }
    public Vector3f getZenith() { return zenith; }
    public Vector3f getLightDirection() { return lightDirection; }
    public Vector3f getLightColor() { return lightColor; }
    public Vector3f getSkyAmbient() { return skyAmbient; }
    public Vector3f getBlockTint() { return blockTint; }
    public float getNight() { return night; }

    public void cleanup() {
        shader.cleanup();
        glDeleteVertexArrays(emptyVao);
    }
}
