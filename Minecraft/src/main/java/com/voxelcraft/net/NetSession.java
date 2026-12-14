package com.voxelcraft.net;

import com.voxelcraft.item.ItemStack;
import com.voxelcraft.item.ItemType;
import com.voxelcraft.world.BlockType;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

/**
 * [NEW] LAN 멀티플레이 연결. 호스트(서버)는 자기 월드를 열고, 손님(클라이언트)은 IP 로 접속한다.
 * 받는 일은 연결마다 스레드가 하고, 받은 메시지는 대기열에 넣었다가 게임 루프(main 스레드)가 poll() 로 처리한다.
 * 보내는 일은 main 스레드에서만 한다. 호스트가 모든 메시지의 중심: 손님끼리는 호스트를 거쳐 전달.
 *
 * 메시지(첫 바이트 = 종류): HELLO 이름 / WELCOME 내번호·시드·시간·바뀐블록 / PLAYER_INFO / PLAYER_LEFT /
 * POSE 위치·방향 / BLOCK 좌표·블록 / TIME / MOBS 몹 목록 / ATTACK 몹 때림 / HURT 플레이어가 맞음 / GIVE 아이템 받음
 */
public final class NetSession {
    public static final int PORT = 25570;
    private static final int HELLO = 1, WELCOME = 2, PLAYER_INFO = 3, PLAYER_LEFT = 4, POSE = 5, BLOCK = 6,
        TIME = 7, MOBS = 8, ATTACK = 9, HURT = 10, GIVE = 11,
        CONTAINER_REQUEST = 12, CONTAINER_DATA = 13, CONTAINER_WRITE = 14, SLEEP = 15;  // [NEW] 화로·상자 공유, 손님 잠
    private static final int PROTOCOL_VERSION = 6;

    /** 게임(Main)이 받는 일들. 모두 main 스레드에서 불림 */
    public interface Handler {
        WorldSnapshot snapshot();                                   // 호스트: 새 손님에게 줄 월드 정보
        void onBlock(int senderId, int x, int y, int z, BlockType type, byte facing);  // senderId: 손님 번호 (손님 쪽에서는 0)
        void onContainerRequest(int playerId, int x, int y, int z);                    // 호스트: 손님이 열어 봄
        void onContainerData(int x, int y, int z, ItemStack[] stacks, float[] furnace);  // 손님: 호스트가 보낸 내용
        void onContainerWrite(int x, int y, int z, ItemStack[] stacks);                 // 호스트: 손님이 바꾼 내용
        void onSleepRequest(int playerId);                                              // 호스트: 손님이 침대에 누움
        void onTime(long ticks, boolean raining);
        void onMobs(List<MobState> mobs, List<float[]> thorns);     // 손님 (thorns: 날아가는 가시 x,y,z,vx,vy,vz)
        void onAttack(int attackerId, int mobId, int damage, float dirX, float dirZ);  // 호스트
        void onGive(byte itemId, int count, float x, float y, float z);  // 손님: 내가 잡은 몹의 아이템 (그 자리에 떨어짐)
        void onHurt(int amount, float dirX, float dirZ);            // 손님
        void onDisconnected(String reason);                         // 손님: 호스트와 끊김
    }

    public record WorldSnapshot(long seed, long timeTicks, Map<Long, BlockType> changes, Map<Long, Byte> facings) {}
    public record Welcome(int myId, long seed, long timeTicks, Map<Long, BlockType> changes, Map<Long, Byte> facings) {}
    public record MobState(int id, int kind, float x, float y, float z, float yaw, boolean hurt, float death) {}

    private final boolean host;
    private final ConcurrentLinkedQueue<Consumer<Handler>> inbox = new ConcurrentLinkedQueue<>();
    private final Map<Integer, RemotePlayer> players = new ConcurrentHashMap<>();
    private final List<Connection> connections = Collections.synchronizedList(new ArrayList<>());
    private ServerSocket serverSocket;
    private Connection toHost;
    private int myId;
    private String myName;
    private volatile boolean closed;

    private final class Connection {
        final Socket socket;
        final DataInputStream in;
        final DataOutputStream out;
        int id = -1;

        Connection(Socket socket) throws IOException {
            this.socket = socket;
            socket.setTcpNoDelay(true);
            in = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
            out = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        }

