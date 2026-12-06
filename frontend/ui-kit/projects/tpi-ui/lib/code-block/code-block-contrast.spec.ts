import { describe, expect, it } from 'vitest';
import { contrastRatio } from '../theme/accent-color';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/**
 * The language label (`.tpi-code-lang`, 12px bold) sits on the code header, which is painted with
 * `--bg-surface-alt` (`.tpi-code-block`). It must reach WCAG AA (4.5:1) in light/dark and
 * arcade/sober. Tokens are read from theme.css, so a changed colour fails here. The copy failure
 * notice is held to the same bar.
 */
describe('code block text contrast', () => {
  const css = readFileSync('projects/tpi-ui/lib/styles/theme.css', 'utf8') as string;
  const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
  const block = (selector: string): string => {
    const bodies: string[] = [];
    for (let start = css.indexOf(`${selector} {`); start >= 0;) {
      bodies.push(css.slice(start, css.indexOf('}', start)));
      start = css.indexOf(`${selector} {`, start + 1);
    }
    expect(bodies.length, `${selector} block in theme.css`).toBeGreaterThan(0);
    return bodies.join('\n');
  };
  const tokens = (selectors: string[]): Record<string, string> =>
    Object.assign(
      {},
      ...selectors.map(selector =>
        Object.fromEntries(
          [...block(selector).matchAll(/(--[\w-]+):\s*(#[0-9a-fA-F]{6});/g)].map(m => [m[1], m[2]]),
        ),
      ),
    );

  const light = ":root[data-theme='light']";
  const dark = ":root[data-theme='dark']";
  const sober = ":root[data-appearance='sober']";
  const soberDark = ":root[data-appearance='sober'][data-theme='dark']";

  it('colours the label with --text-primary on the --bg-surface-alt header', () => {
    expect(kit).toMatch(/\.tpi-code-lang\s*{[^}]*color: var\(--text-primary\);/);
    expect(kit).toMatch(/\.tpi-code-block\s*{[^}]*background: var\(--bg-surface-alt\);/);
  });

  /** The copy failure notice (`.tpi-code-error`, 12px bold) sits on the same `--bg-surface-alt`. */
  const themes = [
    ['arcade light', [light]],
    ['arcade dark', [dark]],
    ['sober light', [light, sober]],
    ['sober dark', [dark, sober, soberDark]],
  ] as const;

  it('colours the copy failure notice with --urgent', () => {
    const own = readFileSync('projects/tpi-ui/lib/code-block/code-block.css', 'utf8') as string;
    expect(own).toMatch(/\.tpi-code-error\s*{[^}]*color: var\(--urgent\);/);
  });

  it.each(themes)('keeps the copy failure notice at 4.5:1 or more in %s', (_, selectors) => {
    const theme = tokens([...selectors]);
    expect(theme['--urgent'], '--urgent as #rrggbb').toBeTruthy();
    expect(theme['--bg-surface-alt'], '--bg-surface-alt as #rrggbb').toBeTruthy();
    expect(contrastRatio(theme['--urgent'], theme['--bg-surface-alt'])).toBeGreaterThanOrEqual(4.5);
  });

  it.each([
    ['arcade light', [light]],
    ['arcade dark', [dark]],
    ['sober light', [light, sober]],
    ['sober dark', [dark, sober, soberDark]],
  ] as const)('keeps the label at 4.5:1 or more in %s', (_, selectors) => {
    const theme = tokens([...selectors]);
    expect(theme['--text-primary'], '--text-primary as #rrggbb').toBeTruthy();
    expect(theme['--bg-surface-alt'], '--bg-surface-alt as #rrggbb').toBeTruthy();
    expect(
      contrastRatio(theme['--text-primary'], theme['--bg-surface-alt']),
    ).toBeGreaterThanOrEqual(4.5);
  });

  describe('terminal appearance', () => {
    const terminal = kit.slice(kit.indexOf('.tpi-code-block.tpi-code-terminal {'));
    const body = terminal.slice(0, terminal.indexOf('}'));
    const hoverBody = terminal.slice(
      terminal.indexOf('.tpi-code-terminal .tpi-btn-quiet:hover {'),
      terminal.indexOf('}', terminal.indexOf('.tpi-code-terminal .tpi-btn-quiet:hover {')),
    );
    const token = tokens([':root']);

    it('paints the block from the --code-terminal-* tokens, with no hardcoded colours', () => {
      expect(body).toContain('--bg-surface-alt: var(--code-terminal-bg);');
      expect(body).toContain('--text-primary: var(--code-terminal-fg);');
      expect(body).toContain('--text-muted: var(--code-terminal-muted);');
      expect(body).toContain('--focus-ring-color: var(--code-terminal-focus);');
      expect(hoverBody).toContain('background: var(--code-terminal-hover);');
      expect(body + hoverBody).not.toMatch(/#[0-9a-fA-F]{3,8}\b/);
    });

    it('keeps text at 4.5:1 and the focus ring at 3:1 on the terminal surface', () => {
      const bg = token['--code-terminal-bg'];
      expect(bg, '--code-terminal-bg as #rrggbb').toBeTruthy();
      expect(contrastRatio(token['--code-terminal-fg'], bg)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(token['--code-terminal-muted'], bg)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(token['--code-terminal-focus'], bg)).toBeGreaterThanOrEqual(3);
    });

    it('keeps the copy button label (--text-primary) readable at rest and on hover', () => {
      const fg = token['--code-terminal-fg'];
      expect(contrastRatio(fg, token['--code-terminal-bg'])).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(fg, token['--code-terminal-hover'])).toBeGreaterThanOrEqual(4.5);
    });

    it('keeps the hover state visibly distinct from the surface', () => {
      expect(
        contrastRatio(token['--code-terminal-hover'], token['--code-terminal-bg']),
      ).toBeGreaterThan(1);
    });
  });
});
