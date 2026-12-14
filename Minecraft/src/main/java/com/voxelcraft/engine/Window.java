package com.voxelcraft.engine;

import com.voxelcraft.Config;
import com.voxelcraft.entity.Player;
import com.voxelcraft.world.World;
import org.lwjgl.BufferUtils;

import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.system.MemoryUtil;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.glfw.Callbacks.glfwFreeCallbacks;
import static org.lwjgl.opengl.GL11.*;
import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL30.*;

/** [NEW] GLFW 창, 커서 잠금, 키보드와 마우스 입력을 관리한다. */
public final class Window {
    private long handle;
    private final int width;
    private final int height;
    private final String title;
    private boolean cursorLocked;
    private boolean debugVisible = true;
    private boolean uiOpen;  // [NEW] 인벤토리 등 화면이 열려 있으면 클릭해도 시야를 잠그지 않음
    private final List<Integer> pressedKeys = new ArrayList<>();
    private final List<Integer> pressedButtons = new ArrayList<>();
    private double scrollDelta;
    private final StringBuilder typedChars = new StringBuilder();  // [NEW] 글자 입력 (월드 이름·주소)
    private int crosshairVaoId;
    private int crosshairVboId;
    private int crosshairProgramId;

    public Window(int width, int height, String title) {
        this.width = width;
        this.height = height;
        this.title = title;
    }

    public void init() {
        if (!glfwInit()) {
            throw new IllegalStateException("GLFW 초기화에 실패했습니다.");
        }
        glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
        glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
        glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
        glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
        glfwWindowHint(GLFW_SAMPLES, 4);  // [NEW] 계단 모서리를 매끄럽게 (MSAA 4배)

        handle = glfwCreateWindow(width, height, title, 0, 0);
        if (handle == 0) {
            throw new IllegalStateException("GLFW 창을 만들 수 없습니다.");
        }
        glfwMakeContextCurrent(handle);
        glfwSwapInterval(1);

        glfwSetKeyCallback(handle, (windowHandle, key, scanCode, action, modifiers) -> {
            if (key == GLFW_KEY_ESCAPE && action == GLFW_PRESS) {
                setCursorLocked(false);
            }
            if (key == GLFW_KEY_F3 && action == GLFW_PRESS) {
                debugVisible = !debugVisible;
            }
            if (action == GLFW_PRESS) {
                pressedKeys.add(key);
            }
        });
        glfwSetMouseButtonCallback(handle, (windowHandle, button, action, modifiers) -> {
            if (action != GLFW_PRESS) {
                return;
            }
            if (uiOpen) {
                pressedButtons.add(button);
            } else if (!cursorLocked) {
                setCursorLocked(true);
            }
        });
        glfwSetScrollCallback(handle, (windowHandle, offsetX, offsetY) -> scrollDelta += offsetY);
        glfwSetCharCallback(handle, (windowHandle, codepoint) -> typedChars.appendCodePoint(codepoint));
    }

    public void pollEvents() {
        glfwPollEvents();
    }

    public boolean shouldClose() {
        return glfwWindowShouldClose(handle);
    }

    public void swapBuffers() {
        glfwSwapBuffers(handle);
    }

    public boolean isKeyDown(int key) {
        return glfwGetKey(handle, key) == GLFW_PRESS;
    }

    public boolean isMouseButtonDown(int button) {
        return glfwGetMouseButton(handle, button) == GLFW_PRESS;
    }

    public void consumeMouseDelta(double[] output) {
        if (!cursorLocked) {
            output[0] = 0.0;
            output[1] = 0.0;
            return;
        }
        DoubleBuffer xBuffer = BufferUtils.createDoubleBuffer(1);
        DoubleBuffer yBuffer = BufferUtils.createDoubleBuffer(1);
        glfwGetCursorPos(handle, xBuffer, yBuffer);
        double x = xBuffer.get(0);
        double y = yBuffer.get(0);
        output[0] = x - width / 2.0;
        output[1] = y - height / 2.0;
        glfwSetCursorPos(handle, width / 2.0, height / 2.0);
    }

    public void setCursorLocked(boolean locked) {
        cursorLocked = locked;
        if (locked) {
            glfwSetInputMode(handle, GLFW_CURSOR, GLFW_CURSOR_DISABLED);
            glfwSetCursorPos(handle, width / 2.0, height / 2.0);
        } else {
            glfwSetInputMode(handle, GLFW_CURSOR, GLFW_CURSOR_NORMAL);
        }
    }

    public boolean isCursorLocked() {
        return cursorLocked;
    }

    /** [NEW] 지난 프레임 이후 눌린 키 목록 (꺼내면 비움) */
    public List<Integer> takePressedKeys() {
        List<Integer> keys = new ArrayList<>(pressedKeys);
        pressedKeys.clear();
        return keys;
    }

