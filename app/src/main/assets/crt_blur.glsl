precision mediump float;
precision mediump sampler2D;
varying highp vec2 vUv;
uniform sampler2D uSignal;
uniform highp vec2 uStep;

vec3 light(highp vec2 uv) {
    vec3 c = texture2D(uSignal, uv).rgb;
    return c * c;
}

void main() {
    // Normalized Gaussian approximation. Adjacent lobes share bilinear samples.
    highp vec2 a = 1.384615 * uStep;
    highp vec2 b = 3.230769 * uStep;
    vec3 g = light(vUv) * 0.227027;
    g += (light(vUv - a) + light(vUv + a)) * 0.316216;
    g += (light(vUv - b) + light(vUv + b)) * 0.070270;
    gl_FragColor = vec4(sqrt(g), 1.0);
}
