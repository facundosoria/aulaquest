// Generates projects/tpi-ui/lib/icon/icon-data.ts from the vendored icon sets:
// arcade = pixelarticons (MIT), sober = Lucide (ISC). Both are devDependencies only; the
// library ships the copied geometry, not the packages.
// To add an icon: add its name to icon-names.ts and a row to ICONS below, then run
//   node scripts/build-icons.mjs && npx prettier --write projects/tpi-ui/lib/icon/icon-data.ts
import { readFileSync, writeFileSync } from 'node:fs';

// GenericIconName → [pixelarticons name, Lucide name]
const ICONS = {
  trophy: ['trophy', 'trophy'],
  chest: ['archive', 'package'],
  'trending-up': ['trending-up', 'trending-up'],
  backpack: ['backpack', 'backpack'],
  chat: ['message', 'message-square'],
  bell: ['bell', 'bell'],
  user: ['user', 'user'],
  scroll: ['script', 'scroll-text'],
  heart: ['heart', 'heart'],
  'heart-empty': ['heart', 'heart'],
  coin: ['coins', 'coins'],
  fire: ['fire', 'flame'],
  medal: ['trophy', 'medal'], // arcade glyph is a PIXEL_OVERRIDE: pixelarticons has no medal
  lock: ['lock', 'lock'],
  clock: ['clock', 'clock'],
  check: ['check', 'check'],
  alert: ['square-alert', 'triangle-alert'],
  star: ['star', 'star'],
  video: ['video', 'video'],
  audio: ['volume-3', 'volume-2'],
  link: ['link', 'link'],
  folder: ['folder', 'folder'],
  pdf: ['file', 'file-text'],
  quiz: ['checkbox-on', 'list-checks'],
  upload: ['upload', 'upload'],
  search: ['search', 'search'],
  close: ['close', 'x'],
  home: ['home', 'house'],
  book: ['book-open', 'book'],
  swords: ['sword', 'swords'],
  bag: ['shopping-bag', 'shopping-bag'],
  store: ['store', 'store'],
  map: ['map', 'map'],
  bot: ['robot', 'bot'],
  survey: ['clipboard', 'clipboard-list'],
  sliders: ['sliders', 'sliders-horizontal'],
  key: ['key', 'key-round'],
  users: ['users', 'users'],
  logout: ['logout', 'log-out'],
  chevron: ['chevron-right', 'chevron-right'],
  palette: ['colors-swatch', 'palette'],
  eye: ['eye', 'eye'],
  edit: ['pencil', 'pencil'],
  trash: ['trash', 'trash-2'],
  'more-vertical': ['more-vertical', 'ellipsis-vertical'],
  'more-horizontal': ['more-vertical', 'ellipsis'], // arcade glyph is a PIXEL_OVERRIDE
  'grip-vertical': ['more-vertical', 'grip-vertical'], // arcade glyph is a PIXEL_OVERRIDE
  'arrow-up': ['arrow-up', 'arrow-up'],
  'arrow-down': ['arrow-down', 'arrow-down'],
  'arrow-left': ['arrow-left', 'arrow-left'],
  'arrow-right': ['arrow-right', 'arrow-right'],
  plus: ['plus', 'plus'],
  sort: ['sort-vertical', 'chevrons-up-down'],
  calendar: ['calendar', 'calendar'],
  filter: ['filter', 'list-filter'], // arcade glyph is a PIXEL_OVERRIDE matching list-filter
  // Volume levels, one sound wave per step: low (1), medium (2), high (3); off is crossed out.
  'volume-low': ['volume-1', 'volume-1'],
  volume: ['volume-2', 'volume-2'],
  'volume-high': ['volume-3', 'volume-2'], // line glyph is a LINE_OVERRIDE: Lucide stops at 2 waves
  'volume-off': ['volume-x', 'volume-x'],
  inbox: ['inbox', 'inbox'],
  numeric: ['hash', 'hash'],
  'missing-word': ['text-cursor-input', 'text-cursor-input'],
  cloze: ['brackets', 'brackets'],
  calculator: ['calculator', 'calculator'],
  // pixelarticons has no sigma, so the arcade glyphs of these two are PIXEL_OVERRIDES.
  formula: ['calculator', 'sigma'],
  'formula-choice': ['calculator', 'square-sigma'],
  undo: ['undo', 'undo'],
  redo: ['redo', 'redo'],
  play: ['play', 'play'],
  minus: ['minus', 'minus'],
  terminal: ['terminal', 'terminal'],
  download: ['download', 'download'],
  github: ['github', 'github'],
  gitlab: ['gitlab', 'gitlab'],
  bitbucket: ['bitbucket', 'bitbucket'],
  linkedin: ['linkedin', 'linkedin'],
  instagram: ['instagram', 'instagram'],
  website: ['globe', 'globe'],
  globe: ['globe', 'globe'],
  copy: ['copy', 'copy'],
  info: ['info-box', 'info'],
  pin: ['pin', 'pin'], // arcade glyph is a PIXEL_OVERRIDE: pixelarticons has no thumbtack
  sparkles: ['sparkle', 'sparkle'],
};
// pixelarticons only ships an outlined heart; the full one is the outline with its inside filled.
const FILLED_PIXEL = new Set(['heart']);
// Arcade geometry fixed by hand where the vendored glyph does not read well on the 24×24 grid.
const PIXEL_OVERRIDES = {
  // Medal: round disc on a V-shaped ribbon, drawn in 2-unit steps (pixelarticons has none).
  medal:
    'M9 1h6v2H9zm0 12h6v2H9zM7 3h2v2H7zm0 8h2v2H7zm-2 2h2v10H5zm12 0h2v10h-2zM15 3h2v2h-2zm0 8h2v2h-2zM5 5h2v6H5zm12 0h2v6h-2zM7 21h2v2H7zm2-2h2v2H9zm2-2h2v2h-2zm2 2h2v2h-2zm2 2h2v2h-2z',
  // Three clean 4×4 dots instead of the upstream rounded ones.
  'more-vertical': 'M10 3h4v4h-4zM10 10h4v4h-4zM10 17h4v4h-4z',
  // The same three dots laid out horizontally.
  'more-horizontal': 'M3 10h4v4H3zM10 10h4v4h-4zM17 10h4v4h-4z',
  // Drag handle: two columns of three solid 4×4 dots, like more-vertical, on even coordinates so
  // they stay crisp at 12 and 36px too.
  'grip-vertical': 'M6 2h4v4H6zM14 2h4v4h-4zM6 10h4v4H6zM14 10h4v4h-4zM6 18h4v4H6zM14 18h4v4h-4z',
  // Lucide list-filter on the pixel grid: three 2-unit bars on its lines (y 5, 12, 19), same lengths.
  filter: 'M2 4h20v2H2zM6 11h12v2H6zM9 18h6v2H9z',
  // pixelarticons 2.4.2 draws the cross 0.224px off the grid; snapped back onto it.
  'volume-off':
    'M13 22h-2v-2H9v-2h2V6H9V4h2V2h2v20Zm-4-4H7v-2h2v2Zm-2-8H5v4h2v2H3V8h4v2Zm10 5h-2v-2h2v-2h-2V9h2v2h2v2h-2v2Zm4 0h-2v-2h2v2Zm0-4h-2V9h2v2ZM9 8H7V6h2v2Z',
  // Sigma in 2-unit steps: top and bottom bars with end serifs, diagonals meeting at the middle.
  formula:
    'M6 4h12v2H6zM6 6h2v2H6zm10 0h2v2h-2zM8 8h2v2H8zm2 2h2v4h-2zM8 14h2v2H8zm-2 2h2v2H6zm10 0h2v2h-2zM6 18h12v2H6z',
  // The same sigma, smaller, inside the 20×20 frame used by `quiz`.
  'formula-choice':
    'M4 2h16v2H4zm0 18h16v2H4zM2 4h2v16H2zm18 0h2v16h-2zM8 6h8v2H8zm0 2h2v2H8zm2 2h2v4h-2zm-2 4h2v2H8zm0 2h8v2H8z',
  // Vertical thumbtack in 2-unit steps matching Lucide `pin` (cap, flared base, centered needle).
  pin: 'M6 2h12v2H6zM8 4h2v6H8zm6 0h2v6h-2zM6 10h2v2H6zm10 0h2v2h-2zM4 12h2v2H4zm14 0h2v2h-2zM4 14h16v2H4zM11 16h2v6h-2z',
  gitlab:
    'M3 2h2v2H3zM19 2h2v2h-2zM3 4h4v2H3zM17 4h4v2h-4zM3 6h6v2H3zM15 6h6v2h-6zM3 8h18v2H3zM3 10h18v2H3zM5 12h14v2H5zM7 14h10v2H7zM9 16h6v2H9zM11 18h2v2h-2z',
  bitbucket:
    'M2 4h20v2H2zM3 6h2v2H3zM19 6h2v2h-2zM4 8h2v4H4zM18 8h2v4h-2zM5 12h2v4H5zM17 12h2v4h-2zM6 16h12v2H6zM10 10h4v2h-4z',
};

