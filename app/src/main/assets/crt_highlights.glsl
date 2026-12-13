precision mediump float;
precision mediump sampler2D;
varying highp vec2 vUv;
uniform sampler2D uSignal;
uniform highp vec2 uStep;

vec3 bright(highp vec2 uv) {
    vec3 c = texture2D(uSignal, uv).rgb;
    float peak = max(c.r, max(c.g, c.b));
    return (c * c) * smoothstep(0.64, 0.90, peak);
}

void main() {
    // Threshold before the 4x4 average so a single white pixel can contribute.
    vec3 sum = vec3(0.0);
    for (int y = 0; y < 4; y++) {
        for (int x = 0; x < 4; x++) {
            sum += bright(vUv + (vec2(float(x), float(y)) - 1.5) * uStep);
        }
    }
    // Store sqrt(light) for more precision in dim tails of the RGBA8 target.
    gl_FragColor = vec4(sqrt(sum * 0.0625), 1.0);
}
