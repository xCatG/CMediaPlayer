precision mediump float;
precision mediump sampler2D;

varying highp vec2 vUv;
uniform sampler2D uSignal;
uniform sampler2D uMask;
uniform highp vec2 uCells;
uniform highp vec2 uPeriod;
uniform highp vec2 uSample;
uniform highp vec2 uScan;
uniform vec4 uProfile; // scan, bloom, barrel distortion, RGB offset

void main() {
    highp vec2 n = vUv * 2.0 - 1.0;
    highp vec2 w = n * (1.0 + uProfile.z * (n.yx * n.yx * vec2(0.122, 0.142) - 0.04));
    highp vec2 uv = w * 0.5 + 0.5;

    // Three video fetches share the convergence and soft-highlight work. The
    // bilinear side taps spread bright pixels without two full halo kernels.
    vec4 center = texture2D(uSignal, uv);
    vec3 left = texture2D(uSignal, uv - uSample).rgb;
    vec3 right = texture2D(uSignal, uv + uSample).rgb;
    float shift = uProfile.w * (0.35 + 0.85 * dot(n, n));
    vec3 core = mix(center.rgb, vec3(right.r, center.g, left.b), shift);
    vec3 halo = 0.5 * (left + right);
    vec3 signal = mix(core, halo, 0.3 * uProfile.y);
    vec3 energy = signal * signal;
    energy += (1.0 - energy) * halo * halo * (0.22 * uProfile.y);

    // Anchor phosphors to the face. Sample the small periodic table at texel
    // centers, even on drivers using linear filtering and clamp-to-edge.
    highp vec2 cell = floor(vec2(vUv.x, 1.0 - vUv.y) * uCells);
    vec4 mask = texture2D(uMask, (mod(cell, uPeriod) + 0.5) / uPeriod) * (255.0 / 128.0);
    float sweep = fract((1.0 - uv.y) * uScan.x + uScan.y) - 0.5;
    float depth = uProfile.x * (0.43 - 0.14 * dot(core, vec3(0.25, 0.62, 0.13)));
    float beam = 1.0 + depth * cos(6.2831853 * sweep);
    float white = max(energy.r, max(energy.g, energy.b));
    float room = 1.0 - white;
    float extra = white * (mask.a * (1.0 + depth) - 1.0);
    float amount = room * inversesqrt(max(0.0001, room * room + extra * extra));
    vec3 gain = mix(vec3(1.0), mask.rgb * beam, amount);
    vec2 d = max((abs(w) - vec2(0.90, 0.875)) * vec2(1.25, 1.0), 0.0);
    float edge = 1.0 - smoothstep(0.103, 0.129, length(d));
    gl_FragColor = vec4(sqrt(clamp(energy * gain * edge, 0.0, 1.0)), center.a);
}
