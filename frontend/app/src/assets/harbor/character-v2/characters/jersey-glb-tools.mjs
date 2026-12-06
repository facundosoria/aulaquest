// Offline helpers of create-jerseys.mjs: read and write PNG files, prepare the logos, and
// embed them in a GLB. The project has no image library, and the three.js exporter needs a browser
// canvas for textures, so the images go into the finished file directly.
import fs from 'node:fs';
import zlib from 'node:zlib';

const SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

function paeth(a, b, c) {
  const p = a + b - c;
  const pa = Math.abs(p - a);
  const pb = Math.abs(p - b);
  const pc = Math.abs(p - c);
  if (pa <= pb && pa <= pc) return a;
  return pb <= pc ? b : c;
}

/** Reads an 8-bit, non-interlaced PNG into RGBA bytes. */
export function readPng(path) {
  const file = fs.readFileSync(path);
  if (!file.subarray(0, 8).equals(SIGNATURE)) throw new Error(path + ' is not a PNG');
  let width = 0;
  let height = 0;
  let colorType = 0;
  let palette = null;
  let alphas = null;
  const data = [];
  for (let at = 8; at < file.length;) {
    const length = file.readUInt32BE(at);
    const type = file.toString('latin1', at + 4, at + 8);
    const body = file.subarray(at + 8, at + 8 + length);
    if (type === 'IHDR') {
      width = body.readUInt32BE(0);
      height = body.readUInt32BE(4);
      colorType = body[9];
      if (body[8] !== 8 || body[12] !== 0) throw new Error(path + ': unsupported PNG');
    } else if (type === 'PLTE') palette = body;
    else if (type === 'tRNS') alphas = body;
    else if (type === 'IDAT') data.push(body);
    at += 12 + length;
  }
  const channels = { 0: 1, 2: 3, 3: 1, 4: 2, 6: 4 }[colorType];
  const raw = zlib.inflateSync(Buffer.concat(data));
  const stride = width * channels;
  const rows = Buffer.alloc(stride * height);
  for (let y = 0; y < height; y++) {
    const filter = raw[y * (stride + 1)];
    const line = y * (stride + 1) + 1;
    for (let x = 0; x < stride; x++) {
      const left = x >= channels ? rows[y * stride + x - channels] : 0;
      const up = y > 0 ? rows[(y - 1) * stride + x] : 0;
      const corner = y > 0 && x >= channels ? rows[(y - 1) * stride + x - channels] : 0;
      const predicted = [0, left, up, (left + up) >> 1, paeth(left, up, corner)][filter];
      rows[y * stride + x] = (raw[line + x] + predicted) & 255;
    }
  }
  const pixels = Buffer.alloc(width * height * 4);
  for (let i = 0; i < width * height; i++) {
    const s = i * channels;
    const d = i * 4;
    if (colorType === 3) {
      const entry = rows[s];
      palette.copy(pixels, d, entry * 3, entry * 3 + 3);
      pixels[d + 3] = alphas && entry < alphas.length ? alphas[entry] : 255;
    } else if (colorType === 6 || colorType === 2) {
      rows.copy(pixels, d, s, s + 3);
      pixels[d + 3] = colorType === 6 ? rows[s + 3] : 255;
    } else {
      pixels.fill(rows[s], d, d + 3);
      pixels[d + 3] = colorType === 4 ? rows[s + 1] : 255;
    }
  }
  return { width, height, pixels };
}

function chunk(type, body) {
  const head = Buffer.from(type, 'latin1');
  const length = Buffer.alloc(4);
  length.writeUInt32BE(body.length);
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(zlib.crc32(Buffer.concat([head, body])));
  return Buffer.concat([length, head, body, crc]);
}

/** Writes RGBA bytes as a PNG, into a buffer. */
export function writePng({ width, height, pixels }) {
  const header = Buffer.alloc(13);
  header.writeUInt32BE(width, 0);
  header.writeUInt32BE(height, 4);
  header[8] = 8;
  header[9] = 6;
  const raw = Buffer.alloc((width * 4 + 1) * height);
  for (let y = 0; y < height; y++) {
    pixels.copy(raw, y * (width * 4 + 1) + 1, y * width * 4, (y + 1) * width * 4);
  }
  return Buffer.concat([
    SIGNATURE,
    chunk('IHDR', header),
    chunk('IDAT', zlib.deflateSync(raw, { level: 9 })),
    chunk('IEND', Buffer.alloc(0)),
  ]);
}

