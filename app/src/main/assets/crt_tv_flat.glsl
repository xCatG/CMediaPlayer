precision mediump float;
precision mediump sampler2D;

varying highp vec2 vUv;
uniform sampler2D uSignal;
uniform sampler2D uGrille;
uniform sampler2D uHalo;
uniform vec3 uBloom;
uniform highp vec2 uScale;

void main() {
    // One hardware-filtered video sample and two narrow, cacheable table reads.
    vec4 signal = texture2D(uSignal, vUv);
    vec4 mask = texture2D(uGrille, vec2(vUv.x * uScale.x, 0.25)) * (255.0 / 64.0);
    vec4 scan = texture2D(uGrille, vec2(vUv.y * uScale.y, 0.75));
    vec3 energy = signal.rgb * signal.rgb;
    float lum = dot(energy, vec3(0.25, 0.62, 0.13));
    float beam = mix(scan.r, scan.g, lum) * (255.0 / 128.0);
    float upper = mask.a * scan.b * (255.0 / 128.0);
    float white = max(energy.r, max(energy.g, energy.b));
    float room = 1.0 - white;
    float extra = white * (upper - 1.0);
    float amount = room * inversesqrt(max(0.0001, room * room + extra * extra));
    vec3 gain = mix(vec3(1.0), mask.rgb * beam, amount);
    vec3 light = clamp(energy * gain * scan.a, 0.0, 1.0);
    if (uBloom.r > 0.0) {
        vec3 halo = texture2D(uHalo, vUv).rgb;
        light += (1.0 - light) * uBloom * halo * halo;
    }
    gl_FragColor = vec4(sqrt(light), signal.a);
}
