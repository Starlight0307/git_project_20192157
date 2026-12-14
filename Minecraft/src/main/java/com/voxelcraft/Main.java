package com.voxelcraft;

import com.voxelcraft.engine.Camera;
import com.voxelcraft.engine.Shader;
import com.voxelcraft.engine.ShadowMap;
import com.voxelcraft.engine.SkyRenderer;
import com.voxelcraft.engine.Window;
import com.voxelcraft.entity.Player;
import com.voxelcraft.item.Inventory;
import com.voxelcraft.ui.Gui;
import com.voxelcraft.ui.HudRenderer;
import com.voxelcraft.ui.InventoryScreen;
import com.voxelcraft.ui.MenuSystem;
import com.voxelcraft.ui.StatusHud;
import com.voxelcraft.ui.TextRenderer;
import com.voxelcraft.world.BlockType;
import com.voxelcraft.world.Chunk;
import com.voxelcraft.world.World;
import com.voxelcraft.world.WorldStorage;
import com.voxelcraft.world.WorldStorage.WorldInfo;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.opengl.GL11.*;

/**
 * [NEW] 시작점: 창·그리기 도구를 만들고, 시작 화면(배경 월드) ↔ 게임(월드 세션) ↔ 메뉴(일시정지·설정)를 오간다.
 */
public final class Main implements MenuSystem.Listener {
    private static final float FIXED_TICK_SECONDS = 1.0f / Config.TICKS_PER_SECOND;
    private static final long TITLE_SEED = 31337L;

    // 계속 쓰는 것
    private Window window;
    private Shader worldShader;
    private SkyRenderer sky;
    private ShadowMap shadowMap;
    private HudRenderer hud;
    private Gui gui;
    private MenuSystem menus;
    private com.voxelcraft.engine.TextureAtlas atlas;  // 블록·아이템 그림 (하나만 만들어 같이 씀)
    private float titleYaw;
    private com.voxelcraft.engine.HandRenderer handRenderer;  // [NEW] 1인칭 팔·금

    // 시작 화면 배경
    private World titleWorld;
    private Camera titleCamera;

    // 게임 중 (월드 세션)
    private World world;
    private Camera camera;
    private Player player;
    private Inventory inventory;
    private InventoryScreen inventoryScreen;
    private StatusHud statusHud;
    private com.voxelcraft.entity.MobManager mobs;  // [NEW] 몹
    private WorldInfo worldInfo;     // 싱글플레이 월드 (멀티 접속 중이면 null)
    private Runnable pendingAction;  // "불러오는 중" 화면을 한 번 그린 뒤 실행할 일
    private String loadingText = "";

    private double previousTime;
    private float accumulator;
    private boolean underwater;
    private int appliedRenderDistance;

    public static void main(String[] arguments) {
        // 한글 글자 그림에 AWT 를 쓰되 창은 띄우지 않음 (GLFW 와 맥 메인 스레드를 다투지 않게)
        System.setProperty("java.awt.headless", "true");
        new Main().run();
    }

    private void run() {
        init();
        loop();
        shutdown();
    }

    private void init() {
        Settings.load();
        window = new Window(Config.WINDOW_WIDTH, Config.WINDOW_HEIGHT, Config.WINDOW_TITLE);
        window.init();
        GL.createCapabilities();
        window.setupCrosshair();
        glEnable(GL_DEPTH_TEST);
        glEnable(GL_CULL_FACE);
        glCullFace(GL_BACK);
        glEnable(org.lwjgl.opengl.GL13.GL_MULTISAMPLE);

        worldShader = Shader.createWorldShader();
        sky = new SkyRenderer();
        shadowMap = new ShadowMap();
        hud = new HudRenderer();
        atlas = new com.voxelcraft.engine.TextureAtlas();
        gui = new Gui(hud, new TextRenderer());
        handRenderer = new com.voxelcraft.engine.HandRenderer();
        com.voxelcraft.engine.Sound.init();
        menus = new MenuSystem(this);
        WorldStorage.adoptLegacyWorld();
        openTitle();
        previousTime = glfwGetTime();
    }

