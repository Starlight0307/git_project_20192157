package com.voxelcraft.engine;

import org.joml.Matrix4f;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL20.*;
import static org.lwjgl.opengl.GL11.GL_FALSE;
import static org.lwjgl.system.MemoryStack.stackPush;

/** [NEW] GLSL 셰이더를 컴파일하고 행렬 Uniform을 연결한다. */
public final class Shader {
    private final int programId;

    private Shader(int programId) {
        this.programId = programId;
    }

    /**
     * [NEW] 블록 셰이더 (선형 색공간에서 계산 → 톤매핑 → 감마):
     * 햇빛(방향·그림자) + 하늘빛(위쪽 면이 더 받음) + 따뜻한 블록 빛, 모서리 그늘, 거리 안개.
     * 물은 보는 각도에 따라 하늘이 비치고(프레넬) 햇빛이 반짝인다.
     */
    public static Shader createWorldShader() {
        String vertexSource = """
            #version 330 core
            layout (location = 0) in vec3 position;
            layout (location = 1) in vec2 uv;
            layout (location = 2) in float ao;
            layout (location = 3) in float skyLight;
            layout (location = 4) in float blockLight;
            layout (location = 5) in float face;
            uniform mat4 view;
            uniform mat4 projection;
            uniform mat4 lightSpace;
            uniform vec3 cameraPos;
            uniform float time;
            uniform float waterPass;
            const vec3 NORMALS[7] = vec3[](vec3(0,1,0), vec3(0,-1,0), vec3(0,0,-1), vec3(0,0,1), vec3(-1,0,0), vec3(1,0,0), vec3(0,1,0));
            out vec2 textureUv;
            out float vAo;
            out float vSky;
            out float vBlock;
            out float vEmissive;
            out vec3 vNormal;
            out vec3 vWorld;
            out vec4 vLightPos;
            void main() {
                vec3 p = position;
                if (waterPass > 0.5) p.y += sin(p.x * 0.9 + time * 1.6) * cos(p.z * 0.8 + time * 1.2) * 0.035 - 0.02;
                int f = int(face + 0.5);
                vNormal = NORMALS[f];
                vEmissive = f == 6 ? 1.0 : 0.0;
                textureUv = uv;
                vAo = ao;
                vSky = skyLight;
                vBlock = blockLight;
                vWorld = p;
                // 그림자 여드름(자기 그림자 줄무늬)을 막으려 법선 쪽으로 조금 밀어서 비교
                vLightPos = lightSpace * vec4(p + vNormal * 0.06, 1.0);
                gl_Position = projection * view * vec4(p, 1.0);
            }
            """;

        String fragmentSource = """
            #version 330 core
            in vec2 textureUv;
            in float vAo;
            in float vSky;
            in float vBlock;
            in float vEmissive;
            in vec3 vNormal;
            in vec3 vWorld;
            in vec4 vLightPos;
            out vec4 fragmentColor;
            uniform sampler2D atlas;
            uniform sampler2DShadow shadowMap;
            uniform float shadowsOn;
            uniform vec3 lightDirection;   // 해(낮) 또는 달(밤) 쪽
            uniform vec3 lightColor;       // 그 빛의 색·세기
            uniform vec3 skyAmbient;       // 하늘에서 오는 고른 빛
            uniform vec3 cameraPos;
            uniform vec3 fogColor;
            uniform vec3 horizonColor;
            uniform vec3 zenithColor;
            uniform float fogStart;
            uniform float fogEnd;
            uniform float waterPass;
            uniform float time;

            vec3 toLinear(vec3 c) { return pow(c, vec3(2.2)); }
            vec3 toScreen(vec3 c) {
                c *= 0.8;  // [NEW] 노출: 한낮 잔디가 형광색으로 뜨지 않게
                c = c * (2.51 * c + 0.03) / (c * (2.43 * c + 0.59) + 0.14);  // 부드러운 톤매핑 (밝은 곳이 하얗게 날아가지 않게)
                return pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2));
            }
            float shadow() {
                if (shadowsOn < 0.5) return 1.0;
                vec3 p = vLightPos.xyz / vLightPos.w * 0.5 + 0.5;
                if (p.z > 1.0) return 1.0;
                // 주변 여러 점을 섞어 가장자리를 부드럽게 (PCF)
                float texel = 1.0 / 4096.0;
                float sum = 0.0;
                for (int x = -1; x <= 1; x++)
                    for (int y = -1; y <= 1; y++)
                        sum += texture(shadowMap, vec3(p.xy + vec2(x, y) * texel * 1.5, p.z - 0.0004));
                return sum / 9.0;
            }
            void main() {
                // [NEW] 바둑판 반복 줄이기: 블록마다 다른 난수 h 로
                //  (1) 땅 종류(잔디 윗면·흙·돌·모래) 윗면 무늬를 0/90/180/270도 돌리고 (2) 밝기를 살짝 다르게
                vec3 cell = floor(vWorld - vNormal * 0.01);
                float h = fract(sin(dot(cell, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
                vec2 tileOrigin = floor(textureUv * 16.0) / 16.0;
                int tileId = int(tileOrigin.y * 16.0 + 0.5) * 16 + int(tileOrigin.x * 16.0 + 0.5);
                vec2 uv = textureUv;
                bool natural = tileId == 0 || tileId == 1 || tileId == 2 || tileId == 4;
                if (natural && vNormal.y > 0.5 && waterPass < 0.5) {
                    vec2 local = (textureUv - tileOrigin) * 16.0 - 0.5;
                    int turn = int(h * 4.0);
                    if (turn == 1) local = vec2(-local.y, local.x);
                    else if (turn == 2) local = -local;
                    else if (turn == 3) local = vec2(local.y, -local.x);
                    uv = tileOrigin + clamp(local + 0.5, 0.002, 0.998) / 16.0;
                }
                vec4 texel = textureGrad(atlas, uv, dFdx(textureUv), dFdy(textureUv));
                if (waterPass < 0.5 && texel.a < 0.5) discard;
                vec3 albedo = toLinear(texel.rgb);
                if (waterPass < 0.5) albedo *= 0.94 + 0.1 * fract(h * 7.31);
                vec3 n = vNormal;
                if (vEmissive > 0.5) {
                    fragmentColor = vec4(toScreen(albedo * 1.6), 1.0);
                    return;
                }
                float sky = vSky * vSky;                 // 햇빛 단계 → 밝기
                float block = pow(vBlock, 1.8);
                // 직사광: 하늘이 트인 곳에서만, 면이 빛을 향할수록
                float direct = max(dot(n, lightDirection), 0.0) * shadow() * smoothstep(0.35, 0.9, vSky);
                // 하늘빛: 위를 향한 면은 하늘을, 옆·아래 면은 땅 반사를 더 받음
                float hemisphere = 0.55 + 0.45 * n.y - 0.08 * abs(n.x);
                vec3 light = lightColor * direct + skyAmbient * sky * hemisphere;
                light *= vAo;
                light += vec3(1.0, 0.62, 0.32) * block * 1.1 * mix(1.0, vAo, 0.6);  // 따뜻한 횃불 빛
                light += vec3(0.012, 0.012, 0.018);                                  // 아주 어두운 곳도 형체는 보이게
                vec3 color = albedo * light;
                float alpha = 1.0;
                if (waterPass > 0.5) {
                    // 물결 법선 + 프레넬 반사 + 햇빛 반짝임
                    vec3 wn = normalize(vec3(cos(vWorld.x * 0.9 + time * 1.6) * 0.08, 1.0, sin(vWorld.z * 0.8 + time * 1.2) * 0.08));
                    vec3 v = normalize(cameraPos - vWorld);
                    float fresnel = 0.04 + 0.96 * pow(1.0 - max(dot(wn, v), 0.0), 5.0);
                    vec3 reflected = toLinear(mix(horizonColor, zenithColor, clamp(reflect(-v, wn).y, 0.0, 1.0)));
                    float spec = pow(max(dot(reflect(-lightDirection, wn), v), 0.0), 120.0) * smoothstep(0.35, 0.9, vSky);
                    color = mix(color, reflected * max(sky, 0.15), fresnel * 0.8) + lightColor * spec * 2.0;
                    alpha = mix(0.62, 0.95, fresnel);
                }
                vec3 outColor = toScreen(color);
                float fog = smoothstep(fogStart, fogEnd, length(vWorld - cameraPos));
                outColor = mix(outColor, fogColor, fog);
                fragmentColor = vec4(outColor, alpha);
            }
            """;
        return link(vertexSource, fragmentSource);
    }

