package com.voxelcraft.engine;

import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL12.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL13.GL_CLAMP_TO_BORDER;
import static org.lwjgl.opengl.GL14.GL_DEPTH_COMPONENT24;
import static org.lwjgl.opengl.GL14.GL_TEXTURE_COMPARE_MODE;
import static org.lwjgl.opengl.GL14.GL_TEXTURE_COMPARE_FUNC;
import static org.lwjgl.opengl.GL30.*;

/**
 * [NEW] 해(밤엔 달) 방향에서 본 깊이 그림(섀도맵). 플레이어 둘레 RANGE 블록을 덮고,
 * 그림자가 떨리지 않도록 그림자 픽셀 크기 단위로 중심을 맞춘다.
 */
public final class ShadowMap {
    public static final int SIZE = 4096;
    private static final float RANGE = 72f;

    private final int framebuffer;
    private final int depthTexture;
    private final Shader depthShader;
    private final Matrix4f lightSpace = new Matrix4f();

    public ShadowMap() {
        depthTexture = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, depthTexture);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT24, SIZE, SIZE, 0, GL_DEPTH_COMPONENT, GL_FLOAT, (ByteBuffer) null);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_BORDER);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_BORDER);
        glTexParameterfv(GL_TEXTURE_2D, GL_TEXTURE_BORDER_COLOR, new float[] {1, 1, 1, 1});  // 범위 밖은 그림자 없음
        // 하드웨어가 비교 + 주변 4점 섞기까지 해 주는 그림자 샘플러
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_MODE, GL_COMPARE_REF_TO_TEXTURE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_FUNC, GL_LEQUAL);
        glBindTexture(GL_TEXTURE_2D, 0);

        framebuffer = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depthTexture, 0);
        glDrawBuffer(GL_NONE);
        glReadBuffer(GL_NONE);
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("그림자 프레임버퍼를 만들 수 없습니다.");
        }
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        depthShader = Shader.createDepthShader();
    }

    /** [NEW] 빛 방향과 플레이어 위치로 빛 공간 행렬을 만든다 */
    public Matrix4f update(Vector3f lightDirection, Vector3f center) {
        Vector3f up = Math.abs(lightDirection.y) > 0.95f ? new Vector3f(0, 0, 1) : new Vector3f(0, 1, 0);
        Matrix4f view = new Matrix4f().setLookAt(new Vector3f(lightDirection).mul(160), new Vector3f(), up);
        // 중심을 빛 공간에서 그림자 픽셀 크기로 맞춰, 걸을 때 그림자 가장자리가 반짝이지 않게
        float texel = RANGE * 2 / SIZE;
        Vector4f c = new Vector4f(center, 1).mul(view);
        c.x = (float) Math.floor(c.x / texel) * texel;
        c.y = (float) Math.floor(c.y / texel) * texel;
        Matrix4f projection = new Matrix4f().setOrtho(c.x - RANGE, c.x + RANGE, c.y - RANGE, c.y + RANGE, -c.z - 220, -c.z + 220);
        // 시점은 원점에서 빛 쪽으로 뺀 자리지만, 회전·평행이동만 다르므로 중심 이동은 정사영 범위로 처리
        return lightSpace.set(projection).mul(view);
    }

    public void begin() {
        glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
        glViewport(0, 0, SIZE, SIZE);
        glClear(GL_DEPTH_BUFFER_BIT);
        glDisable(GL_CULL_FACE);  // 얇은 잎·횃불도 그림자를 만들게
        glEnable(GL_POLYGON_OFFSET_FILL);
        glPolygonOffset(2.0f, 4.0f);
        depthShader.bind();
        depthShader.setMatrix4("lightSpace", lightSpace);
    }

    public Shader getDepthShader() {
        return depthShader;
    }

    public void end(int screenWidth, int screenHeight) {
        depthShader.unbind();
        glDisable(GL_POLYGON_OFFSET_FILL);
        glEnable(GL_CULL_FACE);
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(0, 0, screenWidth, screenHeight);
    }

    public void bindTexture(int unit) {
        glActiveTexture(GL_TEXTURE0 + unit);
        glBindTexture(GL_TEXTURE_2D, depthTexture);
        glActiveTexture(GL_TEXTURE0);
    }

    public Matrix4f getLightSpace() {
        return lightSpace;
    }

    public void cleanup() {
        depthShader.cleanup();
        glDeleteFramebuffers(framebuffer);
        glDeleteTextures(depthTexture);
    }
}
