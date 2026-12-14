package com.voxelcraft.world;

import com.voxelcraft.Config;
import com.voxelcraft.engine.Shader;
import com.voxelcraft.engine.TextureAtlas;
import org.joml.Vector3f;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** [NEW] 청크 맵, 빛 퍼뜨리기, 시간(낮과 밤), 블록 레이캐스팅과 저장을 담당한다. */
public final class World {
    private final Map<Long, Chunk> chunks = new HashMap<>();
    private final Map<Long, ChunkMesher> meshers = new HashMap<>();
    private final Map<Long, BlockType> changedBlocks = new HashMap<>();
    private final Path saveDirectory;  // [NEW] 월드마다 다른 폴더, null 이면 저장 안 함(시작 화면 배경)
    private final TextureAtlas textureAtlas;
    private long timeTicks = Config.DAY_LENGTH_TICKS / 4;  // [NEW] 아침에 시작 (0 = 해 뜰 때)

    // 빛 퍼뜨리기용 대기열 (청크 안 칸 번호 + 빛 세기)
    private int[] queue = new int[1 << 16];

    // [NEW] 멀티플레이: 내가 바꾼 블록을 알려 줄 곳. 네트워크에서 받은 변경은 알리지 않음(quiet)
    public interface ChangeListener {
        void changed(int x, int y, int z, BlockType type);
    }

    private ChangeListener changeListener;
    private final BlockEntities blockEntities = new BlockEntities();  // [NEW] 화로·상자 내용

    public BlockEntities getBlockEntities() { return blockEntities; }

    /** [NEW] 화로·상자 저장 (월드 폴더가 있을 때만) */
    public void saveBlockEntities() {
        if (saveDirectory != null) blockEntities.save(saveDirectory.resolve("containers.dat"));
    }
    private boolean quiet;

    public void setChangeListener(ChangeListener listener) {
        changeListener = listener;
    }

    /** [NEW] 다른 사람이 바꾼 블록 적용 (다시 알리지 않음) */
    public void setBlockFromNetwork(int x, int y, int z, BlockType type) {
        quiet = true;
        try {
            if (isChunkLoaded(x, z)) setBlock(x, y, z, type);
            else changedBlocks.put(blockKey(x, y, z), type);
        } finally {
            quiet = false;
        }
    }

    public World(Path saveDirectory, long seed, TextureAtlas textureAtlas) {
        this(saveDirectory, seed, textureAtlas, Map.of());
    }

    /** initialChanges: 멀티플레이 접속 때 호스트에게서 받은 바뀐 블록 (청크를 만들기 전에 넣음) */
    public World(Path saveDirectory, long seed, TextureAtlas textureAtlas, Map<Long, BlockType> initialChanges) {
        this(saveDirectory, seed, textureAtlas, initialChanges, Map.of());
    }

    /** initialFacings: 멀티 접속 때 받은 화로·상자·문 방향 (메쉬 만들기 전에 넣어야 앞면이 맞음) */
    public World(Path saveDirectory, long seed, TextureAtlas textureAtlas, Map<Long, BlockType> initialChanges, Map<Long, Byte> initialFacings) {
        this.saveDirectory = saveDirectory;
        Noise.setSeed(seed);
        this.textureAtlas = textureAtlas;  // 아틀라스는 Main 이 하나만 만들어 모든 월드가 같이 씀
        changedBlocks.putAll(initialChanges);
        blockEntities.applyFacings(initialFacings, initialChanges);
        loadChangedBlocks();
        if (saveDirectory != null) blockEntities.load(saveDirectory.resolve("containers.dat"));  // 메쉬(앞면 방향)보다 먼저
        loadTime();
        // 시작할 때는 둘레 청크를 한 번에 만들고, 빛을 다 계산한 뒤 메쉬를 만든다
        int distance = com.voxelcraft.Settings.renderDistance;
        List<Chunk> created = new ArrayList<>();
        for (int x = -distance; x <= distance; x++) {
            for (int z = -distance; z <= distance; z++) {
                Chunk chunk = new Chunk(x, z);
                applyChangedBlocks(chunk);
                chunks.put(key(x, z), chunk);
                created.add(chunk);
            }
        }
        for (Chunk chunk : created) computeLight(chunk);
        for (Chunk chunk : created) computeLight(chunk);  // 이웃 빛을 한 번 더 받아 경계를 매끄럽게
        for (Chunk chunk : created) rebuildMesh(chunk.getChunkX(), chunk.getChunkZ());
    }

