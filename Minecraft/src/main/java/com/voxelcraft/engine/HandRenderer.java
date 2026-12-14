package com.voxelcraft.engine;

import com.voxelcraft.entity.Player;
import com.voxelcraft.item.ItemStack;
import com.voxelcraft.world.BlockType;
import com.voxelcraft.world.ChunkMesher;
import com.voxelcraft.world.World;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL13.GL_TEXTURE0;
import static org.lwjgl.opengl.GL13.glActiveTexture;
import static org.lwjgl.opengl.GL15.*;
import static org.lwjgl.opengl.GL20.glEnableVertexAttribArray;
import static org.lwjgl.opengl.GL20.glVertexAttribPointer;
import static org.lwjgl.opengl.GL30.*;

/**
 * [NEW] 1인칭 손과 든 물건, 캐는 블록의 금을 그린다.
 * 손: 화면 오른쪽 아래 상자 팔. 휘두르면 앞·아래로 내려쳤다 돌아오고, 걸으면 살짝 흔들린다.
 * 금: 캐는 블록보다 아주 조금 큰 상자에 금 그림(10단계)을 겹쳐 그린다.
 */
public final class HandRenderer {
    private static final int FLOATS = 6;  // 위치 3 + UV 2 + 그늘 1
    private static final int MAX_VERTICES = 6 * 6 * 32;  // 한 번 그릴 때 상자 32개까지 (몹 한 마리 · 팔)
    // 면 0 위, 1 아래, 2 북(-Z), 3 남(+Z), 4 서(-X), 5 동(+X) — ChunkMesher 와 같은 순서
    private static final int[][][] CORNERS = {
        {{0, 1, 1}, {1, 1, 1}, {1, 1, 0}, {0, 1, 0}},
        {{0, 0, 0}, {1, 0, 0}, {1, 0, 1}, {0, 0, 1}},
        {{1, 0, 0}, {0, 0, 0}, {0, 1, 0}, {1, 1, 0}},
        {{0, 0, 1}, {1, 0, 1}, {1, 1, 1}, {0, 1, 1}},
        {{0, 0, 0}, {0, 0, 1}, {0, 1, 1}, {0, 1, 0}},
        {{1, 0, 1}, {1, 0, 0}, {1, 1, 0}, {1, 1, 1}},
    };
    private static final float[][] UVS = {{0, 1}, {1, 1}, {1, 0}, {0, 0}};
    private static final float[] FACE_SHADE = {1.0f, 0.55f, 0.8f, 0.8f, 0.68f, 0.68f};

    private final Shader shader = Shader.createHandShader();
    private final int vao = glGenVertexArrays();
    private final int vbo = glGenBuffers();
    private final FloatBuffer buffer = MemoryUtil.memAllocFloat(MAX_VERTICES * FLOATS);
    private int vertexCount;
    private final Vector3f temp = new Vector3f();
    private float tintR, tintG, tintB, tintAmount;  // [NEW] 맞은 몹 빨갛게 등

    /** [NEW] 몹 그리기 등 다른 곳에서도 상자를 쌓아 그릴 수 있게: begin → addBox… → draw */
    public void begin() {
        vertexCount = 0;
        buffer.clear();
    }

    public void setTint(float r, float g, float b, float amount) {
        tintR = r;
        tintG = g;
        tintB = b;
        tintAmount = amount;
    }

