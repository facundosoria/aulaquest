// Guards on the stylesheet that the layout bugs of the old screens cannot come back. CSS is read as
// text (the unit tests run in Node, without a browser).
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import { WORKSPACE_ROW_CLASSES } from './data-removal-view';

const read = (name: string): string =>
  readFileSync(fileURLToPath(new URL(name, import.meta.url)), 'utf8');

const styles = read('./styles.css');
const flow = read('./styles/flow.css');
const html = read('./index.html');

describe('"Remove app data" layout', () => {
  it('lays a workspace row out with its own classes', () => {
    for (const className of Object.values(WORKSPACE_ROW_CLASSES)) {
      expect(styles, className).toContain(`.${className}`);
    }
  });

  it('does not stretch checkboxes: the global full-width rule leaves them out', () => {
    // The old rule was a bare `input, textarea, select { width: 100% }`.
    expect(styles).not.toMatch(/^input,\s*\n\s*textarea,\s*\n\s*select\s*\{\s*\n\s*width: 100%/m);
    expect(styles).toMatch(
      /input:not\(\[type='checkbox'\]\):not\(\[type='radio'\]\),\s*\n\s*textarea,\s*\n\s*select\s*\{\s*\n\s*width: 100%/,
    );
  });

  it('gives the checkbox its natural size beside its label', () => {
    expect(styles).toMatch(/\.workspace-row__check input\s*\{[^}]*width: 18px/);
  });
});

describe('accessibility rules in the stylesheet (checks on the CSS source text)', () => {
  it('shows a visible focus ring and gives buttons hover and active states', () => {
    expect(flow).toMatch(/:focus-visible\s*\{[^}]*outline: 2px solid var\(--focus\)/);
    expect(flow).toMatch(/\.btn--primary:hover/);
    expect(flow).toMatch(/\.btn--primary:active/);
    expect(flow).toMatch(/\.btn--ghost:hover/);
  });

  it('respects prefers-reduced-motion', () => {
    expect(flow).toMatch(/@media \(prefers-reduced-motion: reduce\)/);
    // The setup spinners keep a slower animation: they are the only signal that a step still runs.
    expect(flow).toMatch(/animation-duration: 1\.8s/);
  });

  it('keeps state and progress visible in forced colors (borders and system colors)', () => {
    const block = /@media \(forced-colors: active\)\s*\{([\s\S]*)\}\s*$/.exec(flow)?.[1] ?? '';
    expect(block).not.toBe('');
    // The chip, the banner and the bar keep a border; the dot, the bar fill and the step markers use
    // system colors instead of the (overridden) background tokens.
    expect(block).toMatch(/\.chip,[\s\S]*\.bar,[\s\S]*border: 2px solid CanvasText/);
    expect(block).toMatch(/\.bar > i[\s\S]*background: Highlight/);
    expect(block).toMatch(/\.chip i \{[^}]*background: CanvasText/);
    expect(block).toMatch(/forced-color-adjust: none/);
    expect(block).toMatch(/HighlightText/);
  });

  it('colours the primary button from tokens, not from a hard-coded white', () => {
    expect(flow).toMatch(/\.btn--primary\s*\{[^}]*color: var\(--accent-ink\)/);
    expect(styles).not.toMatch(/\.button--primary\s*\{[^}]*color: #fff/);
  });
});

describe('the shell', () => {
  it('has the app header with the progress, the evidence chip and a closed technical drawer', () => {
    expect(html).toContain('id="stepper"');
    expect(html).toContain('id="evidence-chip"');
    expect(html).toMatch(/<details class="drawer">/);
    expect(html).not.toMatch(/<details class="drawer"[^>]*\bopen\b/);
  });

  it('declares the language of the student flow and marks only the professor screen as English', () => {
    expect(html).toMatch(/<html lang="es"[\s>]/);
    expect(html).toMatch(/id="screen-professor"[^>]*lang="en"/);
    expect(html).not.toMatch(/id="screen-data-removal"[^>]*lang=/);
  });

  it('declares the polite status region of the shell (markup only)', () => {
    // Announcement behaviour (auto-advance, evidence alerts) is covered by auto-advance.test.ts and
    // telemetry-status.test.ts; this only checks the region exists, outside the professor screen.
    const shell = html.replace(/<main id="screen-professor"[\s\S]*?<\/main>/, '');
    expect(shell).toContain('id="sr-status"');
    expect(shell).toMatch(/id="sr-status"[^>]*aria-live="polite"/);
    expect(shell.match(/aria-live=/g)).toHaveLength(1);
  });

  it('sizes the tutorial checkbox at its natural size, not the full-width input rule', () => {
    expect(styles).toMatch(/\.tutorial-check input\s*\{[^}]*width: 18px/);
  });

  it('keeps the risk zone apart: a danger button inside its own section', () => {
    expect(html).toMatch(/class="risk-zone[^"]*"/);
    expect(html).toMatch(/id="data-removal-open"[^>]*btn--danger/);
  });
});