    // ---------- 시간 ----------
    public void tickTime() {
        timeTicks++;
        // [NEW] 날씨: 맑음 6~15분, 비 2~5분이 번갈아. 비 세기는 5초에 걸쳐 오르내림
        if (--weatherTicks <= 0) {
            raining = !raining;
            int minutes = raining ? 2 + weatherRandom.nextInt(4) : 6 + weatherRandom.nextInt(10);
            weatherTicks = minutes * 60 * Config.TICKS_PER_SECOND;
        }
        if (growsCrops && timeTicks % Config.TICKS_PER_SECOND == 0) growCrops();
        float step = 1f / (5 * Config.TICKS_PER_SECOND);
        rainLevel = Math.max(0, Math.min(1, rainLevel + (raining ? step : -step)));
    }

    private boolean growsCrops = true;  // [NEW] 손님은 호스트가 키운 결과만 받음

    public void setGrowsCrops(boolean value) { growsCrops = value; }

    /** [NEW] 1초마다: 심은 작물마다 1/25 확률로 한 단계 자람 (빛이 있어야) → 다 자라기까지 평균 75초 */
    private void growCrops() {
        List<Long> crops = new ArrayList<>();
        for (Map.Entry<Long, BlockType> e : changedBlocks.entrySet()) {
            if (e.getValue().isCrop() && e.getValue() != BlockType.WHEAT_3) crops.add(e.getKey());
        }
        for (long k : crops) {
            if (weatherRandom.nextInt(25) != 0) continue;
            int[] p = decodeBlockKey(k);
            if (!isChunkLoaded(p[0], p[2]) || getBrightness(p[0], p[1], p[2]) < 0.3f) continue;
            BlockType now = getBlock(p[0], p[1], p[2]);
            BlockType next = switch (now) {
                case WHEAT_0 -> BlockType.WHEAT_1;
                case WHEAT_1 -> BlockType.WHEAT_2;
                case WHEAT_2 -> BlockType.WHEAT_3;
                default -> null;
            };
            if (next != null) setBlock(p[0], p[1], p[2], next);
        }
    }

    private boolean raining;
    private float rainLevel;
    private int weatherTicks = 8 * 60 * Config.TICKS_PER_SECOND;
    private final java.util.Random weatherRandom = new java.util.Random();

    /** 비 세기 0~1 */
    public float getRain() { return rainLevel; }
    public boolean isRaining() { return raining; }

    /** 멀티플레이: 호스트 날씨 따라가기 */
    public void setRaining(boolean value) {
        if (raining != value) weatherTicks = 60 * 60 * Config.TICKS_PER_SECOND;  // 손님 쪽은 스스로 바꾸지 않음
        raining = value;
    }

    public long getTimeTicks() {
        return timeTicks;
    }

    /** 하루 중 위치 0~1 (0 = 해 뜰 때, 0.25 = 정오, 0.5 = 해 질 때, 0.75 = 자정) */
    public float getDayFraction() {
        return (timeTicks % Config.DAY_LENGTH_TICKS) / (float) Config.DAY_LENGTH_TICKS;
    }

    /** [NEW] 햇빛 세기 0.12(밤) ~ 1(낮), 해 뜨고 질 때 부드럽게 바뀜 */
    public float getDaylight() {
        float sunHeight = (float) Math.sin(getDayFraction() * Math.PI * 2);
        float t = Math.max(0, Math.min(1, (sunHeight + 0.15f) / 0.45f));
        t = t * t * (3 - 2 * t);
        return 0.12f + 0.88f * t;
    }

