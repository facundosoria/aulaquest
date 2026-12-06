import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AppearanceService } from '../theme/appearance.service';
import { LINE_ICONS, PIXEL_ICONS } from './icon-data';
import { GenericIconName } from './icon-names';
import { GENERIC_ICON_CLEAN_SIZES, GenericIcon, snapPixelIconSize } from './icon';

/** Navigation glyphs added for the icon-only rail; they must survive both appearances. */
const NAVIGATION_ICON_NAMES: GenericIconName[] = [
  'home',
  'book',
  'swords',
  'bag',
  'store',
  'map',
  'bot',
  'survey',
  'sliders',
  'key',
  'users',
  'logout',
  'chevron',
  'palette',
  'eye',
];

/** Action glyphs for compact edit/remove controls; monochrome and visible in both appearances. */
const ACTION_ICON_NAMES: GenericIconName[] = [
  'edit',
  'trash',
  'more-vertical',
  'more-horizontal',
  'grip-vertical',
  'arrow-up',
  'arrow-down',
  'arrow-left',
  'arrow-right',
  'plus',
  'sort',
  'calendar',
  'filter',
  'volume',
  'volume-off',
  'volume-low',
  'volume-high',
  'undo',
  'redo',
  'play',
  'minus',
  'terminal',
  'download',
  'pin',
];

/** Glyph for empty lists (GenericEmptyState); it follows the same contract as the action glyphs. */
const EMPTY_STATE_ICON_NAMES: GenericIconName[] = ['inbox'];

/** Glyph that flags content produced by automatic (AI) grading; monochrome in both appearances. */
const AI_ICON_NAMES: GenericIconName[] = ['sparkles'];

/** Glyphs for the question types of a quiz; they follow the same contract as the action glyphs. */
const QUESTION_TYPE_ICON_NAMES: GenericIconName[] = [
  'numeric',
  'missing-word',
  'cloze',
  'calculator',
  'formula',
  'formula-choice',
];

/** Brand and social glyphs for user profiles and links. */
const BRAND_ICON_NAMES: GenericIconName[] = [
  'github',
  'gitlab',
  'bitbucket',
  'linkedin',
  'instagram',
  'website',
];