// Line glyph overrides where Lucide does not vendor brand icons or has custom shapes.
const LINE_OVERRIDES = {
  // Lucide's speaker with three concentric waves centered on its mouth (11,12), radii 4, 7.5 and
  // 11, leaving 1.5 units clear between strokes so the waves stay apart at 16px.
  'volume-high': [
    [
      'path',
      {
        d: 'M11 4.702a.705.705 0 0 0-1.203-.498L6.413 7.587A1.4 1.4 0 0 1 5.416 8H3a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h2.416a1.4 1.4 0 0 1 .997.413l3.383 3.384A.705.705 0 0 0 11 19.298z',
      },
    ],
    ['path', { d: 'M14.19 9.59a4 4 0 0 1 0 4.82' }],
    ['path', { d: 'M16.3 6.7a7.5 7.5 0 0 1 0 10.6' }],
    ['path', { d: 'M18.78 4.22a11 11 0 0 1 0 15.56' }],
  ],
  github: [
    ['path', { d: 'M9 19c-4 1.5-4-2.5-6-3' }],
    [
      'path',
      {
        d: 'M15 21v-3.5a2.5 2.5 0 0 0-.7-1.9c2.4-.3 4.7-1.2 4.7-5.3a4 4 0 0 0-1.1-2.8 3.7 3.7 0 0 0-.1-2.7s-.9-.3-2.8 1.1a9.7 9.7 0 0 0-5 0C7.1 4.5 6.2 4.8 6.2 4.8a3.7 3.7 0 0 0-.1 2.7 4 4 0 0 0-1.1 2.8c0 4.1 2.3 5 4.7 5.3a2.5 2.5 0 0 0-.7 1.9V21',
      },
    ],
  ],
  gitlab: [
    [
      'path',
      {
        d: 'm22 13.29-3.33-10a.42.42 0 0 0-.14-.18.38.38 0 0 0-.22-.11.39.39 0 0 0-.23.07.42.42 0 0 0-.14.18l-2.26 6.67H8.32L6.1 3.26a.42.42 0 0 0-.1-.18.38.38 0 0 0-.26-.08.39.39 0 0 0-.23.07.42.42 0 0 0-.14.18L2 13.29a.74.74 0 0 0 .27.83L12 21l9.69-6.88a.71.71 0 0 0 .31-.83Z',
      },
    ],
  ],
  bitbucket: [
    ['path', { d: 'M3 4h18l-2 15a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1L3 4Z' }],
    ['path', { d: 'M9 14h6l.5-4h-7z' }],
  ],
  linkedin: [
    ['rect', { x: '3', y: '3', width: '18', height: '18', rx: '2' }],
    ['path', { d: 'M8 11v5' }],
    ['path', { d: 'M8 8h.01' }],
    ['path', { d: 'M12 16v-3a2 2 0 0 1 4 0v3' }],
    ['path', { d: 'M12 11v5' }],
  ],
  instagram: [
    ['rect', { x: '3', y: '3', width: '18', height: '18', rx: '5' }],
    ['circle', { cx: '12', cy: '12', r: '4' }],
    ['path', { d: 'M17.5 6.5h.01' }],
  ],
};