    // ---------- 청크 불러오기·내리기 ----------
    /** [NEW] 플레이어 둘레 청크: 가까운 것부터 틱마다 하나씩 만들고, 멀어진 청크는 내린다 (바뀐 블록은 따로 기억) */
    public void loadNearbyChunks(int centerChunkX, int centerChunkZ) {
        int distance = com.voxelcraft.Settings.renderDistance;
        int bestX = 0, bestZ = 0, bestDistance = Integer.MAX_VALUE;
        for (int x = centerChunkX - distance; x <= centerChunkX + distance; x++) {
            for (int z = centerChunkZ - distance; z <= centerChunkZ + distance; z++) {
                if (chunks.containsKey(key(x, z))) continue;
                int d = (x - centerChunkX) * (x - centerChunkX) + (z - centerChunkZ) * (z - centerChunkZ);
                if (d < bestDistance) {
                    bestDistance = d;
                    bestX = x;
                    bestZ = z;
                }
            }
        }
        if (bestDistance != Integer.MAX_VALUE) {
            Chunk chunk = new Chunk(bestX, bestZ);
            applyChangedBlocks(chunk);
            chunks.put(key(bestX, bestZ), chunk);
            computeLight(chunk);
            rebuildMesh(bestX, bestZ);
            // 이웃 청크는 새 청크 쪽 면·빛이 바뀌므로 다시
            int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
            for (int[] side : sides) {
                Chunk neighbor = chunks.get(key(bestX + side[0], bestZ + side[1]));
                if (neighbor != null) rebuildMesh(neighbor.getChunkX(), neighbor.getChunkZ());  // 경계 면만 바뀜 (빛은 다음 수정 때)
            }
        }
        // 너무 먼 청크 내리기
        int keep = distance + 2;
        Iterator<Map.Entry<Long, Chunk>> iterator = chunks.entrySet().iterator();
        while (iterator.hasNext()) {
            Chunk chunk = iterator.next().getValue();
            if (Math.abs(chunk.getChunkX() - centerChunkX) > keep || Math.abs(chunk.getChunkZ() - centerChunkZ) > keep) {
                ChunkMesher mesher = meshers.remove(key(chunk.getChunkX(), chunk.getChunkZ()));
                if (mesher != null) mesher.cleanup();
                iterator.remove();
            }
        }
    }

    public boolean isChunkLoaded(int worldX, int worldZ) {
        return chunks.containsKey(key(Math.floorDiv(worldX, 16), Math.floorDiv(worldZ, 16)));
    }

    // ---------- 블록 ----------
    public BlockType getBlock(int x, int y, int z) {
        if (y < 0 || y >= Config.CHUNK_SIZE_Y) {
            return y < 0 ? BlockType.BEDROCK : BlockType.AIR;
        }
        Chunk chunk = chunks.get(key(Math.floorDiv(x, 16), Math.floorDiv(z, 16)));
        if (chunk == null) {
            return BlockType.AIR;
        }
        return BlockType.fromId(chunk.getBlocks()[Chunk.index(Math.floorMod(x, 16), y, Math.floorMod(z, 16))]);
    }

    /** [NEW] 그 칸의 햇빛(0~15). 청크가 없으면 15, 세상 위는 15 */
    public int getSkyLight(int x, int y, int z) {
        if (y >= Config.CHUNK_SIZE_Y) return 15;
        if (y < 0) return 0;
        Chunk chunk = chunks.get(key(Math.floorDiv(x, 16), Math.floorDiv(z, 16)));
        return chunk == null ? 15 : chunk.getSkyLight()[Chunk.index(Math.floorMod(x, 16), y, Math.floorMod(z, 16))];
    }