        /** 한 메시지를 쓰고 바로 보냄. 실패하면 연결을 닫음 */
        synchronized void send(IoWriter writer) {
            try {
                writer.write(out);
                out.flush();
            } catch (IOException exception) {
                closeQuietly();
            }
        }

        void closeQuietly() {
            try {
                socket.close();
            } catch (IOException ignored) {
                // 이미 닫힘
            }
        }
    }

    private interface IoWriter {
        void write(DataOutputStream out) throws IOException;
    }

    private NetSession(boolean host) {
        this.host = host;
    }

    public boolean isHost() { return host; }
    public int getMyId() { return myId; }
    public Map<Integer, RemotePlayer> getPlayers() { return players; }

    // ---------- 호스트 ----------
    /** 호스트로 열기. 실패하면 IOException (포트가 쓰이는 중 등) */
    public static NetSession openHost(String name) throws IOException {
        NetSession session = new NetSession(true);
        session.myId = 0;
        session.myName = name;
        session.serverSocket = new ServerSocket(PORT);
        Thread accept = new Thread(session::acceptLoop, "lan-accept");
        accept.setDaemon(true);
        accept.start();
        return session;
    }

    private void acceptLoop() {
        int nextId = 1;
        while (!closed) {
            try {
                Connection connection = new Connection(serverSocket.accept());
                connection.id = nextId++;
                Thread reader = new Thread(() -> hostRead(connection), "lan-client-" + connection.id);
                reader.setDaemon(true);
                reader.start();
            } catch (IOException exception) {
                if (!closed) System.err.println("접속 받기 실패: " + exception.getMessage());
            }
        }
    }

    private void hostRead(Connection c) {
        try {
            if (c.in.readUnsignedByte() != HELLO || c.in.readInt() != PROTOCOL_VERSION) throw new IOException("다른 버전");
            String name = c.in.readUTF();
            inbox.add(handler -> welcome(c, name, handler.snapshot()));
            while (!closed) {
                int type = c.in.readUnsignedByte();
                switch (type) {
                    case POSE -> {
                        c.in.readInt();  // 손님이 적은 번호는 무시하고 연결 번호(c.id)를 씀
                        float x = c.in.readFloat(), y = c.in.readFloat(), z = c.in.readFloat(), yaw = c.in.readFloat(), pitch = c.in.readFloat();
                        inbox.add(handler -> {
                            RemotePlayer p = players.get(c.id);
                            if (p != null) p.setTarget(x, y, z, yaw, pitch);
                            broadcastExcept(c, out -> writePose(out, c.id, x, y, z, yaw, pitch));
                        });
                    }
                    case BLOCK -> {
                        int x = c.in.readInt(), y = c.in.readInt(), z = c.in.readInt();
                        BlockType block = BlockType.fromId(c.in.readByte());
                        byte facing = c.in.readByte();
                        inbox.add(handler -> {
                            handler.onBlock(c.id, x, y, z, block, facing);
                            broadcastExcept(c, out -> writeBlock(out, x, y, z, block, facing));
                        });
                    }
                    case CONTAINER_REQUEST -> {
                        int x = c.in.readInt(), y = c.in.readInt(), z = c.in.readInt();
                        inbox.add(handler -> handler.onContainerRequest(c.id, x, y, z));
                    }
                    case CONTAINER_WRITE -> {
                        int x = c.in.readInt(), y = c.in.readInt(), z = c.in.readInt();
                        ItemStack[] stacks = readStacks(c.in);
                        inbox.add(handler -> handler.onContainerWrite(x, y, z, stacks));
                    }
                    case SLEEP -> inbox.add(handler -> handler.onSleepRequest(c.id));
                    case ATTACK -> {
                        int mobId = c.in.readInt(), damage = c.in.readInt();
                        float dx = c.in.readFloat(), dz = c.in.readFloat();
                        inbox.add(handler -> handler.onAttack(c.id, mobId, damage, dx, dz));
                    }
                    default -> throw new IOException("모르는 메시지 " + type);
                }
            }
        } catch (IOException exception) {
            System.err.println("[net] 손님 " + c.id + " 나감: " + exception);
        }
        c.closeQuietly();
        inbox.add(handler -> {
            connections.remove(c);
            players.remove(c.id);
            broadcastExcept(null, out -> {
                out.writeByte(PLAYER_LEFT);
                out.writeInt(c.id);
            });
        });
    }

