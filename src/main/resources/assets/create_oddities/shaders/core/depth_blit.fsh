#version 150
uniform sampler2D Sampler0;
uniform float DepthInvert;
out vec4 fragColor;
void main() {
    float d = texelFetch(Sampler0, ivec2(gl_FragCoord.xy), 0).r;
    gl_FragDepth = mix(d, 1.0 - d, DepthInvert);
    fragColor = vec4(0.0);
}