const read = path => readFileSync(new URL(`../node_modules/${path}`, import.meta.url), 'utf8');

const pixelPath = name =>
  [...read(`pixelarticons/svg/${name}.svg`).matchAll(/<path[^>]*\sd="([^"]+)"/g)]
    .map(m => m[1])
    .join('');

// Rectilinear subpaths (M/H/V/Z, absolute or relative) → set of filled 24×24 cells, even-odd.
const cells = d => {
  const polys = [];
  let poly = [];
  let x = 0;
  let y = 0;
  for (const [, cmd, arg] of d.matchAll(/([MmHhVvLlZz])\s*([-\d.,\s]*)/g)) {
    const n = (arg.match(/-?\d*\.?\d+/g) ?? []).map(Number);
    if (/[Mm]/.test(cmd)) {
      if (poly.length) polys.push(poly);
      [x, y] = cmd === 'M' ? n : [x + n[0], y + n[1]];
      poly = [[x, y]];
    } else if (/[Hh]/.test(cmd)) poly.push([(x = cmd === 'H' ? n[0] : x + n[0]), y]);
    else if (/[Vv]/.test(cmd)) poly.push([x, (y = cmd === 'V' ? n[0] : y + n[0])]);
    else if (/[Ll]/.test(cmd))
      poly.push([(x = cmd === 'L' ? n[0] : x + n[0]), (y = cmd === 'L' ? n[1] : y + n[1])]);
    else if (poly.length) [x, y] = poly[0];
  }
  if (poly.length) polys.push(poly);
  const set = new Set();
  for (const p of polys)
    for (let cy = 0; cy < 24; cy++)
      for (let cx = 0; cx < 24; cx++) {
        let inside = false;
        for (let i = 0, j = p.length - 1; i < p.length; j = i++) {
          const [xi, yi] = p[i];
          const [xj, yj] = p[j];
          if (
            yi > cy + 0.5 !== yj > cy + 0.5 &&
            cx + 0.5 < ((xj - xi) * (cy + 0.5 - yi)) / (yj - yi) + xi
          )
            inside = !inside;
        }
        if (inside) set.add(`${cx},${cy}`);
      }
  return set;
};

