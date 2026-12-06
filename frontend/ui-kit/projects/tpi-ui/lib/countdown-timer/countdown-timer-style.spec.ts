import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * The arcade time rule (`:root:not([data-appearance='sober']) .tpi-countdown [data-cd-time]`)
 * outranks `.tpi-countdown[data-size] [data-cd-time]`, so a size without its own arcade rule keeps
 * the md time font in arcade. The component spec only sees the `data-size` attribute.
 */
describe('countdown chip sizes in kit.css', () => {
  const rules = [
    ...(readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string)
      .replace(/\/\*[\s\S]*?\*\//g, '')
      .matchAll(/([^{}]+)\{([^{}]*)\}/g),
  ].map(m => ({ selectors: m[1].split(',').map(s => s.trim()), body: m[2].trim() }));
  const fontSize = (selector: string) =>
    rules.find(rule => rule.selectors.includes(selector))?.body.match(/font-size:\s*([^;]+);/)?.[1];

  it.each(['sm', 'lg'])('sizes the %s time in sober and in arcade', size => {
    const time = `.tpi-countdown[data-size='${size}'] [data-cd-time]`;
    const md = fontSize(":root:not([data-appearance='sober']) .tpi-countdown [data-cd-time]");
    expect(fontSize(time), `${time} in kit.css`).toBeTruthy();
    const arcade = fontSize(`:root:not([data-appearance='sober']) ${time}`);
    expect(arcade, `arcade ${time} in kit.css`).toBeTruthy();
    expect(arcade).not.toBe(md);
  });

  it('keeps explicit primary text colour on its surface when hosted inside coloured banners', () => {
    const css = readFileSync(
      'projects/tpi-ui/lib/countdown-timer/countdown-timer.css',
      'utf8',
    ) as string;
    expect(css).toContain('color: var(--text-primary);');
  });
});