    /** main 스레드: 새 손님에게 월드 정보와 지금 있는 사람들을 보내고, 다른 사람들에게 새 손님을 알림 */
    private void welcome(Connection c, String name, WorldSnapshot world) {
        Map<Long, BlockType> changes = new HashMap<>(world.changes());
        c.send(out -> {
            out.writeByte(WELCOME);
            out.writeInt(c.id);
            out.writeLong(world.seed());
            out.writeLong(world.timeTicks());
            out.writeInt(changes.size());
            for (Map.Entry<Long, BlockType> entry : changes.entrySet()) {
                out.writeLong(entry.getKey());
                out.writeByte(entry.getValue().getId());
            }
            out.writeInt(world.facings().size());  // [NEW] 화로·상자·문 방향
            for (Map.Entry<Long, Byte> entry : world.facings().entrySet()) {
                out.writeLong(entry.getKey());
                out.writeByte(entry.getValue());
            }
            writeInfo(out, myId, myName);
            for (RemotePlayer p : players.values()) writeInfo(out, p.id, p.name);
        });
        broadcastExcept(null, out -> writeInfo(out, c.id, name));
        players.put(c.id, new RemotePlayer(c.id, name));
        connections.add(c);
    }

    private void broadcastExcept(Connection skip, IoWriter writer) {
        List<Connection> copy;
        synchronized (connections) {
            copy = new ArrayList<>(connections);
        }
        for (Connection c : copy) if (c != skip) c.send(writer);
    }

