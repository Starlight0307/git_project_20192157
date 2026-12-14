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
import org.joml.Matrix4f;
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
public final class Main implements MenuSystem.Listener, com.voxelcraft.net.NetSession.Handler {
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
    private com.voxelcraft.entity.DroppedItems drops;  // [NEW] 땅에 떨어진 아이템
    private com.voxelcraft.entity.Projectiles projectiles;  // [NEW] 화살·가시
    private boolean deathHandled;
    // [NEW] 화면 가운데 위 잠깐 뜨는 안내 글자, 잠자기 어두워짐
    private String toastText = "";
    private float toastSeconds;
    private float sleepSeconds;
    private boolean sleepWaitsForHost;     // 손님 잠: 아침은 호스트 시간이 알려 줌
    private int[] openContainer;            // [NEW] 손님이 열어 둔 화로·상자 좌표 (내용을 호스트와 주고받음)
    private float containerRefreshSeconds;  // [NEW] 쓰러진 순간 한 번만 가방을 흩뿌림
    // [NEW] 멀티플레이 연결 (없으면 null) 과 보내기 간격
    private com.voxelcraft.net.NetSession net;
    private float poseSendSeconds;
    private Path guestFolder;  // [NEW] 손님일 때 내 인벤토리·체력·위치를 둘 곳 (saves/servers/<주소>)
    private float mobSendSeconds;
    private float timeSendSeconds;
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
        startSession(newWorld, info, info == null ? null : info.folder());
    }

    /** folder: 플레이어 저장 폴더 (싱글·호스트 = 월드 폴더, 손님 = saves/servers/<주소>, 없으면 null) */
    private void startSession(World newWorld, WorldInfo info, Path folder) {
        closeTitle();
        world = newWorld;
        worldInfo = info;
        camera = new Camera();
        inventory = new Inventory();
        player = new Player(world, camera, inventory);
        if (folder != null) {
            inventory.load(folder.resolve("inventory.dat"));
            player.getVitals().load(folder.resolve("player.dat"));
            if (!loadPosition(folder.resolve("position.dat"))) player.placeAtSpawn();
            loadBed(folder.resolve("spawn.dat"));
        } else {
            player.placeAtSpawn();
        }
        if (info != null) WorldStorage.touch(info);
        inventoryScreen = new InventoryScreen(inventory);
        statusHud = new StatusHud();
        mobs = new com.voxelcraft.entity.MobManager(world, player);
        player.setMobs(mobs);
        projectiles = new com.voxelcraft.entity.Projectiles(world, player, mobs);
        mobs.setProjectiles(projectiles);
        player.setProjectiles(projectiles);
        drops = new com.voxelcraft.entity.DroppedItems(world, player);
        player.setDrops(drops);
        mobs.setDrops(drops);
        if (info != null) {
            mobs.load(info.folder().resolve("mobs.dat"));  // [NEW] 저장해 둔 몹
            drops.load(info.folder().resolve("items.dat"));
        }
        appliedRenderDistance = Settings.renderDistance;
        menus.close();
        window.setUiOpen(false);
    }

    private void saveSession() {
        if (world == null) return;
        Path folder = worldInfo != null ? worldInfo.folder() : guestFolder;
        if (folder == null) return;
        try {
            Files.createDirectories(folder);
        } catch (IOException exception) {
            System.err.println("저장 폴더를 만들지 못했습니다: " + exception.getMessage());
            return;
        }
        if (inventoryScreen.isOpen()) inventoryScreen.close();
        inventory.save(folder.resolve("inventory.dat"));
        player.getVitals().save(folder.resolve("player.dat"));
        savePosition(folder.resolve("position.dat"));
        saveBed(folder.resolve("spawn.dat"));
        if (worldInfo != null) {
            world.saveTime();
            world.saveBlockEntities();
            mobs.save(folder.resolve("mobs.dat"));
            drops.save(folder.resolve("items.dat"));
            WorldStorage.touch(worldInfo);
        }
    }

    private void endSession() {
        com.voxelcraft.engine.Sound.setRain(0);  // 시작 화면에서는 빗소리 끔
        if (net != null) {
            net.close();
            net = null;
        }
        saveSession();
        if (world != null) world.cleanup();
        world = null;
        player = null;
        mobs = null;
        drops = null;
        projectiles = null;
        worldInfo = null;
        guestFolder = null;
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

    /** [NEW] 침대 리스폰 지점 저장 */
    private void saveBed(Path file) {
        int[] bed = player.getBed();
        try {
            if (bed == null) {
                Files.deleteIfExists(file);
                return;
            }
            try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(file))) {
                for (int v : bed) output.writeInt(v);
            }
        } catch (IOException exception) {
            System.err.println("리스폰 지점 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    private void loadBed(Path file) {
        if (!Files.exists(file)) return;
        try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
            player.setBed(new int[] {input.readInt(), input.readInt(), input.readInt()});
        } catch (IOException exception) {
            System.err.println("리스폰 지점을 읽지 못했습니다: " + exception.getMessage());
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
        later("'" + address + "' 에 접속하는 중…", () -> {
            try {
                com.voxelcraft.net.NetSession[] holder = new com.voxelcraft.net.NetSession[1];
                com.voxelcraft.net.NetSession.Welcome welcome = com.voxelcraft.net.NetSession.join(address, Settings.playerName, holder);
                // 손님 월드는 저장하지 않음(폴더 null). 호스트가 바꾼 블록을 청크 만들기 전에 넣음
                // [NEW] 손님 저장: 서버 주소마다 따로 (같은 서버에 다시 오면 이어서)
                Path folder = WorldStorage.ROOT.resolve("servers").resolve(address.replaceAll("[^0-9A-Za-z._-]", "_"));
                startSession(new World(null, welcome.seed(), atlas, welcome.changes(), welcome.facings()), null, folder);
                world.getBlockEntities().setRemoteCopy(true);  // [NEW] 화로·상자 내용은 호스트 것
                world.setGrowsCrops(false);
                guestFolder = folder;
                world.setTimeTicks(welcome.timeTicks());
                net = holder[0];
                mobs.setRemote(true);
                hookNet();
            } catch (IOException | RuntimeException exception) {
                menus.showMessage("접속하지 못했어요: " + exception.getMessage());
            }
        });
    }

    @Override
    public String openToLan() {
        if (world == null || net != null) return "";
        try {
            net = com.voxelcraft.net.NetSession.openHost(Settings.playerName);
            hookNet();
            return "열렸어요! 다른 사람은 " + com.voxelcraft.net.NetSession.lanAddress() + " 로 접속하세요";
        } catch (IOException exception) {
            return "열지 못했어요: " + exception.getMessage();
        }
    }

    /** [NEW] 내가 바꾼 블록 보내기, 몹이 다른 사람을 쫓고 때리게 연결 */
    private void hookNet() {
        world.setChangeListener((x, y, z, type) -> net.sendBlock(x, y, z, type, facingOf(x, y, z, type)));
        mobs.setOthers(net.getPlayers().values());
        projectiles.setOthers(net.getPlayers().values());
        com.voxelcraft.entity.MobManager.RemoteHit hits = new com.voxelcraft.entity.MobManager.RemoteHit() {
            @Override
            public void playerHurt(int playerId, int amount, float dirX, float dirZ) {
                net.sendHurt(playerId, amount, dirX, dirZ);
            }

            @Override
            public void mobAttacked(int mobId, int damage, float dirX, float dirZ) {
                net.sendAttack(mobId, damage, dirX, dirZ);
            }

            @Override
            public void giveItem(int playerId, com.voxelcraft.item.ItemType item, int count, float x, float y, float z) {
                net.sendGive(playerId, item == null ? -1 : item.getId(), count, x, y, z);  // -1 = 경험치
            }
        };
        mobs.setRemoteHit(hits);
        projectiles.setRemoteHit(hits);
    }

    /** [NEW] 매 프레임: 받은 메시지 처리, 내 위치(20번/초)·몹(10번/초)·시간(3초마다) 보내기 */
    private void updateNet(float dt) {
        net.poll(this);
        if (net == null || world == null) return;  // poll 중에 연결이 끊겨 시작 화면으로 갔을 수 있음
        for (com.voxelcraft.net.RemotePlayer other : net.getPlayers().values()) other.update(dt);
        // [NEW] 손님: 화로·상자 창이 열려 있으면 0.5초마다 호스트 내용으로 새로 고침 (굽는 진행이 보이게)
        if (!inventoryScreen.isOpen()) openContainer = null;
        if (openContainer != null) {
            containerRefreshSeconds -= dt;
            if (containerRefreshSeconds <= 0) {
                containerRefreshSeconds = 0.5f;
                net.sendContainerRequest(openContainer[0], openContainer[1], openContainer[2]);
            }
        }
        poseSendSeconds -= dt;
        if (poseSendSeconds <= 0) {
            poseSendSeconds = 0.05f;
            Vector3f p = camera.getPosition();
            net.sendPose(p.x, p.y, p.z, camera.getYaw(), camera.getPitch());
        }
        if (net.isHost()) {
            mobSendSeconds -= dt;
            if (mobSendSeconds <= 0) {
                mobSendSeconds = 0.1f;
                net.sendMobs(mobs.snapshot(), projectiles.thornSnapshot());
            }
            timeSendSeconds -= dt;
            if (timeSendSeconds <= 0) {
                timeSendSeconds = 3;
                net.sendTime(world.getTimeTicks(), world.isRaining());
            }
        }
    }

    // ---------- NetSession.Handler (main 스레드) ----------
    @Override
    public com.voxelcraft.net.NetSession.WorldSnapshot snapshot() {
        return new com.voxelcraft.net.NetSession.WorldSnapshot(worldInfo.seed(), world.getTimeTicks(), world.getChangedBlocks(),
            world.getBlockEntities().allFacings());
    }

    /** [NEW] 화로·상자·문이면 방향, 아니면 0 */
    private byte facingOf(int x, int y, int z, BlockType type) {
        return isContainer(type) || type.isDoor() || type == BlockType.LADDER ? (byte) world.getBlockEntities().facing(x, y, z) : 0;
    }

    private static boolean isContainer(BlockType type) {
        return type == BlockType.FURNACE || type == BlockType.FURNACE_LIT || type == BlockType.CHEST;
    }

    @Override
    public void onBlock(int senderId, int x, int y, int z, BlockType type, byte facing) {
        if (world == null) return;  // 이미 연결이 끊겨 월드를 닫음
        BlockType old = world.getBlock(x, y, z);
        if (facing != 0) world.getBlockEntities().setFacing(x, y, z, facing, type);
        boolean removed = (isContainer(old) && !isContainer(type)) || (old.isDoor() && !type.isDoor());
        if (removed) {
            List<com.voxelcraft.item.ItemStack> contents = world.getBlockEntities().remove(x, y, z);
            // 손님이 상자를 부쉈으면 호스트가 가진 진짜 내용물을 그 손님 화면에 떨어뜨림
            if (net != null && net.isHost() && senderId > 0) {
                for (com.voxelcraft.item.ItemStack s : contents) net.sendGive(senderId, s.getType().getId(), s.getCount(), x + 0.5f, y + 0.5f, z + 0.5f);
            }
        }
        world.setBlockFromNetwork(x, y, z, type);
    }

    @Override
    public void onContainerRequest(int playerId, int x, int y, int z) {
        if (world == null) return;
        BlockType type = world.getBlock(x, y, z);
        if (type == BlockType.CHEST) {
            net.sendContainerData(playerId, x, y, z, world.getBlockEntities().chest(x, y, z).slots, new float[3]);
        } else if (type == BlockType.FURNACE || type == BlockType.FURNACE_LIT) {
            com.voxelcraft.world.BlockEntities.Furnace f = world.getBlockEntities().furnace(x, y, z);
            net.sendContainerData(playerId, x, y, z, new com.voxelcraft.item.ItemStack[] {f.input, f.fuel, f.output},
                new float[] {f.burnLeft, f.burnTotal, f.cookSeconds});
        }
    }

    @Override
    public void onContainerData(int x, int y, int z, com.voxelcraft.item.ItemStack[] stacks, float[] furnace) {
        if (world == null) return;
        BlockType type = world.getBlock(x, y, z);
        if (type == BlockType.CHEST && stacks.length == com.voxelcraft.world.BlockEntities.CHEST_SIZE) {
            System.arraycopy(stacks, 0, world.getBlockEntities().chest(x, y, z).slots, 0, stacks.length);  // 열린 창이 같은 배열을 봄
        } else if (isContainer(type) && stacks.length == 3) {
            com.voxelcraft.world.BlockEntities.Furnace f = world.getBlockEntities().furnace(x, y, z);
            f.input = stacks[0];
            f.fuel = stacks[1];
            f.output = stacks[2];
            f.burnLeft = furnace[0];
            f.burnTotal = furnace[1];
            f.cookSeconds = furnace[2];
        }
    }

    @Override
    public void onContainerWrite(int x, int y, int z, com.voxelcraft.item.ItemStack[] stacks) {
        if (world == null) return;
        BlockType type = world.getBlock(x, y, z);
        onContainerData(x, y, z, stacks, type == BlockType.CHEST ? new float[3] : currentFurnaceTimes(x, y, z));
    }

    /** 손님이 바꾼 것은 칸 내용뿐이므로 호스트의 불·굽기 시간은 그대로 둠 */
    private float[] currentFurnaceTimes(int x, int y, int z) {
        com.voxelcraft.world.BlockEntities.Furnace f = world.getBlockEntities().furnace(x, y, z);
        return new float[] {f.burnLeft, f.burnTotal, f.cookSeconds};
    }

    @Override
    public void onSleepRequest(int playerId) {
        if (world == null || world.getDaylight() > 0.35f) return;
        long day = Config.DAY_LENGTH_TICKS;
        world.setTimeTicks((world.getTimeTicks() / day + 1) * day + 1000);
        net.sendTime(world.getTimeTicks(), world.isRaining());
        toast("다른 플레이어가 잠들어 아침이 됐어요");
    }

    @Override
    public void onTime(long ticks, boolean raining) {
        if (world == null) return;  // 이미 연결이 끊겨 월드를 닫음
        world.setTimeTicks(ticks);
        world.setRaining(raining);
    }

    @Override
    public void onMobs(List<com.voxelcraft.net.NetSession.MobState> states, List<float[]> thorns) {
        if (world == null) return;  // 이미 연결이 끊겨 월드를 닫음
        mobs.applySnapshot(states);
        projectiles.setGhosts(thorns);
    }

    @Override
    public void onAttack(int attackerId, int mobId, int damage, float dirX, float dirZ) {
        if (world == null) return;  // 이미 연결이 끊겨 월드를 닫음
        mobs.attackById(attackerId, mobId, damage, dirX, dirZ);
    }

    @Override
    public void onGive(byte itemId, int count, float x, float y, float z) {
        if (world == null) return;
        if (itemId == -1) {
            drops.spawnXp(count, x, y, z);
            return;
        }
        com.voxelcraft.item.ItemType item = com.voxelcraft.item.ItemType.fromId(itemId);
        if (item != null) drops.spawn(item, count, x, y, z);
    }

    @Override
    public void onHurt(int amount, float dirX, float dirZ) {
        if (world == null) return;  // 이미 연결이 끊겨 월드를 닫음
        player.hurtBy(amount, dirX, dirZ);
    }

    @Override
    public void onDisconnected(String reason) {
        endSession();
        openTitle();
        menus.showMessage(reason);
    }

    @Override
    public boolean isLanOpen() {
        return net != null && net.isHost();
    }

    @Override
    public boolean isMultiplayerClient() {
        return net != null && !net.isHost();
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
            if (net != null) {
                updateNet(deltaSeconds);
                inGame = world != null;
            }

            // 일시정지 중에는 월드 시간이 멈춤 (멀티플레이는 계속)
            boolean paused = inGame && menus.isOpen() && !isLanOpen() && !isMultiplayerClient();
            if (inGame && sleepSeconds > 0) {
                // [NEW] 잠: 1.6초 동안 화면이 어두워진 뒤 다음 날 아침
                sleepSeconds += deltaSeconds;
                if (sleepWaitsForHost && (world.getDaylight() > 0.35f || sleepSeconds > 4)) {
                    sleepSeconds = 0;
                    sleepWaitsForHost = false;
                    toast("좋은 아침이에요");
                } else if (!sleepWaitsForHost && sleepSeconds > 1.6f) {
                    long day = Config.DAY_LENGTH_TICKS;
                    world.setTimeTicks((world.getTimeTicks() / day + 1) * day + 1000);
                    if (net != null) net.sendTime(world.getTimeTicks(), world.isRaining());
                    sleepSeconds = 0;
                    toast("좋은 아침이에요");
                }
            }
            toastSeconds = Math.max(0, toastSeconds - deltaSeconds);
            if (inGame && !paused) {
                accumulator += Math.min(deltaSeconds, 0.25f);
                while (accumulator >= FIXED_TICK_SECONDS) {
                    player.fixedTick(FIXED_TICK_SECONDS);
                    mobs.update(FIXED_TICK_SECONDS);
                    drops.update(FIXED_TICK_SECONDS);
                    projectiles.update(FIXED_TICK_SECONDS);
                    world.getBlockEntities().tick(world, FIXED_TICK_SECONDS);  // [NEW] 화로 굽기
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
            if (!deathHandled) {
                deathHandled = true;
                if (inventoryScreen.isOpen()) inventoryScreen.close();  // 제작 칸 물건도 가방으로 돌아온 뒤
                player.scatterInventory();
                window.setUiOpen(true);
            }
            if (keys.contains(GLFW_KEY_R) || !buttons.isEmpty()) {
                player.respawn();
                deathHandled = false;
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
            } else if (key == GLFW_KEY_Q && !inventoryScreen.isOpen()) {
                player.dropHeld();  // [NEW] Q 로 버리기
            }
        }
        if (scroll != 0 && !inventoryScreen.isOpen()) {
            inventory.setSelectedSlot(inventory.getSelectedSlot() + (scroll > 0 ? -1 : 1));
        }
        double[] mouse = window.getCursorPosition();
        for (int button : buttons) {
            if (inventoryScreen.isOpen()) {
                inventoryScreen.click(mouse[0], mouse[1], button == GLFW_MOUSE_BUTTON_RIGHT, window.getWidth(), window.getHeight());
                sendOpenContainer();
            }
        }
        if (!inventoryScreen.isOpen()) {
            player.handleInput(window, deltaSeconds);
            if (player.takeCraftingTableRequest()) openInventory(3);
            int[] use = player.takeInteraction();
            if (use != null) useBlock(use);
        }
    }

    /** [NEW] 화로·상자를 열고, 침대에서는 리스폰 지점을 정하고 밤이면 잠 */
    private void useBlock(int[] p) {
        BlockType block = world.getBlock(p[0], p[1], p[2]);
        if ((isContainer(block)) && isMultiplayerClient()) {
            net.sendContainerRequest(p[0], p[1], p[2]);  // 내용은 호스트에게 받아 채움
            openContainer = p;
        }
        if (block == BlockType.FURNACE || block == BlockType.FURNACE_LIT) {
            inventoryScreen.openFurnace(world.getBlockEntities().furnace(p[0], p[1], p[2]));
            window.setUiOpen(true);
        } else if (block == BlockType.CHEST) {
            inventoryScreen.openChest(world.getBlockEntities().chest(p[0], p[1], p[2]));
            window.setUiOpen(true);
            com.voxelcraft.engine.Sound.play(com.voxelcraft.engine.Sound.Effect.DIG_WOOD, p[0] + 0.5f, p[1] + 0.5f, p[2] + 0.5f, 0.7f);
        } else if (block == BlockType.BED) {
            player.setBed(p);
            if (world.getDaylight() > 0.35f) {
                toast("리스폰 지점을 정했어요. 잠은 밤에만 잘 수 있어요");
            } else if (mobs.hostileNear(player.getCamera().getPosition(), 8)) {
                toast("근처에 어둠방울이 있어 잘 수 없어요");
            } else if (isMultiplayerClient()) {
                net.sendSleep();  // [NEW] 호스트가 밤을 넘김
                sleepSeconds = 0.0001f;
                sleepWaitsForHost = true;
            } else {
                sleepSeconds = 0.0001f;  // 화면이 어두워진 뒤 아침으로
            }
        }
    }

    private void toast(String text) {
        toastText = text;
        toastSeconds = 3;
    }

    /** [NEW] 손님: 열어 둔 화로·상자의 지금 내용을 호스트에게 */
    private void sendOpenContainer() {
        if (!isMultiplayerClient() || openContainer == null) return;
        int[] p = openContainer;
        BlockType type = world.getBlock(p[0], p[1], p[2]);
        if (type == BlockType.CHEST) {
            net.sendContainerWrite(p[0], p[1], p[2], world.getBlockEntities().chest(p[0], p[1], p[2]).slots);
        } else if (isContainer(type)) {
            com.voxelcraft.world.BlockEntities.Furnace f = world.getBlockEntities().furnace(p[0], p[1], p[2]);
            net.sendContainerWrite(p[0], p[1], p[2], new com.voxelcraft.item.ItemStack[] {f.input, f.fuel, f.output});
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
        if (inGame && net != null) drawNameTags(width, height);
        if (inGame && sleepSeconds > 0) hud.rect(0, 0, width, height, 0x05070B, Math.min(1, sleepSeconds / 1.2f));
        if (inGame && toastSeconds > 0) {
            float alpha = Math.min(1, toastSeconds * 2);
            float tw = gui.textWidth(toastText, 16);
            hud.rect(width / 2f - tw / 2 - 12, height * 0.18f - 6, tw + 24, 34, 0x000000, 0.5f * alpha);
            gui.label(toastText, width / 2f, height * 0.18f - 2, 16, 0xFFFFFF, alpha, true);
        }
        if (menus.isOpen()) menus.draw(gui, inGame);
        gui.end(atlas);
        if (inGame) statusHud.drawText(hud, player, width, height);
    }

    /**
     * [NEW] 빗줄기: 카메라 둘레 19×19 기둥 중 비 세기만큼 골라 떨어지는 줄을 그림.
     * 그 높이에서 하늘이 트인 곳(햇빛 15)만 — 지붕·동굴 안에는 안 내림. 빗소리도 하늘이 트인 정도만큼.
     */
    private void renderRain(World scene, Camera view, float aspect) {
        float rain = scene.getRain();
        Vector3f eye = view.getPosition();
        // [NEW] 사막엔 비가 안 오고, 설원엔 눈이 옴
        int ex = (int) Math.floor(eye.x), ez = (int) Math.floor(eye.z);
        if (com.voxelcraft.world.Chunk.isDesert(ex, ez)) rain = 0;
        boolean snow = com.voxelcraft.world.Chunk.isSnowy(ex, ez);
        float open = scene.getSkyLight((int) Math.floor(eye.x), (int) Math.floor(eye.y), (int) Math.floor(eye.z)) / 15f;
        com.voxelcraft.engine.Sound.setRain(snow ? 0 : rain * (0.25f + 0.75f * open));
        if (rain <= 0.01f) return;
        Matrix4f viewProjection = view.getProjectionMatrix(aspect).mul(new Matrix4f(view.getViewMatrix()));
        float time = (float) glfwGetTime();
        glEnable(GL_BLEND);
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
        glDepthMask(false);
        glDisable(GL_CULL_FACE);
        handRenderer.setTint(0, 0, 0, 0);
        handRenderer.begin();
        int queued = 0;
        int cx = (int) Math.floor(eye.x), cz = (int) Math.floor(eye.z);
        for (int dx = -9; dx <= 9; dx++) {
            for (int dz = -9; dz <= 9; dz++) {
                int x = cx + dx, z = cz + dz;
                float hash = (float) ((Math.sin(x * 12.9898 + z * 78.233) * 43758.5453) % 1 + 1) % 1;
                if (hash > rain * 0.6f) continue;
                float y = eye.y + 7 - ((time * (snow ? 2.2f : 13) + hash * 40) % 14);
                if (scene.getSkyLight(x, (int) Math.floor(y), z) < 15) continue;
                float px = x + 0.5f + (hash - 0.5f) * 0.6f, pz = z + 0.5f + (hash * 7 % 1 - 0.5f) * 0.6f;
                if (snow) px += (float) Math.sin(time * 1.3f + hash * 20) * 0.3f;  // 눈은 흔들리며 내림
                Matrix4f model = new Matrix4f().translate(px, y, pz).rotateY((float) Math.atan2(eye.x - px, eye.z - pz));
                if (snow) handRenderer.addQuad(model, -0.1f, 0, 0.2f, 0.2f, 97);
                else handRenderer.addQuad(model, -0.06f, 0, 0.12f, 1.4f, 64);
                if (++queued == 180) {
                    handRenderer.draw(viewProjection, 0.5f + 0.5f * scene.getDaylight(), atlas);
                    handRenderer.begin();
                    queued = 0;
                }
            }
        }
        handRenderer.draw(viewProjection, 0.5f + 0.5f * scene.getDaylight(), atlas);
        glEnable(GL_CULL_FACE);
        glDepthMask(true);
        glDisable(GL_BLEND);
    }

    /** [NEW] 다른 플레이어 머리 위 이름표 (화면 좌표로 옮겨 그림) */
    private void drawNameTags(int width, int height) {
        Matrix4f viewProjection = camera.getProjectionMatrix((float) width / height).mul(new Matrix4f(camera.getViewMatrix()));
        for (com.voxelcraft.net.RemotePlayer other : net.getPlayers().values()) {
            if (!other.isVisible()) continue;
            org.joml.Vector4f clip = new org.joml.Vector4f(other.x, other.feetY() + 2.15f, other.z, 1).mul(viewProjection);
            if (clip.w <= 0.1f) continue;  // 뒤쪽
            float sx = (clip.x / clip.w * 0.5f + 0.5f) * width, sy = (1 - (clip.y / clip.w * 0.5f + 0.5f)) * height;
            float tw = gui.textWidth(other.name, 15);
            hud.rect(sx - tw / 2 - 6, sy - 4, tw + 12, 26, 0x000000, 0.45f);
            gui.label(other.name, sx, sy - 2, 15, 0xFFFFFF, true);
        }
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
        sky.applyRain(scene.getRain());
        Vector3f eye = view.getPosition();
        underwater = scene.getBlock((int) Math.floor(eye.x), (int) Math.floor(eye.y), (int) Math.floor(eye.z)) == BlockType.WATER;
        Vector3f fog = underwater ? new Vector3f(0.05f, 0.18f, 0.32f).mul(0.3f + 0.7f * scene.getDaylight()) : sky.getHorizon();
        float fogEnd = underwater ? 14f : (Settings.renderDistance * 16 - 6) * (1 - 0.4f * scene.getRain());  // 비 오면 뿌옇게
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
            drops.render(handRenderer, view, aspect, atlas);
            projectiles.render(handRenderer, view, aspect, atlas);
            renderRain(scene, view, aspect);
            if (net != null) {
                Matrix4f viewProjection = view.getProjectionMatrix(aspect).mul(new Matrix4f(view.getViewMatrix()));
                for (com.voxelcraft.net.RemotePlayer other : net.getPlayers().values()) other.render(handRenderer, viewProjection, scene, atlas);
            }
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