function crop(image, left, top, right, bottom) {
  const width = right - left + 1;
  const height = bottom - top + 1;
  const pixels = Buffer.alloc(width * height * 4);
  for (let y = 0; y < height; y++) {
    const from = ((y + top) * image.width + left) * 4;
    image.pixels.copy(pixels, y * width * 4, from, from + width * 4);
  }
  return { width, height, pixels };
}

/** The box of the pixels that `isInk` accepts, as [left, top, right, bottom]. */
function inkBox(image, isInk) {
  let box = [image.width, image.height, -1, -1];
  for (let y = 0; y < image.height; y++) {
    for (let x = 0; x < image.width; x++) {
      const i = (y * image.width + x) * 4;
      if (!isInk(image.pixels[i], image.pixels[i + 1], image.pixels[i + 2], image.pixels[i + 3])) {
        continue;
      }
      box = [Math.min(box[0], x), Math.min(box[1], y), Math.max(box[2], x), Math.max(box[3], y)];
    }
  }
  return box;
}

const luminance = (r, g, b) => (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255;
const lerpByte = (a, b, t) => a + (b - a) * t;

/** An image with its own transparency, trimmed to what can be seen. */
export function trimToAlpha(image) {
  return crop(image, ...inkBox(image, (_r, _g, _b, a) => a > 40));
}

/**
 * A one-colour logo as a stamp: the dark ink in `color`, anything light or transparent see-through,
 * so it prints on the cloth with no box round it. Trimmed to the ink.
 */
export function inkLogo(image, [red, green, blue]) {
  const out = Buffer.from(image.pixels);
  for (let i = 0; i < out.length; i += 4) {
    const ink = (1 - luminance(out[i], out[i + 1], out[i + 2])) * (out[i + 3] / 255);
    out[i] = red;
    out[i + 1] = green;
    out[i + 2] = blue;
    out[i + 3] = Math.round(ink * 255);
  }
  const stamp = { ...image, pixels: out };
  const box = inkBox(stamp, (_r, _g, _b, a) => a > 40);
  return crop(stamp, ...box);
}

/**
 * A mark on a sheet of one colour: the sheet reached from the corners turns see-through, up to the
 * outline, whose soft edge takes the colour `edge`. What the outline encloses stays. Trimmed to what
 * is left.
 */
export function cutOut(image, edge) {
  const { width, height } = image;
  const pixels = Buffer.from(image.pixels);
  const sheet = pixels.subarray(0, 3).toJSON().data;
  const seen = new Uint8Array(width * height);
  const pending = [0, width - 1, (height - 1) * width, height * width - 1];
  while (pending.length) {
    const at = pending.pop();
    if (seen[at]) continue;
    const i = at * 4;
    const away = Math.max(...sheet.map((value, c) => Math.abs(pixels[i + c] - value))) / 255;
    if (away > 0.5) continue;
    seen[at] = 1;
    pixels[i] = edge[0];
    pixels[i + 1] = edge[1];
    pixels[i + 2] = edge[2];
    pixels[i + 3] = Math.round(255 * Math.min(1, away * 2));
    const x = at % width;
    if (x > 0) pending.push(at - 1);
    if (x < width - 1) pending.push(at + 1);
    if (at >= width) pending.push(at - width);
    if (at < width * (height - 1)) pending.push(at + width);
  }
  return trimToAlpha({ width, height, pixels });
}

/** A stamp with a border of `radius` pixels in `color`, so it reads over any colour of the cloth. */
export function outlined(image, radius, [red, green, blue]) {
  const width = image.width + radius * 2;
  const height = image.height + radius * 2;
  const pixels = Buffer.alloc(width * height * 4);
  const alphaAt = (x, y) =>
    x < 0 || y < 0 || x >= image.width || y >= image.height
      ? 0
      : image.pixels[(y * image.width + x) * 4 + 3];
  const reach = [];
  for (let dy = -radius; dy <= radius; dy++) {
    for (let dx = -radius; dx <= radius; dx++) {
      if (dx * dx + dy * dy <= radius * radius) reach.push([dx, dy]);
    }
  }
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      let border = 0;
      for (const [dx, dy] of reach) {
        border = Math.max(border, alphaAt(x - radius + dx, y - radius + dy));
        if (border === 255) break;
      }
      const ink = alphaAt(x - radius, y - radius) / 255;
      const from = ((y - radius) * image.width + (x - radius)) * 4;
      const i = (y * width + x) * 4;
      pixels[i] = Math.round(lerpByte(red, image.pixels[from] ?? 0, ink));
      pixels[i + 1] = Math.round(lerpByte(green, image.pixels[from + 1] ?? 0, ink));
      pixels[i + 2] = Math.round(lerpByte(blue, image.pixels[from + 2] ?? 0, ink));
      pixels[i + 3] = border;
    }
  }
  return { width, height, pixels };
}

