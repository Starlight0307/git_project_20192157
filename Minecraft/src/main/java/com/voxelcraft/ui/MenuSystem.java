package com.voxelcraft.ui;

import com.voxelcraft.Settings;
import com.voxelcraft.world.WorldStorage;
import com.voxelcraft.world.WorldStorage.WorldInfo;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

import static org.lwjgl.glfw.GLFW.*;

/** [NEW] 시작 화면 · 싱글플레이(월드 목록·새 월드·삭제) · 멀티플레이 · 설정 · 일시정지 메뉴. 동작은 Listener(Main)가 한다. */
public final class MenuSystem {
    public enum Page { NONE, TITLE, WORLDS, CREATE, DELETE, MULTIPLAYER, SETTINGS, PAUSE, MESSAGE }

    public interface Listener {
        void playWorld(WorldInfo world);
        void createWorld(String name, String seed);
        void deleteWorld(WorldInfo world);
        void joinServer(String address);
        String openToLan();          // 열린 주소 글자 (실패하면 이유)
        boolean isLanOpen();
        boolean isMultiplayerClient();
        void resume();
        void saveAndQuitToTitle();
        void quitGame();
        void settingsChanged();
    }

    private final Listener listener;
    private Page page = Page.TITLE;
    private Page settingsReturn = Page.TITLE;
    private List<WorldInfo> worlds = List.of();
    private int selectedWorld = -1;
    private float worldScroll;
    private String newWorldName = "새 월드";
    private String newWorldSeed = "";
    private String address = "localhost";
    private String message = "";
    private String lanMessage = "";
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy.MM.dd HH:mm");

    public MenuSystem(Listener listener) {
        this.listener = listener;
    }

    public Page getPage() { return page; }
    public boolean isOpen() { return page != Page.NONE; }

    public void show(Page next) {
        page = next;
        if (next == Page.WORLDS) {
            worlds = WorldStorage.list();
            selectedWorld = worlds.isEmpty() ? -1 : 0;
            worldScroll = 0;
        }
        if (next == Page.PAUSE) lanMessage = listener.isLanOpen() ? lanMessage : "";
    }

    public void showMessage(String text) {
        message = text;
        page = Page.MESSAGE;
    }

    public void close() {
        page = Page.NONE;
    }

    /** ESC: 한 단계 뒤로 */
    public void back(boolean inGame) {
        switch (page) {
            case WORLDS, MULTIPLAYER -> show(Page.TITLE);
            case CREATE, DELETE -> show(Page.WORLDS);
            case SETTINGS -> { Settings.save(); listener.settingsChanged(); show(settingsReturn); }
            case PAUSE -> listener.resume();
            case MESSAGE -> show(inGame ? Page.PAUSE : Page.TITLE);
            default -> { }
        }
    }

    public void scroll(double amount) {
        worldScroll = Math.max(0, worldScroll - (float) amount * 30);
    }

    /** 이번 프레임 메뉴를 그린다 (gui.begin~end 사이). inGame = 월드를 하는 중(일시정지) */
    public void draw(Gui gui, boolean inGame) {
        int w = gui.width(), h = gui.height();
        if (inGame || page != Page.TITLE) gui.hud().rect(0, 0, w, h, 0x05070B, inGame ? 0.55f : 0.35f);
        switch (page) {
            case TITLE -> title(gui, w, h);
            case WORLDS -> worldList(gui, w, h);
            case CREATE -> createWorld(gui, w, h);
            case DELETE -> deleteWorld(gui, w, h);
            case MULTIPLAYER -> multiplayer(gui, w, h);
            case SETTINGS -> settings(gui, w, h);
            case PAUSE -> pause(gui, w, h);
            case MESSAGE -> messagePage(gui, w, h, inGame);
            default -> { }
        }
    }

    // ---------- 페이지 ----------
    private void title(Gui gui, int w, int h) {
        // 로고: 굵은 글자 + 두꺼운 그림자 + 청록 밑줄
        float cx = w / 2f;
        gui.label("VOXELCRAFT", cx + 4, 120 + 5, 78, 0x061015, 0.9f, true);
        gui.label("VOXELCRAFT", cx, 120, 78, 0xEAF7F6, true);
        gui.hud().rect(cx - 210, 226, 420, 4, Gui.ACCENT, 0.9f);
        gui.label("블록으로 짓고, 캐고, 살아남기", cx, 240, 17, 0xBFE9E5, true);
        float bw = 400, bh = 44, x = cx - bw / 2, y = h * 0.47f;
        if (gui.button("싱글플레이", x, y, bw, bh, true)) show(Page.WORLDS);
        if (gui.button("멀티플레이", x, y + 56, bw, bh, true)) show(Page.MULTIPLAYER);
        if (gui.button("설정", x, y + 112, bw / 2 - 6, bh, true)) { settingsReturn = Page.TITLE; show(Page.SETTINGS); }
        if (gui.button("게임 종료", x + bw / 2 + 6, y + 112, bw / 2 - 6, bh, true)) listener.quitGame();
        gui.label("VoxelCraft 1.3", 14, h - 30, 13, 0xC0C8D4, 0.8f, false);
        gui.label("자체 제작 · 원작 에셋 사용 안 함", w - 14 - gui.textWidth("자체 제작 · 원작 에셋 사용 안 함", 13), h - 30, 13, 0xC0C8D4, 0.8f, false);
    }

