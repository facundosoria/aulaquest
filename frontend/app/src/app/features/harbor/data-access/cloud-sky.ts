/**
 * Originkit — "Cloud Sky" WebGL Component
 * Procedural sky with dynamic cumulus clouds, day/sunset/night atmosphere and stars.
 */

const MAX_DPR = 2;

const PUFF_UP = 0.34;
const PUFF_DOWN = 0.19;
const ERODE = 0.7;
const SHADOW_STEP = 0.085;
const NEAR_CELL = 1.05;
const FAR_CELL = 2.15;
const FAR_MIX = 0.55;
const NEAR_DRIFT = 0.055;
const FAR_DRIFT = 0.026;
const CIRRUS_DRIFT = 0.014;
const PUFF_WMAX = 2.15;
const SHADE_BLEND = 12.0;

const VERT_SRC = `
attribute vec2 a_pos;
void main(){ gl_Position = vec4(a_pos, 0.0, 1.0); }
`;

const FRAG_SRC = `
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif

uniform vec2 uRes;
uniform float uNearX, uFarX, uCirrusX;
uniform float uCoverage, uSize, uSoftness, uShadow, uCirrus, uAltitude;
uniform float uNight;
uniform float uTime;
uniform vec3 uZenith, uHorizon, uCloud;
uniform vec4 uGlow;
uniform vec2 uSun;
uniform vec2 uParallax;

vec2 hash22(vec2 p){
  vec3 q = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
  q += dot(q, q.yzx + 33.33);
  return fract((q.xx + q.yz) * q.zy);
}

float hash12(vec2 p){
  vec3 q = fract(vec3(p.xyx) * 0.1031);
  q += dot(q, q.yzx + 33.33);
  return fract((q.x + q.y) * q.z);
}

float vnoise(vec2 x){
  vec2 i = floor(x), f = fract(x);
  f = f * f * (3.0 - 2.0 * f);
  return mix(mix(hash12(i), hash12(i + vec2(1.0, 0.0)), f.x),
             mix(hash12(i + vec2(0.0, 1.0)), hash12(i + vec2(1.0, 1.0)), f.x), f.y);
}

float fbm(vec2 p){
  float a = 0.5, s = 0.0;
  for (int i = 0; i < 4; i++){
    s += a * vnoise(p);
    p *= 2.03;
    a *= 0.5;
  }
  return s;
}

vec2 blobs(vec2 uv, float seed){
  vec2 id = floor(uv), f = fract(uv);
  float best = -1e4;
  float wsum = 0.0, ysum = 0.0;
  float wMax = min(${PUFF_WMAX.toFixed(3)}, 0.72 * uSize);
  float reach = min(2.0, ceil(wMax + 0.85) - 1.0);
  for (int j = -2; j <= 2; j++){
    for (int i = -2; i <= 2; i++){
      vec2 o = vec2(float(i), float(j));
      if (max(abs(o.x), abs(o.y)) > reach) continue;
      vec2 h = hash22(id + o + seed);
      if (fract(h.x * 37.1) > uCoverage) continue;
      vec2 c = o + 0.15 + h * 0.7;
      float w = min(${PUFF_WMAX.toFixed(3)}, (0.30 + 0.42 * fract(h.y * 19.7)) * uSize);
      vec2 d = f - c;
      float ry = (d.y > 0.0 ? ${PUFF_UP.toFixed(3)} : ${PUFF_DOWN.toFixed(3)}) * uSize * (0.8 + 0.5 * fract(h.y * 7.3));
      float e = length(vec2(d.x / max(w, 1e-3), d.y / max(ry, 1e-3)));
      float val = 1.0 - e;
      float yN = d.y / max(ry, 1e-3);
      if (val > best){
        float k = exp(${SHADE_BLEND.toFixed(1)} * (best - val));
        wsum = wsum * k + 1.0;
        ysum = ysum * k + yN;
        best = val;
      } else {
        float g = exp(${SHADE_BLEND.toFixed(1)} * (val - best));
        wsum += g;
        ysum += g * yN;
      }
    }
  }
  return vec2(best, ysum / max(wsum, 1e-4));
}

vec2 cloudField(vec2 uv, float seed, float detailScale){
  vec2 b = blobs(uv, seed);
  float n = fbm(uv * detailScale + seed * 3.1) * 0.72
          + fbm(uv * detailScale * 3.3 + seed * 7.7) * 0.28;
  return vec2(b.x - (1.0 - n) * ${ERODE.toFixed(3)}, b.y);
}

vec3 shadeCloud(float dyNorm, vec3 sky){
  float t = smoothstep(-0.95, 0.25, dyNorm);
  vec3 base = mix(uCloud * 0.52, sky, 0.34);
  return mix(mix(uCloud, base, uShadow), uCloud, t);
}

void main(){
  vec2 frag = gl_FragCoord.xy / max(uRes.y, 1.0);
  float aspect = uRes.x / max(uRes.y, 1.0);
  vec2 p = vec2(frag.x, frag.y);

  vec3 sky = mix(uHorizon, uZenith, smoothstep(0.35, 1.0, p.y));
  vec2 sunP = vec2(uSun.x * aspect, uSun.y);
  float sd = length(p - sunP);
  sky += uGlow.rgb * uGlow.a * exp(-sd * 3.4) * 0.30;

  vec3 col = sky;

  if (uNight > 0.01) {
    vec2 sPos = frag * 160.0;
    vec2 sCell = floor(sPos);
    float sHash = hash12(sCell);
    if (sHash > 0.980) {
      vec2 sCenter = sCell + vec2(0.5) + (hash22(sCell) - 0.5) * 0.45;
      float sDist = length(sPos - sCenter);
      float twinkle = 0.65 + 0.35 * sin(uTime * 3.2 + sHash * 62.83);
      float star = smoothstep(0.42, 0.04, sDist) * twinkle * min(1.0, (sHash - 0.980) * 70.0);
      vec3 starColor = mix(vec3(1.0, 1.0, 1.0), vec3(0.72, 0.88, 1.0), fract(sHash * 13.0));
      if (fract(sHash * 29.0) > 0.72) starColor = vec3(1.0, 0.92, 0.75);
      float skyMask = smoothstep(uAltitude * 0.82, uAltitude + 0.16, p.y);
      col += starColor * star * skyMask * uNight;
    }
  }

  if (uCirrus > 0.0) {
    vec2 cuv = vec2(p.x * 1.4 + uCirrusX, (p.y - uAltitude * 0.5) * 5.5);
    float veil = fbm(cuv) * fbm(cuv * 2.3 + 9.0);
    veil = smoothstep(0.24, 0.55, veil) * smoothstep(max(0.20, uAltitude * 0.7), 0.85, p.y);
    col = mix(col, uCloud, veil * uCirrus * 0.5);
  }

  vec2 fuv = vec2(p.x + uFarX, p.y - uAltitude) * ${FAR_CELL.toFixed(3)} + uParallax * 0.4;
  vec2 fd = cloudField(fuv, 17.0, 11.0);
  float fa = clamp(fd.x * uSoftness, 0.0, 1.0);
  fa *= smoothstep(uAltitude * 0.85, uAltitude + 0.16, p.y);
  if (fa > 0.0) {
    vec3 lit = shadeCloud(fd.y, sky);
    col = mix(col, mix(lit, sky, ${FAR_MIX.toFixed(3)}), fa);
  }

  vec2 nuv = vec2(p.x + uNearX, p.y - uAltitude) * ${NEAR_CELL.toFixed(3)} + uParallax;
  vec2 nd = cloudField(nuv, 3.0, 8.5);
  float na = clamp(nd.x * uSoftness, 0.0, 1.0);
  na *= smoothstep(uAltitude * 0.88, uAltitude + 0.18, p.y);
  if (na > 0.0) {
    vec3 lit = shadeCloud(nd.y, sky);
    float above = clamp(cloudField(nuv + vec2(0.0, ${SHADOW_STEP.toFixed(3)}), 3.0, 8.5).x * uSoftness, 0.0, 1.0);
    lit *= 1.0 - 0.18 * uShadow * above;
    lit += uGlow.rgb * uGlow.a * 0.22 * exp(-length(p - sunP) * 1.6);
    col = mix(col, lit, na);
  }

  gl_FragColor = vec4(col, 1.0);
}
`;