    /** [NEW] 그림자용 깊이만 그리는 셰이더 (잎 구멍은 잘라냄) */
    public static Shader createDepthShader() {
        String vertexSource = """
            #version 330 core
            layout (location = 0) in vec3 position;
            layout (location = 1) in vec2 uv;
            uniform mat4 lightSpace;
            out vec2 textureUv;
            void main() {
                textureUv = uv;
                gl_Position = lightSpace * vec4(position, 1.0);
            }
            """;
        String fragmentSource = """
            #version 330 core
            in vec2 textureUv;
            uniform sampler2D atlas;
            void main() {
                if (texture(atlas, textureUv).a < 0.5) discard;
            }
            """;
        return link(vertexSource, fragmentSource);
    }

    /** [NEW] 손·든 물건·금 간 모양 셰이더: 아틀라스 그림 × 면 그늘 × 그 자리 밝기 */
    public static Shader createHandShader() {
        String vertexSource = """
            #version 330 core
            layout (location = 0) in vec3 position;
            layout (location = 1) in vec2 uv;
            layout (location = 2) in float shade;
            uniform mat4 mvp;
            out vec2 textureUv;
            out float vShade;
            void main() {
                textureUv = uv;
                vShade = shade;
                gl_Position = mvp * vec4(position, 1.0);
            }
            """;
        String fragmentSource = """
            #version 330 core
            in vec2 textureUv;
            in float vShade;
            uniform sampler2D atlas;
            uniform float brightness;
            uniform vec3 tint;
            uniform float tintAmount;
            out vec4 fragColor;
            void main() {
                vec4 c = texture(atlas, textureUv);
                if (c.a < 0.1) discard;
                fragColor = vec4(mix(c.rgb * vShade * brightness, tint, tintAmount), c.a);
            }
            """;
        return link(vertexSource, fragmentSource);
    }