    // ---------- 시작 화면 ----------
    private void openTitle() {
        appliedRenderDistance = Settings.renderDistance;
        titleWorld = new World(null, TITLE_SEED, atlas);
        titleCamera = new Camera();
        // 둘레에서 가장 높은 땅 위에 카메라를 둬 육지·숲이 보이게
        int bestX = 8, bestZ = 8, bestTop = -1;
        for (int x = -60; x <= 60; x += 6) {
            for (int z = -60; z <= 60; z += 6) {
                int top = Chunk.terrainHeight(x, z);
                if (top > bestTop) { bestTop = top; bestX = x; bestZ = z; }
            }
        }
        titleCamera.getPosition().set(bestX + 0.5f, Math.max(bestTop, Config.SEA_LEVEL) + 12, bestZ + 0.5f);
        titleCamera.setRotation(0, -12);
        menus.show(MenuSystem.Page.TITLE);
        window.setUiOpen(true);
    }

    private void closeTitle() {
        if (titleWorld != null) titleWorld.cleanup();
        titleWorld = null;
    }

    // ---------- 월드 세션 ----------
    private void startSession(World newWorld, WorldInfo info) {
        closeTitle();
        world = newWorld;
        worldInfo = info;
        camera = new Camera();
        inventory = new Inventory();
        player = new Player(world, camera, inventory);
        if (info != null) {
            inventory.load(info.folder().resolve("inventory.dat"));
            player.getVitals().load(info.folder().resolve("player.dat"));
            if (!loadPosition(info.folder().resolve("position.dat"))) player.placeAtSpawn();
            WorldStorage.touch(info);
        } else {
            player.placeAtSpawn();
        }
        inventoryScreen = new InventoryScreen(inventory);
        statusHud = new StatusHud();
        mobs = new com.voxelcraft.entity.MobManager(world, player);
        player.setMobs(mobs);
        appliedRenderDistance = Settings.renderDistance;
        menus.close();
        window.setUiOpen(false);
    }

    private void saveSession() {
        if (world == null || worldInfo == null) return;
        Path folder = worldInfo.folder();
        if (inventoryScreen.isOpen()) inventoryScreen.close();
        inventory.save(folder.resolve("inventory.dat"));
        player.getVitals().save(folder.resolve("player.dat"));
        savePosition(folder.resolve("position.dat"));
        world.saveTime();
        WorldStorage.touch(worldInfo);
    }

    private void endSession() {
        saveSession();
        if (world != null) world.cleanup();
        world = null;
        player = null;
        mobs = null;
        worldInfo = null;
        if (statusHud != null) statusHud.cleanup();
    }

