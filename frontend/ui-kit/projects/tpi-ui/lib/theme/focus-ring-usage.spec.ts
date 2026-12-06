import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync, readdirSync } from 'node:fs';

/**
 * `focus-ring-contrast.spec.ts` checks the ring tokens. This one checks that components use them:
 * a ring drawn straight in `--accent-primary-fill` skips the per-theme override (neon dark's fill
 * is under 3:1 on the surfaces, so it overrides `--focus-ring-color`) and fails WCAG 1.4.11 there.
 */
describe('focus ring usage', () => {
  const root = 'projects/tpi-ui/lib';

  it('never draws an outline in --accent-primary-fill: use --focus-ring-color', () => {
    const files = (readdirSync(root, { recursive: true }) as string[]).filter(f =>
      f.endsWith('.css'),
    );
    const raw = files.flatMap(file =>
      [...(readFileSync(`${root}/${file}`, 'utf8') as string).matchAll(/outline:[^;]*;/g)]
        .filter(m => m[0].includes('--accent-primary-fill'))
        .map(m => `${file}: ${m[0]}`),
    );
    expect(raw).toEqual([]);
  });

  it('colours only icons in --accent-primary (3:1): text uses --accent-primary-text', () => {
    const files = (readdirSync(root, { recursive: true }) as string[]).filter(f =>
      f.endsWith('.css'),
    );
    const selectors = files.flatMap(file =>
      [
        ...(readFileSync(`${root}/${file}`, 'utf8') as string).matchAll(
          /([^{}]+)\{[^{}]*?(?<![-\w])color:\s*var\(--accent-primary\)/g,
        ),
      ].map(m => m[1].trim()),
    );
    expect(selectors.sort()).toEqual(['.ic', '.tpi-dropzone .tpi-icon', '.tpi-type-ic', ':host']);
  });

  it('never marks a state with a --accent-primary-fill border: use --border-highlight', () => {
    const files = (readdirSync(root, { recursive: true }) as string[]).filter(f =>
      f.endsWith('.css'),
    );
    const state = /selected|active|pressed|checked|current|ready|grabbed|dragged|drag-over|hover/;
    const raw = files.flatMap(file =>
      [
        ...(readFileSync(`${root}/${file}`, 'utf8') as string)
          .replace(/\/\*[\s\S]*?\*\//g, '')
          .matchAll(/([^{}]+)\{([^{}]*)\}/g),
      ]
        .filter(
          ([, selector, body]) =>
            state.test(selector) &&
            // A translucent color-mix border is decoration, not the state's indicator.
            /(border[\w-]*|box-shadow):(?:(?!color-mix)[^;])*--accent-primary-fill/.test(body) &&
            // On a solid fill the border is invisible, so it needs no contrast of its own.
            !/background:\s*var\(--accent-primary-fill/.test(body),
        )
        .map(([, selector]) => `${file}: ${selector.trim()}`),
    );
    expect(raw).toEqual([]);
  });

  it('never colours text in --accent-primary-fill: use --accent-primary-text', () => {
    const files = (readdirSync(root, { recursive: true }) as string[]).filter(f =>
      f.endsWith('.css'),
    );
    const raw = files.flatMap(file =>
      [
        ...(readFileSync(`${root}/${file}`, 'utf8') as string).matchAll(
          /(?<![-\w])color:\s*var\(--accent-primary-fill[^;]*;/g,
        ),
      ].map(m => `${file}: ${m[0]}`),
    );
    expect(raw).toEqual([]);
  });
});