    /** [NEW] 하늘 셰이더: 화면 가득 삼각형 하나, 픽셀마다 시선 방향으로 하늘색·해·달·별·구름 */
    public static Shader createSkyShader() {
        String vertexSource = """
            #version 330 core
            const vec2 corners[3] = vec2[](vec2(-1.0, -1.0), vec2(3.0, -1.0), vec2(-1.0, 3.0));
            out vec2 ndc;
            void main() {
                ndc = corners[gl_VertexID];
                gl_Position = vec4(ndc, 0.9999, 1.0);
            }
            """;
        String fragmentSource = """
            #version 330 core
            in vec2 ndc;
            out vec4 fragmentColor;
            uniform mat4 inverseProjection;
            uniform mat4 inverseViewRotation;
            uniform vec3 sunDirection;
            uniform vec3 zenithColor;
            uniform vec3 horizonColor;
            uniform float night;
            uniform float time;
            uniform vec3 cameraPos;
            float hash(vec3 p) { return fract(sin(dot(p, vec3(12.9898, 78.233, 37.719))) * 43758.5453); }
            float hash2(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
            float noise(vec2 p) {
                vec2 i = floor(p), f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                return mix(mix(hash2(i), hash2(i + vec2(1, 0)), f.x), mix(hash2(i + vec2(0, 1)), hash2(i + vec2(1, 1)), f.x), f.y);
            }
            float fbm(vec2 p) {
                float s = 0.0, a = 0.5;
                for (int i = 0; i < 4; i++) { s += noise(p) * a; p *= 2.03; a *= 0.5; }
                return s;
            }
            void main() {
                vec4 view = inverseProjection * vec4(ndc, 1.0, 1.0);
                vec3 dir = normalize((inverseViewRotation * vec4(view.xyz / view.w, 0.0)).xyz);
                float up = clamp(dir.y, -1.0, 1.0);
                vec3 color = mix(horizonColor, zenithColor, pow(clamp(up, 0.0, 1.0), 0.55));
                if (up < 0.0) color = mix(horizonColor, horizonColor * 0.55, clamp(-up * 3.0, 0.0, 1.0));
                // 해: 둥근 원판 + 번지는 빛
                float sunDot = dot(dir, sunDirection);
                color += vec3(1.0, 0.85, 0.6) * pow(max(sunDot, 0.0), 60.0) * 0.45 * (1.0 - night);
                if (sunDot > 0.9992) color = mix(color, vec3(1.0, 0.97, 0.88), 1.0 - night * 0.8);
                // 달: 해 반대편, 차갑고 흐린 원판
                float moonDot = dot(dir, -sunDirection);
                if (moonDot > 0.9994) color = mix(color, vec3(0.86, 0.9, 1.0), night);
                color += vec3(0.5, 0.6, 0.9) * pow(max(moonDot, 0.0), 120.0) * 0.25 * night;
                // 별: 밤에만, 하늘 위쪽
                if (night > 0.01 && up > 0.0) {
                    vec3 cell = floor(dir * 180.0);
                    float star = step(0.9975, hash(cell));
                    color += vec3(star) * night * smoothstep(0.0, 0.25, up) * (0.6 + 0.4 * sin(time * 3.0 + hash(cell + 1.0) * 30.0));
                }
                // 구름: 높이 200 의 판에 시선이 닿는 곳, 천천히 흘러감
                if (up > 0.02) {
                    float t = (200.0 - cameraPos.y) / dir.y;
                    vec2 p = (cameraPos.xz + dir.xz * t) * 0.006 + vec2(time * 0.008, time * 0.003);
                    float cloud = smoothstep(0.52, 0.72, fbm(p));
                    float fade = smoothstep(0.02, 0.2, up);
                    vec3 cloudColor = mix(vec3(1.0), horizonColor * 1.1, 0.25) * mix(1.0, 0.18, night);
                    color = mix(color, cloudColor, cloud * fade * 0.85);
                }
                fragmentColor = vec4(color, 1.0);
            }
            """;
        return link(vertexSource, fragmentSource);
    }