function compile(gl: WebGLRenderingContext, type: number, src: string): WebGLShader | null {
  const sh = gl.createShader(type);
  if (!sh) return null;
  gl.shaderSource(sh, src);
  gl.compileShader(sh);
  if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) {
    gl.deleteShader(sh);
    return null;
  }
  return sh;
}

function parseColor(
  input: unknown,
  fb: [number, number, number, number],
): [number, number, number, number] {
  if (typeof input !== 'string') return fb;
  const str = input.trim();
  if (str.startsWith('#')) {
    let hex = str.slice(1);
    if (hex.length === 3 || hex.length === 4) {
      hex =
        hex[0] +
        hex[0] +
        hex[1] +
        hex[1] +
        hex[2] +
        hex[2] +
        (hex.length === 4 ? hex[3] + hex[3] : '');
    }
    if (hex.length >= 6) {
      const r = parseInt(hex.slice(0, 2), 16);
      const g = parseInt(hex.slice(2, 4), 16);
      const b = parseInt(hex.slice(4, 6), 16);
      const a = hex.length >= 8 ? parseInt(hex.slice(6, 8), 16) / 255 : 1;
      if (!isNaN(r) && !isNaN(g) && !isNaN(b)) return [r / 255, g / 255, b / 255, a];
    }
    return fb;
  }
  const m = str.match(/[\d.]+/g);
  if (m && m.length >= 3) {
    return [
      Math.min(255, parseFloat(m[0])) / 255,
      Math.min(255, parseFloat(m[1])) / 255,
      Math.min(255, parseFloat(m[2])) / 255,
      m.length >= 4 ? Math.min(1, parseFloat(m[3])) : 1,
    ];
  }
  return fb;
}

