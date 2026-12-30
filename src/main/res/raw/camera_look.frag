#extension GL_OES_EGL_image_external : require
precision highp float;
uniform samplerExternalOES frame;
varying vec2 uv;
uniform vec4 grade[3];
uniform float intensity;
uniform vec2 beauty;
uniform vec2 radius;
uniform vec4 faces[4];
uniform int faceCount;
uniform sampler2D person;
uniform sampler2D background;
uniform float blur;

// Smooth across small differences while retaining eyes, lips, hair and silhouettes.
vec4 neighbor(vec3 center, vec2 delta) {
    vec3 sampleColor = texture2D(frame, uv + radius * delta).rgb;
    vec3 diff = sampleColor - center;
    float weight = 1.0 - smoothstep(0.002, 0.046, dot(diff, diff));
    return vec4(sampleColor * weight, weight);
}

vec3 soften(vec3 c) {
    vec4 sum = vec4(c, 1.0);
    sum += neighbor(c, vec2(0.42, 0.0));
    sum += neighbor(c, vec2(-0.42, 0.0));
    sum += neighbor(c, vec2(0.0, 0.42));
    sum += neighbor(c, vec2(0.0, -0.42));
    sum += neighbor(c, vec2(0.70, 0.70));
    sum += neighbor(c, vec2(-0.70, 0.70));
    sum += neighbor(c, vec2(0.70, -0.70));
    sum += neighbor(c, vec2(-0.70, -0.70));
    return sum.rgb / sum.a;
}

float portraitMask(vec3 c) {
    // -1 means this lens supplies no face metadata. Fall back to skin chroma only.
    float mask = faceCount < 0 ? 1.0 : 0.0;
    for (int i = 0; i < 4; i++) {
        if (i >= faceCount) break;
        vec2 d = (uv - faces[i].xy) * faces[i].zw;
        mask = max(mask, 1.0 - smoothstep(0.52, 1.0, dot(d, d)));
    }
    float y = dot(c, vec3(0.299, 0.587, 0.114));
    vec2 chroma = (c.rb - y) / max(0.16, y);
    float skin = smoothstep(-0.08, 0.08, chroma.x) * (1.0 - smoothstep(0.58, 1.10, chroma.x));
    skin *= 1.0 - smoothstep(0.0, 0.18, chroma.y);
    return mask * skin * smoothstep(0.015, 0.10, y) * (1.0 - smoothstep(0.87, 1.0, y));
}

void main() {
    vec3 c = texture2D(frame, uv).rgb;
    if (blur > 0.0) {
        float alpha = smoothstep(0.10, 0.78, texture2D(person, uv).r);
        vec4 soft = texture2D(background, uv);
        float amount = (1.0 - alpha) * smoothstep(0.02, 0.35, soft.a) * blur;
        c = mix(c, soft.rgb / max(0.01, soft.a), amount);
    }
    if (beauty.x > 0.0 || beauty.y > 0.0) {
        float mask = portraitMask(c);
        if (mask > 0.001) {
            if (beauty.x > 0.0) c = mix(c, soften(c), mask * beauty.x * 0.93);
            c += mask * beauty.y * 0.42 * c * (1.0 - c);
        }
    }
    vec4 p = vec4(c, 1.0);
    vec3 color = vec3(dot(grade[0], p), dot(grade[1], p), dot(grade[2], p));
    gl_FragColor = vec4(mix(c, color, intensity), 1.0);
}
