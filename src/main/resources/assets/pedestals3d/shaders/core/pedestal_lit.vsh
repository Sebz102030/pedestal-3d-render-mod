#version 150

// Pedestal model lighting: same rules as Minecraft's mobs.
//  - Light0/Light1: the world's two fixed shading directions (a lit side and a darker side)
//  - LightUV: block light and sky light at the pedestal, looked up in Minecraft's lightmap,
//    so night, caves and torch colour all apply.

#moj_import <light.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec3 Normal;

uniform sampler2D Sampler2;

uniform mat4 ModelViewMat;
uniform mat4 ProjMat;
uniform mat3 NormalMat;
uniform vec3 Light0_Direction;
uniform vec3 Light1_Direction;
uniform ivec2 LightUV;

out float vertexDistance;
out vec4 vertexColor;
out vec2 texCoord0;

void main() {
    vec4 viewPos = ModelViewMat * vec4(Position, 1.0);
    gl_Position = ProjMat * viewPos;
    vertexDistance = length(viewPos.xyz);

    vec3 n = normalize(NormalMat * Normal);
    vec4 lightMap = texelFetch(Sampler2, clamp(LightUV / 16, ivec2(0), ivec2(15)), 0);
    vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, n, Color) * lightMap;
    texCoord0 = UV0;
}