    /** [NEW] 화면이 열려 있을 때 눌린 마우스 버튼 목록 (꺼내면 비움) */
    public List<Integer> takePressedButtons() {
        List<Integer> buttons = new ArrayList<>(pressedButtons);
        pressedButtons.clear();
        return buttons;
    }

    /** [NEW] 지난 프레임 이후 입력한 글자 (꺼내면 비움) */
    public String takeChars() {
        String value = typedChars.toString();
        typedChars.setLength(0);
        return value;
    }

    public void requestClose() {
        glfwSetWindowShouldClose(handle, true);
    }

    /** [NEW] 마우스 휠 이동량 (꺼내면 0) */
    public double takeScroll() {
        double value = scrollDelta;
        scrollDelta = 0;
        return value;
    }

    public boolean isUiOpen() {
        return uiOpen;
    }

    public void setUiOpen(boolean open) {
        uiOpen = open;
        setCursorLocked(!open);
    }

    /** [NEW] 마우스 위치 (창 왼쪽 위 기준, 창 좌표) */
    public double[] getCursorPosition() {
        DoubleBuffer xBuffer = BufferUtils.createDoubleBuffer(1);
        DoubleBuffer yBuffer = BufferUtils.createDoubleBuffer(1);
        glfwGetCursorPos(handle, xBuffer, yBuffer);
        return new double[] {xBuffer.get(0), yBuffer.get(0)};
    }

    public void setupCrosshair() {
        String vertexSource = """
            #version 330 core
            layout (location = 0) in vec2 position;
            void main() {
                gl_Position = vec4(position, 0.0, 1.0);
            }
            """;
        String fragmentSource = """
            #version 330 core
            out vec4 fragmentColor;
            void main() {
                fragmentColor = vec4(1.0, 1.0, 1.0, 0.9);
            }
            """;
        int vertexId = compileHudShader(vertexSource, GL_VERTEX_SHADER);
        int fragmentId = compileHudShader(fragmentSource, GL_FRAGMENT_SHADER);
        crosshairProgramId = glCreateProgram();
        glAttachShader(crosshairProgramId, vertexId);
        glAttachShader(crosshairProgramId, fragmentId);
        glLinkProgram(crosshairProgramId);
        glDeleteShader(vertexId);
        glDeleteShader(fragmentId);

        float[] vertices = {
            -0.018f, 0.0f, 0.018f, 0.0f,
            0.0f, -0.018f, 0.0f, 0.018f
        };
        crosshairVaoId = glGenVertexArrays();
        crosshairVboId = glGenBuffers();
        glBindVertexArray(crosshairVaoId);
        glBindBuffer(GL_ARRAY_BUFFER, crosshairVboId);
        FloatBuffer buffer = MemoryUtil.memAllocFloat(vertices.length);
        buffer.put(vertices).flip();
        glBufferData(GL_ARRAY_BUFFER, buffer, GL_STATIC_DRAW);
        MemoryUtil.memFree(buffer);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 2 * Float.BYTES, 0);
        glEnableVertexAttribArray(0);
        glBindVertexArray(0);
    }

    private int compileHudShader(String source, int type) {
        int shaderId = glCreateShader(type);
        glShaderSource(shaderId, source);
        glCompileShader(shaderId);
        if (glGetShaderi(shaderId, GL_COMPILE_STATUS) == GL_FALSE) {
            throw new IllegalStateException("HUD 셰이더 컴파일 실패: " + glGetShaderInfoLog(shaderId));
        }
        return shaderId;
    }

    /** [NEW] 실제 픽셀 크기 (레티나면 창 크기의 2배) — 그림자 다음 화면 크기를 되돌릴 때 씀 */
    public int[] getFramebufferSize() {
        int[] w = new int[1], h = new int[1];
        glfwGetFramebufferSize(handle, w, h);
        return new int[] {w[0], h[0]};
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public void drawCrosshair() {
        glDisable(GL_DEPTH_TEST);
        glUseProgram(crosshairProgramId);
        glBindVertexArray(crosshairVaoId);
        glDrawArrays(GL_LINES, 0, 4);
        glBindVertexArray(0);
        glUseProgram(0);
        glEnable(GL_DEPTH_TEST);
    }

    public void drawDebugOverlay(Player player, World world, int fps) {
        if (!debugVisible) {
            return;
        }
        // 현재 버전에서는 콘솔 대신 창 상태로 핵심 좌표를 갱신하지 않는다.
    }

    public void cleanup() {
        glDeleteBuffers(crosshairVboId);
        glDeleteVertexArrays(crosshairVaoId);
        glDeleteProgram(crosshairProgramId);
        glfwFreeCallbacks(handle);
        glfwDestroyWindow(handle);
        glfwTerminate();
    }
}