    /** [NEW] 그 칸의 블록 빛(0~15, 횃불 등) */
    public int getBlockLight(int x, int y, int z) {
        if (y < 0 || y >= Config.CHUNK_SIZE_Y) return 0;
        Chunk chunk = chunks.get(key(Math.floorDiv(x, 16), Math.floorDiv(z, 16)));
        return chunk == null ? 0 : chunk.getBlockLight()[Chunk.index(Math.floorMod(x, 16), y, Math.floorMod(z, 16))];
    }

    /** [NEW] 그 칸이 지금 얼마나 밝은지 0~1 (햇빛 × 시간대와 블록 빛 중 큰 쪽) — 몹 생성·몹 밝기에 씀 */
    public float getBrightness(int x, int y, int z) {
        float sky = getSkyLight(x, y, z) / 15f * getDaylight();
        float block = getBlockLight(x, y, z) / 15f;
        return Math.max(sky, block);
    }

    /** [NEW] 횃불이 붙어 있을 곳이 있는지: 아래가 단단하거나 옆 벽 하나라도 단단하면 됨 */
    public boolean isTorchSupported(int x, int y, int z) {
        if (getBlock(x, y - 1, z).isSolid()) return true;
        return getBlock(x - 1, y, z).isSolid() || getBlock(x + 1, y, z).isSolid()
            || getBlock(x, y, z - 1).isSolid() || getBlock(x, y, z + 1).isSolid();
    }

    /** [NEW] 멀티플레이: 다른 사람이 바꾼 블록도 같은 방법으로 적용 (저장 포함) */
    public Map<Long, BlockType> getChangedBlocks() {
        return changedBlocks;
    }

    /** [NEW] 시간 맞추기 (멀티플레이 접속 시) */
    public void setTimeTicks(long ticks) {
        timeTicks = ticks;
    }

    public static int[] decodeBlockKey(long k) {
        return new int[] {(int) (k >> 38), (int) ((k >> 26) & 0xFFF), (int) (k << 38 >> 38)};
    }

    /** [NEW] 접속 직후 받은 바뀐 블록 목록을 넣는다 (이미 만든 청크에도 반영) */
    public void applyRemoteChanges(Map<Long, BlockType> changes) {
        for (Map.Entry<Long, BlockType> entry : changes.entrySet()) {
            int[] p = decodeBlockKey(entry.getKey());
            if (isChunkLoaded(p[0], p[2])) setBlock(p[0], p[1], p[2], entry.getValue());
            else changedBlocks.put(entry.getKey(), entry.getValue());
        }
    }

    public void setBlock(int x, int y, int z, BlockType type) {
        if (y < 0 || y >= 256) {
            return;
        }
        int chunkX = Math.floorDiv(x, 16);
        int chunkZ = Math.floorDiv(z, 16);
        Chunk chunk = chunks.get(key(chunkX, chunkZ));
        if (chunk == null) {
            return;
        }
        chunk.setBlock(Math.floorMod(x, 16), y, Math.floorMod(z, 16), type);
        changedBlocks.put(blockKey(x, y, z), type);
        if (!quiet && changeListener != null) changeListener.changed(x, y, z, type);
        // [NEW] 빛 다시 계산: 이 청크와 옆 청크. 빛이 바뀐 옆 청크만 메쉬를 다시 만든다
        computeLight(chunk);
        rebuildMesh(chunkX, chunkZ);
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        int localX = Math.floorMod(x, 16), localZ = Math.floorMod(z, 16);
        for (int[] side : sides) {
            Chunk neighbor = chunks.get(key(chunkX + side[0], chunkZ + side[1]));
            if (neighbor == null) continue;
            int before = Arrays.hashCode(neighbor.getSkyLight()) * 31 + Arrays.hashCode(neighbor.getBlockLight());
            computeLight(neighbor);
            int after = Arrays.hashCode(neighbor.getSkyLight()) * 31 + Arrays.hashCode(neighbor.getBlockLight());
            boolean touchesEdge = (side[0] == 1 && localX == 15) || (side[0] == -1 && localX == 0)
                || (side[1] == 1 && localZ == 15) || (side[1] == -1 && localZ == 0);
            if (before != after || touchesEdge) rebuildMesh(neighbor.getChunkX(), neighbor.getChunkZ());
        }
        saveChangedBlocks();
    }

