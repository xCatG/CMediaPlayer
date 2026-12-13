precision highp float;
precision highp sampler2D;

varying highp vec2 vUv;
uniform sampler2D uSignal;
uniform vec2 uRaster;    // source pixels
uniform vec2 uSize;      // fitted display pixels, bounded by the working texture
uniform int uPattern;    // -1 flat, 0 RGB, 1 slot, 2 dot
uniform vec4 uControls;  // scan, mask, bloom, curvature or wire absorption
uniform float uShift;
uniform float uStrength;
uniform float uFalloff;
uniform vec4 uTube;      // half count at center pitch, taper, power, horizontal span
uniform float uWirePixels;

// Media3's default SDR pipeline passes display codes. Use Phosphor's sRGB display model.
vec3 toLight(vec3 c) {
    return mix(pow((c + 0.055) / 1.055, vec3(2.4)), c / 12.92, step(c, vec3(0.04045)));
}

vec3 toSignal(vec3 c) {
    return mix(1.055 * pow(c, vec3(1.0 / 2.4)) - 0.055, c * 12.92, step(c, vec3(0.0031308)));
}

float peak(vec3 c) {
    return max(c.r, max(c.g, c.b));
}

// Interpolate flat-tube light after decoding each texel. The largest flat convergence
// shift is 0.082 px, so three adjacent columns cover all three channel footprints.
vec3 columnLight(vec2 center, float dy) {
    vec3 a = toLight(texture2D(uSignal, center / uRaster).rgb);
    if (dy == 0.0) return a;
    vec3 b = toLight(texture2D(uSignal, (center + vec2(0.0, sign(dy))) / uRaster).rgb);
    return mix(a, b, abs(dy));
}

vec3 flatBeam(vec2 pos, float shift) {
    vec2 center = floor(pos) + 0.5;
    vec2 d = pos - center;
    vec3 left = columnLight(center - vec2(1.0, 0.0), d.y);
    vec3 mid = columnLight(center, d.y);
    vec3 right = columnLight(center + vec2(1.0, 0.0), d.y);
    vec3 dx = d.x + vec3(shift, 0.0, -shift);
    return mid + (left - mid) * max(-dx, 0.0) + (right - mid) * max(dx, 0.0);
}

vec3 classicBeam(vec2 pos, float shift) {
    vec2 delta = vec2(shift, 0.0);
    return vec3(texture2D(uSignal, (pos + delta) / uRaster).r,
                texture2D(uSignal, pos / uRaster).g,
                texture2D(uSignal, (pos - delta) / uRaster).b);
}

// Two symmetric rings replace the browser's mip chain. No mipmaps on player-owned textures.
vec3 surround(vec2 uv, vec2 dx, vec2 dy) {
    vec3 a = texture2D(uSignal, uv - dx).rgb;
    vec3 b = texture2D(uSignal, uv + dx).rgb;
    vec3 c = texture2D(uSignal, uv - dy).rgb;
    vec3 d = texture2D(uSignal, uv + dy).rgb;
    if (uPattern < 0) return (toLight(a) + toLight(b) + toLight(c) + toLight(d)) * 0.25;
    return (a + b + c + d) * 0.25;
}

vec3 stripeArea(vec3 x) {
    return floor(x) * (0.82 / 3.0) + clamp(fract(x) - 0.03, 0.0, 0.82 / 3.0);
}

// Integrate each RGB aperture across a pixel, including the dark matrix between emitters.
vec3 grille(float nx, float strength, out float upper) {
    float x = nx * uTube.w;
    float taper = uTube.y * pow(abs(x), uTube.z - 1.0);
    float phase = 0.5 + uTube.x * x * (1.0 - taper / uTube.z);
    float cycles = 2.0 * uTube.x * uTube.w * (1.0 - taper) / uSize.x;
    vec3 center = phase - vec3(0.0, 1.0, 2.0) / 3.0;
    vec3 area = stripeArea(center + 0.5 * cycles) - stripeArea(center - 0.5 * cycles);
    float contrast = strength * smoothstep(1.55, 3.5, 1.0 / cycles);
    upper = mix(1.0, min(3.0 / 0.82, 1.0 / cycles), contrast);
    return mix(vec3(1.0), max(area, 0.0) * (3.0 / (0.82 * cycles)), contrast);
}

float wireShadow(float y, float absorption) {
    float d = abs(abs(y - 0.5) - 0.25) * uSize.y;
    float overlap = clamp(0.5 * (1.0 + uWirePixels) - d, 0.0, min(1.0, uWirePixels));
    return 1.0 - absorption * overlap;
}

