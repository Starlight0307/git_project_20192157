package com.voxelcraft.engine;

import com.voxelcraft.Settings;
import com.voxelcraft.world.BlockType;
import org.joml.Vector3f;
import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALCCapabilities;

import java.nio.ShortBuffer;
import java.util.EnumMap;
import java.util.Map;
import java.util.Random;

import static org.lwjgl.openal.AL10.*;
import static org.lwjgl.openal.ALC10.*;

/**
 * [NEW] 효과음: 소리 파일 없이 시작할 때 파형을 직접 만들어(잡음·사인파 + 줄어드는 크기) OpenAL 버퍼에 올린다.
 * 어디서나 Sound.play(...) 로 부른다. 소리 장치가 없으면 조용히 아무 일도 안 함.
 */
public final class Sound {
    private Sound() {}

    public enum Effect {
        DIG_SOFT, DIG_HARD, DIG_WOOD, BREAK_SOFT, BREAK_HARD, BREAK_WOOD,
        STEP_SOFT, STEP_HARD, STEP_WOOD, PLACE,
        HIT, PLAYER_HURT, EAT, CLICK, PICKUP, XP, CRAB_CLICK, RAIN, BOW, SPIT,
        PUFF_IDLE, PUFF_HURT, GLOOM_IDLE, GLOOM_HOP, GLOOM_HURT
    }

    private static final int RATE = 22050;
    private static final int SOURCES = 16;

    private static long device;
    private static long context;
    private static boolean ready;
    private static final Map<Effect, Integer> buffers = new EnumMap<>(Effect.class);
    private static final int[] sources = new int[SOURCES];
    private static int nextSource;
    private static final Random random = new Random();
    private static int rainSource;  // [NEW] 계속 도는 빗소리

    /** [NEW] 빗소리 크기 0~1 (0 이면 멈춤) */
    public static void setRain(float level) {
        if (!ready) return;
        if (rainSource == 0) {
            rainSource = alGenSources();
            alSourcei(rainSource, AL_BUFFER, buffers.get(Effect.RAIN));
            alSourcei(rainSource, AL_LOOPING, AL_TRUE);
            alSourcei(rainSource, AL_SOURCE_RELATIVE, AL_TRUE);
        }
        alSourcef(rainSource, AL_GAIN, level * 0.6f);
        boolean playing = alGetSourcei(rainSource, AL_SOURCE_STATE) == AL_PLAYING;
        if (level > 0.01f && !playing) alSourcePlay(rainSource);
        if (level <= 0.01f && playing) alSourceStop(rainSource);
    }

    public static void init() {
        try {
            device = alcOpenDevice((java.nio.ByteBuffer) null);
            if (device == 0) return;
            ALCCapabilities deviceCaps = ALC.createCapabilities(device);
            context = alcCreateContext(device, (java.nio.IntBuffer) null);
            alcMakeContextCurrent(context);
            AL.createCapabilities(deviceCaps);
            alDistanceModel(org.lwjgl.openal.AL11.AL_LINEAR_DISTANCE_CLAMPED);
            for (Effect effect : Effect.values()) buffers.put(effect, upload(synthesize(effect)));
            for (int i = 0; i < SOURCES; i++) {
                sources[i] = alGenSources();
                alSourcef(sources[i], AL_REFERENCE_DISTANCE, 2f);
                alSourcef(sources[i], AL_MAX_DISTANCE, 24f);
            }
            ready = true;
        } catch (RuntimeException | UnsatisfiedLinkError exception) {
            System.err.println("소리를 켜지 못해 소리 없이 진행합니다: " + exception.getMessage());
        }
    }

    /** 듣는 위치·방향 = 카메라. 매 프레임 */
    public static void updateListener(Camera camera) {
        if (!ready) return;
        Vector3f p = camera.getPosition(), f = camera.getFront();
        alListener3f(AL_POSITION, p.x, p.y, p.z);
        alListenerfv(AL_ORIENTATION, new float[] {f.x, f.y, f.z, 0, 1, 0});
        alListenerf(AL_GAIN, Settings.volume);
    }

