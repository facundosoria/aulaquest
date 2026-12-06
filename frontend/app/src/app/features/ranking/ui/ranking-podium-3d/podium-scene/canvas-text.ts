import * as THREE from 'three';

/** The display font of the page, for text drawn on the textures of the scene. */
export function fontFamily(): string {
  const value = getComputedStyle(document.documentElement)
    .getPropertyValue('--font-display')
    .trim();
  return value || 'sans-serif';
}

/** A canvas and the texture that shows it; draw on the canvas, then set `needsUpdate`. */
export function createCanvasTexture(
  width: number,
  height: number,
): { canvas: HTMLCanvasElement; texture: THREE.CanvasTexture } {
  const canvas = document.createElement('canvas');
  canvas.width = width;
  canvas.height = height;
  const texture = new THREE.CanvasTexture(canvas);
  texture.colorSpace = THREE.SRGBColorSpace;
  texture.anisotropy = 16;
  return { canvas, texture };
}

/** Cuts a word that is wider than the room, closing it with an ellipsis. */
export function fitWidth(context: CanvasRenderingContext2D, text: string, room: number): string {
  if (context.measureText(text).width <= room) return text;
  let cut = text;
  while (cut.length > 1 && context.measureText(`${cut}…`).width > room) cut = cut.slice(0, -1);
  return `${cut.trimEnd()}…`;
}

/** Breaks a text into at most `maxLines` lines of the given width, the last one ellipsized. */
export function wrapLines(
  context: CanvasRenderingContext2D,
  text: string,
  room: number,
  maxLines: number,
): string[] {
  const words = text.split(/\s+/).filter(Boolean);
  const lines: string[] = [];
  let line = '';
  for (let i = 0; i < words.length; i++) {
    const next = line ? `${line} ${words[i]}` : words[i];
    if (context.measureText(next).width <= room || !line) {
      line = next;
      continue;
    }
    if (lines.length === maxLines - 1) {
      line = [line, ...words.slice(i)].join(' ');
      break;
    }
    lines.push(line);
    line = words[i]!;
  }
  if (line) lines.push(fitWidth(context, line, room));
  return lines;
}
