package com.voxelcraft.ui;

import com.voxelcraft.engine.TextureAtlas;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL13.*;
import static org.lwjgl.opengl.GL30.*;

/**
 * [NEW] 화면 좌표(왼쪽 위 0,0 / 단위 = 창 픽셀)로 사각형·아이콘·숫자를 모아 한 번에 그린다.
 * 한 프레임: begin → rect/icon/number 여러 번 → end.
 */
public final class HudRenderer {
    private static final int FLOATS_PER_VERTEX = 9;  // x, y, u, v, r, g, b, a, 텍스처 사용 여부
    private static final int MAX_QUADS = 4096;

    // 숫자 0~9 를 3×5 점으로 (윗줄부터, 한 줄 3비트)
    private static final int[][] DIGITS = {
        {7, 5, 5, 5, 7}, {2, 6, 2, 2, 7}, {7, 1, 7, 4, 7}, {7, 1, 7, 1, 7}, {5, 5, 7, 1, 1},
        {7, 4, 7, 1, 7}, {7, 4, 7, 5, 7}, {7, 1, 1, 1, 1}, {7, 5, 7, 5, 7}, {7, 5, 7, 1, 7}
    };

    private final int programId;
    private final int vaoId;
    private final int vboId;
    private final FloatBuffer buffer = MemoryUtil.memAllocFloat(MAX_QUADS * 6 * FLOATS_PER_VERTEX);
    private int quadCount;

    public HudRenderer() {
        String vertexSource = """
            #version 330 core
            layout (location = 0) in vec2 position;
            layout (location = 1) in vec2 uv;
            layout (location = 2) in vec4 color;
            layout (location = 3) in float useTexture;
            uniform vec2 screen;
            out vec2 textureUv;
            out vec4 tint;
            out float textured;
            void main() {
                textureUv = uv;
                tint = color;
                textured = useTexture;
                gl_Position = vec4(position.x / screen.x * 2.0 - 1.0, 1.0 - position.y / screen.y * 2.0, 0.0, 1.0);
            }
            """;
        String fragmentSource = """
            #version 330 core
            in vec2 textureUv;
            in vec4 tint;
            in float textured;
            uniform sampler2D atlas;
            out vec4 fragmentColor;
            void main() {
                vec4 color = tint;
                if (textured > 0.5) color *= texture(atlas, textureUv);
                if (color.a < 0.01) discard;
                fragmentColor = color;
            }
            """;
        int vertexId = compile(vertexSource, GL_VERTEX_SHADER);
        int fragmentId = compile(fragmentSource, GL_FRAGMENT_SHADER);
        programId = glCreateProgram();
        glAttachShader(programId, vertexId);
        glAttachShader(programId, fragmentId);
        glLinkProgram(programId);
        if (glGetProgrami(programId, GL_LINK_STATUS) == GL_FALSE) {
            throw new IllegalStateException("HUD 셰이더 링크 실패: " + glGetProgramInfoLog(programId));
        }
        glDeleteShader(vertexId);
        glDeleteShader(fragmentId);

        vaoId = glGenVertexArrays();
        vboId = glGenBuffers();
        glBindVertexArray(vaoId);
        glBindBuffer(GL_ARRAY_BUFFER, vboId);
        glBufferData(GL_ARRAY_BUFFER, (long) buffer.capacity() * Float.BYTES, GL_STREAM_DRAW);
        int stride = FLOATS_PER_VERTEX * Float.BYTES;
        glVertexAttribPointer(0, 2, GL_FLOAT, false, stride, 0);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(1, 2, GL_FLOAT, false, stride, 2L * Float.BYTES);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(2, 4, GL_FLOAT, false, stride, 4L * Float.BYTES);
        glEnableVertexAttribArray(2);
        glVertexAttribPointer(3, 1, GL_FLOAT, false, stride, 8L * Float.BYTES);
        glEnableVertexAttribArray(3);
        glBindVertexArray(0);
    }

    private static int compile(String source, int type) {
        int shaderId = glCreateShader(type);
        glShaderSource(shaderId, source);
        glCompileShader(shaderId);
        if (glGetShaderi(shaderId, GL_COMPILE_STATUS) == GL_FALSE) {
            throw new IllegalStateException("HUD 셰이더 컴파일 실패: " + glGetShaderInfoLog(shaderId));
        }
        return shaderId;
    }

    public void begin() {
        buffer.clear();
        quadCount = 0;
    }

    /** 색 사각형 (색은 0xRRGGBB, alpha 0~1) */
    public void rect(float x, float y, float width, float height, int rgb, float alpha) {
        quad(x, y, width, height, 0, 0, 0, 0, rgb, alpha, false);
    }

    /** 테두리만 있는 사각형 */
    public void outline(float x, float y, float width, float height, float thickness, int rgb, float alpha) {
        rect(x, y, width, thickness, rgb, alpha);
        rect(x, y + height - thickness, width, thickness, rgb, alpha);
        rect(x, y + thickness, thickness, height - thickness * 2, rgb, alpha);
        rect(x + width - thickness, y + thickness, thickness, height - thickness * 2, rgb, alpha);
    }

