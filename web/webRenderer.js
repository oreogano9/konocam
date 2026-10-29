export const vertexShaderSource = `#version 300 es
in vec2 a_position;
in vec2 a_texCoord;
out highp vec2 v_texCoord;

void main() {
  v_texCoord = a_texCoord;
  gl_Position = vec4(a_position, 0.0, 1.0);
}
`;

export const lookupFragmentShaderSource = `#version 300 es
precision highp float;

uniform sampler2D u_image;
uniform sampler2D u_lut;
uniform float u_intensity;
uniform float u_gridsize;
uniform float u_texwidth;
uniform float u_isBnW;
uniform mat4 u_colorMatrix;

in highp vec2 v_texCoord;
out vec4 outColor;

highp vec3 sampleLut(highp float redIndex, highp float greenIndex, highp float blueIndex) {
  highp float x = redIndex + blueIndex * u_gridsize + 0.5;
  highp float y = greenIndex + 0.5;
  return texture(u_lut, vec2(x / u_texwidth, y / u_gridsize)).rgb;
}

void main() {
  highp vec4 textureColor = texture(u_image, v_texCoord);

  highp vec3 scaled = clamp(textureColor.rgb, 0.0, 1.0) * (u_gridsize - 1.0);
  highp vec3 index0 = floor(scaled);
  highp vec3 index1 = min(vec3(u_gridsize - 1.0), index0 + 1.0);
  highp vec3 fraction = fract(scaled);

  highp vec3 c000 = sampleLut(index0.r, index0.g, index0.b);
  highp vec3 c100 = sampleLut(index1.r, index0.g, index0.b);
  highp vec3 c010 = sampleLut(index0.r, index1.g, index0.b);
  highp vec3 c110 = sampleLut(index1.r, index1.g, index0.b);
  highp vec3 c001 = sampleLut(index0.r, index0.g, index1.b);
  highp vec3 c101 = sampleLut(index1.r, index0.g, index1.b);
  highp vec3 c011 = sampleLut(index0.r, index1.g, index1.b);
  highp vec3 c111 = sampleLut(index1.r, index1.g, index1.b);

  highp vec3 c00 = mix(c000, c100, fraction.r);
  highp vec3 c10 = mix(c010, c110, fraction.r);
  highp vec3 c01 = mix(c001, c101, fraction.r);
  highp vec3 c11 = mix(c011, c111, fraction.r);
  highp vec3 c0 = mix(c00, c10, fraction.g);
  highp vec3 c1 = mix(c01, c11, fraction.g);
  highp vec3 newColor = mix(c0, c1, fraction.b);

  if (u_isBnW == 1.0) {
    textureColor = textureColor * u_colorMatrix;
  }

  outColor = mix(textureColor, vec4(newColor, textureColor.a), u_intensity);
}
`;