vec3 classicMask(vec2 pixel, float strength, out float upper) {
    float cell = max(1.0, floor(uSize.x / 1150.0 + 0.45));
    vec2 grid = floor(pixel / cell);
    vec3 tint = 1.0 - step(0.5, abs(vec3(0.0, 1.0, 2.0) - mod(grid.x, 3.0)));
    // Normalize the average aperture over complete RGB, slot and dot periods.
    float metal = 1.0;
    float brightest = 1.0;
    if (uPattern == 1) {
        float row = mod(grid.y + 2.0 * mod(floor(grid.x / 3.0), 2.0), 5.0);
        metal = (row < 0.5 ? 0.38 : 1.04) / 0.908;
        brightest = 1.04 / 0.908;
    } else if (uPattern == 2) {
        float row = mod(grid.y + mod(grid.x, 2.0), 3.0);
        metal = (row < 0.5 ? 0.30 : 1.08) / 0.82;
        brightest = 1.08 / 0.82;
    }
    float mean = 0.65 + 0.95 / 3.0;
    upper = mix(1.0, 1.60 * brightest / mean, strength);
    return mix(vec3(1.0), (0.65 + 0.95 * tint) * (metal / mean), strength);
}

// Reduce contrast for the entire period as white approaches the SDR ceiling. A smooth
// bound on the gain leaves different highlight levels distinct, with no RGB hard clipping.
vec3 modulate(vec3 energy, vec3 gain, float upper) {
    float white = peak(energy);
    float room = 1.0 - white;
    float extra = white * (max(upper, peak(gain)) - 1.0);
    float amount = room / max(0.000001, length(vec2(room, extra)));
    return energy * mix(vec3(1.0), gain, amount);
}

void main() {
    if (uStrength == 0.0) {
        gl_FragColor = texture2D(uSignal, vUv);
        return;
    }
    bool isFlat = uPattern < 0;
    vec4 controls = uControls * uStrength;
    vec2 n = vUv * 2.0 - 1.0;
    vec2 warped = isFlat ? n : n * (1.0 + controls.w * (n.yx * n.yx * vec2(0.122, 0.142) - 0.04));
    vec2 q = 0.5 * warped + 0.5;
    vec2 coord = q * uRaster;
    vec2 f = fract(coord) - 0.5;
    vec2 focused = floor(coord) + 0.5 + f * mix(vec2(0.58, 0.14), vec2(1.0), f * f * 4.0);
    vec2 pos = mix(coord, focused, uStrength * smoothstep(1.0, 1.9, uSize.y / uRaster.y));
    float shift = uStrength * uShift * (0.35 + 0.85 * dot(n, n));
    vec3 core = isFlat ? flatBeam(pos, shift) : classicBeam(pos, shift);
    vec3 soft = surround(q, vec2(1.0, 0.0) / uRaster, vec2(0.0, 1.0) / uRaster);
    vec3 halo = surround(q, vec2(2.5, 2.5) / uRaster, vec2(2.5, -2.5) / uRaster);
    float bloom = controls.z;
    vec3 energy = mix(core, (2.0 * soft + halo) / 3.0, bloom * (isFlat ? 0.16 : 0.30));
    float detail = max(0.0, peak(core) - peak(halo));
    energy += core * (detail * bloom * 0.65 * (1.0 - peak(energy)));

    // Keep full source detail. The overlay alone needs at least two rows per sweep.
    float lines = max(1.0, min(uRaster.y, floor(uSize.y * 0.5)));
    float samples = uSize.y / lines;
    float phase = 0.25 * (1.0 - smoothstep(0.0, 0.4, abs(samples - 2.0)));
    float sweep = fract((1.0 - q.y) * lines + phase) - 0.5;
    float scan = controls.x * smoothstep(1.0, 2.23, samples);
    float lum = dot(core, vec3(0.25, 0.62, 0.13));
    float shade = 1.0 - 0.5 * uFalloff * uStrength * dot(n, n);
    float upper;
    vec3 light;
    if (isFlat) {
        float sigma = 0.24 + 0.085 * lum;
        float y = abs(sweep);
        vec3 offsets = vec3(y, 1.0 - y, 1.0 + y) / sigma;
        float profile = dot(exp(-0.5 * offsets * offsets), vec3(1.0)) / (2.506628 * sigma);
        float top = (1.0 + 2.0 * exp(-0.5 / (sigma * sigma))) / (2.506628 * sigma);
        vec3 mask = grille(n.x, controls.y, upper);
        light = modulate(energy, mask * mix(1.0, profile, scan), upper * mix(1.0, top, scan));
        shade *= wireShadow(vUv.y, controls.w);
    } else {
        float depth = scan * (0.43 - 0.14 * lum);
        float beam = 1.0 + depth * cos(6.2831853 * sweep);
        vec2 pixel = vec2(vUv.x, 1.0 - vUv.y) * uSize;
        vec3 mask = classicMask(pixel, controls.y, upper);
        light = toLight(modulate(energy, mask * beam, upper * (1.0 + depth)));
        vec2 d = abs(warped) - vec2(0.90, 0.875);
        float edge = length(max(d * vec2(1.25, 1.0), 0.0)) - 0.125;
        shade *= 1.0 - uStrength * smoothstep(-0.022, 0.004, edge);
    }
    gl_FragColor = vec4(toSignal(light * shade), texture2D(uSignal, q).a);
}