    /** 세상 속 (x, y, z) 에서 나는 소리. 높낮이는 조금씩 달라 같은 소리가 덜 지루함 */
    public static void play(Effect effect, float x, float y, float z, float volume) {
        if (!ready) return;
        int source = takeSource();
        alSourcei(source, AL_SOURCE_RELATIVE, AL_FALSE);
        alSource3f(source, AL_POSITION, x, y, z);
        start(source, effect, volume, 0.9f + random.nextFloat() * 0.2f);
    }

    /** 화면(메뉴) 소리: 늘 귀 바로 앞 */
    public static void playUi(Effect effect) {
        if (!ready) return;
        int source = takeSource();
        alSourcei(source, AL_SOURCE_RELATIVE, AL_TRUE);
        alSource3f(source, AL_POSITION, 0, 0, 0);
        start(source, effect, 0.6f, 1);
    }

    private static int takeSource() {
        int source = sources[nextSource];
        nextSource = (nextSource + 1) % SOURCES;
        alSourceStop(source);
        return source;
    }

    private static void start(int source, Effect effect, float volume, float pitch) {
        alSourcei(source, AL_BUFFER, buffers.get(effect));
        alSourcef(source, AL_GAIN, volume);
        alSourcef(source, AL_PITCH, pitch);
        alSourcePlay(source);
    }

    /** 블록 재질에 맞는 소리 (0 캐기, 1 부서짐, 2 발소리) */
    public static Effect forBlock(BlockType block, int kind) {
        int material = switch (block) {
            case STONE, COBBLESTONE, COAL_ORE, IRON_ORE, BEDROCK, GLASS -> 1;
            case OAK_LOG, OAK_PLANKS, CRAFTING_TABLE -> 2;
            default -> 0;
        };
        Effect[][] table = {
            {Effect.DIG_SOFT, Effect.DIG_HARD, Effect.DIG_WOOD},
            {Effect.BREAK_SOFT, Effect.BREAK_HARD, Effect.BREAK_WOOD},
            {Effect.STEP_SOFT, Effect.STEP_HARD, Effect.STEP_WOOD},
        };
        return table[kind][material];
    }

