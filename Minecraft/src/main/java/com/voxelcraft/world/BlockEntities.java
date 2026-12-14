package com.voxelcraft.world;

import com.voxelcraft.item.ItemStack;
import com.voxelcraft.item.ItemType;
import com.voxelcraft.item.Smelting;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * [NEW] 물건을 담는 블록(화로·상자)의 내용과 앞면 방향. 블록 좌표 키로 찾는다.
 * 화로는 매 틱 연료를 태우며 굽고, 불이 붙고 꺼질 때 블록을 FURNACE ↔ FURNACE_LIT 로 바꿔 빛이 나게 한다.
 */
public final class BlockEntities {
    public static final int CHEST_SIZE = 27;

    public static final class Furnace {
        public ItemStack input, fuel, output;
        public float burnLeft, burnTotal, cookSeconds;
        public byte facing = 3;

        public boolean isBurning() { return burnLeft > 0; }
    }

    public static final class Chest {
        public final ItemStack[] slots = new ItemStack[CHEST_SIZE];
        public byte facing = 3;
    }

    private final Map<Long, Furnace> furnaces = new HashMap<>();
    private final Map<Long, Chest> chests = new HashMap<>();
    private final Map<Long, Byte> doorFacings = new HashMap<>();  // [NEW] 문 방향 (위·아래 칸 모두 적어 둠)
    private boolean remoteCopy;  // [NEW] 손님: 내용은 호스트 것을 잠깐 비춰 보는 것일 뿐 (굽지 않고, 부숴도 쏟지 않음)

    public void setRemoteCopy(boolean value) { remoteCopy = value; }

    /** [NEW] 모든 방향 (멀티 접속할 때 손님에게 보냄) */
    public Map<Long, Byte> allFacings() {
        Map<Long, Byte> all = new HashMap<>(doorFacings);
        furnaces.forEach((k, f) -> all.put(k, f.facing));
        chests.forEach((k, c) -> all.put(k, c.facing));
        return all;
    }

    /** [NEW] 받은 방향 넣기 (블록 종류는 바뀐 블록 목록에서) */
    public void applyFacings(Map<Long, Byte> facings, Map<Long, BlockType> blocks) {
        for (Map.Entry<Long, Byte> e : facings.entrySet()) {
            BlockType type = blocks.get(e.getKey());
            if (type == null) continue;
            int[] p = World.decodeBlockKey(e.getKey());
            setFacing(p[0], p[1], p[2], e.getValue(), type);
        }
    }

    public void setDoorFacing(int x, int y, int z, byte facing) {
        doorFacings.put(key(x, y, z), facing);
    }

    /** [NEW] 네트워크로 받은 방향 적용 (화로·상자·문 공통) */
    public void setFacing(int x, int y, int z, byte facing, BlockType type) {
        if (type == BlockType.FURNACE || type == BlockType.FURNACE_LIT) furnace(x, y, z).facing = facing;
        else if (type == BlockType.CHEST) chest(x, y, z).facing = facing;
        else if (type.isDoor() || type == BlockType.LADDER) setDoorFacing(x, y, z, facing);
    }

    public static long key(int x, int y, int z) {
        return ((long) x << 38) | ((long) (y & 0xFFF) << 26) | (z & 0x3FFFFFFL);
    }

    public Furnace furnace(int x, int y, int z) {
        return furnaces.computeIfAbsent(key(x, y, z), k -> new Furnace());
    }

    public Chest chest(int x, int y, int z) {
        return chests.computeIfAbsent(key(x, y, z), k -> new Chest());
    }

    /** 앞면 방향 (면 번호 2 북, 3 남, 4 서, 5 동). 없으면 남쪽 */
    public int facing(int x, int y, int z) {
        long k = key(x, y, z);
        Furnace f = furnaces.get(k);
        if (f != null) return f.facing;
        Chest c = chests.get(k);
        if (c != null) return c.facing;
        Byte d = doorFacings.get(k);
        return d != null ? d : 3;
    }

    /** 블록이 부서질 때: 내용물을 꺼내 돌려주고 지움 */
    public List<ItemStack> remove(int x, int y, int z) {
        List<ItemStack> contents = new ArrayList<>();
        long k = key(x, y, z);
        Furnace f = furnaces.remove(k);
        if (f != null) {
            for (ItemStack s : new ItemStack[] {f.input, f.fuel, f.output}) if (s != null) contents.add(s);
        }
        Chest c = chests.remove(k);
        if (c != null) for (ItemStack s : c.slots) if (s != null) contents.add(s);
        doorFacings.remove(k);
        return remoteCopy ? new ArrayList<>() : contents;
    }