function num(v: unknown, fb: number): number {
  return typeof v === 'number' && isFinite(v) ? v : fb;
}

function clampN(v: number, lo: number, hi: number): number {
  return v < lo ? lo : v > hi ? hi : v;
}

export interface SkyPreset {
  background: string;
  baseColor: string;
  accentColor: string;
  density: number;
  speed: number;
  size: number;
  altitude: number;
  night: number;
  sun: { x: number; y: number; glow: string };
}

/* ui-review: 3D sky shader atmosphere presets (domain WebGL sky colors, not UI theme tokens) */
export const SKY_PRESETS: Record<'day' | 'sunset' | 'night', SkyPreset> = {
  day: {
    background: '#38bdf8',
    baseColor: '#bae6fd',
    accentColor: '#ffffff',
    density: 85,
    speed: 46,
    size: 90,
    altitude: 0.55,
    night: 0.0,
    sun: { x: 75, y: 88, glow: 'rgba(254, 240, 138, 0.95)' },
  },
  sunset: {
    background: '#4338ca',
    baseColor: '#ea580c',
    accentColor: '#fed7aa',
    density: 80,
    speed: 40,
    size: 90,
    altitude: 0.53,
    night: 0.0,
    sun: { x: 62, y: 68, glow: 'rgba(249, 115, 22, 0.98)' },
  },
  night: {
    background: '#030712',
    baseColor: '#0c1b33',
    accentColor: '#334155',
    density: 68,
    speed: 28,
    size: 95,
    altitude: 0.55,
    night: 1.0,
    sun: { x: 75, y: 88, glow: 'rgba(224, 242, 254, 0.90)' },
  },
};

type SkyAtmosphere = keyof typeof SKY_PRESETS;

const blendValue = (from: number, to: number, progress: number): number =>
  from + (to - from) * progress;

function blendColor(from: string, to: string, progress: number): string {
  const a = parseColor(from, [0, 0, 0, 1]);
  const b = parseColor(to, [0, 0, 0, 1]);
  const r = Math.round(blendValue(a[0], b[0], progress) * 255);
  const g = Math.round(blendValue(a[1], b[1], progress) * 255);
  const blue = Math.round(blendValue(a[2], b[2], progress) * 255);
  const alpha = blendValue(a[3], b[3], progress);
  return `rgba(${r}, ${g}, ${blue}, ${alpha})`;
}

export interface CloudSkyOptions {
  background?: string;
  baseColor?: string;
  accentColor?: string;
  density?: number;
  speed?: number;
  size?: number;
  altitude?: number;
  night?: number;
  clouds?: { softness?: number; shadow?: number; cirrus?: number };
  sun?: { x?: number; y?: number; glow?: string };
}

export interface CloudSkyInstance {
  resize(): void;
  destroy(): void;
  setAltitude(val: number): void;
  update(opts: CloudSkyOptions): void;
  applyPreset(name: 'day' | 'sunset' | 'night'): void;
  applyBlend(from: SkyAtmosphere, to: SkyAtmosphere, progress: number): void;
}

