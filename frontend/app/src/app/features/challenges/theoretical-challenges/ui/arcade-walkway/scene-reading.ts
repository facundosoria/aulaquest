import { SceneSign } from './scene-types';

/** The colors a text to read is drawn with: a flat paper and the ink over it. */
export interface ReadingSurface {
  paper: string;
  ink: string;
}

/** The contrast the paper and its ink reach, for the long reading of a passage (WCAG AAA). */
export const READING_CONTRAST = 7;

/** How much of the way to black or white the paper moves on each try, out of 1. */
const MIX_STEP = 0.05;

type Rgb = [number, number, number];

function parse(hex: string): Rgb {
  const value = hex.replace('#', '');
  const full = value.length === 3 ? [...value].map(c => c + c).join('') : value;
  return [0, 2, 4].map(at => parseInt(full.slice(at, at + 2), 16)) as Rgb;
}

function toHex(rgb: Rgb): string {
  return `#${rgb.map(c => Math.round(c).toString(16).padStart(2, '0')).join('')}`;
}

function luminance(rgb: Rgb): number {
  const [r, g, b] = rgb.map(channel => {
    const c = channel / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/**
 * The WCAG contrast ratio of two colors.
 * @param a a color as `#rgb` or `#rrggbb`
 * @param b another color
 * @returns the ratio, from 1 to 21
 */
export function contrastRatio(a: string, b: string): number {
  const [light, dark] = [luminance(parse(a)), luminance(parse(b))].sort((x, y) => y - x);
  return (light + 0.05) / (dark + 0.05);
}

function mix(from: Rgb, to: Rgb, amount: number): Rgb {
  return from.map((channel, i) => channel + (to[i] - channel) * amount) as Rgb;
}

/**
 * The paper a long text is read on, in the colors of the scene. The board of the sign is a mid
 * tone drawn for big titles (a 3:1 pair), not for paragraphs, so the paper starts from it and is
 * moved away from the ink, to black when the ink is light and to white when it is dark, until the
 * pair reaches {@link READING_CONTRAST}. If the scene's color cannot get there, the paper is the
 * extreme opposite of the ink, which always can.
 * @param sign the sign of the scene
 * @returns the paper and the ink to draw the passage with
 */
export function readingSurface(sign: Pick<SceneSign, 'board' | 'ink'>): ReadingSurface {
  const ink = sign.ink;
  const inkIsLight = luminance(parse(ink)) > 0.4;
  const pole: Rgb = inkIsLight ? [0, 0, 0] : [255, 255, 255];
  const board = parse(sign.board);
  for (let amount = 0; amount <= 1; amount += MIX_STEP) {
    const paper = toHex(mix(board, pole, amount));
    if (contrastRatio(paper, ink) >= READING_CONTRAST) {
      return { paper, ink };
    }
  }
  return { paper: toHex(pole), ink: inkIsLight ? '#ffffff' : '#000000' };
}