// Outline cells plus everything the outside flood fill cannot reach.
const filledPixelPath = d => {
  const ink = cells(d);
  const outside = new Set();
  const stack = [];
  for (let i = 0; i < 24; i++) stack.push([i, 0], [i, 23], [0, i], [23, i]);
  while (stack.length) {
    const [cx, cy] = stack.pop();
    const key = `${cx},${cy}`;
    if (cx < 0 || cy < 0 || cx > 23 || cy > 23 || outside.has(key) || ink.has(key)) continue;
    outside.add(key);
    stack.push([cx + 1, cy], [cx - 1, cy], [cx, cy + 1], [cx, cy - 1]);
  }
  let out = '';
  for (let cy = 0; cy < 24; cy++)
    for (let cx = 0; cx < 24; cx++) {
      if (outside.has(`${cx},${cy}`)) continue;
      let w = 1;
      while (cx + w < 24 && !outside.has(`${cx + w},${cy}`)) w++;
      out += `M${cx} ${cy}h${w}v1h-${w}z`;
      cx += w - 1;
    }
  return out;
};

const lineNodes = name => {
  const svg = read(`lucide-static/icons/${name}.svg`).replace(/<!--[\s\S]*?-->/g, '');
  const nodes = [...svg.matchAll(/<(\w+)\s([^>]*?)\/?>/g)]
    .filter(([, tag]) => tag !== 'svg')
    .map(([, tag, attrs]) => [
      tag,
      Object.fromEntries([...attrs.matchAll(/([\w-]+)="([^"]*)"/g)].map(a => [a[1], a[2]])),
    ])
    // A <line> is the same stroke as a two-point path, which icon.html already draws.
    .map(([tag, a]) =>
      tag === 'line' ? ['path', { d: `M${a.x1} ${a.y1}L${a.x2} ${a.y2}` }] : [tag, a],
    );
  // icon.html only draws these; a new element type needs its @case there first.
  const unsupported = nodes.find(([tag]) => !['path', 'circle', 'rect', 'polyline'].includes(tag));
  if (unsupported)
    throw new Error(`lucide "${name}" uses <${unsupported[0]}>, add it to icon.html`);
  return nodes;
};

// Arrow subpaths overlap with opposing winding in the source set. Emit their union
// as non-overlapping clockwise scanline rectangles so SVG nonzero cannot cancel it.
const arrowPixelPath = d => {
  const ink = cells(d);
  let out = '';
  for (let y = 0; y < 24; y++)
    for (let x = 0; x < 24; x++) {
      if (!ink.has(`${x},${y}`)) continue;
      let width = 1;
      while (ink.has(`${x + width},${y}`)) width++;
      out += `M${x} ${y}h${width}v1h-${width}z`;
      x += width - 1;
    }
  return out;
};

const pixel = {};
const line = {};
for (const [name, [px, lu]] of Object.entries(ICONS)) {
  pixel[name] = PIXEL_OVERRIDES[name]
    ? PIXEL_OVERRIDES[name]
    : FILLED_PIXEL.has(name)
      ? filledPixelPath(pixelPath(px))
      : name.startsWith('arrow-')
        ? arrowPixelPath(pixelPath(px))
        : pixelPath(px);
  line[name] = LINE_OVERRIDES[name] ?? lineNodes(lu);
}

const out = `// Generated by scripts/build-icons.mjs — do not edit by hand.
// Arcade geometry: pixelarticons by Gerrit Halfmann (MIT, https://pixelarticons.com).
// Sober geometry: Lucide (ISC, https://lucide.dev).
// License notices: THIRD_PARTY_NOTICES.md at the package root.
import { GenericIconName } from './icon-names';

export type LineIconNode = readonly [
  'path' | 'circle' | 'rect' | 'polyline',
  Readonly<Record<string, string>>,
];

/** 24×24 pixel-art path per icon, filled with currentColor. */
export const PIXEL_ICONS: Record<GenericIconName, string> = ${JSON.stringify(pixel, null, 2)};

/** 24×24 line elements per icon, stroked with currentColor. */
export const LINE_ICONS: Record<GenericIconName, readonly LineIconNode[]> = ${JSON.stringify(line)};
`;
writeFileSync(new URL('../projects/tpi-ui/lib/icon/icon-data.ts', import.meta.url), out);
console.log(`icon-data.ts: ${Object.keys(ICONS).length} icons`);