    private static Shader link(String vertexSource, String fragmentSource) {
        int vertexId = compileShader(vertexSource, GL_VERTEX_SHADER);
        int fragmentId = compileShader(fragmentSource, GL_FRAGMENT_SHADER);
        int programId = glCreateProgram();
        glAttachShader(programId, vertexId);
        glAttachShader(programId, fragmentId);
        glLinkProgram(programId);
        if (glGetProgrami(programId, GL_LINK_STATUS) == GL_FALSE) {
            throw new IllegalStateException("셰이더 링크 실패: " + glGetProgramInfoLog(programId));
        }
        glDeleteShader(vertexId);
        glDeleteShader(fragmentId);
        return new Shader(programId);
    }

    private static int compileShader(String source, int type) {
        int shaderId = glCreateShader(type);
        glShaderSource(shaderId, source);
        glCompileShader(shaderId);
        if (glGetShaderi(shaderId, GL_COMPILE_STATUS) == GL_FALSE) {
            throw new IllegalStateException("셰이더 컴파일 실패: " + glGetShaderInfoLog(shaderId));
        }
        return shaderId;
    }

    public void bind() {
        glUseProgram(programId);
    }

    public void unbind() {
        glUseProgram(0);
    }

    public void setMatrix4(String name, Matrix4f matrix) {
        int location = glGetUniformLocation(programId, name);
        try (var stack = stackPush()) {
            FloatBuffer buffer = stack.mallocFloat(16);
            matrix.get(buffer);
            glUniformMatrix4fv(location, false, buffer);
        }
    }

    public void setFloat(String name, float value) {
        glUniform1f(glGetUniformLocation(programId, name), value);
    }

    public void setVec3(String name, float x, float y, float z) {
        glUniform3f(glGetUniformLocation(programId, name), x, y, z);
    }

    public void setInt(String name, int value) {
        int location = glGetUniformLocation(programId, name);
        glUniform1i(location, value);
    }

    public void cleanup() {
        glDeleteProgram(programId);
    }
}
