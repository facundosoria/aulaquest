import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericItemIcon, ITEM_ICON_CHEST_KINDS } from './item-icon';
import { ITEM_SPRITES } from './item-sprites';
import {
  applyItemVariant,
  ItemIconVariant,
  ITEM_ICON_VARIANT_KINDS,
  ITEM_ICON_VARIANTS,
  itemIconVariantsFor,
} from './item-variants';

function foregroundMarkup(svg: SVGElement): string {
  return [...svg.querySelectorAll(':scope > path')].map(path => path.outerHTML).join(' ');
}

describe('GenericItemIcon', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericItemIcon);
    fixture.componentRef.setInput('kind', 'shield');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const svg: SVGElement = fixture.nativeElement.querySelector('svg');
    return { fixture, svg };
  }

  it('should suffix the sprite name with the tier for tiered kinds', () => {
    expect(setup({ tier: 3 }).fixture.componentInstance.spriteName()).toBe('shield3');
  });

  it('should clamp the tier to the range the kind supports', () => {
    expect(setup({ tier: 9 }).fixture.componentInstance.spriteName()).toBe('shield4');
    expect(setup({ tier: 0 }).fixture.componentInstance.spriteName()).toBe('shield1');
    expect(setup({ tier: undefined }).fixture.componentInstance.spriteName()).toBe('shield1');
  });

  it('should leave untiered kinds without a suffix', () => {
    expect(setup({ kind: 'coin', tier: 3 }).fixture.componentInstance.spriteName()).toBe('coin');
  });

  it('renders the supplied AI token artwork without applying tiers', () => {
    const { fixture, svg } = setup({ kind: 'ai-token', tier: 4, size: 18, label: 'AI credits' });
    expect(fixture.componentInstance.spriteName()).toBe('ai-token');
    expect(svg.querySelectorAll(':scope > path')).toHaveLength(5);
    expect(
      [...svg.querySelectorAll(':scope > path')].map(path => path.getAttribute('fill')),
    ).toEqual(['#467273', '#ffffff', '#25444a', '#588285', '#7fb1b0']);
    expect(svg.getAttribute('width')).toBe('18');
    expect(svg.getAttribute('aria-label')).toBe('AI credits');
    const original = svg.innerHTML;
    fixture.componentRef.setInput('tier', 1);
    fixture.detectChanges();
    expect(svg.innerHTML).toBe(original);
  });

  it('should be decorative unless a label is given', () => {
    const plain = setup().svg;
    expect(plain.getAttribute('aria-hidden')).toBe('true');
    expect(plain.getAttribute('role')).toBeNull();

    const named = setup({ label: 'Escudo nivel 1' }).svg;
    expect(named.getAttribute('role')).toBe('img');
    expect(named.getAttribute('aria-label')).toBe('Escudo nivel 1');
    expect(named.getAttribute('aria-hidden')).toBeNull();
  });

  it('should apply the size to both dimensions', () => {
    const { svg } = setup({ size: 48 });
    expect(svg.getAttribute('width')).toBe('48');
    expect(svg.getAttribute('height')).toBe('48');
  });

  it('exposes distinct chest kinds without applying tiers', () => {
    expect(ITEM_ICON_CHEST_KINDS).toEqual([
      'chest',
      'chest-cheap',
      'chest-iron',
      'chest-emerald',
      'chest-coins',
      'chest-hearts',
    ]);
    const designs = ITEM_ICON_CHEST_KINDS.map(kind =>
      foregroundMarkup(setup({ kind, tier: 4 }).svg),
    );
    expect(new Set(designs).size).toBe(ITEM_ICON_CHEST_KINDS.length);
    expect(setup({ kind: 'chest', tier: 4 }).fixture.componentInstance.spriteName()).toBe('chest');
    expect(Object.keys(ITEM_SPRITES)).not.toEqual(
      expect.arrayContaining(['chest1', 'chest2', 'chest3', 'chest4']),
    );
    const xp = setup({ kind: 'xp', label: 'Experience' }).svg;
    expect(foregroundMarkup(xp)).not.toBe('');
    expect(foregroundMarkup(xp)).not.toBe(foregroundMarkup(setup({ kind: 'trophy' }).svg));
    expect(xp.getAttribute('aria-label')).toBe('Experience');
  });
});