    /** 이 컴퓨터의 공유기 안 주소 (다른 사람이 입력할 IP) */
    public static String lanAddress() {
        try {
            for (NetworkInterface nic : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nic.isUp() || nic.isLoopback()) continue;
                for (InetAddress address : Collections.list(nic.getInetAddresses())) {
                    if (address instanceof Inet4Address && address.isSiteLocalAddress()) return address.getHostAddress();
                }
            }
        } catch (IOException exception) {
            // 아래 기본값
        }
        return "localhost";
    }

    // ---------- 손님 ----------
    /** 호스트에 접속해서 WELCOME 까지 받는다 (최대 몇 초 기다림) */
    public static Welcome join(String address, String name, NetSession[] out) throws IOException {
        String host = address;
        int port = PORT;
        int colon = address.lastIndexOf(':');
        if (colon > 0 && address.indexOf(':') == colon) {
            host = address.substring(0, colon);
            port = Integer.parseInt(address.substring(colon + 1));
        }
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 5000);
        socket.setSoTimeout(15000);
        NetSession session = new NetSession(false);
        Connection c = session.new Connection(socket);
        session.toHost = c;
        session.myName = name;
        c.send(o -> {
            o.writeByte(HELLO);
            o.writeInt(PROTOCOL_VERSION);
            o.writeUTF(name);
        });
        if (c.in.readUnsignedByte() != WELCOME) throw new IOException("호스트가 이상한 답을 보냄");
        int myId = c.in.readInt();
        long seed = c.in.readLong(), time = c.in.readLong();
        int count = c.in.readInt();
        Map<Long, BlockType> changes = new HashMap<>();
        for (int i = 0; i < count; i++) changes.put(c.in.readLong(), BlockType.fromId(c.in.readByte()));
        Map<Long, Byte> facings = new HashMap<>();
        int facingCount = c.in.readInt();
        for (int i = 0; i < facingCount; i++) facings.put(c.in.readLong(), c.in.readByte());
        socket.setSoTimeout(0);
        session.myId = myId;
        Thread reader = new Thread(session::clientRead, "lan-host");
        reader.setDaemon(true);
        reader.start();
        out[0] = session;
        return new Welcome(myId, seed, time, changes, facings);
    }

    private void clientRead() {
        DataInputStream in = toHost.in;
        try {
            while (!closed) {
                int type = in.readUnsignedByte();
                switch (type) {
                    case PLAYER_INFO -> {
                        int id = in.readInt();
                        String name = in.readUTF();
                        if (id != myId) players.put(id, new RemotePlayer(id, name));
                    }
                    case PLAYER_LEFT -> players.remove(in.readInt());
                    case POSE -> {
                        int id = in.readInt();
                        float x = in.readFloat(), y = in.readFloat(), z = in.readFloat(), yaw = in.readFloat(), pitch = in.readFloat();
                        RemotePlayer p = players.get(id);
                        if (p != null) p.setTarget(x, y, z, yaw, pitch);
                    }
                    case BLOCK -> {
                        int x = in.readInt(), y = in.readInt(), z = in.readInt();
                        BlockType block = BlockType.fromId(in.readByte());
                        byte facing = in.readByte();
                        inbox.add(handler -> handler.onBlock(0, x, y, z, block, facing));
                    }
                    case CONTAINER_DATA -> {
                        int x = in.readInt(), y = in.readInt(), z = in.readInt();
                        ItemStack[] stacks = readStacks(in);
                        float[] furnace = {in.readFloat(), in.readFloat(), in.readFloat()};
                        inbox.add(handler -> handler.onContainerData(x, y, z, stacks, furnace));
                    }
                    case TIME -> {
                        long ticks = in.readLong();
                        boolean raining = in.readBoolean();
                        inbox.add(handler -> handler.onTime(ticks, raining));
                    }
                    case MOBS -> {
                        int count = in.readInt();
                        List<MobState> mobs = new ArrayList<>(count);
                        for (int i = 0; i < count; i++) {
                            mobs.add(new MobState(in.readInt(), in.readUnsignedByte(), in.readFloat(), in.readFloat(), in.readFloat(),
                                in.readFloat(), in.readBoolean(), in.readFloat()));
                        }
                        int thornCount = in.readInt();
                        List<float[]> thorns = new ArrayList<>(thornCount);
                        for (int i = 0; i < thornCount; i++) {
                            float[] t = new float[6];
                            for (int k = 0; k < 6; k++) t[k] = in.readFloat();
                            thorns.add(t);
                        }
                        inbox.add(handler -> handler.onMobs(mobs, thorns));
                    }
                    case HURT -> {
                        int amount = in.readInt();
                        float dx = in.readFloat(), dz = in.readFloat();
                        inbox.add(handler -> handler.onHurt(amount, dx, dz));
                    }
                    case GIVE -> {
                        byte itemId = in.readByte();
                        int count = in.readInt();
                        float x = in.readFloat(), y = in.readFloat(), z = in.readFloat();
                        inbox.add(handler -> handler.onGive(itemId, count, x, y, z));
                    }
                    default -> throw new IOException("모르는 메시지 " + type);
                }
            }
        } catch (IOException exception) {
            System.err.println("[net] 호스트 연결 끊김: " + exception);
            if (!closed) inbox.add(handler -> handler.onDisconnected("호스트와 연결이 끊어졌어요."));
        }
    }

    // ---------- 보내기 (main 스레드) ----------
    public void sendPose(float x, float y, float z, float yaw, float pitch) {
        if (host) broadcastExcept(null, out -> writePose(out, myId, x, y, z, yaw, pitch));
        else toHost.send(out -> writePose(out, myId, x, y, z, yaw, pitch));
    }

    public void sendBlock(int x, int y, int z, BlockType block, byte facing) {
        if (host) broadcastExcept(null, out -> writeBlock(out, x, y, z, block, facing));
        else toHost.send(out -> writeBlock(out, x, y, z, block, facing));
    }

    // ---------- [NEW] 화로·상자 공유, 잠 ----------
    public void sendContainerRequest(int x, int y, int z) {
        toHost.send(out -> {
            out.writeByte(CONTAINER_REQUEST);
            out.writeInt(x);
            out.writeInt(y);
            out.writeInt(z);
        });
    }

    public void sendContainerWrite(int x, int y, int z, ItemStack[] stacks) {
        toHost.send(out -> {
            out.writeByte(CONTAINER_WRITE);
            out.writeInt(x);
            out.writeInt(y);
            out.writeInt(z);
            writeStacks(out, stacks);
        });
    }

    /** 호스트 → 한 손님: 상자·화로 내용 (furnace = 남은 불, 불 전체, 굽는 중 초) */
    public void sendContainerData(int playerId, int x, int y, int z, ItemStack[] stacks, float[] furnace) {
        sendTo(playerId, out -> {
            out.writeByte(CONTAINER_DATA);
            out.writeInt(x);
            out.writeInt(y);
            out.writeInt(z);
            writeStacks(out, stacks);
            for (float f : furnace) out.writeFloat(f);
        });
    }

    public void sendSleep() {
        toHost.send(out -> out.writeByte(SLEEP));
    }

    private static void writeStacks(DataOutputStream out, ItemStack[] stacks) throws IOException {
        out.writeByte(stacks.length);
        for (ItemStack s : stacks) {
            out.writeByte(s == null ? 0 : s.getType().getId());
            out.writeByte(s == null ? 0 : s.getCount());
        }
    }

    private static ItemStack[] readStacks(DataInputStream in) throws IOException {
        ItemStack[] stacks = new ItemStack[in.readUnsignedByte()];
        for (int i = 0; i < stacks.length; i++) {
            ItemType type = ItemType.fromId(in.readByte());
            int count = in.readUnsignedByte();
            stacks[i] = type == null || count == 0 ? null : new ItemStack(type, count);
        }
        return stacks;
    }

    public void sendTime(long ticks, boolean raining) {
        broadcastExcept(null, out -> {
            out.writeByte(TIME);
            out.writeLong(ticks);
            out.writeBoolean(raining);
        });
    }

    public void sendMobs(List<MobState> mobs, List<float[]> thorns) {
        broadcastExcept(null, out -> {
            out.writeByte(MOBS);
            out.writeInt(mobs.size());
            for (MobState m : mobs) {
                out.writeInt(m.id());
                out.writeByte(m.kind());
                out.writeFloat(m.x());
                out.writeFloat(m.y());
                out.writeFloat(m.z());
                out.writeFloat(m.yaw());
                out.writeBoolean(m.hurt());
                out.writeFloat(m.death());
            }
            out.writeInt(thorns.size());  // [NEW] 가시쏘개 가시
            for (float[] t : thorns) for (float v : t) out.writeFloat(v);
        });
    }

    public void sendAttack(int mobId, int damage, float dirX, float dirZ) {
        toHost.send(out -> {
            out.writeByte(ATTACK);
            out.writeInt(mobId);
            out.writeInt(damage);
            out.writeFloat(dirX);
            out.writeFloat(dirZ);
        });
    }

    /** 호스트: 손님 playerId 가 맞았다고 알림 */
    public void sendHurt(int playerId, int amount, float dirX, float dirZ) {
        sendTo(playerId, out -> {
            out.writeByte(HURT);
            out.writeInt(amount);
            out.writeFloat(dirX);
            out.writeFloat(dirZ);
        });
    }

    /** [NEW] 호스트: 손님 playerId 에게 아이템을 줌 (그 손님이 잡은 몹의 아이템) */
    public void sendGive(int playerId, byte itemId, int count, float x, float y, float z) {
        sendTo(playerId, out -> {
            out.writeByte(GIVE);
            out.writeByte(itemId);
            out.writeInt(count);
            out.writeFloat(x);
            out.writeFloat(y);
            out.writeFloat(z);
        });
    }

    private void sendTo(int playerId, IoWriter writer) {
        List<Connection> copy;
        synchronized (connections) {
            copy = new ArrayList<>(connections);
        }
        for (Connection c : copy) {
            if (c.id == playerId) c.send(writer);
        }
    }

    private static void writePose(DataOutputStream out, int id, float x, float y, float z, float yaw, float pitch) throws IOException {
        out.writeByte(POSE);
        out.writeInt(id);
        out.writeFloat(x);
        out.writeFloat(y);
        out.writeFloat(z);
        out.writeFloat(yaw);
        out.writeFloat(pitch);
    }

    private static void writeBlock(DataOutputStream out, int x, int y, int z, BlockType block, byte facing) throws IOException {
        out.writeByte(BLOCK);
        out.writeInt(x);
        out.writeInt(y);
        out.writeInt(z);
        out.writeByte(block.getId());
        out.writeByte(facing);  // 화로·상자·문 방향 (그 밖에는 0)
    }

    private static void writeInfo(DataOutputStream out, int id, String name) throws IOException {
        out.writeByte(PLAYER_INFO);
        out.writeInt(id);
        out.writeUTF(name);
    }

    /** 받은 메시지를 main 스레드에서 처리 */
    public void poll(Handler handler) {
        Consumer<Handler> message;
        while ((message = inbox.poll()) != null) message.accept(handler);
    }

    public void close() {
        closed = true;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (IOException ignored) {
            // 닫는 중
        }
        if (toHost != null) toHost.closeQuietly();
        synchronized (connections) {
            for (Connection c : connections) c.closeQuietly();
            connections.clear();
        }
        players.clear();
    }
}