    // ---------- 빛 ----------
    /**
     * [NEW] 청크 하나의 햇빛·블록 빛을 다시 계산한다.
     * 햇빛: 하늘에서 곧장 내려오는 빛(15)을 채운 뒤 옆·아래로 한 칸마다 줄며 퍼진다.
     * 블록 빛: 횃불 등에서 시작해 퍼진다. 옆 청크 가장자리 빛도 받아온다.
     */
    private void computeLight(Chunk chunk) {
        byte[] blocks = chunk.getBlocks();
        byte[] sky = chunk.getSkyLight();
        byte[] block = chunk.getBlockLight();
        Arrays.fill(sky, (byte) 0);
        Arrays.fill(block, (byte) 0);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int level = 15;
                for (int y = Config.CHUNK_SIZE_Y - 1; y >= 0 && level > 0; y--) {
                    BlockType type = BlockType.fromId(blocks[Chunk.index(x, y, z)]);
                    if (type.isOpaque()) break;
                    if (type.getLightCost() > 1) level = Math.max(0, level - type.getLightCost());
                    sky[Chunk.index(x, y, z)] = (byte) level;
                }
            }
        }
        for (int i = 0; i < Chunk.VOLUME; i++) {
            int emission = BlockType.fromId(blocks[i]).getLightEmission();
            if (emission > 0) block[i] = (byte) emission;
        }
        spread(chunk, sky, true);
        spread(chunk, block, false);
    }

    private void spread(Chunk chunk, byte[] light, boolean isSky) {
        byte[] blocks = chunk.getBlocks();
        int head = 0, tail = 0;
        for (int i = 0; i < Chunk.VOLUME; i++) {
            if (light[i] > 1) tail = push(tail, i);
        }
        // 옆 청크 가장자리에서 들어오는 빛
        int baseX = chunk.getChunkX() * 16, baseZ = chunk.getChunkZ() * 16;
        for (int y = 0; y < Config.CHUNK_SIZE_Y; y++) {
            for (int edge = 0; edge < 16; edge++) {
                tail = seedFromNeighbor(blocks, light, isSky, tail, 0, y, edge, baseX - 1, y, baseZ + edge);
                tail = seedFromNeighbor(blocks, light, isSky, tail, 15, y, edge, baseX + 16, y, baseZ + edge);
                tail = seedFromNeighbor(blocks, light, isSky, tail, edge, y, 0, baseX + edge, y, baseZ - 1);
                tail = seedFromNeighbor(blocks, light, isSky, tail, edge, y, 15, baseX + edge, y, baseZ + 16);
            }
        }
        while (head < tail) {
            int index = queue[head++];
            int level = light[index];
            if (level <= 1) continue;
            int x = index & 15, z = (index >> 4) & 15, y = index >> 8;
            tail = tryLight(blocks, light, tail, x + 1, y, z, level);
            tail = tryLight(blocks, light, tail, x - 1, y, z, level);
            tail = tryLight(blocks, light, tail, x, y + 1, z, level);
            tail = tryLight(blocks, light, tail, x, y - 1, z, level);
            tail = tryLight(blocks, light, tail, x, y, z + 1, level);
            tail = tryLight(blocks, light, tail, x, y, z - 1, level);
        }
    }

    private int seedFromNeighbor(byte[] blocks, byte[] light, boolean isSky, int tail,
                                 int x, int y, int z, int worldX, int worldY, int worldZ) {
        if (!chunks.containsKey(key(Math.floorDiv(worldX, 16), Math.floorDiv(worldZ, 16)))) return tail;
        int outside = isSky ? getSkyLight(worldX, worldY, worldZ) : getBlockLight(worldX, worldY, worldZ);
        int index = Chunk.index(x, y, z);
        BlockType type = BlockType.fromId(blocks[index]);
        if (type.isOpaque()) return tail;
        int incoming = outside - type.getLightCost();
        if (incoming > light[index]) {
            light[index] = (byte) incoming;
            tail = push(tail, index);
        }
        return tail;
    }

    private int tryLight(byte[] blocks, byte[] light, int tail, int x, int y, int z, int level) {
        if (x < 0 || x > 15 || z < 0 || z > 15 || y < 0 || y >= Config.CHUNK_SIZE_Y) return tail;
        int index = Chunk.index(x, y, z);
        BlockType type = BlockType.fromId(blocks[index]);
        if (type.isOpaque()) return tail;
        int next = level - type.getLightCost();
        if (next > light[index]) {
            light[index] = (byte) next;
            tail = push(tail, index);
        }
        return tail;
    }

    private int push(int tail, int index) {
        if (tail >= queue.length) queue = Arrays.copyOf(queue, queue.length * 2);
        queue[tail] = index;
        return tail + 1;
    }

    // ---------- 메쉬·그리기 ----------
    private void rebuildMesh(int chunkX, int chunkZ) {
        long key = key(chunkX, chunkZ);
        Chunk chunk = chunks.get(key);
        ChunkMesher oldMesher = meshers.remove(key);
        if (oldMesher != null) {
            oldMesher.cleanup();
        }
        if (chunk != null) {
            meshers.put(key, new ChunkMesher(chunk, this));
        }
    }

    /** [NEW] HUD 아이콘도 같은 아틀라스를 쓴다 */
    public TextureAtlas getTextureAtlas() {
        return textureAtlas;
    }

    public int getChunkCount() {
        return chunks.size();
    }

    /** 꽉 찬 블록·잎·유리·횃불 (한 번에) */
    public void renderOpaque(Shader shader) {
        textureAtlas.bind();
        shader.setInt("atlas", 0);
        for (ChunkMesher mesher : meshers.values()) {
            mesher.renderOpaque();
        }
    }

    /** 물 (반투명, 불투명 다음에) */
    public void renderTranslucent(Shader shader) {
        textureAtlas.bind();
        shader.setInt("atlas", 0);
        for (ChunkMesher mesher : meshers.values()) {
            mesher.renderTranslucent();
        }
    }

    // ---------- 레이캐스트 ----------
    /** [NEW] 칸 경계를 정확히 따라가는 방식(DDA)으로 처음 만나는 단단한 블록과 그 앞 칸 */
    public RaycastHit raycast(Vector3f origin, Vector3f direction, float maxDistance) {
        Vector3f ray = new Vector3f(direction).normalize();
        int x = (int) Math.floor(origin.x), y = (int) Math.floor(origin.y), z = (int) Math.floor(origin.z);
        int stepX = ray.x > 0 ? 1 : -1, stepY = ray.y > 0 ? 1 : -1, stepZ = ray.z > 0 ? 1 : -1;
        float deltaX = ray.x == 0 ? Float.MAX_VALUE : Math.abs(1 / ray.x);
        float deltaY = ray.y == 0 ? Float.MAX_VALUE : Math.abs(1 / ray.y);
        float deltaZ = ray.z == 0 ? Float.MAX_VALUE : Math.abs(1 / ray.z);
        float maxX = ray.x == 0 ? Float.MAX_VALUE : (stepX > 0 ? (x + 1 - origin.x) : (origin.x - x)) * deltaX;
        float maxY = ray.y == 0 ? Float.MAX_VALUE : (stepY > 0 ? (y + 1 - origin.y) : (origin.y - y)) * deltaY;
        float maxZ = ray.z == 0 ? Float.MAX_VALUE : (stepZ > 0 ? (z + 1 - origin.z) : (origin.z - z)) * deltaZ;
        int previousX = x, previousY = y, previousZ = z;
        float distance = 0;
        while (distance <= maxDistance) {
            BlockType type = getBlock(x, y, z);
            if (type != BlockType.AIR && type != BlockType.WATER && type != BlockType.LAVA) {  // 액체는 지나침
                return new RaycastHit(x, y, z, previousX, previousY, previousZ, type, distance);
            }
            previousX = x;
            previousY = y;
            previousZ = z;
            if (maxX < maxY && maxX < maxZ) {
                x += stepX;
                distance = maxX;
                maxX += deltaX;
            } else if (maxY < maxZ) {
                y += stepY;
                distance = maxY;
                maxY += deltaY;
            } else {
                z += stepZ;
                distance = maxZ;
                maxZ += deltaZ;
            }
        }
        return null;
    }

    // ---------- 저장 ----------
    private void applyChangedBlocks(Chunk chunk) {
        int startX = chunk.getChunkX() * 16;
        int startZ = chunk.getChunkZ() * 16;
        for (Map.Entry<Long, BlockType> entry : changedBlocks.entrySet()) {
            long k = entry.getKey();
            int x = (int) (k >> 38), y = (int) ((k >> 26) & 0xFFF), z = (int) (k << 38 >> 38);
            if (x >= startX && x < startX + 16 && z >= startZ && z < startZ + 16) {
                chunk.setBlock(x - startX, y, z - startZ, entry.getValue());
            }
        }
    }

    private void loadChangedBlocks() {
        if (saveDirectory == null) return;
        Path file = saveDirectory.resolve("changed-blocks.dat");
        if (!Files.exists(file)) {
            return;
        }
        try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
            int count = input.readInt();
            for (int i = 0; i < count; i++) {
                int x = input.readInt();
                int y = input.readInt();
                int z = input.readInt();
                byte id = input.readByte();
                changedBlocks.put(blockKey(x, y, z), BlockType.fromId(id));
            }
        } catch (IOException exception) {
            System.err.println("월드 저장 데이터를 읽지 못해 새 월드를 사용합니다: " + exception.getMessage());
        }
    }

    private void saveChangedBlocks() {
        if (saveDirectory == null) return;
        try {
            Files.createDirectories(saveDirectory);
            Path file = saveDirectory.resolve("changed-blocks.dat");
            try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(file))) {
                output.writeInt(changedBlocks.size());
                for (Map.Entry<Long, BlockType> entry : changedBlocks.entrySet()) {
                    long k = entry.getKey();
                    output.writeInt((int) (k >> 38));
                    output.writeInt((int) ((k >> 26) & 0xFFF));
                    output.writeInt((int) (k << 38 >> 38));
                    output.writeByte(entry.getValue().getId());
                }
            }
        } catch (IOException exception) {
            System.err.println("월드 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    private void loadTime() {
        if (saveDirectory == null) return;
        Path file = saveDirectory.resolve("time.dat");
        if (!Files.exists(file)) return;
        try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
            timeTicks = input.readLong();
        } catch (IOException exception) {
            System.err.println("시간 저장 데이터를 읽지 못했습니다: " + exception.getMessage());
        }
    }

    public void saveTime() {
        if (saveDirectory == null) return;
        try {
            Files.createDirectories(saveDirectory);
            try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(saveDirectory.resolve("time.dat")))) {
                output.writeLong(timeTicks);
            }
        } catch (IOException exception) {
            System.err.println("시간 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    private static long key(int chunkX, int chunkZ) {
        return ((long) chunkX << 32) ^ (chunkZ & 0xFFFFFFFFL);
    }

    /** 블록 좌표 하나를 long 하나로 (x 26비트·y 12비트·z 26비트, 부호 유지) */
    private static long blockKey(int x, int y, int z) {
        return ((long) x << 38) | ((long) (y & 0xFFF) << 26) | (z & 0x3FFFFFFL);
    }

    public void cleanup() {
        for (ChunkMesher mesher : meshers.values()) {
            mesher.cleanup();
        }
    }

    public record RaycastHit(
        int blockX,
        int blockY,
        int blockZ,
        int previousX,
        int previousY,
        int previousZ,
        BlockType blockType,
        float distance
    ) {}
}
