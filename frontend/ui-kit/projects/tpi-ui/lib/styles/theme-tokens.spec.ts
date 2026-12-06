import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { contrastRatio, mix } from '../theme/accent-color';

/** Tokens that consumers style with, read from the shipped CSS so a rename or removal fails here. */
describe('theme tokens', () => {
  const read = (path: string): string => readFileSync(path, 'utf8') as string;
  const theme = read('projects/tpi-ui/lib/styles/theme.css');
  // Prettier wraps long selectors inside `:not(...)`, so lookups ignore that whitespace.
  const flat = theme.replace(/\(\s+/g, '(').replace(/\s+\)/g, ')');
  // A selector can open several blocks (sober has a font block and a colour block): join them.
  const block = (selector: string): string => {
    const bodies: string[] = [];
    for (let start = flat.indexOf(`${selector} {`); start >= 0;) {
      bodies.push(flat.slice(start, flat.indexOf('}', start)));
      start = flat.indexOf(`${selector} {`, start + 1);
    }
    expect(bodies.length, `${selector} block in theme.css`).toBeGreaterThan(0);
    return bodies.join('\n');
  };

  it('keeps the text on every solid category fill at 4.5:1 or more', () => {
    const on = /--on-category: (#[0-9a-f]{6});/.exec(theme)![1];
    const fills = [...theme.matchAll(/--category-\d: (#[0-9a-f]{6});/g)].map(match => match[1]);
    expect(fills.length).toBe(8);
    for (const fill of fills) {
      expect(contrastRatio(on, fill), fill).toBeGreaterThanOrEqual(4.5);
    }
  });

  it('gives form controls the field border, which reaches 3:1', () => {
    const kit = read('projects/tpi-ui/lib/styles/kit.css');
    expect(kit).toContain('--control-border: var(--border-width) solid var(--border-control);');
  });

  it('defines the arcade scene palette once, fixed across light and dark', () => {
    const root = block(':root');
    expect(root).toContain('--arcade-palette-sky: #5ec8f2;');
    expect(root).toContain('--arcade-palette-danger: #e0483f;');
    expect(root).toContain('--arcade-palette-success: #4caf50;');
    expect(root).toContain('--arcade-palette-hud-danger: #d94141;');
    expect(root).toContain('--arcade-palette-amber: #e8a33d;');
    expect(root).toContain('--arcade-palette-bg: #0b1214;');
    expect(block(":root[data-theme='light']")).not.toContain('--arcade-palette');
    expect(block(":root[data-theme='dark']")).not.toContain('--arcade-palette');
  });

  it('declares every arcade palette token exactly once, so no appearance or media block overrides it', () => {
    const names = [...theme.matchAll(/^\s*(--arcade-palette-[a-z-]+):/gm)].map(m => m[1]);
    expect(names.length).toBeGreaterThan(0);
    expect(new Set(names).size).toBe(names.length);
  });

  it('keeps the HUD tokens readable on the scene fill', () => {
    const hex = (name: string): string =>
      theme.match(new RegExp(`${name}:\\s*(#[0-9a-f]{6});`))![1];
    const bg = hex('--arcade-palette-bg');
    // Amber is fine for small text; the HUD red only reaches 3:1, so it is for large text,
    // icons and borders.
    expect(contrastRatio(hex('--arcade-palette-amber'), bg)).toBeGreaterThanOrEqual(4.5);
    expect(contrastRatio(hex('--arcade-palette-hud-danger'), bg)).toBeGreaterThanOrEqual(3);
  });

  it('scales the arcade scene text with the scene height, within a clamp', () => {
    expect(block(':root')).toContain('--arcade-scene-font-size: clamp(0.75rem, 3cqh, 1rem);');
  });

  it('defines the 4px-based spacing scale in rem', () => {
    const scale = Object.fromEntries(
      [...theme.matchAll(/--space-(\d):\s*([\d.]+)rem;/g)].map(m => [m[1], Number(m[2]) * 16]),
    );
    expect(scale).toEqual({ 1: 4, 2: 8, 3: 12, 4: 16, 5: 24, 6: 32, 7: 48 });
  });

  it('makes native pickers follow the theme', () => {
    expect(block(":root[data-theme='light']")).toContain('color-scheme: light');
    expect(block(":root[data-theme='dark']")).toContain('color-scheme: dark');
  });

  it('matches the Monaco editor background in light and dark', () => {
    expect(block(":root[data-theme='light']")).toContain('--editor-background: #fffffe;');
    expect(block(":root[data-theme='dark']")).toContain('--editor-background: #1e1e1e;');
  });

  it('uses the overlay token behind every modal and drawer', () => {
    expect(theme).toMatch(/--tpi-overlay:\s*rgba\(/);
    for (const css of ['modal/modal.css', 'course-modal/course-modal.css']) {
      expect(read(`projects/tpi-ui/lib/${css}`), css).toContain('background: var(--tpi-overlay);');
    }
    // Only the drawer lets a consumer override the backdrop (--tpi-drawer-backdrop); the overlay
    // token stays its default.
    expect(read('projects/tpi-ui/lib/drawer/drawer.css')).toContain(
      'background: var(--tpi-drawer-backdrop, var(--tpi-overlay));',
    );
  });

  it('ships a color blind palette that moves success and danger off red/green in both themes', () => {
    const tokens = (css: string): Record<string, string> =>
      Object.fromEntries(
        [...css.matchAll(/(--[\w-]+):\s*([^;]+);/g)].map(m => [m[1], m[2].trim()]),
      );
    const light = tokens(block("html:root[data-vision='colorblind']"));
    const dark = tokens(block("html:root[data-vision='colorblind'][data-theme='dark']"));
    for (const palette of [light, dark]) {
      for (const name of [
        '--accent-success',
        '--accent-success-fill',
        '--on-accent-success',
        '--accent-danger',
        '--accent-danger-fill',
        '--on-accent-danger',
        '--badge-success-text',
        '--badge-danger-text',
      ]) {
        expect(palette[name], name).toBeTruthy();
      }
    }
    // The light block has no data-theme, so it is also the fallback under dark: a token
    // declared only in light would leak into dark unnoticed.
    expect(Object.keys(dark).sort()).toEqual(Object.keys(light).sort());
    expect(light['--accent-success']).not.toBe(
      tokens(block(":root[data-theme='light']"))['--accent-success'],
    );
    expect(dark['--accent-success']).not.toBe(
      tokens(block(":root[data-theme='dark']"))['--accent-success'],
    );
    expect(light['--accent-danger']).not.toBe(
      tokens(block(":root[data-theme='light']"))['--accent-danger'],
    );
    expect(dark['--accent-danger']).not.toBe(
      tokens(block(":root[data-theme='dark']"))['--accent-danger'],
    );
    // Every built-in primary is blue or magenta (both read as blue under protan/deutan),
    // so success must stay out of that hue range to remain distinct from the primary.
    const hue = (hex: string): number => {
      const [r, g, b] = [1, 3, 5].map(i => parseInt(hex.slice(i, i + 2), 16) / 255);
      const max = Math.max(r, g, b);
      const d = max - Math.min(r, g, b);
      const h = max === r ? ((g - b) / d) % 6 : max === g ? (b - r) / d + 2 : (r - g) / d + 4;
      return (h * 60 + 360) % 360;
    };
    for (const palette of [light, dark]) {
      const h = hue(palette['--accent-success']);
      expect(h < 190 || h > 330, `success hue ${h.toFixed(0)}`).toBe(true);
    }
    // Every vision rule uses `html`, and its semantic declarations outrank the
    // competing built-in declarations. Neon is more specific but declares no semantic tones.
    expect(theme.match(/:root\[data-vision/g)?.length).toBe(
      theme.match(/html:root\[data-vision/g)?.length,
    );
    const uncommented = theme.replace(/\/\*[\s\S]*?\*\//g, '');
    const competing = [...uncommented.matchAll(/([^{}]+)\{([^{}]*)\}/g)]
      .filter(([, , declarations]) => /--accent-(?:success|danger)\s*:/.test(declarations))
      .flatMap(([, selectors]) => selectors.split(',').map(selector => selector.trim()))
      .filter(selector => !selector.includes('data-vision'));
    const specificity = (selector: string): [number, number] => [
      (selector.match(/\[[^\]]+\]/g)?.length ?? 0) + (selector.match(/:root/g)?.length ?? 0),
      selector.startsWith('html') ? 1 : 0,
    ];
    for (const vision of [
      "html:root[data-vision='colorblind']",
      "html:root[data-vision='colorblind'][data-theme='dark']",
    ]) {
      const [visionClasses, visionTypes] = specificity(vision);
      for (const selector of competing) {
        if (!vision.includes("[data-theme='dark']") && selector.includes("[data-theme='dark']")) {
          continue;
        }
        const [classes, types] = specificity(selector);
        expect(
          visionClasses > classes || (visionClasses === classes && visionTypes > types),
          `${vision} must outrank ${selector}`,
        ).toBe(true);
      }
    }
  });

  it('keeps the arcade light primary off the teal success in color blind mode', () => {
    // Under tritanopia the electric sky blue reads like the teal success. Electric light
    // takes the sober primary group, also without data-theme (when the neon light block
    // does not apply).
    const value = (css: string, name: string): string | undefined =>
      css.match(new RegExp(`${name}:\\s*([^;]+);`))?.[1].trim();
    const electric = block(
      "html:root[data-vision='colorblind']:not([data-appearance='sober']):not([data-palette='neon'][data-theme='light']):not([data-theme='dark'])",
    );
    const expected: Record<string, string> = {
      '--accent-primary': '#1d4ed8',
      '--accent-primary-text': '#1d4ed8',
      '--accent-primary-fill': '#1d4ed8',
      '--on-accent-primary': '#ffffff',
      '--border-highlight': '#1d4ed8',
      '--focus-glow': 'rgba(29, 78, 216, 0.35)',
      '--badge-bg': '#eff6ff',
      '--badge-text': '#1d4ed8',
      '--badge-border': '#bfdbfe',
      // The light sidebar is dark: like sober, the active item uses the light blue.
      '--sidebar-active': '#38bdf8',
    };
    for (const [name, hex] of Object.entries(expected)) {
      expect(value(electric, name), name).toBe(hex);
    }
  });

  it('keeps the arcade dark primary off the teal success in color blind mode', () => {
    // Under tritanopia the electric sky blue #38bdf8 reads like the teal success #2dd4bf
    // (CIEDE2000 5.6). Electric dark takes the sober dark primary group; the badge text is a
    // light indigo because sober's #93c5fd stays close to the teal.
    const value = (css: string, name: string): string | undefined =>
      css.match(new RegExp(`${name}:\\s*([^;]+);`))?.[1].trim();
    const electric = block(
      "html:root[data-vision='colorblind'][data-theme='dark']:not([data-appearance='sober']):not([data-palette='neon'])",
    );
    const expected: Record<string, string> = {
      '--accent-primary': '#3b82f6',
      '--accent-primary-text': '#3b82f6',
      '--accent-primary-fill': '#3b82f6',
      '--on-accent-primary': '#0b1220',
      '--border-highlight': '#3b82f6',
      '--focus-glow': 'rgba(59, 130, 246, 0.35)',
      '--badge-bg': 'rgba(59, 130, 246, 0.15)',
      '--badge-text': '#a5b4fc',
      '--badge-border': 'rgba(59, 130, 246, 0.35)',
      '--sidebar-active': '#3b82f6',
    };
    for (const [name, hex] of Object.entries(expected)) {
      expect(value(electric, name), name).toBe(hex);
    }
  });

  it('gives sober dark the same badge text as arcade dark in color blind mode', () => {
    // Sober dark shares the surface, badge tint and teal success, so its own #93c5fd badge text
    // would sit as close to the teal as arcade dark's did. Only the badge text changes.
    const sober = block(
      "html:root[data-vision='colorblind'][data-theme='dark'][data-appearance='sober']",
    );
    expect([...sober.matchAll(/(--[\w-]+):\s*([^;]+);/g)].map(m => [m[1], m[2].trim()])).toEqual([
      ['--badge-text', '#a5b4fc'],
    ]);
  });

  it('keeps sober light secondary distinct from the teal success in color blind mode', () => {
    // Sober light secondary is #0f766e, the same teal the color blind palette gives success, so
    // `secondary` and `success` buttons, badges and card outlines were indistinguishable.
    const value = (css: string, name: string): string | undefined =>
      css.match(new RegExp(`${name}:\\s*([^;]+);`))?.[1].trim();
    const sober = block(":root[data-appearance='sober']");
    const colorBlind = block("html:root[data-vision='colorblind']");
    const override = block(
      "html:root[data-vision='colorblind'][data-appearance='sober']:not([data-theme='dark'])",
    );
    // The setup this guards: the pair collides until the override exists.
    expect(value(sober, '--accent-secondary')).toBe(value(colorBlind, '--accent-success'));
    for (const [secondary, success] of [
      ['--accent-secondary', '--accent-success'],
      ['--accent-secondary-fill', '--accent-success-fill'],
      ['--badge-secondary-bg', '--badge-success-bg'],
      ['--badge-secondary-text', '--badge-success-text'],
      ['--badge-secondary-border', '--badge-success-border'],
    ]) {
      expect(value(override, secondary), secondary).toBeTruthy();
      expect(value(override, secondary), secondary).not.toBe(value(colorBlind, success));
    }
    expect(value(override, '--on-accent-secondary')).toBe('#ffffff');
  });

  it('defines distinct --badge-secondary-* tokens that reach WCAG AA in every theme', () => {
    const kit = read('projects/tpi-ui/lib/styles/kit.css');
    for (const selector of ['.tpi-badge-secondary', '.tpi-chip-select-secondary']) {
      const start = kit.indexOf(`${selector} {`);
      expect(start, `${selector} in kit.css`).toBeGreaterThanOrEqual(0);
      const rule = kit.slice(start, kit.indexOf('}', start));
      expect(rule, selector).toContain('var(--badge-secondary-bg)');
      expect(rule, selector).toContain('var(--badge-secondary-text)');
      expect(rule, selector).toContain('var(--badge-secondary-border)');
      expect(rule, selector).not.toContain('var(--badge-bg)');
    }
    const value = (css: string, name: string): string | undefined =>
      css.match(new RegExp(`${name}:\\s*([^;]+);`))?.[1].trim();
    const composite = (bg: string, surface: string): string => {
      const rgba = /^rgba\(\s*(\d+),\s*(\d+),\s*(\d+),\s*([\d.]+)\s*\)$/.exec(bg);
      if (!rgba) return bg;
      const hex =
        '#' +
        [rgba[1], rgba[2], rgba[3]]
          .map(channel => Number(channel).toString(16).padStart(2, '0'))
          .join('');
      return mix(hex, surface, Number(rgba[4]));
    };
    const blocks: [string, string][] = [
      [":root[data-theme='light']", '#eef2f7'],
      [":root:not([data-appearance='sober'])[data-palette='neon'][data-theme='light']", '#eef2f7'],
      [":root[data-theme='dark']", '#161922'],
      [":root:not([data-appearance='sober'])[data-palette='neon'][data-theme='dark']", '#161922'],
      [":root[data-appearance='sober']", '#eef2f7'],
      [":root[data-appearance='sober'][data-theme='dark']", '#161922'],
      [
        "html:root[data-vision='colorblind'][data-appearance='sober']:not([data-theme='dark'])",
        '#eef2f7',
      ],
    ];
    for (const [selector, surface] of blocks) {
      const body = block(selector);
      const bg = value(body, '--badge-secondary-bg')!;
      const text = value(body, '--badge-secondary-text')!;
      const border = value(body, '--badge-secondary-border');
      expect(bg, `${selector} --badge-secondary-bg`).toBeTruthy();
      expect(text, `${selector} --badge-secondary-text`).toBeTruthy();
      expect(border, `${selector} --badge-secondary-border`).toBeTruthy();
      const tint = composite(bg, surface);
      expect(contrastRatio(text, tint), `${selector} tint`).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(text, surface), `${selector} surface`).toBeGreaterThanOrEqual(4.5);
    }
  });

  it('keeps --tpi-ink-on-light dark in every theme', () => {
    expect(block(':root')).toMatch(/--tpi-ink-on-light:\s*#16130f;/);
    // Not redefined per theme or appearance: the value must not flip with them.
    expect(theme.match(/--tpi-ink-on-light\s*:/g)).toHaveLength(1);
  });

  it('declares the primary text wherever the primary changes', () => {
    // The arcade light block is also `:root`, so a block that sets --accent-primary without
    // --accent-primary-text keeps the electric #0369a1 on its own surfaces.
    const uncommented = flat.replace(/\/\*[\s\S]*?\*\//g, '');
    for (const [, selector, declarations] of uncommented.matchAll(/([^{}]+)\{([^{}]*)\}/g)) {
      if (/--accent-primary\s*:/.test(declarations)) {
        expect(declarations, selector.trim()).toMatch(/--accent-primary-text\s*:/);
      }
    }
  });

  it('ships one categorical palette, the same in every theme', () => {
    const uncommented = flat.replace(/\/\*[\s\S]*?\*\//g, '');
    const declared = [...uncommented.matchAll(/([^{}]+)\{([^{}]*)\}/g)].flatMap(
      ([, selector, body]) =>
        [...body.matchAll(/(--category-\d+):\s*([^;]+);/g)].map(match => ({
          selector: selector.trim(),
          name: match[1],
          value: match[2].trim().toLowerCase(),
        })),
    );
    // Declared once, in the shared :root, so no theme, appearance or vision repaints a category.
    expect(new Set(declared.map(entry => entry.selector))).toEqual(new Set([':root']));
    expect(declared.map(entry => entry.name)).toEqual([
      '--category-1',
      '--category-2',
      '--category-3',
      '--category-4',
      '--category-5',
      '--category-6',
      '--category-7',
      '--category-8',
    ]);
    const values = declared.map(entry => entry.value);
    expect(values.every(value => /^#[0-9a-f]{6}$/.test(value))).toBe(true);
    expect(new Set(values).size).toBe(values.length);
  });

  it('defines the --fs-display step in root and phone scale', () => {
    expect(theme).toMatch(/--fs-display:\s*36px;/);
    expect(theme).toMatch(/--fs-display:\s*26px;/);
  });

  it('defines the --fs-projector step in root and phone scale', () => {
    expect(block(':root')).toContain('--fs-projector: 80px;');
    expect(block(':root')).not.toContain('--fs-projector: 56px;');
    const phone = theme.slice(theme.indexOf('@media (max-width: 600px)'));
    expect(phone.slice(0, phone.indexOf('}'))).toContain('--fs-projector: 56px;');
  });

  it('keeps --accent-danger readable as text on both surfaces of every theme and appearance', () => {
    const selectors = [
      ":root[data-theme='light']",
      ":root[data-theme='dark']",
      ":root[data-appearance='sober']",
      ":root[data-appearance='sober'][data-theme='dark']",
    ];
    for (const selector of selectors) {
      const body = block(selector);
      const token = (name: string): string =>
        body.match(new RegExp(`${name}:\\s*(#[0-9a-f]{6});`))![1];
      const danger = token('--accent-danger');
      for (const surface of ['--bg-surface', '--bg-surface-alt']) {
        expect(
          contrastRatio(danger, token(surface)),
          `${selector} ${danger} on ${surface}`,
        ).toBeGreaterThanOrEqual(4.5);
      }
    }
  });

  it('defines the narrow, default and wide page-width tokens in increasing order', () => {
    const rem = (name: string) =>
      Number(new RegExp(`--tpi-page-width-${name}: ([0-9.]+)rem;`).exec(theme)?.[1]);
    expect(rem('narrow')).toBeGreaterThan(0);
    expect(rem('default')).toBeGreaterThan(rem('narrow'));
    expect(rem('wide')).toBeGreaterThan(rem('default'));
  });
});