describe('GenericIcon', () => {
  let fixture: ComponentFixture<GenericIcon>;
  let appearance: AppearanceService;

  beforeEach(async () => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-appearance');

    await TestBed.configureTestingModule({
      imports: [GenericIcon],
    }).compileComponents();

    appearance = TestBed.inject(AppearanceService);
    fixture = TestBed.createComponent(GenericIcon);
    fixture.componentRef.setInput('name', 'close');
    fixture.detectChanges();
  });

  it('should render a functional icon in arcade mode', () => {
    expect(fixture.nativeElement.querySelector('svg')).toBeTruthy();
  });

  it('should keep functional icons visible in sober mode', () => {
    appearance.set('sober');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('svg')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('.line-set')).toBeTruthy();
  });

  it('should hide decorative icons in sober mode', () => {
    fixture.componentRef.setInput('name', 'coin');
    appearance.set('sober');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('svg')).toBeNull();
    expect(fixture.nativeElement.querySelector('.icon')).toBeNull();
  });

  it('should keep star visible in sober mode', () => {
    fixture.componentRef.setInput('name', 'star');
    appearance.set('sober');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.line-set svg path')).toBeTruthy();
  });

  it('can render the ranking trophy as an outline in sober mode when explicitly requested', () => {
    fixture.componentRef.setInput('name', 'trophy');
    fixture.componentRef.setInput('rendering', 'line');
    appearance.set('sober');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.line-set svg')).toBeTruthy();
    expect(fixture.nativeElement.querySelector('.sr-only')).toBeNull();
  });

  it('can render the ranking trophy as the same outline in arcade mode', () => {
    fixture.componentRef.setInput('name', 'trophy');
    fixture.componentRef.setInput('rendering', 'line');
    appearance.set('arcade');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.line-set svg')).toBeTruthy();
  });

  it('should draw a filled heart and an outlined heart-empty in sober mode', () => {
    fixture.componentRef.setInput('name', 'heart');
    appearance.set('sober');
    fixture.detectChanges();
    const heart = fixture.nativeElement.querySelector('.line-set svg path');
    expect(heart).toBeTruthy();
    expect(heart.getAttribute('fill')).toBe('currentColor');

    fixture.componentRef.setInput('name', 'heart-empty');
    fixture.detectChanges();
    const empty = fixture.nativeElement.querySelector('.line-set svg path');
    expect(empty).toBeTruthy();
    expect(empty.getAttribute('fill')).toBeNull();
  });

  it('should keep an accessible visually-hidden label for a hidden decorative icon', () => {
    fixture.componentRef.setInput('name', 'coin');
    fixture.componentRef.setInput('label', 'Monedas');
    appearance.set('sober');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('svg')).toBeNull();
    const hiddenLabel = fixture.nativeElement.querySelector('.sr-only');
    expect(hiddenLabel).toBeTruthy();
    expect(hiddenLabel.textContent.trim()).toBe('Monedas');
  });

  it('should render nothing for a hidden decorative icon without a label', () => {
    fixture.componentRef.setInput('name', 'coin');
    appearance.set('sober');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.sr-only')).toBeNull();
  });

  describe('navigation icons', () => {
    it('should draw "store" as its own storefront, distinct from "bag" in both sets', () => {
      expect(PIXEL_ICONS.store).toBeTruthy();
      expect(PIXEL_ICONS.store).not.toBe(PIXEL_ICONS.bag);
      expect(LINE_ICONS.store.length).toBeGreaterThan(0);
      expect(LINE_ICONS.store).not.toEqual(LINE_ICONS.bag);
    });

    for (const name of NAVIGATION_ICON_NAMES) {
      it(`should render a non-empty pixel sprite for "${name}" in arcade mode`, () => {
        fixture.componentRef.setInput('name', name);
        fixture.detectChanges();
        const svg = fixture.nativeElement.querySelector('.icon svg');
        expect(svg).toBeTruthy();
        expect(svg.querySelectorAll('path').length).toBeGreaterThan(0);
      });

      it(`should render line geometry for "${name}" in sober mode`, () => {
        fixture.componentRef.setInput('name', name);
        appearance.set('sober');
        fixture.detectChanges();
        const lineSet = fixture.nativeElement.querySelector('.line-set svg');
        expect(lineSet).toBeTruthy();
        expect(lineSet.querySelectorAll('path').length).toBeGreaterThan(0);
      });

      it(`should keep "${name}" visible in sober mode`, () => {
        fixture.componentRef.setInput('name', name);
        appearance.set('sober');
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('.icon')).toBeTruthy();
        expect(fixture.nativeElement.querySelector('.sr-only')).toBeNull();
      });

      it(`should expose an accessible name for "${name}" when labelled`, () => {
        fixture.componentRef.setInput('name', name);
        fixture.componentRef.setInput('label', 'Navegación');
        fixture.detectChanges();
        const icon = fixture.nativeElement.querySelector('.icon');
        expect(icon.getAttribute('role')).toBe('img');
        expect(icon.getAttribute('aria-label')).toBe('Navegación');
      });

      it(`should paint "${name}" with currentColor only, so the rail owns its colour`, () => {
        fixture.componentRef.setInput('name', name);
        fixture.detectChanges();
        const paths = Array.from<SVGPathElement>(
          fixture.nativeElement.querySelectorAll('.icon svg path'),
        );
        expect(paths.length).toBeGreaterThan(0);
        for (const path of paths) {
          expect(path.getAttribute('fill')).toBe('currentColor');
        }
      });
    }
  });

  it('should have pixel and line geometry for every name', () => {
    expect(Object.keys(LINE_ICONS).sort()).toEqual(Object.keys(PIXEL_ICONS).sort());
    for (const name of Object.keys(PIXEL_ICONS) as GenericIconName[]) {
      expect(PIXEL_ICONS[name], name).toMatch(/^M/);
      expect(LINE_ICONS[name].length, name).toBeGreaterThan(0);
    }
  });

  it('should fill the arcade heart and keep heart-empty as an outline', () => {
    expect(PIXEL_ICONS.heart).not.toBe(PIXEL_ICONS['heart-empty']);
  });

  it('should draw "inbox" in both sets, apart from the "folder" it replaces', () => {
    expect(PIXEL_ICONS.inbox).toBeTruthy();
    expect(LINE_ICONS.inbox.length).toBeGreaterThan(0);
    expect(PIXEL_ICONS.inbox).not.toBe(PIXEL_ICONS.folder);
    expect(LINE_ICONS.inbox).not.toEqual(LINE_ICONS.folder);
  });

  it('should draw "medal" apart from "trophy" and "grip-vertical" apart from "more-vertical"', () => {
    // Both arcade glyphs are hand-drawn overrides: without them pixelarticons falls back to the other icon.
    expect(PIXEL_ICONS.medal).not.toBe(PIXEL_ICONS.trophy);
    expect(PIXEL_ICONS['grip-vertical']).not.toBe(PIXEL_ICONS['more-vertical']);
    expect(LINE_ICONS.medal).not.toEqual(LINE_ICONS.trophy);
    expect(LINE_ICONS['grip-vertical']).not.toEqual(LINE_ICONS['more-vertical']);
  });

  it('should add "trending-up" and "backpack" without changing "trophy" and "chest"', () => {
    for (const name of ['trending-up', 'backpack', 'trophy', 'chest'] as const) {
      expect(PIXEL_ICONS[name], name).toBeTruthy();
      expect(LINE_ICONS[name].length, name).toBeGreaterThan(0);
    }
    expect(PIXEL_ICONS['trending-up']).not.toBe(PIXEL_ICONS.trophy);
    expect(PIXEL_ICONS.backpack).not.toBe(PIXEL_ICONS.chest);
    // Pinned: apps already show these, so a new glyph under the same name must fail here.
    expect(PIXEL_ICONS.trophy).toBe(
      'M16 17H13V19H15V21H9V19H11V17H8V15H16V17ZM18 5H22V11H20V7H18V11H20V13H18V15H16V5H8V15H6V13H4V11H6V7H4V11H2V5H6V3H18V5Z',
    );
    expect(PIXEL_ICONS.chest).toBe(
      'M3 2h18v2H3zm0 5h18v2H3zM1 4h2v3H1zm20 0h2v3h-2zm-2 5h2v11h-2zM3 9h2v11H3zm2 11h14v2H5zm4-9h6v2H9z',
    );
  });

  it('should draw "grip-vertical" in arcade as solid dots on even coordinates', () => {
    const numbers = (PIXEL_ICONS['grip-vertical'].match(/\d+/g) ?? []).map(Number);
    expect(numbers.length).toBeGreaterThan(0);
    expect(numbers.every(n => n % 2 === 0)).toBe(true);
  });

  it('should keep the new "trending-up" and "backpack" visible in sober mode', () => {
    for (const name of ['trending-up', 'backpack'] as const) {
      fixture.componentRef.setInput('name', name);
      appearance.set('sober');
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.line-set'), name).toBeTruthy();
    }
  });

  it('should draw every question-type icon differently from the others, in both sets', () => {
    const pixels = QUESTION_TYPE_ICON_NAMES.map(name => PIXEL_ICONS[name]);
    const lines = QUESTION_TYPE_ICON_NAMES.map(name => JSON.stringify(LINE_ICONS[name]));
    expect(new Set(pixels).size).toBe(pixels.length);
    expect(new Set(lines).size).toBe(lines.length);
  });

  it('should draw editor action icons (undo, redo, play, minus, terminal) distinctly in both sets', () => {
    const editorIcons: GenericIconName[] = ['undo', 'redo', 'play', 'minus', 'terminal'];
    const pixels = editorIcons.map(name => PIXEL_ICONS[name]);
    const lines = editorIcons.map(name => JSON.stringify(LINE_ICONS[name]));
    expect(new Set(pixels).size).toBe(editorIcons.length);
    expect(new Set(lines).size).toBe(editorIcons.length);
  });

  it('should draw brand and social icons (github, linkedin, instagram, website) distinctly in both sets', () => {
    const pixels = BRAND_ICON_NAMES.map(name => PIXEL_ICONS[name]);
    const lines = BRAND_ICON_NAMES.map(name => JSON.stringify(LINE_ICONS[name]));
    expect(new Set(pixels).size).toBe(pixels.length);
    expect(new Set(lines).size).toBe(lines.length);
  });

  it('should draw the four volume levels (off, low, medium, high) distinctly in both sets', () => {
    const levels: GenericIconName[] = ['volume-off', 'volume-low', 'volume', 'volume-high'];
    const pixels = levels.map(name => PIXEL_ICONS[name]);
    const lines = levels.map(name => JSON.stringify(LINE_ICONS[name]));
    expect(new Set(pixels).size).toBe(levels.length);
    expect(new Set(lines).size).toBe(levels.length);
  });

  it('should add one sound wave per volume level in the line set', () => {
    // The speaker is the first node; every node after it is a wave.
    const waves = (name: GenericIconName) => LINE_ICONS[name].length - 1;
    expect(waves('volume-low')).toBe(1);
    expect(waves('volume')).toBe(2);
    expect(waves('volume-high')).toBe(3);
  });

  it('should draw "pin" cleanly in both sets distinctly from star and map', () => {
    expect(PIXEL_ICONS.pin).not.toBe(PIXEL_ICONS.star);
    expect(PIXEL_ICONS.pin).not.toBe(PIXEL_ICONS.map);
    expect(LINE_ICONS.pin.length).toBeGreaterThan(0);
    expect(JSON.stringify(LINE_ICONS.pin)).not.toBe(JSON.stringify(LINE_ICONS.star));
  });

  describe('action, empty-state, question-type and brand icons', () => {
    for (const name of [
      ...ACTION_ICON_NAMES,
      ...EMPTY_STATE_ICON_NAMES,
      ...AI_ICON_NAMES,
      ...QUESTION_TYPE_ICON_NAMES,
      ...BRAND_ICON_NAMES,
    ]) {
      it(`should render a monochrome pixel sprite for "${name}" in arcade mode`, () => {
        fixture.componentRef.setInput('name', name);
        fixture.detectChanges();
        const paths = Array.from<SVGPathElement>(
          fixture.nativeElement.querySelectorAll('.icon svg path'),
        );
        expect(paths.length).toBeGreaterThan(0);
        for (const path of paths) {
          expect(path.getAttribute('fill')).toBe('currentColor');
        }
      });

      it(`should keep "${name}" visible as line geometry in sober mode`, () => {
        fixture.componentRef.setInput('name', name);
        appearance.set('sober');
        fixture.detectChanges();
        // Some Lucide glyphs are circles only (the ⋮ menu), so any shape counts.
        expect(fixture.nativeElement.querySelector('.line-set svg > *')).toBeTruthy();
        expect(fixture.nativeElement.querySelector('.sr-only')).toBeNull();
      });

      it(`should be decorative for "${name}" when the label is empty`, () => {
        fixture.componentRef.setInput('name', name);
        fixture.detectChanges();
        const icon = fixture.nativeElement.querySelector('.icon');
        expect(icon.getAttribute('role')).toBeNull();
        expect(icon.getAttribute('aria-label')).toBeNull();
        expect(icon.querySelector('svg').getAttribute('aria-hidden')).toBe('true');
      });

      it(`should expose an accessible name for "${name}" when labelled`, () => {
        fixture.componentRef.setInput('name', name);
        fixture.componentRef.setInput('label', 'Action');
        fixture.detectChanges();
        const icon = fixture.nativeElement.querySelector('.icon');
        expect(icon.getAttribute('role')).toBe('img');
        expect(icon.getAttribute('aria-label')).toBe('Action');
      });
    }
  });
});