    private void worldList(Gui gui, int w, int h) {
        float pw = Math.min(720, w - 80), ph = h - 120, px = (w - pw) / 2, py = 50;
        gui.panel(px, py, pw, ph);
        gui.label("싱글플레이 · 월드 선택", w / 2f, py + 18, 22, Gui.TEXT, true);
        float listTop = py + 64, listBottom = py + ph - 130, rowH = 66;
        if (worlds.isEmpty()) {
            gui.label("아직 월드가 없어요. '새 월드 만들기'를 눌러 보세요.", w / 2f, listTop + 40, 16, Gui.TEXT_DIM, true);
        }
        worldScroll = Math.min(worldScroll, Math.max(0, worlds.size() * (rowH + 6) - (listBottom - listTop)));
        for (int i = 0; i < worlds.size(); i++) {
            float y = listTop + i * (rowH + 6) - worldScroll;
            if (y < listTop - 1 || y + rowH > listBottom + 1) continue;  // 칸 밖은 그리지 않음
            WorldInfo info = worlds.get(i);
            String sub = info.folder().getFileName() + " · 마지막 플레이 " + dateFormat.format(new Date(info.lastPlayed()));
            if (gui.listRow(info.name(), sub, px + 24, y, pw - 48, rowH, i == selectedWorld)) {
                if (i == selectedWorld) listener.playWorld(info);  // 두 번 누르면 바로 시작
                selectedWorld = i;
            }
        }
        boolean has = selectedWorld >= 0 && selectedWorld < worlds.size();
        float by = py + ph - 116, bw = (pw - 72) / 2;
        if (gui.button("선택한 월드 플레이", px + 24, by, bw, 44, has)) listener.playWorld(worlds.get(selectedWorld));
        if (gui.button("새 월드 만들기", px + 48 + bw, by, bw, 44, true)) {
            newWorldName = "새 월드";
            newWorldSeed = "";
            show(Page.CREATE);
            gui.focus("name");
        }
        if (gui.button("삭제", px + 24, by + 56, bw / 2 - 6, 44, has)) show(Page.DELETE);
        if (gui.button("뒤로", px + 48 + bw, by + 56, bw, 44, true)) show(Page.TITLE);
        if (gui.pressed(GLFW_KEY_ENTER) && has) listener.playWorld(worlds.get(selectedWorld));
    }

    private void createWorld(Gui gui, int w, int h) {
        float pw = 560, ph = 360, px = (w - pw) / 2, py = (h - ph) / 2;
        gui.panel(px, py, pw, ph);
        gui.label("새 월드 만들기", w / 2f, py + 18, 22, Gui.TEXT, true);
        gui.label("월드 이름", px + 40, py + 70, 15, Gui.TEXT_DIM, false);
        newWorldName = gui.textField("name", newWorldName, px + 40, py + 94, pw - 80, 44, "새 월드", 32);
        gui.label("시드 (비워 두면 무작위 · 같은 시드 = 같은 지형)", px + 40, py + 152, 15, Gui.TEXT_DIM, false);
        newWorldSeed = gui.textField("seed", newWorldSeed, px + 40, py + 176, pw - 80, 44, "예: 12345 또는 아무 글자", 32);
        float bw = (pw - 96) / 2;
        if (gui.button("월드 만들기", px + 40, py + ph - 80, bw, 44, true) || gui.pressed(GLFW_KEY_ENTER)) {
            listener.createWorld(newWorldName, newWorldSeed);
        }
        if (gui.button("취소", px + 56 + bw, py + ph - 80, bw, 44, true)) show(Page.WORLDS);
    }

    private void deleteWorld(Gui gui, int w, int h) {
        if (selectedWorld < 0 || selectedWorld >= worlds.size()) { show(Page.WORLDS); return; }
        WorldInfo info = worlds.get(selectedWorld);
        float pw = 560, ph = 240, px = (w - pw) / 2, py = (h - ph) / 2;
        gui.panel(px, py, pw, ph);
        gui.label("'" + info.name() + "' 월드를 지울까요?", w / 2f, py + 30, 20, Gui.TEXT, true);
        gui.label("지운 월드는 되돌릴 수 없어요.", w / 2f, py + 72, 16, 0xFF9A9A, true);
        float bw = (pw - 96) / 2;
        if (gui.button("영구 삭제", px + 40, py + ph - 80, bw, 44, true)) {
            listener.deleteWorld(info);
            show(Page.WORLDS);
        }
        if (gui.button("취소", px + 56 + bw, py + ph - 80, bw, 44, true)) show(Page.WORLDS);
    }