    // ---------- 소리 만들기 ----------
    /** [NEW] 소리별 파형 (−1~1). 잡음은 한 칸 저역 통과(부드럽게)로 재질 느낌을 냄 */
    static float[] synthesize(Effect effect) {
        Random r = new Random(effect.ordinal() * 31L + 7);
        return switch (effect) {
            case DIG_SOFT -> noise(r, 0.07f, 0.18f, 60, 0.9f);
            case DIG_HARD -> mix(noise(r, 0.06f, 0.7f, 80, 0.7f), tone(0.06f, 900, 700, 70, 0.25f));
            case DIG_WOOD -> mix(noise(r, 0.07f, 0.35f, 60, 0.6f), tone(0.07f, 320, 260, 45, 0.5f));
            case BREAK_SOFT -> noise(r, 0.2f, 0.15f, 18, 1.0f);
            case BREAK_HARD -> mix(noise(r, 0.22f, 0.6f, 16, 0.8f), tone(0.12f, 700, 400, 30, 0.2f));
            case BREAK_WOOD -> mix(noise(r, 0.2f, 0.3f, 18, 0.7f), tone(0.18f, 260, 180, 20, 0.5f));
            case STEP_SOFT -> noise(r, 0.06f, 0.12f, 70, 0.5f);
            case STEP_HARD -> noise(r, 0.05f, 0.5f, 90, 0.45f);
            case STEP_WOOD -> mix(noise(r, 0.05f, 0.25f, 80, 0.35f), tone(0.05f, 240, 220, 70, 0.3f));
            case PLACE -> mix(noise(r, 0.08f, 0.2f, 50, 0.6f), tone(0.08f, 160, 110, 40, 0.6f));
            case HIT -> mix(noise(r, 0.1f, 0.4f, 35, 0.7f), tone(0.1f, 200, 120, 30, 0.7f));
            case PLAYER_HURT -> square(0.18f, 420, 210, 14, 0.35f);
            case EAT -> concat(noise(r, 0.05f, 0.5f, 60, 0.6f), silence(0.05f), noise(r, 0.05f, 0.5f, 60, 0.5f),
                silence(0.04f), noise(r, 0.06f, 0.45f, 50, 0.5f));
            case CLICK -> tone(0.03f, 1300, 1100, 120, 0.5f);
            case PICKUP -> tone(0.07f, 700, 1500, 40, 0.45f);  // 짧게 올라가는 '뽁'
            case XP -> concat(tone(0.06f, 1400, 1600, 30, 0.35f), tone(0.08f, 1900, 2100, 30, 0.3f));  // 띠링
            case CRAB_CLICK -> concat(noise(r, 0.02f, 0.9f, 200, 0.7f), silence(0.04f), noise(r, 0.02f, 0.9f, 200, 0.6f));  // 딱딱
            case RAIN -> rain(r);
            case BOW -> mix(tone(0.16f, 320, 140, 22, 0.5f), noise(r, 0.05f, 0.6f, 60, 0.4f));  // 시위 튕김
            case SPIT -> mix(noise(r, 0.09f, 0.5f, 30, 0.7f), tone(0.09f, 220, 420, 25, 0.35f));  // 퉤
            // 솜털돼지: 낮은 콧소리 두 번 (잡음에 120Hz 떨림)
            case PUFF_IDLE -> concat(grunt(r, 0.12f, 130), silence(0.06f), grunt(r, 0.09f, 150));
            case PUFF_HURT -> tone(0.13f, 620, 980, 18, 0.6f);
            // 어둠방울: 보글보글 물방울 (아래로 미끄러지는 사인 + 흔들림)
            case GLOOM_IDLE -> wobble(0.34f, 260, 110, 9, 0.6f);
            case GLOOM_HOP -> mix(noise(r, 0.09f, 0.08f, 40, 0.6f), tone(0.09f, 150, 90, 35, 0.6f));
            case GLOOM_HURT -> wobble(0.2f, 420, 180, 14, 0.6f);
        };
    }

    private static int samples(float seconds) {
        return Math.max(1, (int) (seconds * RATE));
    }

    /** 잡음: smooth 가 작을수록 둔하고(흙) 클수록 날카로움(돌), decay 는 줄어드는 빠르기 */
    private static float[] noise(Random r, float seconds, float smooth, float decay, float gain) {
        float[] out = new float[samples(seconds)];
        float value = 0;
        for (int i = 0; i < out.length; i++) {
            value += ((r.nextFloat() * 2 - 1) - value) * smooth;
            float t = i / (float) RATE;
            out[i] = value * gain * (float) Math.exp(-t * decay) * attack(i);
        }
        return out;
    }

    /** 사인파: 높이가 from → to 로 미끄러짐 */
    private static float[] tone(float seconds, float from, float to, float decay, float gain) {
        float[] out = new float[samples(seconds)];
        double phase = 0;
        for (int i = 0; i < out.length; i++) {
            float t = i / (float) RATE, k = i / (float) out.length;
            phase += 2 * Math.PI * (from + (to - from) * k) / RATE;
            out[i] = (float) Math.sin(phase) * gain * (float) Math.exp(-t * decay) * attack(i);
        }
        return out;
    }

    private static float[] square(float seconds, float from, float to, float decay, float gain) {
        float[] out = tone(seconds, from, to, decay, 1);
        for (int i = 0; i < out.length; i++) {
            float t = i / (float) RATE;
            out[i] = Math.signum(out[i]) * gain * (float) Math.exp(-t * decay) * 0.6f + out[i] * gain * 0.4f;
        }
        return out;
    }

