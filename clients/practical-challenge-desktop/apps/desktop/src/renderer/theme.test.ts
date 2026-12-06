import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';
import { parseTokens } from './contrast';

/**
 * Legacy fallback tokens use the colours of the institutional UI Kit (`@2026-p4-fe/ui`
 * 0.3.2, `theme.css`, `:root[data-theme='dark']`). The single source is `styles/tokens.css`; these
 * tests read the real files and prove the copy, that nothing else carries colours and that the dark
 * fallback remains available. Live appearance is supplied by platform-theme.css and appearance.css.
 */
const read = (name: string): string => readFileSync(new URL(`./${name}`, import.meta.url), 'utf8');
const html = read('index.html');
const tokensCss = read('styles/tokens.css');
const tokens = parseTokens(tokensCss);
const stylesheets = {
  'styles.css': read('styles.css'),
  'styles/flow.css': read('styles/flow.css'),
};

/** The declarations of the first `:root { ... }` rule of tokens.css, as written (aliases kept). */
const rootBlock = /:root\s*\{([^}]*)\}/.exec(tokensCss)?.[1] ?? '';

function declared(name: string): string {
  const match = new RegExp(`${name}:\\s*([^;]+);`).exec(rootBlock);
  if (match?.[1] === undefined) throw new Error(`${name} is not declared in :root`);
  return match[1].trim();
}

const KIT_DARK = {
  'bg-app': '#141516',
  'bg-surface': '#1e1f21',
  'bg-surface-alt': '#18191b',
  'border-subtle': '#3a3b3e',
  'border-highlight': '#b8a87a',
  'text-primary': '#e4e2dc',
  'text-muted': '#8f918e',
  'accent-primary': '#c47a68',
  'accent-secondary': '#6a92a3',
  'accent-gold': '#c4ae78',
  'accent-danger': '#c45c52',
  'accent-success': '#7a9450',
};

describe('legacy dark fallback tokens', () => {
  it('marks the document as dark and keeps it in Spanish', () => {
    expect(html).toMatch(/<html[^>]*\sdata-theme="dark"/);
    expect(html).toMatch(/<html[^>]*\slang="es"/);
  });

  it('has no light palette and does not follow the system scheme', () => {
    for (const [name, css] of [['tokens.css', tokensCss], ...Object.entries(stylesheets)]) {
      expect(css, name).not.toContain('prefers-color-scheme');
      expect(css, name).not.toMatch(/color-scheme:\s*[^;]*light/);
    }
    expect(declared('color-scheme')).toBe('dark');
  });

  it('copies the kit dark tokens under the kit names', () => {
    for (const [name, value] of Object.entries(KIT_DARK)) {
      expect(declared(`--${name}`).toLowerCase(), name).toBe(value);
    }
  });

  it('maps the names the stylesheets use onto the kit tokens', () => {
    const mapped: Record<string, string> = {
      bg: 'bg-app',
      surface: 'bg-surface',
      'surface-2': 'bg-surface-alt',
      divider: 'border-subtle',
      fg: 'text-primary',
      muted: 'text-muted',
      focus: 'accent-secondary',
      accent: 'accent-primary',
      ok: 'accent-success',
      warn: 'accent-gold',
      bad: 'accent-danger',
      info: 'accent-secondary',
      text: 'text-primary',
    };
    for (const [name, kit] of Object.entries(mapped)) {
      expect(tokens[name], name).toBe(KIT_DARK[kit as keyof typeof KIT_DARK]);
    }
  });

  it('keeps the kit danger colour for fills and documents the derived text colour', () => {
    expect(tokens['bad']).toBe('#c45c52');
    expect(tokens['text-danger']).toBe('#d2695f');
    expect(tokensCss).toMatch(/Deviation from the kit[\s\S]*?--text-danger:/);
    // The legacy `--fail` was mostly used as text, so it follows the text colour.
    expect(tokens['fail']).toBe(tokens['text-danger']);
  });

  it('leaves no colour literal outside tokens.css', () => {
    for (const [name, css] of Object.entries(stylesheets)) {
      const stripped = css.replace(/\/\*[\s\S]*?\*\//g, '');
      expect(stripped, name).not.toMatch(/#[0-9a-fA-F]{3,8}\b|rgba?\(|hsla?\(/);
    }
  });

  it('never uses the kit danger colour or a status colour as text on a surface', () => {
    for (const [name, css] of Object.entries(stylesheets)) {
      expect(css, name).not.toMatch(/(?:^|[;\s{])color:\s*var\(--bad\)/);
      expect(css, name).not.toMatch(/(?:^|[;\s{])color:\s*var\(--accent-danger\)/);
    }
  });
});

describe('bundled typeface', () => {
  it('starts the font stack with IBM Plex Sans and keeps the system fallbacks', () => {
    const family = declared('--font');
    expect(family.startsWith("'IBM Plex Sans',")).toBe(true);
    expect(family).toContain('system-ui');
  });

  it('imports only the latin subset of weights 400 to 700 from the package', () => {
    const main = read('main.ts');
    for (const weight of [400, 500, 600, 700]) {
      expect(main).toContain(`import '@fontsource/ibm-plex-sans/latin-${weight}.css';`);
    }
    expect(main).not.toMatch(/ibm-plex-sans\/(?!latin-(400|500|600|700)\.css)/);
  });

  it('does not open the CSP to third-party fonts', () => {
    expect(html).toContain("font-src 'self';");
    expect(html + tokensCss + Object.values(stylesheets).join('')).not.toMatch(
      /googleapis|gstatic/,
    );
  });
});
