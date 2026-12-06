import type { BadgeIconTier } from '../../data-access/badges/badges.models';
import { BADGE_ICONS } from './badge-icons';
import { TIER_COLORS } from './badge-icon-tier';
import { GENERIC_ICONS } from './generic-icons';

export interface PixelInsignia {
  grid: readonly (readonly number[])[];
  colors: Record<number, string>;
}

export interface InsigniaTheme {
  gold: string;
  surface: string;
  outline: string;
}

const IMAGE_CACHE = new Map<string, string>();
const COLOR_CACHE = new Map<string, { colors: Record<number, string>; theme: InsigniaTheme }>();
let activeThemeKey: string | undefined;
const TOKEN_FALLBACKS: Record<string, string> = {
  'var(--color-primary)': 'var(--accent-primary)',
  'var(--color-secondary)': 'var(--accent-secondary)',
  'var(--color-accent)': 'var(--accent-gold)',
  'var(--color-warning)': 'var(--accent-gold)',
  'var(--color-neutral)': 'var(--text-primary)',
  'var(--color-base-content)': 'var(--text-primary)',
};

/**
 * Renders a badge-specific sculpted emblem as an enamel medallion.
 * @param code icon code, in either case
 * @param themeKey changes when the theme does, so the cached images are rebuilt
 * @param tier metal the teacher painted the badge with: the rim and the emblem take its tones
 * @returns the medallion as a data URL, or undefined when it cannot be drawn
 */
export function insignia3dImageOf(
  code: string | undefined,
  themeKey = 'default',
  tier?: BadgeIconTier | null,
): string | undefined {
  const icon = iconOf(code);
  if (!icon || typeof document === 'undefined') return undefined;

  try {
    if (activeThemeKey !== themeKey) {
      // The catalog can ask for an image on every change-detection pass. Keep only the current
      // theme's generated assets so a search keystroke does not repeatedly read computed styles.
      activeThemeKey = themeKey;
      IMAGE_CACHE.clear();
      COLOR_CACHE.clear();
    }
    const colorKey = code?.toLowerCase() ?? '';
    const cacheKey = `${colorKey}|${tier ?? ''}`;
    const cached = IMAGE_CACHE.get(cacheKey);
    if (cached) return cached;

    const scope = document.querySelector('.rm-scope') ?? document.body;
    let resolved = COLOR_CACHE.get(colorKey);
    if (!resolved) {
      const colors = Object.fromEntries(
        Object.entries(icon.colors).map(([key, value]) => [key, resolveColor(value, scope)]),
      ) as Record<number, string>;
      const theme: InsigniaTheme = {
        gold: resolveColor('var(--accent-gold)', scope),
        surface: resolveColor('var(--bg-surface)', scope),
        outline: resolveColor('var(--text-primary)', scope),
      };
      resolved = { colors, theme };
      COLOR_CACHE.set(colorKey, resolved);
    }
    if (
      Object.values(resolved.colors).some(isUnresolved) ||
      Object.values(resolved.theme).some(isUnresolved)
    ) {
      COLOR_CACHE.delete(colorKey);
      return undefined;
    }

    const { colors, theme } = tier ? painted(resolved.colors, resolved.theme, tier) : resolved;
    const image = svgDataUrl(insignia3dSvg(code, icon, colors, theme));
    IMAGE_CACHE.set(cacheKey, image);
    return image;
  } catch {
    // Keep the existing kit art as a safe fallback in tests or browsers without DOM color support.
    return undefined;
  }
}

/**
 * The palette of a medallion painted with a metal: the rim and the emblem take the metal's tones
 * while the outline keeps its own color so the emblem still reads.
 * @param colors resolved palette of the icon
 * @param theme resolved medallion theme
 * @param tier metal to paint with
 * @returns the palette and the theme to draw with
 */
export function painted(
  colors: Record<number, string>,
  theme: InsigniaTheme,
  tier: BadgeIconTier,
): { colors: Record<number, string>; theme: InsigniaTheme } {
  const { main, light } = TIER_COLORS[tier];
  return { colors: { ...colors, 2: main, 3: light }, theme: { ...theme, gold: main } };
}

