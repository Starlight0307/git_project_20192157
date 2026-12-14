package com.voxelcraft.world;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** [NEW] saves/ 아래 월드 폴더 목록 · 새 월드 만들기 · 지우기. 월드 정보는 각 폴더의 level.dat */
public final class WorldStorage {
    private WorldStorage() {}

    public static final Path ROOT = chooseRoot();

    /**
     * [NEW] 저장 폴더: 프로젝트 폴더에서 실행하면(개발 중) ./saves 를 그대로,
     * 설치한 앱이면 쓰기 가능한 사용자 폴더 (맥: ~/Library/Application Support/VoxelCraft, 윈도우: %APPDATA%\VoxelCraft).
     */
    private static Path chooseRoot() {
        Path local = Path.of("saves");
        if (Files.isDirectory(local) || Files.exists(Path.of("build.gradle"))) return local;
        String os = System.getProperty("os.name", "").toLowerCase();
        Path home = Path.of(System.getProperty("user.home"));
        if (os.contains("win")) {
            String appData = System.getenv("APPDATA");
            return (appData != null ? Path.of(appData) : home).resolve("VoxelCraft").resolve("saves");
        }
        if (os.contains("mac")) return home.resolve("Library/Application Support/VoxelCraft/saves");
        return home.resolve(".voxelcraft/saves");
    }

    public record WorldInfo(String name, Path folder, long seed, long lastPlayed) {}

    public static List<WorldInfo> list() {
        List<WorldInfo> worlds = new ArrayList<>();
        if (!Files.isDirectory(ROOT)) return worlds;
        try (Stream<Path> folders = Files.list(ROOT)) {
            for (Path folder : folders.toList()) {
                Path level = folder.resolve("level.dat");
                if (!Files.exists(level)) continue;
                try (DataInputStream input = new DataInputStream(Files.newInputStream(level))) {
                    worlds.add(new WorldInfo(input.readUTF(), folder, input.readLong(), input.readLong()));
                } catch (IOException exception) {
                    System.err.println("월드 정보를 읽지 못했습니다: " + folder + " " + exception.getMessage());
                }
            }
        } catch (IOException exception) {
            System.err.println("월드 목록을 읽지 못했습니다: " + exception.getMessage());
        }
        worlds.sort(Comparator.comparingLong(WorldInfo::lastPlayed).reversed());
        return worlds;
    }

    /** 이름으로 새 월드 폴더를 만든다 (폴더 이름이 겹치면 뒤에 숫자). 씨앗 글자가 비면 무작위, 숫자가 아니면 글자로 만든 숫자 */
    public static WorldInfo create(String name, String seedText) throws IOException {
        String clean = name.isBlank() ? "새 월드" : name.strip();
        long seed;
        if (seedText == null || seedText.isBlank()) seed = new java.util.Random().nextLong();
        else {
            try {
                seed = Long.parseLong(seedText.strip());
            } catch (NumberFormatException exception) {
                seed = seedText.strip().hashCode();
            }
        }
        String base = clean.replaceAll("[^0-9A-Za-z가-힣_ -]", "_");
        Path folder = ROOT.resolve(base);
        for (int i = 2; Files.exists(folder); i++) folder = ROOT.resolve(base + " (" + i + ")");
        Files.createDirectories(folder);
        WorldInfo info = new WorldInfo(clean, folder, seed, System.currentTimeMillis());
        writeInfo(info);
        return info;
    }

    public static void touch(WorldInfo info) {
        try {
            writeInfo(new WorldInfo(info.name(), info.folder(), info.seed(), System.currentTimeMillis()));
        } catch (IOException exception) {
            System.err.println("월드 정보 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    private static void writeInfo(WorldInfo info) throws IOException {
        try (DataOutputStream output = new DataOutputStream(Files.newOutputStream(info.folder().resolve("level.dat")))) {
            output.writeUTF(info.name());
            output.writeLong(info.seed());
            output.writeLong(info.lastPlayed());
        }
    }

    /** 월드 폴더를 통째로 지운다 (화면에서 한 번 더 확인한 뒤에만 부름) */
    public static void delete(WorldInfo info) throws IOException {
        try (Stream<Path> walk = Files.walk(info.folder())) {
            for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
        }
    }

    /** [NEW] 예전 버전의 saves/world 폴더에 level.dat 이 없으면 "예전 월드"로 목록에 보이게 */
    public static void adoptLegacyWorld() {
        Path legacy = ROOT.resolve("world");
        if (Files.isDirectory(legacy) && !Files.exists(legacy.resolve("level.dat"))) {
            try {
                writeInfo(new WorldInfo("예전 월드", legacy, 20192157L, System.currentTimeMillis() - 1000));
            } catch (IOException exception) {
                System.err.println("예전 월드를 목록에 넣지 못했습니다: " + exception.getMessage());
            }
        }
    }
}