    public HandRenderer() {
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, (long) MAX_VERTICES * FLOATS * Float.BYTES, GL_DYNAMIC_DRAW);
        int stride = FLOATS * Float.BYTES;
        glVertexAttribPointer(0, 3, GL_FLOAT, false, stride, 0);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(1, 2, GL_FLOAT, false, stride, 3L * Float.BYTES);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(2, 1, GL_FLOAT, false, stride, 5L * Float.BYTES);
        glEnableVertexAttribArray(2);
        glBindVertexArray(0);
    }

    /** 캐는 중인 블록에 금을 겹쳐 그린다 (월드를 다 그린 뒤) */
    public void renderCrack(Player player, Camera camera, float aspect, TextureAtlas atlas) {
        int[] target = player.getMiningTarget();
        if (target == null) return;
        int stage = Math.min(TextureAtlas.CRACK_STAGES - 1, (int) (player.getMiningProgress() * TextureAtlas.CRACK_STAGES));
        vertexCount = 0;
        buffer.clear();  // 지난번 그리기에서 줄여 둔 한도를 되돌림
        int tile = TextureAtlas.CRACK_TILE + stage;
        float e = 0.004f;
        Matrix4f model = new Matrix4f().translate(target[0] - e, target[1] - e, target[2] - e).scale(1 + e * 2);
        addBox(model, 0, 0, 0, 1, 1, 1, new int[] {tile, tile, tile, tile, tile, tile}, true);
        Matrix4f mvp = camera.getProjectionMatrix(aspect).mul(camera.getViewMatrix());
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);
        draw(mvp, 1.0f, atlas);
        glDepthMask(true);
        glDisable(GL_BLEND);
    }

    /** 1인칭 팔과 든 물건 (화면 맨 앞, 월드와 겹치지 않게 깊이를 비우고 그림) */
    public void renderHand(Player player, World world, float aspect, TextureAtlas atlas) {
        vertexCount = 0;
        buffer.clear();  // 지난번 그리기에서 줄여 둔 한도를 되돌림
        float p = player.getSwingProgress();
        float s1 = (float) Math.sin(p * Math.PI);
        float s2 = (float) Math.sin(Math.sqrt(p) * Math.PI);
        float walk = player.getWalkDistance() * 2.4f;
        float bobX = (float) Math.sin(walk) * 0.022f;
        float bobY = -(float) Math.abs(Math.cos(walk)) * 0.028f;

        // 팔 자리: 오른쪽 아래, 손끝이 화면 가운데 쪽을 향함
        Matrix4f arm = new Matrix4f()
            .translate(0.46f + bobX - 0.18f * s2, -0.44f + bobY + 0.07f * (float) Math.sin(Math.sqrt(p) * Math.PI * 2) - 0.04f * s1, -0.62f - 0.08f * s1)
            .rotateY((float) Math.toRadians(14 + 40 * s2))
            .rotateX((float) Math.toRadians(14 - 38 * s1))
            .rotateZ((float) Math.toRadians(-8 * s1))
            .scale(0.8f);

        ItemStack held = player.getInventory().getSelected();
        boolean holding = held != null && !held.isEmpty();
        // 팔: 손 쪽 피부 + 팔꿈치 쪽 소매
        int skin = TextureAtlas.SKIN_TILE, sleeve = TextureAtlas.SLEEVE_TILE;
        addBox(arm, -0.075f, -0.075f, -0.42f, 0.075f, 0.075f, -0.14f, new int[] {skin, skin, skin, skin, skin, skin}, false);
        addBox(arm, -0.085f, -0.085f, -0.14f, 0.085f, 0.085f, 0.25f, new int[] {sleeve, sleeve, sleeve, sleeve, sleeve, sleeve}, false);

        if (holding) {
            BlockType block = held.getType().getBlock();
            if (block != null && block != BlockType.TORCH && !block.isPlant() && block.getLayer() != BlockType.Layer.DOOR) {
                // 블록: 손 위에 작은 상자, 45도 돌려서
                Matrix4f item = new Matrix4f(arm).translate(0, 0.17f, -0.4f).rotateY((float) Math.toRadians(45)).rotateX((float) Math.toRadians(-8));
                int[] tiles = new int[6];
                for (int face = 0; face < 6; face++) tiles[face] = ChunkMesher.tileFor(block, face);
                addBox(item, -0.13f, -0.13f, -0.13f, 0.13f, 0.13f, 0.13f, tiles, false);
            } else {
                // 납작한 아이템(도구·막대기·횃불·음식): 손에 쥔 그림 한 장
                Matrix4f item = new Matrix4f(arm).translate(-0.02f, 0.1f, -0.42f)
                    .rotateY((float) Math.toRadians(-90)).rotateZ((float) Math.toRadians(-10));
                addQuad(item, -0.06f, -0.1f, 0.42f, 0.42f, held.getType().getIconTile());
            }
        }

        // 그 자리 밝기 (밤·동굴에서는 손도 어둡게)
        Vector3f eye = player.getCamera().getPosition();
        float light = world.getBrightness((int) Math.floor(eye.x), (int) Math.floor(eye.y), (int) Math.floor(eye.z));
        float brightness = 0.22f + 0.85f * light;

        Matrix4f projection = new Matrix4f().perspective((float) Math.toRadians(70), aspect, 0.01f, 10f);
        glClear(GL_DEPTH_BUFFER_BIT);
        glDisable(GL_CULL_FACE);
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        draw(projection, brightness, atlas);
        glDisable(GL_BLEND);
        glEnable(GL_CULL_FACE);
    }

    public void draw(Matrix4f mvp, float brightness, TextureAtlas atlas) {
        if (vertexCount == 0) return;
        buffer.clear();
        buffer.limit(vertexCount * FLOATS);
        shader.bind();
        shader.setMatrix4("mvp", mvp);
        shader.setFloat("brightness", brightness);
        shader.setVec3("tint", tintR, tintG, tintB);
        shader.setFloat("tintAmount", tintAmount);
        shader.setInt("atlas", 0);
        glActiveTexture(GL_TEXTURE0);
        atlas.bind();
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferSubData(GL_ARRAY_BUFFER, 0, buffer);
        glDrawArrays(GL_TRIANGLES, 0, vertexCount);
        glBindVertexArray(0);
        shader.unbind();
    }

    public void addBox(Matrix4f model, float x0, float y0, float z0, float x1, float y1, float z1, int[] tiles, boolean flat) {
        for (int face = 0; face < 6; face++) {
            float[][] corner = new float[4][];
            for (int v = 0; v < 4; v++) {
                int[] c = CORNERS[face][v];
                model.transformPosition(c[0] == 1 ? x1 : x0, c[1] == 1 ? y1 : y0, c[2] == 1 ? z1 : z0, temp);
                float[] uv = ChunkMesher.tileUv(tiles[face], UVS[v][0], UVS[v][1]);
                corner[v] = new float[] {temp.x, temp.y, temp.z, uv[0], uv[1], flat ? 1 : FACE_SHADE[face]};
            }
            putQuad(corner);
        }
    }

    /** 모델의 X(가로)·Y(세로) 평면에 놓인 그림 한 장 */
    public void addQuad(Matrix4f model, float x, float y, float width, float height, int tile) {
        float[][] local = {{x, y}, {x + width, y}, {x + width, y + height}, {x, y + height}};
        float[][] corner = new float[4][];
        for (int v = 0; v < 4; v++) {
            model.transformPosition(local[v][0], local[v][1], 0, temp);
            float[] uv = ChunkMesher.tileUv(tile, UVS[v][0], UVS[v][1]);
            corner[v] = new float[] {temp.x, temp.y, temp.z, uv[0], uv[1], 0.95f};
        }
        putQuad(corner);
    }

    private void putQuad(float[][] corner) {
        if (vertexCount + 6 > MAX_VERTICES) return;
        for (int index : new int[] {0, 1, 2, 0, 2, 3}) {
            buffer.position(vertexCount * FLOATS);
            buffer.put(corner[index]);
            vertexCount++;
        }
    }

    public void cleanup() {
        glDeleteBuffers(vbo);
        glDeleteVertexArrays(vao);
        MemoryUtil.memFree(buffer);
        shader.cleanup();
    }
}
