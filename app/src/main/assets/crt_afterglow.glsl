precision highp float;
precision highp sampler2D;

varying highp vec2 vUv;
uniform sampler2D uSignal;
uniform sampler2D uPrevious;
uniform vec3 uDecay;

void main() {
    vec4 current = texture2D(uSignal, vUv);
    // Persist in signal space. Subtract just over half an 8-bit step so dim tails expire.
    vec3 tail = texture2D(uPrevious, vUv).rgb * uDecay - 0.002;
    gl_FragColor = vec4(max(current.rgb, tail), current.a);
}