    /** 화로 굽기 (고정 틱마다) */
    public void tick(World world, float dt) {
        if (remoteCopy) return;  // 손님은 호스트가 구운 결과를 받기만 함
        for (Map.Entry<Long, Furnace> entry : furnaces.entrySet()) {
            Furnace f = entry.getValue();
            ItemType result = f.input == null ? null : Smelting.resultOf(f.input.getType());
            boolean outputRoom = result != null && (f.output == null
                || (f.output.getType() == result && f.output.getCount() < result.getMaxStack()));
            boolean wasBurning = f.isBurning();
            // 구울 것이 있고 불이 꺼졌으면 연료 하나를 넣음
            if (!f.isBurning() && outputRoom && f.fuel != null && Smelting.fuelSeconds(f.fuel.getType()) > 0) {
                f.burnTotal = f.burnLeft = Smelting.fuelSeconds(f.fuel.getType());
                f.fuel.setCount(f.fuel.getCount() - 1);
                if (f.fuel.isEmpty()) f.fuel = null;
            }
            if (f.isBurning()) {
                f.burnLeft = Math.max(0, f.burnLeft - dt);
                if (outputRoom) {
                    f.cookSeconds += dt;
                    if (f.cookSeconds >= Smelting.COOK_SECONDS) {
                        f.cookSeconds = 0;
                        f.input.setCount(f.input.getCount() - 1);
                        if (f.input.isEmpty()) f.input = null;
                        if (f.output == null) f.output = new ItemStack(result, 1);
                        else f.output.setCount(f.output.getCount() + 1);
                    }
                } else {
                    f.cookSeconds = 0;
                }
            } else {
                f.cookSeconds = Math.max(0, f.cookSeconds - dt * 2);  // 불이 꺼지면 굽던 것이 식음
            }
            if (wasBurning != f.isBurning()) {
                long k = entry.getKey();
                int[] p = World.decodeBlockKey(k);
                BlockType now = world.getBlock(p[0], p[1], p[2]);
                if (now == BlockType.FURNACE || now == BlockType.FURNACE_LIT) {
                    world.setBlock(p[0], p[1], p[2], f.isBurning() ? BlockType.FURNACE_LIT : BlockType.FURNACE);
                }
            }
        }
    }

    // ---------- 저장 ----------
    public void save(Path file) {
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
            out.writeInt(furnaces.size());
            for (Map.Entry<Long, Furnace> e : furnaces.entrySet()) {
                Furnace f = e.getValue();
                out.writeLong(e.getKey());
                out.writeByte(f.facing);
                writeStack(out, f.input);
                writeStack(out, f.fuel);
                writeStack(out, f.output);
                out.writeFloat(f.burnLeft);
                out.writeFloat(f.burnTotal);
                out.writeFloat(f.cookSeconds);
            }
            out.writeInt(chests.size());
            for (Map.Entry<Long, Chest> e : chests.entrySet()) {
                out.writeLong(e.getKey());
                out.writeByte(e.getValue().facing);
                for (ItemStack s : e.getValue().slots) writeStack(out, s);
            }
            out.writeInt(doorFacings.size());  // [NEW] 뒤에 붙여 예전 파일도 읽힘
            for (Map.Entry<Long, Byte> e : doorFacings.entrySet()) {
                out.writeLong(e.getKey());
                out.writeByte(e.getValue());
            }
        } catch (IOException exception) {
            System.err.println("화로·상자 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    public void load(Path file) {
        if (!Files.exists(file)) return;
        try (DataInputStream in = new DataInputStream(Files.newInputStream(file))) {
            int count = in.readInt();
            for (int i = 0; i < count; i++) {
                Furnace f = new Furnace();
                long k = in.readLong();
                f.facing = in.readByte();
                f.input = readStack(in);
                f.fuel = readStack(in);
                f.output = readStack(in);
                f.burnLeft = in.readFloat();
                f.burnTotal = in.readFloat();
                f.cookSeconds = in.readFloat();
                furnaces.put(k, f);
            }
            count = in.readInt();
            for (int i = 0; i < count; i++) {
                Chest c = new Chest();
                long k = in.readLong();
                c.facing = in.readByte();
                for (int s = 0; s < CHEST_SIZE; s++) c.slots[s] = readStack(in);
                chests.put(k, c);
            }
            if (in.available() >= 4) {
                count = in.readInt();
                for (int i = 0; i < count; i++) doorFacings.put(in.readLong(), in.readByte());
            }
        } catch (IOException | RuntimeException exception) {
            System.err.println("화로·상자를 불러오지 못했습니다: " + exception.getMessage());
        }
    }

    private static void writeStack(DataOutputStream out, ItemStack s) throws IOException {
        out.writeByte(s == null ? 0 : s.getType().getId());
        out.writeByte(s == null ? 0 : s.getCount());
    }

    private static ItemStack readStack(DataInputStream in) throws IOException {
        ItemType type = ItemType.fromId(in.readByte());
        int count = in.readUnsignedByte();
        return type == null || count == 0 ? null : new ItemStack(type, count);
    }
}