    private static float[] wobble(float seconds, float from, float to, float wobbleHz, float gain) {
        float[] out = new float[samples(seconds)];
        double phase = 0;
        for (int i = 0; i < out.length; i++) {
            float t = i / (float) RATE, k = i / (float) out.length;
            float freq = (from + (to - from) * k) * (1 + 0.25f * (float) Math.sin(2 * Math.PI * wobbleHz * t));
            phase += 2 * Math.PI * freq / RATE;
            out[i] = (float) Math.sin(phase) * gain * (float) Math.sin(Math.PI * k) * attack(i);
        }
        return out;
    }

    private static float[] grunt(Random r, float seconds, float hz) {
        float[] out = noise(r, seconds, 0.12f, 0, 1.6f);
        for (int i = 0; i < out.length; i++) {
            float t = i / (float) RATE, k = i / (float) out.length;
            out[i] *= (0.6f + 0.4f * (float) Math.sin(2 * Math.PI * hz * t)) * (float) Math.sin(Math.PI * k);
        }
        return out;
    }

    /** [NEW] 빗소리: 2초짜리 잡음, 앞뒤를 겹쳐 반복해도 이음매가 안 들리게 */
    private static float[] rain(Random r) {
        float[] base = noise(r, 2.2f, 0.35f, 0, 0.35f);
        int n = samples(2f), fade = base.length - n;
        float[] out = new float[n];
        for (int i = 0; i < n; i++) {
            out[i] = base[i];
            if (i < fade) {
                float k = i / (float) fade;
                out[i] = base[i] * k + base[n + i] * (1 - k);
            }
            if (r.nextFloat() > 0.9993f) out[i] += 0.5f;  // 굵은 빗방울 톡
        }
        return out;
    }

    private static float[] silence(float seconds) {
        return new float[samples(seconds)];
    }

    /** 시작 2ms 를 부드럽게 올려 "딱" 소리를 막음 */
    private static float attack(int i) {
        return Math.min(1, i / (RATE * 0.002f));
    }

    private static float[] mix(float[] a, float[] b) {
        float[] out = new float[Math.max(a.length, b.length)];
        for (int i = 0; i < out.length; i++) out[i] = (i < a.length ? a[i] : 0) + (i < b.length ? b[i] : 0);
        return out;
    }

    private static float[] concat(float[]... parts) {
        int length = 0;
        for (float[] part : parts) length += part.length;
        float[] out = new float[length];
        int at = 0;
        for (float[] part : parts) {
            System.arraycopy(part, 0, out, at, part.length);
            at += part.length;
        }
        return out;
    }

    private static int upload(float[] wave) {
        ShortBuffer pcm = BufferUtils.createShortBuffer(wave.length);
        for (float v : wave) pcm.put((short) (Math.max(-1, Math.min(1, v)) * 32000));
        pcm.flip();
        int buffer = alGenBuffers();
        alBufferData(buffer, AL_FORMAT_MONO16, pcm, RATE);
        return buffer;
    }

    public static void cleanup() {
        if (!ready) return;
        for (int source : sources) alDeleteSources(source);
        if (rainSource != 0) alDeleteSources(rainSource);
        for (int buffer : buffers.values()) alDeleteBuffers(buffer);
        alcMakeContextCurrent(0);
        alcDestroyContext(context);
        alcCloseDevice(device);
        ready = false;
    }

    /** [NEW] 자체 확인: 모든 소리가 비어 있지 않고 −1~1 을 크게 넘지 않는지 */
    public static void main(String[] arguments) {
        for (Effect effect : Effect.values()) {
            float[] wave = synthesize(effect);
            float peak = 0;
            for (float v : wave) peak = Math.max(peak, Math.abs(v));
            if (wave.length < 100 || peak < 0.05f || peak > 1.6f) throw new AssertionError(effect + " peak " + peak);
        }
        System.out.println("Sound self-test OK");
    }
}