    private void savePosition(Path file) {
        try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(file))) {
            Vector3f p = camera.getPosition();
            output.writeFloat(p.x);
            output.writeFloat(p.y);
            output.writeFloat(p.z);
            output.writeFloat(camera.getYaw());
            output.writeFloat(camera.getPitch());
        } catch (IOException exception) {
            System.err.println("위치 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    private boolean loadPosition(Path file) {
        if (!Files.exists(file)) return false;
        try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
            camera.getPosition().set(input.readFloat(), input.readFloat(), input.readFloat());
            camera.setRotation(input.readFloat(), input.readFloat());
            world.loadNearbyChunks((int) Math.floor(camera.getPosition().x / 16), (int) Math.floor(camera.getPosition().z / 16));
            return true;
        } catch (IOException exception) {
            return false;
        }
    }

    /** 무거운 일(월드 만들기)은 "불러오는 중" 화면을 먼저 한 번 보여 준 다음 실행 */
    private void later(String text, Runnable action) {
        loadingText = text;
        pendingAction = action;
    }

    // ---------- MenuSystem.Listener ----------
    @Override
    public void playWorld(WorldInfo info) {
        later("'" + info.name() + "' 불러오는 중…", () -> startSession(new World(info.folder(), info.seed(), atlas), info));
    }

    @Override
    public void createWorld(String name, String seed) {
        try {
            WorldInfo info = WorldStorage.create(name, seed);
            later("'" + info.name() + "' 만드는 중…", () -> startSession(new World(info.folder(), info.seed(), atlas), info));
        } catch (IOException exception) {
            menus.showMessage("월드를 만들지 못했어요: " + exception.getMessage());
        }
    }

    @Override
    public void deleteWorld(WorldInfo info) {
        try {
            WorldStorage.delete(info);
        } catch (IOException exception) {
            menus.showMessage("월드를 지우지 못했어요: " + exception.getMessage());
        }
    }

    @Override
    public void joinServer(String address) {
        menus.showMessage("멀티플레이 접속은 다음 단계에서 연결돼요.");
    }

    @Override
    public String openToLan() {
        return "LAN 열기는 다음 단계에서 연결돼요.";
    }

    @Override
    public boolean isLanOpen() {
        return false;
    }

    @Override
    public boolean isMultiplayerClient() {
        return false;
    }

    @Override
    public void resume() {
        menus.close();
        window.setUiOpen(false);
    }

    @Override
    public void saveAndQuitToTitle() {
        later("저장하는 중…", () -> {
            endSession();
            openTitle();
        });
    }

    @Override
    public void quitGame() {
        window.requestClose();
    }

    @Override
    public void settingsChanged() {
        // 시야 거리는 다음 청크 불러오기부터 적용 (월드 안에서 자연스럽게 넓어지거나 줄어듦)
    }

    // ---------- 루프 ----------
    private void loop() {
        while (!window.shouldClose()) {
            double now = glfwGetTime();
            float deltaSeconds = (float) (now - previousTime);
            previousTime = now;
            window.pollEvents();

            if (pendingAction != null) {
                drawLoading();
                window.swapBuffers();
                Runnable action = pendingAction;
                pendingAction = null;
                action.run();
                previousTime = glfwGetTime();
                accumulator = 0;
                continue;
            }

            List<Integer> keys = window.takePressedKeys();
            List<Integer> buttons = window.takePressedButtons();
            String chars = window.takeChars();
            double scroll = window.takeScroll();
            boolean inGame = world != null;

            if (menus.isOpen()) {
                if (keys.contains(GLFW_KEY_ESCAPE) && menus.getPage() != MenuSystem.Page.TITLE) {
                    menus.back(inGame);
                    if (!menus.isOpen()) window.setUiOpen(false);
                }
                if (scroll != 0) menus.scroll(scroll);
            } else if (inGame) {
                handleGameInput(keys, buttons, scroll, deltaSeconds);
            }

            // 일시정지 중에는 월드 시간이 멈춤 (멀티플레이는 계속)
            boolean paused = inGame && menus.isOpen() && !isLanOpen() && !isMultiplayerClient();
            if (inGame && !paused) {
                accumulator += Math.min(deltaSeconds, 0.25f);
                while (accumulator >= FIXED_TICK_SECONDS) {
                    player.fixedTick(FIXED_TICK_SECONDS);
                    mobs.update(FIXED_TICK_SECONDS);
                    world.tickTime();
                    accumulator -= FIXED_TICK_SECONDS;
                }
                statusHud.update(player, deltaSeconds);
            }
            if (!inGame && titleWorld != null) {
                titleYaw += deltaSeconds * 3f;  // 천천히 둘러봄
                titleCamera.setRotation(titleYaw, -12);
                titleWorld.tickTime();
            }

            render(keys, buttons, chars);
            window.swapBuffers();
        }
    }

    /** 게임 조작: ESC 일시정지, E 인벤토리, 1~9·휠 핫바, 쓰러짐 */
    private void handleGameInput(List<Integer> keys, List<Integer> buttons, double scroll, float deltaSeconds) {
        if (player.getVitals().isDead()) {
            if (!window.isUiOpen()) {
                if (inventoryScreen.isOpen()) inventoryScreen.close();
                window.setUiOpen(true);
            }
            if (keys.contains(GLFW_KEY_R) || !buttons.isEmpty()) {
                player.respawn();
                window.setUiOpen(false);
            }
            return;
        }
        for (int key : keys) {
            if (key == GLFW_KEY_ESCAPE) {
                if (inventoryScreen.isOpen()) closeInventory();
                else {
                    menus.show(MenuSystem.Page.PAUSE);
                    window.setUiOpen(true);
                }
                return;
            }
            if (key == GLFW_KEY_E) {
                if (inventoryScreen.isOpen()) closeInventory();
                else openInventory(2);
            } else if (key >= GLFW_KEY_1 && key <= GLFW_KEY_9 && !inventoryScreen.isOpen()) {
                inventory.setSelectedSlot(key - GLFW_KEY_1);
            }
        }
        if (scroll != 0 && !inventoryScreen.isOpen()) {
            inventory.setSelectedSlot(inventory.getSelectedSlot() + (scroll > 0 ? -1 : 1));
        }
        double[] mouse = window.getCursorPosition();
        for (int button : buttons) {
            if (inventoryScreen.isOpen()) {
                inventoryScreen.click(mouse[0], mouse[1], button == GLFW_MOUSE_BUTTON_RIGHT, window.getWidth(), window.getHeight());
            }
        }
        if (!inventoryScreen.isOpen()) {
            player.handleInput(window, deltaSeconds);
            if (player.takeCraftingTableRequest()) openInventory(3);
        }
    }

    private void openInventory(int craftingSize) {
        inventoryScreen.open(craftingSize);
        window.setUiOpen(true);
    }

    private void closeInventory() {
        inventoryScreen.close();
        window.setUiOpen(false);
    }

    // ---------- 그리기 ----------
    private void render(List<Integer> keys, List<Integer> buttons, String chars) {
        com.voxelcraft.engine.Sound.updateListener(world != null ? camera : titleCamera);
        int width = window.getWidth(), height = window.getHeight();
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        if (world != null) {
            renderScene(world, camera);
            if (!player.getVitals().isDead()) {
                float aspect = (float) width / height;
                handRenderer.renderCrack(player, camera, aspect, atlas);
                handRenderer.renderHand(player, world, aspect, atlas);
            }
        }
        else if (titleWorld != null) renderScene(titleWorld, titleCamera);

        boolean inGame = world != null;
        if (inGame && window.isCursorLocked() && !menus.isOpen()) window.drawCrosshair();

        double[] mouse = window.getCursorPosition();
        gui.begin(width, height, mouse[0], mouse[1], buttons.contains(GLFW_MOUSE_BUTTON_LEFT),
            window.isMouseButtonDown(GLFW_MOUSE_BUTTON_LEFT), keys, chars);
        if (inGame) {
            if (underwater) hud.rect(0, 0, width, height, 0x1C4E8C, 0.35f);
            statusHud.drawBars(hud, player, width, height);
            if (!player.getVitals().isDead()) {
                if (inventoryScreen.isOpen()) inventoryScreen.drawScreen(hud, width, height, mouse[0], mouse[1]);
                else if (!menus.isOpen()) inventoryScreen.drawHotbar(hud, width, height);
            }
        } else {
            // 시작 화면: 위아래를 살짝 어둡게 해 글자가 잘 보이게
            hud.rect(0, 0, width, 260, 0x000000, 0.25f);
            hud.rect(0, height - 60, width, 60, 0x000000, 0.35f);
        }
        if (menus.isOpen()) menus.draw(gui, inGame);
        gui.end(atlas);
        if (inGame) statusHud.drawText(hud, player, width, height);
    }

    private void drawLoading() {
        int width = window.getWidth(), height = window.getHeight();
        glClearColor(0.04f, 0.05f, 0.08f, 1);
        glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
        double[] mouse = window.getCursorPosition();
        gui.begin(width, height, mouse[0], mouse[1], false, false, List.of(), "");
        gui.label(loadingText, width / 2f, height / 2f - 20, 22, Gui.TEXT, true);
        gui.hud().rect(width / 2f - 120, height / 2f + 24, 240, 4, Gui.ACCENT, 0.8f);
        gui.end(atlas);
    }

    /** 하늘 → 그림자 → 블록 → 물 */
    private void renderScene(World scene, Camera view) {
        float aspect = (float) window.getWidth() / window.getHeight();
        float seconds = (float) glfwGetTime();
        sky.update(scene.getDayFraction());
        Vector3f eye = view.getPosition();
        underwater = scene.getBlock((int) Math.floor(eye.x), (int) Math.floor(eye.y), (int) Math.floor(eye.z)) == BlockType.WATER;
        Vector3f fog = underwater ? new Vector3f(0.05f, 0.18f, 0.32f).mul(0.3f + 0.7f * scene.getDaylight()) : sky.getHorizon();
        float fogEnd = underwater ? 14f : Settings.renderDistance * 16 - 6;
        float fogStart = underwater ? 0f : fogEnd * 0.55f;

        int[] framebuffer = window.getFramebufferSize();
        if (Settings.shadows) {
            shadowMap.update(sky.getLightDirection(), eye);
            shadowMap.begin();
            shadowMap.getDepthShader().setInt("atlas", 0);
            scene.renderOpaque(shadowMap.getDepthShader());
            shadowMap.end(framebuffer[0], framebuffer[1]);
        }
        sky.render(view, aspect, seconds);

        worldShader.bind();
        worldShader.setMatrix4("view", view.getViewMatrix());
        worldShader.setMatrix4("projection", view.getProjectionMatrix(aspect));
        worldShader.setVec3("cameraPos", eye.x, eye.y, eye.z);
        worldShader.setFloat("time", seconds);
        worldShader.setMatrix4("lightSpace", shadowMap.getLightSpace());
        shadowMap.bindTexture(1);
        worldShader.setInt("shadowMap", 1);
        worldShader.setFloat("shadowsOn", Settings.shadows ? 1f : 0f);
        Vector3f light = sky.getLightDirection(), lightColor = sky.getLightColor(), ambient = sky.getSkyAmbient();
        worldShader.setVec3("lightDirection", light.x, light.y, light.z);
        worldShader.setVec3("lightColor", lightColor.x, lightColor.y, lightColor.z);
        worldShader.setVec3("skyAmbient", ambient.x, ambient.y, ambient.z);
        Vector3f horizon = sky.getHorizon(), zenith = sky.getZenith();
        worldShader.setVec3("horizonColor", horizon.x, horizon.y, horizon.z);
        worldShader.setVec3("zenithColor", zenith.x, zenith.y, zenith.z);
        worldShader.setVec3("fogColor", fog.x, fog.y, fog.z);
        worldShader.setFloat("fogStart", fogStart);
        worldShader.setFloat("fogEnd", fogEnd);
        worldShader.setFloat("waterPass", 0f);
        scene.renderOpaque(worldShader);
        if (scene == world && mobs != null) {
            // [NEW] 몹은 물보다 먼저 그려 물속 몹이 물 너머로 보이게
            worldShader.unbind();
            mobs.render(handRenderer, view, aspect, atlas);
            worldShader.bind();
            atlas.bind();
        }
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDisable(GL_CULL_FACE);
        worldShader.setFloat("waterPass", 1f);
        scene.renderTranslucent(worldShader);
        glEnable(GL_CULL_FACE);
        glDisable(GL_BLEND);
        worldShader.unbind();
    }

    private void shutdown() {
        endSession();
        closeTitle();
        Settings.save();
        sky.cleanup();
        shadowMap.cleanup();
        hud.cleanup();
        atlas.cleanup();
        handRenderer.cleanup();
        com.voxelcraft.engine.Sound.cleanup();
        worldShader.cleanup();
        window.cleanup();
    }
}
