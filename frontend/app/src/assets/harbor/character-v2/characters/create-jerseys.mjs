// Builds one gltf/Jersey_<team>.glb per entry of KITS: a football shirt as a torso of its own, with
// its colours, neck, cuffs and piping. No crests, makers or sponsors: they are registered marks of
// their owners, so the shirts carry none (a kit may still list `marks` of its own artwork).
//
// A class of the avatar is one GLB on the shared Rig_Medium skeleton, and a torso is three meshes:
// Body, ArmLeft and ArmRight. This one has the shirt (cloth with colours per area) and the bare
// skin of the neck, forearms and hands, all skinned to the same bones as the other classes, so it
// moves with every animation. The Head and Legs of the Knight stay in the file, hidden by the
// avatar as for any class, so the model keeps the height the avatar scene expects.
//
// Run from the frontend root:  node src/assets/harbor/character-v2/characters/create-jerseys.mjs
import fs from 'node:fs';
import * as T from 'three';
import { GLTFExporter } from 'three/examples/jsm/exporters/GLTFExporter.js';
import { loadContactRig } from '../../../ranking/animations/retarget-contact.mjs';
import { embedTextures, writePng } from './jersey-glb-tools.mjs';

const SOURCE = 'src/assets/harbor/character-v2/characters/gltf/Knight.glb';
const OUT = 'src/assets/harbor/character-v2/characters/gltf/';

/**
 * The shirts. `neck` is 'v' or 'round', `cuffFrom` the share of the sleeve where the cuff starts,
 * `matte` drops the shine and the light of its own, `sidePanels` paints the sides under the arms, `piping` draws the thin lines from the collar to
 * the hem, `sash` is the colour of a band across the shirt, which the lower half of the collar
 * shares, and `cuffStripes` turns the cuff into that many stripes of it. Each mark is
 * { name, image, x, y, width, glow }: seen from the front +x is the right, so the crest sits over
 * the heart of the player.
 */
const KITS = [
  {
    id: 'Belgrano',
    cloth: '#5aa1cb',
    trim: '#0d0f14',
    neck: 'v',
    cuffFrom: 0.62,
    sidePanels: true,
    piping: false,
    marks: () => [],
  },
  {
    id: 'Independiente',
    cloth: '#c02527',
    trim: '#ffffff',
    neck: 'round',
    cuffFrom: 0.8,
    sidePanels: false,
    piping: true,
    marks: () => [],
  },
  {
    id: 'River',
    cloth: '#ffffff',
    trim: '#0d0f14',
    sash: '#aa0b28',
    neck: 'round',
    cuffFrom: 0.72,
    cuffStripes: 3,
    sidePanels: false,
    piping: true,
    marks: () => [],
  },
  {
    id: 'MercadoLibre',
    // Deeper than the #ffe600 of the brand: the tone mapping of the scenes bleaches a bright yellow.
    cloth: '#ffd500',
    trim: '#ffd500',
    matte: true,
    neck: 'round',
    cuffFrom: 0.8,
    sidePanels: false,
    piping: false,
    marks: () => [],
  },
];

const SKIN = new T.Color('#e6b896');
const WHITE = new T.Color('#ffffff');

// The exporter reads the buffers with the browser FileReader.
globalThis.FileReader = class {
  readAsArrayBuffer(blob) {
    blob.arrayBuffer().then(result => {
      this.result = result;
      this.onloadend?.();
    });
  }
  readAsDataURL(blob) {
    blob.arrayBuffer().then(buffer => {
      this.result =
        'data:application/octet-stream;base64,' + Buffer.from(buffer).toString('base64');
      this.onloadend?.();
    });
  }
};