export function createCloudSky(
  canvas: HTMLCanvasElement,
  options: CloudSkyOptions = {},
): CloudSkyInstance {
  const {
    background = '#38bdf8',
    baseColor = '#bae6fd',
    accentColor = '#ffffff',
    density = 85,
    speed = 46,
    size = 90,
    altitude = 0.55,
    night = 0.0,
    clouds,
    sun,
  } = options;

  const clouds_ = { softness: 100, shadow: 100, cirrus: 45, ...(clouds ?? {}) };
  const sun_ = { x: 78, y: 92, glow: 'rgba(232, 243, 255, 0.9)', ...(sun ?? {}) };

  const v = {
    zenith: background,
    horizon: baseColor,
    cloud: accentColor,
    glow: sun_.glow,
    coverage: clampN(num(density, 55), 0, 100) / 100,
    speed: clampN(num(speed, 50), 0, 100) / 50,
    size: clampN(num(size, 100), 20, 300) / 100,
    altitude: clampN(
      num(typeof altitude === 'number' && altitude > 1 ? altitude / 100 : altitude, 0.54),
      0,
      1.0,
    ),
    night: clampN(num(night, 0), 0, 1.0),
    softness: 4.5 / Math.max(0.15, clampN(num(clouds_.softness, 100), 20, 300) / 100),
    shadow: clampN(num(clouds_.shadow, 100), 0, 200) / 100,
    cirrus: clampN(num(clouds_.cirrus, 45), 0, 100) / 100,
    sunX: clampN(num(sun_.x, 78), 0, 100) / 100,
    sunY: clampN(num(sun_.y, 92), 0, 100) / 100,
  };

  const gl = canvas.getContext('webgl', { alpha: false, antialias: false, depth: false });
  if (!gl) {
    return {
      resize: () => undefined,
      destroy: () => undefined,
      setAltitude: () => undefined,
      update: () => undefined,
      applyPreset: () => undefined,
      applyBlend: () => undefined,
    };
  }

  const vs = compile(gl, gl.VERTEX_SHADER, VERT_SRC);
  const fs = compile(gl, gl.FRAGMENT_SHADER, FRAG_SRC);
  if (!vs || !fs) {
    return {
      resize: () => undefined,
      destroy: () => undefined,
      setAltitude: () => undefined,
      update: () => undefined,
      applyPreset: () => undefined,
      applyBlend: () => undefined,
    };
  }

  const prog = gl.createProgram();
  if (!prog) {
    return {
      resize: () => undefined,
      destroy: () => undefined,
      setAltitude: () => undefined,
      update: () => undefined,
      applyPreset: () => undefined,
      applyBlend: () => undefined,
    };
  }
  gl.attachShader(prog, vs);
  gl.attachShader(prog, fs);
  gl.linkProgram(prog);
  if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) {
    return {
      resize: () => undefined,
      destroy: () => undefined,
      setAltitude: () => undefined,
      update: () => undefined,
      applyPreset: () => undefined,
      applyBlend: () => undefined,
    };
  }
  gl.useProgram(prog);

  const buf = gl.createBuffer();
  gl.bindBuffer(gl.ARRAY_BUFFER, buf);
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW);
  const aPos = gl.getAttribLocation(prog, 'a_pos');
  gl.enableVertexAttribArray(aPos);
  gl.vertexAttribPointer(aPos, 2, gl.FLOAT, false, 0, 0);

  const locs: Record<string, WebGLUniformLocation | null> = {};
  const u = (name: string): WebGLUniformLocation | null => {
    if (!(name in locs)) locs[name] = gl.getUniformLocation(prog, name);
    return locs[name];
  };

  let raf = 0;
  let last = performance.now();
  let nearX = 0;
  let farX = 0;
  let cirrusX = 0;

  const render = (now: number): void => {
    const dt = Math.min(0.05, (now - last) / 1000);
    last = now;

    const rate = v.speed;
    nearX = (nearX - NEAR_DRIFT * rate * dt) % 1000;
    farX = (farX - FAR_DRIFT * rate * dt) % 1000;
    cirrusX = (cirrusX - CIRRUS_DRIFT * rate * dt) % 1000;

    const dpr = Math.min(window.devicePixelRatio || 1, MAX_DPR);
    const cw = canvas.clientWidth || 1200;
    const ch = canvas.clientHeight || 800;
    const bw = Math.max(1, Math.round(cw * dpr));
    const bh = Math.max(1, Math.round(ch * dpr));
    if (canvas.width !== bw || canvas.height !== bh) {
      canvas.width = bw;
      canvas.height = bh;
    }
    gl.viewport(0, 0, bw, bh);

    const zen = parseColor(v.zenith, [0.369, 0.576, 0.824, 1]);
    const hor = parseColor(v.horizon, [0.706, 0.824, 0.941, 1]);
    const cld = parseColor(v.cloud, [1, 1, 1, 1]);
    const glow = parseColor(v.glow, [0.91, 0.953, 1, 0.9]);

    gl.uniform2f(u('uRes'), bw, bh);
    gl.uniform1f(u('uNearX'), nearX);
    gl.uniform1f(u('uFarX'), farX);
    gl.uniform1f(u('uCirrusX'), cirrusX);
    gl.uniform1f(u('uCoverage'), v.coverage);
    gl.uniform1f(u('uSize'), v.size);
    gl.uniform1f(u('uSoftness'), v.softness);
    gl.uniform1f(u('uShadow'), v.shadow);
    gl.uniform1f(u('uCirrus'), v.cirrus);
    gl.uniform1f(u('uAltitude'), v.altitude);
    gl.uniform1f(u('uNight'), v.night);
    gl.uniform1f(u('uTime'), (now || performance.now()) * 0.001);
    gl.uniform2f(u('uSun'), v.sunX, v.sunY);
    gl.uniform2f(u('uParallax'), 0.0, 0.0);
    gl.uniform3f(u('uZenith'), zen[0], zen[1], zen[2]);
    gl.uniform3f(u('uHorizon'), hor[0], hor[1], hor[2]);
    gl.uniform3f(u('uCloud'), cld[0], cld[1], cld[2]);
    gl.uniform4f(u('uGlow'), glow[0], glow[1], glow[2], glow[3]);

    gl.drawArrays(gl.TRIANGLES, 0, 3);
    raf = requestAnimationFrame(render);
  };

  raf = requestAnimationFrame(render);

  return {
    resize(): void {
      const dpr = Math.min(window.devicePixelRatio || 1, MAX_DPR);
      const cw = canvas.clientWidth || 1200;
      const ch = canvas.clientHeight || 800;
      canvas.width = Math.max(1, Math.round(cw * dpr));
      canvas.height = Math.max(1, Math.round(ch * dpr));
      gl.viewport(0, 0, canvas.width, canvas.height);
    },
    destroy(): void {
      cancelAnimationFrame(raf);
      if (buf) gl.deleteBuffer(buf);
      gl.deleteProgram(prog);
      gl.deleteShader(vs);
      gl.deleteShader(fs);
    },
    setAltitude(val: number): void {
      v.altitude = clampN(num(typeof val === 'number' && val > 1 ? val / 100 : val, 0.54), 0, 1.0);
    },
    update(opts: CloudSkyOptions): void {
      if (!opts) return;
      if (opts.background) v.zenith = opts.background;
      if (opts.baseColor) v.horizon = opts.baseColor;
      if (opts.accentColor) v.cloud = opts.accentColor;
      if (opts.density !== undefined) v.coverage = clampN(num(opts.density, 55), 0, 100) / 100;
      if (opts.speed !== undefined) v.speed = clampN(num(opts.speed, 50), 0, 100) / 50;
      if (opts.size !== undefined) v.size = clampN(num(opts.size, 100), 20, 300) / 100;
      if (opts.altitude !== undefined)
        v.altitude = clampN(
          num(opts.altitude > 1 ? opts.altitude / 100 : opts.altitude, 0.54),
          0,
          1.0,
        );
      if (opts.night !== undefined) v.night = clampN(num(opts.night, 0), 0, 1.0);
      if (opts.sun) {
        if (opts.sun.x !== undefined) v.sunX = clampN(num(opts.sun.x, 78), 0, 100) / 100;
        if (opts.sun.y !== undefined) v.sunY = clampN(num(opts.sun.y, 92), 0, 100) / 100;
        if (opts.sun.glow) v.glow = opts.sun.glow;
      }
    },
    applyPreset(name: 'day' | 'sunset' | 'night'): void {
      const preset = SKY_PRESETS[name];
      if (preset) this.update(preset);
    },
    applyBlend(from: SkyAtmosphere, to: SkyAtmosphere, progress: number): void {
      const fromPreset = SKY_PRESETS[from];
      const toPreset = SKY_PRESETS[to];
      this.update({
        background: blendColor(fromPreset.background, toPreset.background, progress),
        baseColor: blendColor(fromPreset.baseColor, toPreset.baseColor, progress),
        accentColor: blendColor(fromPreset.accentColor, toPreset.accentColor, progress),
        density: blendValue(fromPreset.density, toPreset.density, progress),
        speed: blendValue(fromPreset.speed, toPreset.speed, progress),
        size: blendValue(fromPreset.size, toPreset.size, progress),
        altitude: blendValue(fromPreset.altitude, toPreset.altitude, progress),
        night: blendValue(fromPreset.night, toPreset.night, progress),
        sun: {
          x: blendValue(fromPreset.sun.x, toPreset.sun.x, progress),
          y: blendValue(fromPreset.sun.y, toPreset.sun.y, progress),
          glow: blendColor(fromPreset.sun.glow, toPreset.sun.glow, progress),
        },
      });
    },
  };
}