    private void multiplayer(Gui gui, int w, int h) {
        float pw = 620, ph = 430, px = (w - pw) / 2, py = (h - ph) / 2;
        gui.panel(px, py, pw, ph);
        gui.label("멀티플레이", w / 2f, py + 18, 22, Gui.TEXT, true);
        gui.label("내 이름", px + 40, py + 66, 15, Gui.TEXT_DIM, false);
        Settings.playerName = gui.textField("player", Settings.playerName, px + 40, py + 90, pw - 80, 44, "플레이어", 16);
        gui.label("서버 주소 (예: 192.168.0.12 또는 localhost)", px + 40, py + 148, 15, Gui.TEXT_DIM, false);
        address = gui.textField("address", address, px + 40, py + 172, pw - 80, 44, "localhost", 64);
        gui.label("호스트는 싱글플레이 월드에서 ESC → 'LAN에 열기'를 누르면 돼요.", px + 40, py + 232, 14, Gui.TEXT_DIM, false);
        gui.label("같은 와이파이·네트워크에 있는 사람끼리 접속할 수 있어요 (포트 25570).", px + 40, py + 254, 14, Gui.TEXT_DIM, false);
        float bw = (pw - 96) / 2;
        if (gui.button("접속", px + 40, py + ph - 80, bw, 44, !address.isBlank()) || (gui.pressed(GLFW_KEY_ENTER) && !address.isBlank())) {
            Settings.save();
            listener.joinServer(address.strip());
        }
        if (gui.button("뒤로", px + 56 + bw, py + ph - 80, bw, 44, true)) { Settings.save(); show(Page.TITLE); }
    }

    private void settings(Gui gui, int w, int h) {
        float pw = 620, ph = 470, px = (w - pw) / 2, py = (h - ph) / 2;
        gui.panel(px, py, pw, ph);
        gui.label("설정", w / 2f, py + 18, 22, Gui.TEXT, true);
        float x = px + 40, sw = pw - 80, y = py + 70;
        Settings.renderDistance = Math.round(gui.slider("distance", "시야 거리: " + Settings.renderDistance + " 청크",
            Settings.renderDistance, 3, 10, x, y, sw, 40));
        Settings.fov = Math.round(gui.slider("fov", "시야각(FOV): " + Math.round(Settings.fov), Settings.fov, 50, 110, x, y + 54, sw, 40));
        Settings.sensitivity = gui.slider("sens", "마우스 감도: " + Math.round(Settings.sensitivity * 1000) + "%",
            Settings.sensitivity, 0.03f, 0.3f, x, y + 108, sw, 40);
        Settings.volume = gui.slider("volume", "소리 크기: " + Math.round(Settings.volume * 100) + "%", Settings.volume, 0, 1, x, y + 162, sw, 40);
        if (gui.button("그림자: " + (Settings.shadows ? "켜짐 (고품질)" : "꺼짐 (빠름)"), x, y + 216, sw, 40, true)) {
            Settings.shadows = !Settings.shadows;
        }
        gui.label("시야 거리를 늘리면 멀리 보이지만 느려질 수 있어요.", w / 2f, y + 272, 14, Gui.TEXT_DIM, true);
        if (gui.button("완료", px + pw / 2 - 150, py + ph - 76, 300, 44, true)) back(false);
    }

    private void pause(Gui gui, int w, int h) {
        float bw = 400, x = (w - bw) / 2, y = h * 0.3f;
        gui.label("일시정지", w / 2f, y - 70, 30, Gui.TEXT, true);
        if (listener.isMultiplayerClient() || listener.isLanOpen()) {
            gui.label("멀티플레이 중에는 게임이 멈추지 않아요", w / 2f, y - 30, 14, Gui.TEXT_DIM, true);
        }
        if (gui.button("게임으로 돌아가기", x, y, bw, 44, true)) listener.resume();
        if (gui.button("설정", x, y + 56, bw, 44, true)) { settingsReturn = Page.PAUSE; show(Page.SETTINGS); }
        boolean canHost = !listener.isMultiplayerClient() && !listener.isLanOpen();
        if (gui.button(listener.isLanOpen() ? "LAN에 열려 있음" : "LAN에 열기 (멀티플레이 호스트)", x, y + 112, bw, 44, canHost)) {
            lanMessage = listener.openToLan();
        }
        if (!lanMessage.isEmpty()) gui.label(lanMessage, w / 2f, y + 164, 15, Gui.ACCENT, true);
        if (gui.button(listener.isMultiplayerClient() ? "접속 끊고 나가기" : "저장하고 시작 화면으로", x, y + 196, bw, 44, true)) {
            listener.saveAndQuitToTitle();
        }
    }

    private void messagePage(Gui gui, int w, int h, boolean inGame) {
        float pw = 620, ph = 220, px = (w - pw) / 2, py = (h - ph) / 2;
        gui.panel(px, py, pw, ph);
        gui.label(message, w / 2f, py + 60, 17, Gui.TEXT, true);
        if (gui.button("확인", px + pw / 2 - 120, py + ph - 76, 240, 44, true)) show(inGame ? Page.PAUSE : Page.TITLE);
    }
}