async function buildKit(kit) {
  const CLOTH = new T.Color(kit.cloth);
  const TRIM = new T.Color(kit.trim);
  const SASH = new T.Color(kit.sash ?? kit.trim);
  const rig = await loadContactRig(fs.readFileSync(SOURCE));
  rig.updateMatrixWorld(true);
  const bone = name => rig.getObjectByName(name);
  const boneWorldPosition = name => bone(name).getWorldPosition(new T.Vector3());

  let skinned;
  rig.traverse(o => {
    if (o.isSkinnedMesh && !skinned) skinned = o;
  });
  const skeleton = skinned.skeleton;
  const boneIndex = name => skeleton.bones.findIndex(b => b.name === name);

  // Joints of the skeleton in its bind pose: where the shirt hangs and where the arms bend.
  const Y = {
    hips: boneWorldPosition('hips').y,
    spine: boneWorldPosition('spine').y,
    chest: boneWorldPosition('chest').y,
    head: boneWorldPosition('head').y,
  };
  const SHOULDER = boneWorldPosition('upperarml');
  const ELBOW = boneWorldPosition('lowerarml');
  const WRIST = boneWorldPosition('wristl');
  const HAND = boneWorldPosition('handl');
  const ARM_Y = SHOULDER.y;

  const smooth = x => x * x * (3 - 2 * x);
  const clamp01 = x => Math.min(1, Math.max(0, x));
  const lerp = (a, b, t) => a + (b - a) * t;

  /** A profile given by rows [y, ...values], eased between rows. */
  const profile = rows => y => {
    if (y <= rows[0][0]) return rows[0].slice(1);
    for (let i = 1; i < rows.length; i++) {
      if (y <= rows[i][0]) {
        const k = smooth((y - rows[i - 1][0]) / (rows[i][0] - rows[i - 1][0]));
        return rows[i - 1].slice(1).map((v, c) => lerp(v, rows[i][c + 1], k));
      }
    }
    return rows[rows.length - 1].slice(1);
  };

  // Section of the shirt body: half width, depth to the front, depth to the back.
  const HEM = 0.5;
  const NECK_TOP = 1.27;
  const body = profile([
    [HEM, 0.31, 0.24, 0.24],
    [0.64, 0.3, 0.225, 0.225],
    [0.8, 0.285, 0.215, 0.215],
    [0.96, 0.315, 0.24, 0.235],
    [1.08, 0.335, 0.255, 0.245],
    [1.16, 0.3, 0.225, 0.21],
    [1.22, 0.2, 0.17, 0.16],
    [NECK_TOP, 0.15, 0.14, 0.135],
  ]);
  /** Under this height the sides are a black panel; above it, the arm. */
  const ARMPIT = 1.04;
  /** The neck line: the V starts here at the front and the collar band covers the top rows. */
  const V_APEX = 1.02;
  const V_TOP = 1.235;
  const V_HALF_TOP = 0.165;
  const COLLAR_FROM = kit.neck === 'v' ? 1.225 : Infinity;
  /** The edge of a round neck: high at the back, dipping in a U at the front. */
  const neckLine = angle => 1.275 - 0.03 * ((Math.cos(angle) + 1) / 2) ** 1.5;
  const COLLAR_WIDTH = 0.05;

  /** Skin weights from a list of [bone, weight]; at most four, normalised. */
  const weights = list => {
    const total = list.reduce((n, [, w]) => n + w, 0) || 1;
    const kept = list.filter(([, w]) => w > 0.001).slice(0, 4);
    const ids = [0, 0, 0, 0];
    const w = [0, 0, 0, 0];
    kept.forEach(([name, value], i) => {
      ids[i] = boneIndex(name);
      w[i] = value / total;
    });
    return { ids, w };
  };

  /** The torso follows the hips, the spine and the chest by height, and the neck follows the head. */
  const torsoWeights = y => {
    if (y <= Y.spine) {
      const t = smooth(clamp01((y - Y.hips) / (Y.spine - Y.hips)));
      return weights([
        ['hips', 1 - t],
        ['spine', t],
      ]);
    }
    if (y <= Y.chest) {
      const t = smooth(clamp01((y - Y.spine) / (Y.chest - Y.spine)));
      return weights([
        ['spine', 1 - t],
        ['chest', t],
      ]);
    }
    const t = smooth(clamp01((y - Y.chest) / (Y.head - Y.chest + 0.05)));
    return weights([
      ['chest', 1 - t * 0.7],
      ['head', t * 0.7],
    ]);
  };

  /** An arm piece follows the chest at the shoulder, then the bones of the arm along it. */
  const armWeights = (side, x) => {
    const s = side === 'l' ? 'l' : 'r';
    const a = Math.abs(x);
    const chestShare = 1 - smooth(clamp01((a - 0.12) / (SHOULDER.x - 0.05)));
    if (a < ELBOW.x - 0.04) {
      return weights([
        ['chest', chestShare],
        ['upperarm' + s, 1 - chestShare],
      ]);
    }
    if (a < ELBOW.x + 0.04) {
      const t = smooth(clamp01((a - (ELBOW.x - 0.04)) / 0.08));
      return weights([
        ['upperarm' + s, 1 - t],
        ['lowerarm' + s, t],
      ]);
    }
    if (a < WRIST.x - 0.03) return weights([['lowerarm' + s, 1]]);
    if (a < WRIST.x + 0.04) {
      const t = smooth(clamp01((a - (WRIST.x - 0.03)) / 0.07));
      return weights([
        ['lowerarm' + s, 1 - t],
        ['hand' + s, t],
      ]);
    }
    return weights([['hand' + s, 1]]);
  };

  /** Accumulates quads as separate vertices, so every area keeps its own colour and edge. */
  class Mesher {
    constructor() {
      this.p = [];
      this.n = [];
      this.c = [];
      this.si = [];
      this.sw = [];
      this.index = [];
      this.uv = [];
    }
    vertex(point, normal, color, w, uv = null) {
      if (uv) this.uv.push(...uv);
      this.p.push(point.x, point.y, point.z);
      this.n.push(normal.x, normal.y, normal.z);
      this.c.push(color.r, color.g, color.b);
      this.si.push(...w.ids);
      this.sw.push(...w.w);
      return this.p.length / 3 - 1;
    }
    quad(a, b, c, d) {
      this.index.push(a, b, c, a, c, d);
    }
    mesh(name, material) {
      const g = new T.BufferGeometry();
      g.setAttribute('position', new T.Float32BufferAttribute(this.p, 3));
      g.setAttribute('normal', new T.Float32BufferAttribute(this.n, 3));
      g.setAttribute('color', new T.Float32BufferAttribute(this.c, 3));
      g.setAttribute('skinIndex', new T.Uint16BufferAttribute(this.si, 4));
      g.setAttribute('skinWeight', new T.Float32BufferAttribute(this.sw, 4));
      if (this.uv.length) g.setAttribute('uv', new T.Float32BufferAttribute(this.uv, 2));
      g.setIndex(this.index);
      const mesh = new T.SkinnedMesh(g, material);
      mesh.name = name;
      mesh.bind(skeleton, skinned.bindMatrix);
      return mesh;
    }
  }

  // ---- The shirt body ------------------------------------------------------------------------
  const SEGMENTS = 60;
  const ROWS = 48;
  const cloth = new Mesher();
  const trim = new Mesher();
  const vNormal = new T.Vector3();
  const point = new T.Vector3();

  /** Colour of a spot of the body: a trim panel, the collar band, or cloth. The V has its own mesh. */
  const bodyColor = (y, angle) => {
    const side = Math.abs(Math.sin(angle));
    if (y >= COLLAR_FROM) return TRIM;
    if (kit.sidePanels && y < ARMPIT && side > 0.86) return TRIM;
    return CLOTH;
  };

  for (let r = 0; r < ROWS; r++) {
    const y0 = lerp(HEM, NECK_TOP, r / ROWS);
    const y1 = lerp(HEM, NECK_TOP, (r + 1) / ROWS);
    for (let s = 0; s < SEGMENTS; s++) {
      const a0 = (s / SEGMENTS) * Math.PI * 2;
      const a1 = ((s + 1) / SEGMENTS) * Math.PI * 2;
      const ids = [];
      // The colour of the quad is the one of its centre, so every area has a clean edge.
      const color = bodyColor((y0 + y1) / 2, (a0 + a1) / 2);
      // A round neck is open: the cloth stops under the collar, which covers its stepped edge.
      if (kit.neck === 'round' && (y0 + y1) / 2 > neckLine((a0 + a1) / 2) - 0.02) continue;
      const mesher = color === TRIM ? trim : cloth;
      for (const [y, a] of [
        [y0, a0],
        [y0, a1],
        [y1, a1],
        [y1, a0],
      ]) {
        const [rx, rf, rb] = body(y);
        const cos = Math.cos(a);
        const rz = cos >= 0 ? rf : rb;
        point.set(rx * Math.sin(a), y, rz * cos);
        vNormal.set(Math.sin(a) / rx, 0.12, cos / rz).normalize();
        ids.push(mesher.vertex(point, vNormal, color, torsoWeights(y)));
      }
      mesher.quad(...ids);
    }
  }

  // The V neck: a piece a hair above the front of the shirt, narrowing to the apex.
  if (kit.neck === 'v') {
    const V_ROWS = 14;
    const V_COLS = 8;
    const rows = [];
    for (let i = 0; i <= V_ROWS; i++) {
      const y = lerp(V_APEX, V_TOP + 0.01, i / V_ROWS);
      const half = V_HALF_TOP * clamp01((y - V_APEX) / (V_TOP - V_APEX));
      const [rx, rf] = body(y);
      const row = [];
      for (let j = 0; j <= V_COLS; j++) {
        const x = lerp(-half, half, j / V_COLS);
        const z = rf * Math.sqrt(Math.max(0, 1 - (x / rx) ** 2));
        vNormal.set(x / (rx * rx), 0.12, z / (rf * rf)).normalize();
        point.set(x, y, z).addScaledVector(vNormal, 0.006);
        row.push(trim.vertex(point, vNormal, TRIM, torsoWeights(y)));
      }
      rows.push(row);
    }
    for (let i = 0; i < V_ROWS; i++) {
      for (let j = 0; j < V_COLS; j++) {
        trim.quad(rows[i][j], rows[i][j + 1], rows[i + 1][j + 1], rows[i + 1][j]);
      }
    }
  }

  // The round collar: a soft ring that follows the neck line, a little raised in the middle.
  if (kit.neck === 'round') {
    const AROUND_NECK = 72;
    const ACROSS = [
      [0, 0.004, SASH],
      [0.35, 0.012, SASH],
      [0.35, 0.012, TRIM],
      [1, 0.004, TRIM],
    ];
    const rows = ACROSS.map(([share, lift, color]) =>
      Array.from({ length: AROUND_NECK + 1 }, (_, k) => {
        const a = (k / AROUND_NECK) * Math.PI * 2;
        const y = neckLine(a) - COLLAR_WIDTH * (1 - share);
        const [rx, rf, rb] = body(y);
        const cos = Math.cos(a);
        const rz = cos >= 0 ? rf : rb;
        vNormal.set(Math.sin(a) / rx, 0.12, cos / rz).normalize();
        point.set(rx * Math.sin(a), y, rz * cos).addScaledVector(vNormal, lift);
        return trim.vertex(point, vNormal, color, torsoWeights(y));
      }),
    );
    for (let r = 0; r < rows.length - 1; r++) {
      for (let k = 0; k < AROUND_NECK; k++) {
        trim.quad(rows[r][k], rows[r][k + 1], rows[r + 1][k + 1], rows[r + 1][k]);
      }
    }
  }

  /** How far from the middle the piping runs, which is also the seam of the sleeve. */
  const along = profile([
    [HEM, 0.262],
    [0.8, 0.25],
    [1.0, 0.272],
    [1.1, 0.225],
    [1.17, 0.16],
  ]);

  // The sash: from the shoulder down to the far hip, a hair above the cloth, the same at the back.
  // Up top it stops at the seam of the sleeve, and low down it wraps round the side.
  const sash = new Mesher();
  if (kit.sash) {
    const LEVELS = 60;
    const ACROSS_BAND = 24;
    const HALF_WIDTH = 0.4;
    const middle = y => 0.41 + 2 * (y - 1.02);
    for (const face of [1, -1]) {
      const rows = [];
      for (let i = 0; i <= LEVELS; i++) {
        // The band ends under the collar, which sits lower at the front.
        const y = lerp(HEM, face > 0 ? 1.22 : 1.25, i / LEVELS);
        const [rx, rf, rb] = body(y);
        const rz = face > 0 ? rf : rb;
        const right = Math.min(middle(y) + HALF_WIDTH, along(y)[0] / rx);
        const left = Math.min(Math.max(middle(y) - HALF_WIDTH, -1), right);
        const row = [];
        for (let j = 0; j <= ACROSS_BAND; j++) {
          const a = lerp(Math.asin(left), Math.asin(right), j / ACROSS_BAND);
          vNormal.set(Math.sin(a) / rx, 0.12, (face * Math.cos(a)) / rz).normalize();
          point.set(rx * Math.sin(a), y, face * rz * Math.cos(a)).addScaledVector(vNormal, 0.003);
          row.push(sash.vertex(point, vNormal, SASH, torsoWeights(y)));
        }
        rows.push(row);
      }
      for (let i = 0; i < LEVELS; i++) {
        for (let j = 0; j < ACROSS_BAND; j++) {
          sash.quad(rows[i][j], rows[i][j + 1], rows[i + 1][j + 1], rows[i + 1][j]);
        }
      }
    }
  }

  // Piping: a thin line from the collar out to the arm and down to the hem, front and back.
  if (kit.piping) {
    const STEPS = 40;
    const WIDTH = 0.0075;
    for (const side of [-1, 1]) {
      for (const face of [1, -1]) {
        const rows = [];
        for (let i = 0; i <= STEPS; i++) {
          // Each line ends under the collar, which sits lower at the front.
          const y = lerp(HEM, face > 0 ? 1.205 : 1.23, i / STEPS);
          const [rx, rf, rb] = body(y);
          const rz = face > 0 ? rf : rb;
          const row = [];
          for (const offset of [-WIDTH, WIDTH]) {
            const x = side * along(y)[0] + offset;
            const z = face * rz * Math.sqrt(Math.max(0, 1 - (x / rx) ** 2));
            vNormal.set(x / (rx * rx), 0.12, z / (rz * rz)).normalize();
            point.set(x, y, z).addScaledVector(vNormal, 0.005);
            row.push(trim.vertex(point, vNormal, TRIM, torsoWeights(y)));
          }
          rows.push(row);
        }
        for (let i = 0; i < STEPS; i++) {
          trim.quad(rows[i][0], rows[i][1], rows[i + 1][1], rows[i + 1][0]);
        }
      }
    }
  }

  // The marks: patches that follow the curve of the chest, a hair above the cloth.
  const stamp = (image, centreX, centreY, width) => {
    const height = (width * image.height) / image.width;
    const mesher = new Mesher();
    const GRID = 10;
    const rows = [];
    for (let i = 0; i <= GRID; i++) {
      const row = [];
      for (let j = 0; j <= GRID; j++) {
        const u = j / GRID;
        const v = i / GRID;
        const x = centreX + (u - 0.5) * width;
        const y = centreY + (0.5 - v) * height;
        const [rx, rf] = body(y);
        const z = rf * Math.sqrt(Math.max(0, 1 - (x / rx) ** 2));
        vNormal.set(x / (rx * rx), 0.12, z / (rf * rf)).normalize();
        point.set(x, y, z).addScaledVector(vNormal, 0.009);
        row.push(mesher.vertex(point, vNormal, WHITE, torsoWeights(y), [u, v]));
      }
      rows.push(row);
    }
    for (let i = 0; i < GRID; i++) {
      for (let j = 0; j < GRID; j++) {
        mesher.quad(rows[i + 1][j], rows[i + 1][j + 1], rows[i][j + 1], rows[i][j]);
      }
    }
    return mesher;
  };
  const stamps = kit.marks().map(mark => ({
    ...mark,
    mesher: stamp(mark.image, mark.x, mark.y, mark.width),
  }));

  // ---- Sleeves, with the cuff, and the bare arms ---------------------------------------------
  const AROUND = 28;
  /** Whether a quad of [point, normal] corners winds towards its own normals. */
  const facesOut = ([a, b, c, d]) => {
    const area = b[0].clone().sub(a[0]).cross(c[0].clone().sub(a[0]));
    area.add(c[0].clone().sub(a[0]).cross(d[0].clone().sub(a[0])));
    return area.dot(a[1].clone().add(c[1])) >= 0;
  };
  const tube = (meshers, side, x0, x1, radiusAt, colorAt, rings, cap) => {
    const sign = side === 'l' ? 1 : -1;
    const centre = x =>
      new T.Vector3(sign * x, ARM_Y, lerp(0, -0.014, smooth(clamp01((x - SHOULDER.x) / 0.3))));
    const n = new T.Vector3();
    const p = new T.Vector3();
    const ring = (x, i, shrink = 1) => {
      const out = [];
      const c = centre(x);
      for (let k = 0; k <= AROUND; k++) {
        const a = (k / AROUND) * Math.PI * 2;
        n.set(0, Math.cos(a), Math.sin(a));
        p.copy(c).addScaledVector(n, radiusAt(x) * shrink);
        out.push([p.clone(), n.clone()]);
      }
      return out;
    };
    const total = rings + (cap ? 3 : 0);
    for (let i = 0; i < total; i++) {
      const t0 = i / rings;
      const t1 = (i + 1) / rings;
      const xa = lerp(x0, x1, Math.min(1, t0));
      const xb = lerp(x0, x1, Math.min(1, t1));
      const sa = i < rings ? 1 : Math.cos(((i - rings) / 3) * Math.PI * 0.5);
      const sb = i < rings ? 1 : Math.cos(((i - rings + 1) / 3) * Math.PI * 0.5);
      const capShift = i >= rings ? ((i - rings) / 3) * (x1 - x0) * 0.16 : 0;
      const capShiftB = i >= rings ? ((i - rings + 1) / 3) * (x1 - x0) * 0.16 : 0;
      const ra = ring(xa + (i >= rings ? capShift : 0) * 1, i, Math.max(0.12, sa));
      const rb = ring(xb + (i >= rings ? capShiftB : 0) * 1, i, Math.max(0.12, sb));
      const color = colorAt((xa + xb) / 2);
      const mesher = color === CLOTH ? meshers.cloth : meshers.trim;
      const wa = armWeights(side, xa);
      const wb = armWeights(side, xb);
      for (let k = 0; k < AROUND; k++) {
        const ids = [
          mesher.vertex(ra[k][0], ra[k][1], color, wa),
          mesher.vertex(ra[k + 1][0], ra[k + 1][1], color, wa),
          mesher.vertex(rb[k + 1][0], rb[k + 1][1], color, wb),
          mesher.vertex(rb[k][0], rb[k][1], color, wb),
        ];
        // Mirrored arms turn the other way: the skin is one-sided and must face out on both.
        if (!facesOut([ra[k], ra[k + 1], rb[k + 1], rb[k]])) ids.reverse();
        mesher.quad(...ids);
      }
    }
  };

  const skin = new Mesher();
  const hand = (side, x, radius) => {
    const sign = side === 'l' ? 1 : -1;
    const LATITUDES = 14;
    const centre = new T.Vector3(sign * x, ARM_Y, -0.014);
    const at = (lat, k) => {
      const polar = (lat / LATITUDES) * Math.PI;
      const a = (k / AROUND) * Math.PI * 2;
      const n = new T.Vector3(
        sign * Math.cos(polar),
        Math.sin(polar) * Math.cos(a),
        Math.sin(polar) * Math.sin(a),
      );
      return [centre.clone().addScaledVector(n, radius), n];
    };
    for (let lat = 0; lat < LATITUDES; lat++) {
      for (let k = 0; k < AROUND; k++) {
        const corners = [at(lat, k), at(lat, k + 1), at(lat + 1, k + 1), at(lat + 1, k)];
        if (!facesOut(corners)) corners.reverse();
        skin.quad(
          ...corners.map(([p, n]) => skin.vertex(p, n, SKIN, armWeights(side, Math.abs(p.x)))),
        );
      }
    }
  };
  const SLEEVE_FROM = 0.1;
  const SLEEVE_TO = ELBOW.x + 0.02;
  const CUFF_FROM = lerp(SLEEVE_FROM, SLEEVE_TO, kit.cuffFrom);
  /** A plain cuff in the trim colour, or stripes with the cloth between them and at both ends. */
  const CUFF_RINGS = kit.cuffStripes ? kit.cuffStripes * 2 + 1 : 4;
  const cuffColor = x => {
    if (!kit.cuffStripes) return TRIM;
    const slice = Math.floor(((x - CUFF_FROM) / (SLEEVE_TO - CUFF_FROM)) * CUFF_RINGS);
    return slice % 2 ? SASH : CLOTH;
  };
  const sleeveRadius = x => lerp(0.135, 0.15, clamp01((x - SHOULDER.x) / (SLEEVE_TO - SHOULDER.x)));
  for (const side of ['l', 'r']) {
    // Sleeve: loose, a little wider at the hem, with the cuff in the trim colour.
    tube({ cloth, trim }, side, SLEEVE_FROM, CUFF_FROM, sleeveRadius, () => CLOTH, 10, false);
    tube({ cloth, trim }, side, CUFF_FROM, SLEEVE_TO, sleeveRadius, cuffColor, CUFF_RINGS, false);
    // Forearm: starts inside the sleeve and narrows to the wrist.
    tube(
      { cloth: skin, trim: skin },
      side,
      ELBOW.x - 0.06,
      WRIST.x,
      x => lerp(0.115, 0.1, clamp01((x - ELBOW.x) / (WRIST.x - ELBOW.x))),
      () => SKIN,
      10,
      false,
    );
    // Hand: a ball, as the hands of the rest of the characters.
    hand(side, (WRIST.x + HAND.x) / 2, 0.105);
  }

  // Neck: a short skin cylinder inside the collar, so there is no hole under the head.
  {
    const NECK_SEGMENTS = 24;
    const neckWeights = weights([
      ['chest', 0.4],
      ['head', 0.6],
    ]);
    for (let k = 0; k < NECK_SEGMENTS; k++) {
      const a0 = (k / NECK_SEGMENTS) * Math.PI * 2;
      const a1 = ((k + 1) / NECK_SEGMENTS) * Math.PI * 2;
      const ids = [];
      for (const [y, a] of [
        [1.14, a0],
        [1.14, a1],
        [1.34, a1],
        [1.34, a0],
      ]) {
        point.set(Math.sin(a) * 0.115, y, Math.cos(a) * 0.1);
        vNormal.set(Math.sin(a), 0, Math.cos(a)).normalize();
        ids.push(skin.vertex(point, vNormal, SKIN, neckWeights));
      }
      skin.quad(...ids);
    }
  }

  // Under a round neck the open collar shows skin, not the inside of the shirt.
  if (kit.neck === 'round') {
    const CHEST_ROWS = 10;
    const CHEST_AROUND = 36;
    for (let r = 0; r < CHEST_ROWS; r++) {
      const y0 = lerp(1.06, 1.3, r / CHEST_ROWS);
      const y1 = lerp(1.06, 1.3, (r + 1) / CHEST_ROWS);
      for (let k = 0; k < CHEST_AROUND; k++) {
        const a0 = (k / CHEST_AROUND) * Math.PI * 2;
        const a1 = ((k + 1) / CHEST_AROUND) * Math.PI * 2;
        const ids = [];
        for (const [y, a] of [
          [y0, a0],
          [y0, a1],
          [y1, a1],
          [y1, a0],
        ]) {
          const [rx, rf, rb] = body(y);
          const cos = Math.cos(a);
          const rz = (cos >= 0 ? rf : rb) * 0.95;
          point.set(rx * 0.95 * Math.sin(a), y, rz * cos);
          vNormal.set(Math.sin(a) / rx, 0.3, cos / rz).normalize();
          ids.push(skin.vertex(point, vNormal, SKIN, torsoWeights(y)));
        }
        skin.quad(...ids);
      }
    }
  }

  // ---- Assemble the model and write it ------------------------------------------------------
  const clothMaterial = new T.MeshStandardMaterial({
    name: 'Jersey_Cloth',
    vertexColors: true,
    roughness: kit.matte ? 0.95 : 0.7,
    metalness: 0,
    side: T.DoubleSide,
    // A light of its own, in the colour of the cloth: sunsets and arenas must not turn it grey.
    emissive: CLOTH.clone().multiplyScalar(kit.matte ? 0 : 0.12),
  });
  const trimMaterial = new T.MeshStandardMaterial({
    name: 'Jersey_Trim',
    vertexColors: true,
    roughness: kit.matte ? 0.95 : 0.6,
    metalness: 0,
    side: T.DoubleSide,
  });
  const sashMaterial = new T.MeshStandardMaterial({
    name: 'Jersey_Sash',
    vertexColors: true,
    roughness: 0.85,
    metalness: 0,
    side: T.DoubleSide,
  });
  const skinMaterial = new T.MeshStandardMaterial({
    name: 'Jersey_Skin',
    vertexColors: true,
    roughness: 1,
    metalness: 0,
  });

  const parent = skinned.parent;
  // Out go the armor of the Knight (torso, arms, cape and helmet); in come the shirt and the skin.
  for (const mesh of [...parent.children]) {
    if (/_(Body|ArmLeft|ArmRight|Cape|Helmet|HelmetVisor)$/.test(mesh.name)) parent.remove(mesh);
  }
  parent.add(cloth.mesh(`Jersey_${kit.id}_Body`, clothMaterial));
  parent.add(trim.mesh(`Jersey_${kit.id}_Trim`, trimMaterial));
  parent.add(skin.mesh(`Jersey_${kit.id}_ArmSkin`, skinMaterial));
  if (kit.sash) parent.add(sash.mesh(`Jersey_${kit.id}_Sash`, sashMaterial));
  for (const { name, mesher } of stamps) {
    const material = new T.MeshStandardMaterial({
      name: 'Jersey_Logo_' + name,
      vertexColors: true,
      roughness: kit.matte ? 0.95 : 0.7,
      metalness: 0,
      transparent: true,
    });
    parent.add(mesher.mesh(`Jersey_${kit.id}_${name}`, material));
  }

  const exporter = new GLTFExporter();
  const glb = await new Promise((resolve, reject) =>
    exporter.parse(rig, resolve, reject, { binary: true, onlyVisible: false }),
  );
  const textures = Object.fromEntries(
    stamps.map(({ name, image, glow }) => ['Jersey_Logo_' + name, { png: writePng(image), glow }]),
  );
  const file = embedTextures(Buffer.from(glb), textures);
  fs.writeFileSync(`${OUT}Jersey_${kit.id}.glb`, file);
  console.log(`Jersey_${kit.id}.glb`, file.length, 'bytes');
}

for (const kit of KITS) await buildKit(kit);