    /** 아틀라스 타일 하나를 아이콘으로 */
    public void icon(float x, float y, float size, int tile, float brightness) {
        int column = tile % TextureAtlas.TILE_COUNT;
        int row = tile / TextureAtlas.TILE_COUNT;
        float atlas = TextureAtlas.ATLAS_SIZE;
        float u0 = (column * TextureAtlas.TILE_SIZE + 0.05f) / atlas;
        float v0 = (row * TextureAtlas.TILE_SIZE + 0.05f) / atlas;
        float u1 = ((column + 1) * TextureAtlas.TILE_SIZE - 0.05f) / atlas;
        float v1 = ((row + 1) * TextureAtlas.TILE_SIZE - 0.05f) / atlas;
        int gray = Math.round(255 * brightness);
        quad(x, y, size, size, u0, v0, u1, v1, (gray << 16) | (gray << 8) | gray, 1.0f, true);
    }

    /** 숫자를 오른쪽 아래 기준으로 (그림자 포함). pixel = 점 하나 크기 */
    public void numberRightAligned(int value, float right, float bottom, float pixel) {
        String text = Integer.toString(value);
        float width = text.length() * 4 * pixel - pixel;
        float x = right - width;
        float y = bottom - 5 * pixel;
        drawDigits(text, x + pixel, y + pixel, pixel, 0x202020);
        drawDigits(text, x, y, pixel, 0xFFFFFF);
    }

    private void drawDigits(String text, float x, float y, float pixel, int rgb) {
        for (int i = 0; i < text.length(); i++) {
            int[] rows = DIGITS[text.charAt(i) - '0'];
            for (int row = 0; row < 5; row++) {
                for (int column = 0; column < 3; column++) {
                    if ((rows[row] >> (2 - column) & 1) == 1) {
                        rect(x + (i * 4 + column) * pixel, y + row * pixel, pixel, pixel, rgb, 1.0f);
                    }
                }
            }
        }
    }

    private void quad(float x, float y, float width, float height, float u0, float v0, float u1, float v1,
                      int rgb, float alpha, boolean textured) {
        if (quadCount >= MAX_QUADS) return;
        float red = ((rgb >> 16) & 255) / 255.0f;
        float green = ((rgb >> 8) & 255) / 255.0f;
        float blue = (rgb & 255) / 255.0f;
        float useTexture = textured ? 1.0f : 0.0f;
        float[][] corners = {
            {x, y, u0, v0}, {x + width, y, u1, v0}, {x + width, y + height, u1, v1},
            {x, y, u0, v0}, {x + width, y + height, u1, v1}, {x, y + height, u0, v1}
        };
        for (float[] corner : corners) {
            buffer.put(corner[0]).put(corner[1]).put(corner[2]).put(corner[3])
                .put(red).put(green).put(blue).put(alpha).put(useTexture);
        }
        quadCount++;
    }

    /** 모은 것을 한 번에 그린다 (깊이 검사 끄고, 반투명 섞기 켬) */
    public void end(int screenWidth, int screenHeight, TextureAtlas atlas) {
        if (quadCount == 0) return;
        buffer.flip();
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glUseProgram(programId);
        glUniform2f(glGetUniformLocation(programId, "screen"), screenWidth, screenHeight);
        glUniform1i(glGetUniformLocation(programId, "atlas"), 0);
        atlas.bind();
        glBindVertexArray(vaoId);
        glBindBuffer(GL_ARRAY_BUFFER, vboId);
        glBufferSubData(GL_ARRAY_BUFFER, 0, buffer);
        glDrawArrays(GL_TRIANGLES, 0, quadCount * 6);
        glBindVertexArray(0);
        glUseProgram(0);
        glDisable(GL_BLEND);
        glEnable(GL_CULL_FACE);
        glEnable(GL_DEPTH_TEST);
    }

    /** [NEW] 텍스처 하나(글자 그림 등)를 바로 그린다. end() 다음에 불러서 맨 위에 그림 */
    public void drawTexture(int textureId, float x, float y, float width, float height, float alpha,
                            int screenWidth, int screenHeight) {
        buffer.clear();
        quadCount = 0;
        quad(x, y, width, height, 0, 0, 1, 1, 0xFFFFFF, alpha, true);
        buffer.flip();
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glUseProgram(programId);
        glUniform2f(glGetUniformLocation(programId, "screen"), screenWidth, screenHeight);
        glUniform1i(glGetUniformLocation(programId, "atlas"), 0);
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, textureId);
        glBindVertexArray(vaoId);
        glBindBuffer(GL_ARRAY_BUFFER, vboId);
        glBufferSubData(GL_ARRAY_BUFFER, 0, buffer);
        glDrawArrays(GL_TRIANGLES, 0, 6);
        glBindVertexArray(0);
        glUseProgram(0);
        glDisable(GL_BLEND);
        glEnable(GL_CULL_FACE);
        glEnable(GL_DEPTH_TEST);
        quadCount = 0;
    }

    /** [NEW] 점 그림(문자열 줄마다 '#' = 칠함, 'o' = 밝은 점, '.' = 빈칸)을 pixel 크기로 그린다 */
    public void bitmap(String[] rows, float x, float y, float pixel, int rgb, int highlightRgb, float alpha) {
        for (int row = 0; row < rows.length; row++) {
            for (int column = 0; column < rows[row].length(); column++) {
                char c = rows[row].charAt(column);
                if (c == '#') rect(x + column * pixel, y + row * pixel, pixel, pixel, rgb, alpha);
                else if (c == 'o') rect(x + column * pixel, y + row * pixel, pixel, pixel, highlightRgb, alpha);
            }
        }
    }

    public void cleanup() {
        glDeleteBuffers(vboId);
        glDeleteVertexArrays(vaoId);
        glDeleteProgram(programId);
        MemoryUtil.memFree(buffer);
    }
}