/** A round crest: trimmed to its dark outer ring, and see-through outside that circle. */
export function roundBadge(image) {
  const box = inkBox(image, (r, g, b, a) => a > 128 && luminance(r, g, b) < 0.35);
  const badge = crop(image, ...box);
  const cx = (badge.width - 1) / 2;
  const cy = (badge.height - 1) / 2;
  const radius = Math.min(badge.width, badge.height) / 2;
  for (let y = 0; y < badge.height; y++) {
    for (let x = 0; x < badge.width; x++) {
      const i = (y * badge.width + x) * 4;
      const edge = radius - Math.hypot(x - cx, y - cy);
      badge.pixels[i + 3] = Math.round(255 * Math.min(1, Math.max(0, edge)));
    }
  }
  return badge;
}

const padded = (buffer, fill) => {
  const rest = (4 - (buffer.length % 4)) % 4;
  return Buffer.concat([buffer, Buffer.alloc(rest, fill)]);
};

/**
 * Adds PNG images to a binary glTF, each as the texture of a material given by name:
 * `{ material: { png, glow } }`, where `glow` also lights it by that factor.
 */
export function embedTextures(glb, textures) {
  const jsonLength = glb.readUInt32LE(12);
  const json = JSON.parse(glb.toString('utf8', 20, 20 + jsonLength));
  const binStart = 20 + jsonLength + 8;
  let bin = glb.subarray(binStart, binStart + glb.readUInt32LE(20 + jsonLength));
  json.images ??= [];
  json.textures ??= [];
  json.samplers ??= [{ magFilter: 9729, minFilter: 9987, wrapS: 33071, wrapT: 33071 }];
  json.bufferViews ??= [];
  for (const [name, { png, glow }] of Object.entries(textures)) {
    const material = json.materials.find(entry => entry.name === name);
    if (!material) throw new Error('No material ' + name);
    bin = padded(bin, 0);
    json.bufferViews.push({ buffer: 0, byteOffset: bin.length, byteLength: png.length });
    bin = Buffer.concat([bin, png]);
    json.images.push({ bufferView: json.bufferViews.length - 1, mimeType: 'image/png', name });
    json.textures.push({ source: json.images.length - 1, sampler: 0 });
    const texture = { index: json.textures.length - 1 };
    material.pbrMetallicRoughness.baseColorTexture = texture;
    material.alphaMode = 'BLEND';
    if (glow) {
      material.emissiveTexture = texture;
      material.emissiveFactor = [glow, glow, glow];
    }
  }
  bin = padded(bin, 0);
  json.buffers[0].byteLength = bin.length;
  const text = padded(Buffer.from(JSON.stringify(json)), 0x20);
  const total = 12 + 8 + text.length + 8 + bin.length;
  const header = Buffer.alloc(12);
  header.write('glTF', 0, 'latin1');
  header.writeUInt32LE(2, 4);
  header.writeUInt32LE(total, 8);
  const textHead = Buffer.alloc(8);
  textHead.writeUInt32LE(text.length, 0);
  textHead.writeUInt32LE(0x4e4f534a, 4);
  const binHead = Buffer.alloc(8);
  binHead.writeUInt32LE(bin.length, 0);
  binHead.writeUInt32LE(0x004e4942, 4);
  return Buffer.concat([header, textHead, text, binHead, bin]);
}
