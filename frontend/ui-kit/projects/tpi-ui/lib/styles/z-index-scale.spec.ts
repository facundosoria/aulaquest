import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync, readdirSync } from 'node:fs';

/**
 * Layers must stack as modal < popup < tooltip < toast: a menu opened inside a modal and a tooltip
 * on a modal button have to stay visible. Layers come from the --z-* tokens in theme.css, so a
 * component cannot quietly pick a number that lands under another layer.
 */
describe('z-index scale', () => {
  const root = 'projects/tpi-ui/lib';
  const css = readFileSync(`${root}/styles/theme.css`, 'utf8') as string;
  const layer = (name: string): number => {
    const match = css.match(new RegExp(`--z-${name}:\\s*(\\d+);`));
    expect(match, `--z-${name} in theme.css`).not.toBeNull();
    return Number(match?.[1]);
  };

  it('orders the layers from the page up to the toast', () => {
    const order = ['sticky', 'nav', 'dropdown', 'modal', 'popup', 'tooltip', 'toast'].map(layer);
    expect(order).toEqual([...order].sort((a, b) => a - b));
    expect(new Set(order).size).toBe(order.length);
  });

  it('keeps raw z-index numbers local: anything above 9 must use a --z-* token', () => {
    const files = (readdirSync(root, { recursive: true }) as string[]).filter(f =>
      f.endsWith('.css'),
    );
    const raw = files.flatMap(file =>
      [...(readFileSync(`${root}/${file}`, 'utf8') as string).matchAll(/z-index:\s*(\d+)\s*;/g)]
        .filter(m => Number(m[1]) > 9)
        .map(m => `${file}: ${m[0]}`),
    );
    expect(raw).toEqual([]);
  });
});