describe('GenericIcon clean pixel sizes', () => {
  // Spec files share one document: do not leave the sober appearance behind for the next file.
  afterEach(() => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-appearance');
  });

  function render(size?: number): HTMLElement {
    localStorage.clear();
    document.documentElement.removeAttribute('data-appearance');
    const fixture = TestBed.createComponent(GenericIcon);
    fixture.componentRef.setInput('name', 'close');
    if (size !== undefined) fixture.componentRef.setInput('size', size);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('snaps to the nearest multiple of 12px, never below 12', () => {
    expect(GENERIC_ICON_CLEAN_SIZES).toEqual([12, 24, 36, 48]);
    const cases: [number, number][] = [
      [0, 12],
      [10, 12],
      [14, 12],
      [16, 12],
      [18, 24],
      [20, 24],
      [24, 24],
      [28, 24],
      [32, 36],
      [48, 48],
      [Number.NaN, 12],
    ];
    for (const [requested, expected] of cases) {
      expect(snapPixelIconSize(requested), String(requested)).toBe(expected);
    }
  });

  it('defaults to a clean 24px icon', () => {
    const el = render();
    expect(el.querySelector('.icon')?.getAttribute('style')).toContain('24px');
    expect(el.querySelector('svg.pixel')?.getAttribute('style')).toContain('24px');
  });

  it('keeps the requested box but draws the arcade glyph at a clean size', () => {
    const el = render(16);
    expect(el.querySelector('.icon')?.getAttribute('style')).toContain('--tpi-icon-box, 16px');
    expect(el.querySelector('svg.pixel')?.getAttribute('style')).toContain(
      '--tpi-icon-glyph, 12px',
    );
  });

  it('leaves sober line icons at the requested size', () => {
    localStorage.clear();
    document.documentElement.removeAttribute('data-appearance');
    TestBed.inject(AppearanceService).set('sober');
    const fixture = TestBed.createComponent(GenericIcon);
    fixture.componentRef.setInput('name', 'close');
    fixture.componentRef.setInput('size', 16);
    fixture.detectChanges();
    const icon = fixture.nativeElement.querySelector('.icon.line-set') as HTMLElement;
    expect(icon.getAttribute('style')).toContain('16px');
    expect(icon.getAttribute('style')).not.toContain('--tpi-icon');
    expect(fixture.nativeElement.querySelector('svg.pixel')).toBeNull();
  });
});
