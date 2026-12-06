import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';

/** Global accessibility rules in the shipped kit CSS, read from the file so removing one fails. */
describe('kit accessibility preferences', () => {
  const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
  const block = (query: string): string => {
    const start = kit.indexOf(`@media (${query}) {`);
    expect(start, `@media (${query}) in kit.css`).toBeGreaterThanOrEqual(0);
    return kit.slice(start, kit.indexOf('\n}', start));
  };

  it('draws a real outline on focus in forced colors mode', () => {
    expect(block('forced-colors: active')).toMatch(/:focus-visible\s*{\s*outline: 2px solid/);
  });

  it('keeps item scope shapes visible in forced colors mode', () => {
    const rules = block('forced-colors: active');
    expect(rules).toMatch(
      /\.tpi-item-tile::before,\s*\.tpi-scope-dot\s*{[^}]*forced-color-adjust: none;[^}]*background: CanvasText;/,
    );
  });

  it('stops animations and transitions with reduced motion, except the spinner', () => {
    const rules = block('prefers-reduced-motion: reduce');
    expect(rules).toContain('*:not(.tpi-spinner)');
    expect(rules).toContain('animation-duration: 0.01ms !important');
    expect(rules).toContain('transition-duration: 0.01ms !important');
  });

  it('gives the search clear button a 24px pointer target', () => {
    expect(kit).toMatch(/\.tpi-search-clear::before\s*{[^}]*inset: -3px/);
  });

  it('gives the toast close button a 24px target', () => {
    const toast = readFileSync('projects/tpi-ui/lib/toast/toast.css', 'utf8') as string;
    expect(toast).toMatch(/\.close\s*{[^}]*padding: 5px/);
  });
});

/** The prefix/unit slot of GenericInput must read the control box from the shared tokens. */
describe('shared control box', () => {
  const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
  const input = readFileSync('projects/tpi-ui/lib/input/input.css', 'utf8') as string;

  it('declares the box tokens once, for the control, the affix slot and the number steppers', () => {
    expect(kit).toMatch(
      /\.tpi-control,\s*\.control-slot\.has-affix,\s*\.tpi-input-stepper,\s*\.tpi-tag-box\s*{[^}]*--control-height: 38px/,
    );
  });

  it('keeps the affix slot free of copied box values', () => {
    const slot = input.slice(input.indexOf('.control-slot.has-affix {'));
    const box = slot.slice(0, slot.indexOf('/* The slot owns'));
    expect(box).not.toMatch(/\b38px|0\.45|--focus-glow|--bg-app|--accent-danger/);
    expect(box).toContain('var(--control-height)');
    expect(box).toContain('var(--control-ring)');
    expect(box).toContain('var(--control-border-color-invalid)');
  });

  it('keeps the control reading the same tokens', () => {
    expect(kit).toMatch(/\.tpi-control\s*{[^}]*height: var\(--control-height\)/);
    expect(kit).toMatch(/\.tpi-control:focus-visible\s*{[^}]*box-shadow: var\(--control-ring\)/);
  });
});

/** Pixel icons are sized to multiples of 12px inside buttons so their strokes stay even. */
describe('button pixel icon sizes', () => {
  const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
  const button = readFileSync('projects/tpi-ui/lib/button/button.css', 'utf8') as string;

  it('sets clean glyph sizes per button size', () => {
    expect(kit).toMatch(/\.tpi-btn\s*{[^}]*--tpi-icon-glyph: 12px/);
    expect(kit).toMatch(/\.tpi-btn-lg,\s*\.tpi-btn-icon\s*{[^}]*--tpi-icon-glyph: 24px/);
  });

  it('does not stroke or resize pixel glyphs with the line-icon rule', () => {
    expect(button).toContain('.tpi-btn ::ng-deep svg:not(.pixel)');
    expect(button).not.toMatch(/ng-deep svg\s*{/);
  });
});