describe('GenericItemIcon variants', () => {
  function markup(inputs: Record<string, unknown>): string {
    const fixture = TestBed.createComponent(GenericItemIcon);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const svg: SVGElement = fixture.nativeElement.querySelector('svg');
    return foregroundMarkup(svg);
  }

  it('exposes the supported variant identifiers and kinds', () => {
    expect(ITEM_ICON_VARIANTS[0]).toBe('default');
    expect(ITEM_ICON_VARIANTS.length).toBeGreaterThanOrEqual(5);
    expect(ITEM_ICON_VARIANT_KINDS).toEqual([
      'chest',
      'chest-cheap',
      'chest-iron',
      'chest-emerald',
      'chest-coins',
      'chest-hearts',
      'heart',
      'shield',
      'xp-boost',
      'coins-boost',
      'ai-token',
    ]);
    expect(itemIconVariantsFor('heart')).toBe(ITEM_ICON_VARIANTS);
    expect(itemIconVariantsFor('coin')).toEqual(['default']);
  });

  it('keeps the original artwork for the default variant', () => {
    for (const kind of ITEM_ICON_VARIANT_KINDS) {
      expect(markup({ kind, variant: 'default' }), kind).toBe(markup({ kind }));
    }
  });

  it('draws a distinct design per variant in every supported kind and tier', () => {
    const maxTier: Record<string, number> = { shield: 4 };
    for (const kind of ITEM_ICON_VARIANT_KINDS) {
      const tiers = Array.from({ length: maxTier[kind] ?? 3 }, (_, i) => i + 1);
      for (const tier of tiers) {
        const designs = new Set(ITEM_ICON_VARIANTS.map(variant => markup({ kind, tier, variant })));
        expect(designs.size, `${kind} tier ${tier}`).toBeGreaterThanOrEqual(5);
      }
    }
  });

  it('recolours in one pass without leaving the original palette behind', () => {
    const azure = markup({ kind: 'xp-boost', tier: 2, variant: 'azure' });
    expect(azure).not.toMatch(/#(53106b|a221b5|da3ed9|f451dd)/i);
    expect(azure).toContain('#2a97cf');
  });

  it('maps AI token shades to chest-ramp luminance at factor one and preserves white', () => {
    const fixture = TestBed.createComponent(GenericItemIcon);
    fixture.componentRef.setInput('kind', 'ai-token');
    fixture.componentRef.setInput('variant', 'azure');
    fixture.detectChanges();
    const svg: SVGElement = fixture.nativeElement.querySelector('svg');
    expect(
      [...svg.querySelectorAll(':scope > path')].map(path => path.getAttribute('fill')),
    ).toEqual(['#2076bd', '#ffffff', '#15447a', '#2489d6', '#55b7f3']);
    for (const variant of ITEM_ICON_VARIANTS) {
      fixture.componentRef.setInput('variant', variant);
      fixture.detectChanges();
      expect(svg.querySelector('path[fill="#ffffff"]')?.getAttribute('d')).toBe(
        new DOMParser()
          .parseFromString(`<svg>${ITEM_SPRITES['ai-token']}</svg>`, 'image/svg+xml')
          .querySelector('path[fill="#ffffff"]')
          ?.getAttribute('d'),
      );
    }
    expect(itemIconVariantsFor(fixture.componentInstance.kind())).toBe(ITEM_ICON_VARIANTS);
    expect(svg.getAttribute('aria-hidden')).toBe('true');
  });

  it('uses luminance-matched ramps for chest metals and blends wood subtly', () => {
    const azure = markup({ kind: 'chest', variant: 'azure' });
    expect(azure).not.toContain('fill="#984908"');
    expect(azure).not.toContain('fill="#a6600e"');
    expect(azure).not.toContain('fill="#7a2206"');
    expect(azure).toContain('fill="#63251a"');
    expect(markup({ kind: 'chest', variant: 'default' })).toContain('fill="#984908"');
  });

  it.each<[ItemIconVariant, readonly string[], string]>([
    ['azure', ['#195592', '#1d6aae', '#2386d2', '#5ebbf4', '#8dd2fb'], '#4db2f1'],
    ['amethyst', ['#8231c3', '#9642d1', '#b05ae3', '#d398f7', '#e2b3ff'], '#cd8cf4'],
    ['amber', ['#894206', '#a35307', '#bf6c09', '#eea716', '#fcc62b'], '#e89b12'],
    ['emerald', ['#13612b', '#187832', '#1f963e', '#4ccf67', '#7ae389'], '#42c45e'],
    ['crimson', ['#c62c2a', '#d93e34', '#ea5943', '#fa997e', '#ffb59a'], '#f88c71'],
  ])('uses the saturated %s chest ramp with existing metal factors', (variant, expected, cheap) => {
    const source = ['#984908', '#a6600e', '#e9710e', '#fbbd1c', '#ffe338']
      .map(fill => `<path d="M0 0h1v1H0z" fill="${fill}" />`)
      .join(' ');
    const painted = applyItemVariant(source, 'chest', variant);
    expect([...painted.matchAll(/fill="(#[0-9a-f]{6})"/gi)].map(match => match[1])).toEqual(
      expected,
    );
    expect(applyItemVariant('<path fill="#818181" />', 'chest-cheap', variant)).toBe(
      `<path fill="${cheap}" />`,
    );
  });

  it.each<[ItemIconVariant, readonly string[]]>([
    ['azure', ['#1f9fd0', '#5fd6ff', '#a8f4ff']],
    ['amethyst', ['#d63a8a', '#ff6fb8', '#ffc2e0']],
    ['amber', ['#d48a00', '#ffc21a', '#fff27a']],
    ['emerald', ['#139a35', '#2fe05a', '#b4ff96']],
    ['crimson', ['#5e0714', '#c8102e', '#ff9aa5']],
  ])(
    'gives the emerald chest a distinct three-tone %s gem without changing geometry',
    (variant, gems) => {
      const source = ITEM_SPRITES['chest-emerald'];
      const painted = applyItemVariant(source, 'chest-emerald', variant);
      const fills = (markup: string) =>
        [...markup.matchAll(/fill="(#[0-9a-f]{6})"/gi)].map(match => match[1]);
      const originalFills = fills(source);
      const variantFills = fills(painted);
      expect(
        ['#3cd30d', '#75f01b', '#c0ff34'].map(fill => variantFills[originalFills.indexOf(fill)]),
      ).toEqual(gems);
      expect([...painted.matchAll(/d="([^"]+)"/g)].map(match => match[1])).toEqual(
        [...source.matchAll(/d="([^"]+)"/g)].map(match => match[1]),
      );
      expect(applyItemVariant(source, 'chest-emerald', 'default')).toBe(source);
    },
  );

  it('preserves distinct emerald-chest metal shades and recolours all coins-chest fills', () => {
    const emeraldSources = [
      '#1c5528',
      '#296b2b',
      '#54ae6b',
      '#a0f4c1',
      '#3cd30d',
      '#75f01b',
      '#c0ff34',
    ];
    const emeraldOriginalFills = Array.from(
      ITEM_SPRITES['chest-emerald'].matchAll(/fill="(#[0-9a-f]{6})"/gi),
      match => match[1].toLowerCase(),
    );
    const emeraldVariant = Array.from(
      applyItemVariant(ITEM_SPRITES['chest-emerald'], 'chest-emerald', 'emerald').matchAll(
        /fill="(#[0-9a-f]{6})"/gi,
      ),
      match => match[1].toLowerCase(),
    );
    const recolouredMetal = emeraldSources.map(
      source => emeraldVariant[emeraldOriginalFills.indexOf(source)],
    );
    expect(new Set(recolouredMetal).size).toBe(emeraldSources.length);

    const coinsSources = Array.from(
      new Set(
        Array.from(ITEM_SPRITES['chest-coins'].matchAll(/fill="(#[0-9a-f]{6})"/gi), match =>
          match[1].toLowerCase(),
        ),
      ),
    );
    const coinsVariant = applyItemVariant(ITEM_SPRITES['chest-coins'], 'chest-coins', 'azure');
    expect(coinsSources.every(source => !coinsVariant.toLowerCase().includes(source))).toBe(true);
  });

  it('only preserves the documented semantic heart accent outside chest material palettes', () => {
    const semanticAccents: Record<string, readonly string[]> = {
      'chest-hearts': ['#94091e', '#f0323c'],
    };

    for (const kind of ITEM_ICON_CHEST_KINDS) {
      const source = ITEM_SPRITES[kind];
      const sourceFills = Array.from(
        new Set(
          Array.from(source.matchAll(/fill="(#[0-9a-f]{6})"/gi), match => match[1].toLowerCase()),
        ),
      );
      const variant = applyItemVariant(source, kind, 'azure').toLowerCase();
      const unchanged = sourceFills.filter(colour => variant.includes(colour)).sort();
      expect(unchanged, kind).toEqual([...(semanticAccents[kind] ?? [])].sort());
    }
  });

  it('preserves the heart motif colours that are intentionally outside the chest material palettes', () => {
    const hearts = applyItemVariant(ITEM_SPRITES['chest-hearts'], 'chest-hearts', 'azure');
    expect(hearts).toContain('fill="#94091e"');
    expect(hearts).toContain('fill="#f0323c"');
  });

  it('uses distinct original sprites for all coins boost tiers', () => {
    const sprites = [1, 2, 3].map(tier => markup({ kind: 'coins-boost', tier }));
    expect(new Set(sprites).size).toBe(3);
    expect(sprites.every(sprite => sprite.includes('fill="#944712"'))).toBe(true);
  });

  it('ignores variants on kinds without palette support and unknown values', () => {
    expect(markup({ kind: 'coin', variant: 'azure' })).toBe(markup({ kind: 'coin' }));
    expect(markup({ kind: 'heart', variant: 'nope' })).toBe(markup({ kind: 'heart' }));
  });

  it('preserves the kind, tier, size and label behaviour with a variant', () => {
    const fixture = TestBed.createComponent(GenericItemIcon);
    fixture.componentRef.setInput('kind', 'shield');
    fixture.componentRef.setInput('tier', 9);
    fixture.componentRef.setInput('variant', 'emerald');
    fixture.componentRef.setInput('size', 48);
    fixture.componentRef.setInput('label', 'Shield');
    fixture.detectChanges();
    const svg: SVGElement = fixture.nativeElement.querySelector('svg');
    expect(fixture.componentInstance.spriteName()).toBe('shield4');
    expect(svg.getAttribute('width')).toBe('48');
    expect(svg.getAttribute('role')).toBe('img');
    expect(svg.getAttribute('aria-label')).toBe('Shield');
  });
});
