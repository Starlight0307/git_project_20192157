package com.voxelcraft;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/** [NEW] 플레이어가 바꿀 수 있는 설정. saves/settings.properties 에 저장한다. */
public final class Settings {
    private Settings() {}

    private static final Path FILE = com.voxelcraft.world.WorldStorage.ROOT.resolve("settings.properties");  // [NEW] 월드와 같은 저장 폴더

    public static int renderDistance = 5;          // 청크 수 (3~10)
    public static float fov = 70f;                 // 시야각 (50~110)
    public static float sensitivity = 0.10f;       // 마우스 감도 (0.03~0.3)
    public static boolean shadows = true;          // 실시간 그림자
    public static float volume = 0.8f;             // 소리 크기 (0~1)
    public static String playerName = "플레이어";  // 멀티플레이 이름표

    public static void load() {
        if (!Files.exists(FILE)) return;
        Properties p = new Properties();
        try (Reader reader = Files.newBufferedReader(FILE)) {
            p.load(reader);
            renderDistance = clamp(Integer.parseInt(p.getProperty("renderDistance", "5")), 3, 10);
            fov = clamp(Float.parseFloat(p.getProperty("fov", "70")), 50, 110);
            sensitivity = clamp(Float.parseFloat(p.getProperty("sensitivity", "0.1")), 0.03f, 0.3f);
            shadows = Boolean.parseBoolean(p.getProperty("shadows", "true"));
            volume = clamp(Float.parseFloat(p.getProperty("volume", "0.8")), 0, 1);
            playerName = p.getProperty("playerName", playerName);
        } catch (IOException | NumberFormatException exception) {
            System.err.println("설정을 읽지 못해 기본값을 씁니다: " + exception.getMessage());
        }
    }

    public static void save() {
        Properties p = new Properties();
        p.setProperty("renderDistance", Integer.toString(renderDistance));
        p.setProperty("fov", Float.toString(fov));
        p.setProperty("sensitivity", Float.toString(sensitivity));
        p.setProperty("shadows", Boolean.toString(shadows));
        p.setProperty("volume", Float.toString(volume));
        p.setProperty("playerName", playerName);
        try {
            Files.createDirectories(FILE.getParent());
            try (Writer writer = Files.newBufferedWriter(FILE)) {
                p.store(writer, "VoxelCraft settings");
            }
        } catch (IOException exception) {
            System.err.println("설정 저장에 실패했습니다: " + exception.getMessage());
        }
    }

    private static int clamp(int v, int min, int max) { return Math.max(min, Math.min(max, v)); }
    private static float clamp(float v, float min, float max) { return Math.max(min, Math.min(max, v)); }
}