export const effectsFragmentShaderSource = `#version 300 es
precision highp float;

uniform sampler2D u_image;
uniform vec2 u_texelSize;
uniform float u_exposure;
uniform float u_contrast;
uniform float u_saturation;
uniform float u_temperature;
uniform float u_tint;
uniform float u_fade;
uniform float u_highlight;
uniform float u_shadow;
uniform float u_sharpen;
uniform float u_vignette;

in highp vec2 v_texCoord;
out vec4 outColor;

vec3 applyTemperatureTint(vec3 color, float temperature, float tint) {
  vec3 tempBias = vec3(temperature * 0.12, temperature * 0.03, temperature * -0.12);
  vec3 tintBias = vec3(tint * 0.05, tint * -0.08, tint * 0.05);
  return clamp(color + tempBias + tintBias, 0.0, 1.0);
}

vec3 applyContrast(vec3 color, float amount) {
  return clamp((color - 0.5) * (1.0 + amount) + 0.5, 0.0, 1.0);
}

vec3 applySaturation(vec3 color, float amount) {
  float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
  return clamp(mix(vec3(luma), color, 1.0 + amount), 0.0, 1.0);
}

vec3 applyHighlightsShadows(vec3 color, float highlight, float shadow) {
  float luma = dot(color, vec3(0.2126, 0.7152, 0.0722));
  float highlightMask = smoothstep(0.45, 1.0, luma) * highlight;
  float shadowMask = (1.0 - smoothstep(0.0, 0.55, luma)) * shadow;
  vec3 highlightAdjusted = mix(color, color * 0.84, highlightMask);
  vec3 shadowAdjusted = mix(highlightAdjusted, pow(max(highlightAdjusted, vec3(0.0)), vec3(0.85)), shadowMask);
  return clamp(shadowAdjusted, 0.0, 1.0);
}

vec3 applyFade(vec3 color, float fade) {
  return clamp(mix(color, color * 0.88 + 0.12, fade), 0.0, 1.0);
}

vec3 applyVignette(vec3 color, vec2 uv, float amount) {
  if (amount <= 0.0) {
    return color;
  }

  vec2 centered = uv - 0.5;
  float radius = length(centered * vec2(1.05, 0.95)) * 1.8;
  float mask = smoothstep(0.25, 1.0, radius) * amount;
  return clamp(color * (1.0 - 0.42 * mask), 0.0, 1.0);
}

vec3 applySharpen(vec2 uv, vec3 baseColor, float amount) {
  if (amount <= 0.0) {
    return baseColor;
  }

  vec3 north = texture(u_image, uv + vec2(0.0, u_texelSize.y)).rgb;
  vec3 south = texture(u_image, uv - vec2(0.0, u_texelSize.y)).rgb;
  vec3 east = texture(u_image, uv + vec2(u_texelSize.x, 0.0)).rgb;
  vec3 west = texture(u_image, uv - vec2(u_texelSize.x, 0.0)).rgb;
  vec3 blur = (north + south + east + west) * 0.25;
  vec3 sharpened = baseColor + (baseColor - blur) * amount * 1.6;
  return clamp(sharpened, 0.0, 1.0);
}

void main() {
  vec4 texel = texture(u_image, v_texCoord);
  vec3 color = texel.rgb;

  color *= exp2(u_exposure);
  color = applyContrast(color, u_contrast);
  color = applySaturation(color, u_saturation);
  color = applyTemperatureTint(color, u_temperature, u_tint);
  color = applyHighlightsShadows(color, u_highlight, u_shadow);
  color = applyFade(color, u_fade);
  color = applySharpen(v_texCoord, color, u_sharpen);
  color = applyVignette(color, v_texCoord, u_vignette);

  outColor = vec4(clamp(color, 0.0, 1.0), texel.a);
}
`;

export const blitFragmentShaderSource = `#version 300 es
precision highp float;
uniform sampler2D u_image;
in highp vec2 v_texCoord;
out vec4 outColor;

void main() {
  outColor = texture(u_image, v_texCoord);
}
`;

export function createShader(gl, type, source) {
  const shader = gl.createShader(type);
  gl.shaderSource(shader, source);
  gl.compileShader(shader);

  if (!gl.getShaderParameter(shader, gl.COMPILE_STATUS)) {
    const error = gl.getShaderInfoLog(shader);
    gl.deleteShader(shader);
    throw new Error(error);
  }

  return shader;
}

export function createProgram(gl, vertexSource, fragmentSource) {
  const vertexShader = createShader(gl, gl.VERTEX_SHADER, vertexSource);
  const fragmentShader = createShader(gl, gl.FRAGMENT_SHADER, fragmentSource);
  const program = gl.createProgram();

  gl.attachShader(program, vertexShader);
  gl.attachShader(program, fragmentShader);
  gl.linkProgram(program);
  gl.deleteShader(vertexShader);
  gl.deleteShader(fragmentShader);

  if (!gl.getProgramParameter(program, gl.LINK_STATUS)) {
    const error = gl.getProgramInfoLog(program);
    gl.deleteProgram(program);
    throw new Error(error);
  }

  return program;
}

export function initializeGeometry(gl, lookupProgram) {
  const vao = gl.createVertexArray();
  const positionBuffer = gl.createBuffer();
  const texCoordBuffer = gl.createBuffer();
  const positionLocation = gl.getAttribLocation(lookupProgram, "a_position");
  const texCoordLocation = gl.getAttribLocation(lookupProgram, "a_texCoord");

  gl.bindVertexArray(vao);
  gl.bindBuffer(gl.ARRAY_BUFFER, positionBuffer);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([
    -1, -1,
    1, -1,
    -1, 1,
    -1, 1,
    1, -1,
    1, 1,
  ]), gl.STATIC_DRAW);
  gl.enableVertexAttribArray(positionLocation);
  gl.vertexAttribPointer(positionLocation, 2, gl.FLOAT, false, 0, 0);

  gl.bindBuffer(gl.ARRAY_BUFFER, texCoordBuffer);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([
    0, 1,
    1, 1,
    0, 0,
    0, 0,
    1, 1,
    1, 0,
  ]), gl.STATIC_DRAW);
  gl.enableVertexAttribArray(texCoordLocation);
  gl.vertexAttribPointer(texCoordLocation, 2, gl.FLOAT, false, 0, 0);

  gl.bindVertexArray(null);
  gl.bindBuffer(gl.ARRAY_BUFFER, null);

  return { vao, positionBuffer, texCoordBuffer };
}