/** Pure SVG renderer, exported so the 3D treatment can be verified without a browser. */
export function insignia3dSvg(
  code: string | undefined,
  icon: PixelInsignia,
  colors: Record<number, string>,
  theme: InsigniaTheme,
): string {
  // `icon` still supplies the badge's own palette; the emblem itself is now smooth vector art,
  // not an enlarged or beveled version of the old bit grid.
  const main = colors[2] ?? theme.gold;
  const accent = colors[3] ?? colors[4] ?? theme.gold;
  const outline = colors[1] ?? theme.outline;
  const emblem = sculptedEmblem(code, outline, theme.surface);
  const extrusion = emblem
    .replaceAll('url(#emblem-face)', 'url(#emblem-side)')
    .replaceAll('url(#emblem-accent)', 'url(#emblem-side)');

  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 128 128" role="img">
    <defs>
      <linearGradient id="medal-rim" x1="0" y1="0" x2="1" y2="1">
        <stop offset="0" stop-color="color-mix(in srgb, ${theme.gold} 64%, ${theme.surface})" />
        <stop offset="0.42" stop-color="${theme.gold}" />
        <stop offset="1" stop-color="color-mix(in srgb, ${theme.gold} 62%, ${theme.outline})" />
      </linearGradient>
      <linearGradient id="medal-face" x1="0" y1="0" x2="0.8" y2="1">
        <stop offset="0" stop-color="color-mix(in srgb, ${theme.surface} 82%, ${theme.gold})" />
        <stop offset="1" stop-color="${theme.surface}" />
      </linearGradient>
      <linearGradient id="emblem-face" x1="0.12" y1="0" x2="0.82" y2="1">
        <stop offset="0" stop-color="color-mix(in srgb, ${main} 58%, white)" />
        <stop offset="0.34" stop-color="${main}" />
        <stop offset="0.76" stop-color="color-mix(in srgb, ${main} 78%, ${accent})" />
        <stop offset="1" stop-color="color-mix(in srgb, ${main} 48%, ${theme.outline})" />
      </linearGradient>
      <linearGradient id="emblem-accent" x1="0" y1="0" x2="0.8" y2="1">
        <stop offset="0" stop-color="color-mix(in srgb, ${accent} 62%, white)" />
        <stop offset="0.5" stop-color="${accent}" />
        <stop offset="1" stop-color="color-mix(in srgb, ${accent} 55%, ${theme.outline})" />
      </linearGradient>
      <linearGradient id="emblem-side" x1="0" y1="0" x2="1" y2="1">
        <stop offset="0" stop-color="color-mix(in srgb, ${main} 45%, ${theme.outline})" />
        <stop offset="1" stop-color="${theme.outline}" />
      </linearGradient>
      <filter id="depth" x="-20%" y="-20%" width="140%" height="150%">
        <feDropShadow dx="0" dy="4" stdDeviation="3" flood-color="${theme.outline}" flood-opacity="0.35" />
      </filter>
    </defs>
    <g filter="url(#depth)">
      <path d="M42 91h44l-5 26-17-10-17 10z" fill="${theme.gold}" stroke="${theme.outline}" stroke-opacity="0.3" />
      <circle cx="64" cy="57" r="45" fill="url(#medal-rim)" />
      <circle cx="64" cy="55" r="39" fill="url(#medal-face)" stroke="${theme.outline}" stroke-opacity="0.35" stroke-width="1.4" />
      <circle cx="64" cy="55" r="34.5" fill="none" stroke="${theme.gold}" stroke-opacity="0.7" stroke-width="0.8" />
      <ellipse cx="52" cy="31" rx="20" ry="8" fill="white" opacity="0.08" transform="rotate(-28 52 31)" />
      <g transform="translate(0 4.5)" stroke="${theme.outline}" stroke-width="2.4" stroke-linejoin="round" stroke-linecap="round" fill="url(#emblem-side)">${extrusion}</g>
      <g stroke="${outline}" stroke-width="1.35" stroke-linejoin="round" stroke-linecap="round">${emblem}</g>
    </g>
  </svg>`;
}

/** Smooth, badge-specific motifs: extrusion and enamel gradients turn them into molded relief. */
function sculptedEmblem(code: string | undefined, outline: string, surface: string): string {
  const face = 'fill="url(#emblem-face)"';
  const accent = 'fill="url(#emblem-accent)"';
  const key = code?.toLowerCase() ?? '';
  const art: Record<string, string> = {
    badge_perfect_section: `<path d="M64 23 86 31v18c0 15-9 25-22 33-13-8-22-18-22-33V31z" ${face}/><path d="m64 37 4.7 9.5 10.5 1.5-7.6 7.4 1.8 10.5L64 61l-9.4 4.9 1.8-10.5-7.6-7.4 10.5-1.5z" ${accent}/>`,
    badge_first_try: `<circle cx="64" cy="53" r="25" ${face}/><circle cx="64" cy="53" r="15" fill="none" stroke="url(#emblem-accent)" stroke-width="6"/><circle cx="64" cy="53" r="5" ${accent}/><path d="m81 35 12-8-5 14-7 7-6-6z" ${accent}/>`,
    badge_second_chance: `<path d="M64 78 42 58C24 41 49 25 64 42c15-17 40-1 22 16z" ${face}/><path d="M51 50c4-6 10-6 14-2" fill="none" stroke="${surface}" stroke-width="3" opacity=".78"/>`,
    badge_milestone_xp_bronze: trophy(face, accent),
    badge_milestone_xp_silver: trophy(face, accent),
    badge_milestone_xp_gold: trophy(face, accent),
    badge_level_up: `<path d="m64 25 28 29H75v25H53V54H36z" ${face}/><path d="m64 25 11 12H53z" ${accent}/>`,
    badge_elite_zone: crown(face, accent),
    badge_first_steps: `<path d="M48 28c8-4 15 5 13 15l-5 16c-2 7-7 10-13 7-6-3-8-9-5-16l5-16c1-3 2-5 5-6zm29 28c7-2 12 5 10 13l-3 11c-2 5-6 7-11 5-5-2-6-7-4-12l3-11c1-3 2-5 5-6z" ${face}/><path d="m49 38 7 3m-13 12 8 3m23 13 6 2" fill="none" stroke="${surface}" stroke-width="2.5" opacity=".75"/>`,
    badge_explorer: compass(face, accent, surface),
    badge_marathon: bolt(face, accent),
    badge_streak_flame: `<path d="M65 24c3 17-9 20-4 31 4-4 8-8 8-14 14 12 21 23 17 36-3 11-12 17-23 17-14 0-24-9-24-23 0-12 8-23 17-32-1 10 1 15 5 18 1-13 12-20 4-33z" ${face}/><path d="M64 57c9 10 13 17 9 25-2 5-6 8-11 8-6 0-10-5-10-11 0-7 5-14 12-22z" ${accent}/>`,
    badge_pioneer: `<path d="M44 29v52" fill="none" stroke="url(#emblem-accent)" stroke-width="7"/><path d="M48 31h31l-8 14 8 14H48z" ${face}/><path d="M48 31h31l-8 14H48z" ${accent}/><path d="M36 82h18" stroke="${outline}" stroke-width="5"/>`,
    badge_boss: `<path d="M42 43 49 31l15 8 15-8 7 12-4 25-18 13-18-13z" ${face}/><path d="m49 31 15 8-9 10zM79 31l-15 8 9 10z" ${accent}/><path d="M54 55h4m12 0h4M58 67l6 4 6-4" fill="none" stroke="${surface}" stroke-width="3"/>`,
    badge_event: star(face, accent),
    badge_ide_tutorial: `<rect x="40" y="48" width="48" height="36" rx="10" ${face}/><path d="M64 48V36" fill="none" stroke="url(#emblem-accent)" stroke-width="5" stroke-linecap="round"/><circle cx="64" cy="32" r="5" ${accent}/><circle cx="53" cy="62" r="5" ${accent}/><circle cx="75" cy="62" r="5" ${accent}/><path d="M54 74h20" fill="none" stroke="${surface}" stroke-width="4" stroke-linecap="round"/>`,
    generic_star: star(face, accent),
    generic_gem: `<path d="m43 31 12-8h18l12 8 8 15-29 38-29-38z" ${face}/><path d="m43 31 12-8 9 23H34zm30-8 12 8 8 15H64z" ${accent}/><path d="M34 46h58L64 84z" fill="none" stroke="${surface}" stroke-width="2" opacity=".75"/>`,
    generic_sword: `<path d="m64 22 12 39-12 19-12-19z" ${face}/><path d="m64 22 12 39H64z" ${accent}/><path d="M45 59h38l-5 8H50zM60 67h8v15h-8zM54 82h20v7H54z" ${face}/>`,
    generic_book: `<path d="M64 34c-10-8-22-9-34-5v43c12-4 24-3 34 5 10-8 22-9 34-5V29c-12-4-24-3-34 5z" ${face}/><path d="M64 34c-10-8-22-9-34-5v10c12-4 24-3 34 5z" ${accent}/><path d="M64 34v43m-24-33 14 2m-14 8 14 2m20-12 14-2m-14 10 14-2" fill="none" stroke="${surface}" stroke-width="2.4" opacity=".78"/>`,
    generic_lightning: bolt(face, accent),
    generic_medal: `<circle cx="64" cy="50" r="22" ${face}/><path d="m53 68-5 20 16-8 16 8-5-20" ${accent}/><path d="m64 35 5 10 11 2-8 8 2 11-10-5-10 5 2-11-8-8 11-2z" ${accent}/>`,
    generic_key: `<circle cx="52" cy="48" r="16" fill="none" stroke="url(#emblem-face)" stroke-width="10"/><circle cx="52" cy="48" r="7" fill="${surface}"/><path d="m64 59 24 24 8-8-7-7 6-6-9-9-6 6-8-8z" ${accent}/>`,
    generic_skull: `<path d="M64 25c-20 0-30 14-30 31 0 12 6 20 15 25v9h30v-9c9-5 15-13 15-25 0-17-10-31-30-31z" ${face}/><circle cx="48" cy="45" r="8" fill="${surface}"/><circle cx="80" cy="45" r="8" fill="${surface}"/><path d="m64 51-7 14h14zM54 78v9m10-9v9m10-9v9" fill="none" stroke="${surface}" stroke-width="3"/>`,
  };

  if (art[key]) return art[key];
  if (key.startsWith('badge_milestone_xp_')) return trophy(face, accent);
  return star(face, accent);
}

function star(face: string, accent: string): string {
  return `<path d="m64 22 11 25 27 2-20 18 6 27-24-14-24 14 6-27-20-18 27-2z" ${face}/><path d="m64 22 11 25H64zM75 47l27 2-20 18z" ${accent}/>`;
}

function trophy(face: string, accent: string): string {
  return `<path d="M43 27h42v18c0 18-9 28-21 31-12-3-21-13-21-31z" ${face}/><path d="M43 32H31v12c0 13 8 20 20 20m34-32h12v12c0 13-8 20-20 20" fill="none" stroke="url(#emblem-accent)" stroke-width="7" stroke-linejoin="round"/><path d="M56 76h16v10H56zm-9 10h34v8H47z" ${accent}/><path d="m64 35 4 8 9 1-7 6 2 9-8-4-8 4 2-9-7-6 9-1z" ${accent}/>`;
}

function crown(face: string, accent: string): string {
  return `<path d="m34 43 17 13 13-25 13 25 17-13-8 39H42z" ${face}/><path d="m34 43 17 13 13-25v27H51zM42 87h44v7H42z" ${accent}/><circle cx="34" cy="41" r="5" ${accent}/><circle cx="64" cy="29" r="5" ${accent}/><circle cx="94" cy="41" r="5" ${accent}/>`;
}

function compass(face: string, accent: string, surface: string): string {
  return `<circle cx="64" cy="55" r="30" ${face}/><circle cx="64" cy="55" r="23" fill="none" stroke="url(#emblem-accent)" stroke-width="2.5"/><path d="m72 39-5 20-15 12 5-20z" ${accent}/><path d="m72 39-5 20-5-4z" fill="${surface}"/>`;
}

function bolt(face: string, accent: string): string {
  return `<path d="M69 22 41 59h19l-3 29 31-43H68z" ${face}/><path d="m69 22-10 37H41zM60 59h16L57 88z" ${accent}/>`;
}

function iconOf(code: string | undefined): PixelInsignia | undefined {
  const key = code?.toLowerCase();
  return (
    (key ? (BADGE_ICONS[key] ?? GENERIC_ICONS[key]) : undefined) ?? GENERIC_ICONS['generic_star']
  );
}

function resolveColor(value: string, scope: Element): string {
  const normalized = resolveToken(value, scope, new Set());
  if (!normalized) return '';
  const probe = document.createElement('span');
  probe.style.position = 'fixed';
  probe.style.visibility = 'hidden';
  probe.style.color = normalized;
  scope.append(probe);
  const color = getComputedStyle(probe).color;
  probe.remove();
  return color;
}

function resolveToken(value: string, scope: Element, visited: Set<string>): string {
  const token = /^var\((--[^,)]+)(?:,\s*(.+))?\)$/.exec(value.trim());
  if (!token) return value;
  const [, name, inlineFallback] = token;
  if (visited.has(name)) return '';
  visited.add(name);

  // Computed color alone is insufficient: an invalid var() inherits the probe's color and looks
  // valid. Check the custom property itself before asking the browser to parse the color.
  const declared = getComputedStyle(scope).getPropertyValue(name).trim();
  const fallback = inlineFallback?.trim() ?? TOKEN_FALLBACKS[value];
  const next = declared || fallback;
  return next ? resolveToken(next, scope, visited) : '';
}

function isUnresolved(color: string): boolean {
  return !color || color.includes('var(');
}

function svgDataUrl(svg: string): string {
  return `data:image/svg+xml;charset=utf-8,${encodeURIComponent(svg)}`;
}
