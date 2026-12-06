import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericItemIcon, ItemKind } from './item-icon';
import { ITEM_SPRITES } from './item-sprites';
import { applyItemVariant, ItemIconVariant } from './item-variants';

describe('GenericItemIcon fractional-zoom fill', () => {
  function setup(kind: ItemKind, variant: ItemIconVariant = 'default', tier = 1) {
    const fixture = TestBed.createComponent(GenericItemIcon);
    fixture.componentRef.setInput('kind', kind);
    fixture.componentRef.setInput('variant', variant);
    fixture.componentRef.setInput('tier', tier);
    fixture.detectChanges();
    return { fixture, svg: fixture.nativeElement.querySelector('svg') as SVGSVGElement };
  }

  it.each<[ItemKind, ItemIconVariant, number]>([
    ['chest-emerald', 'default', 1],
    ['chest-emerald', 'crimson', 1],
    ['shield', 'azure', 3],
    ['ai-token', 'emerald', 1],
  ])(
    'fills %s %s seams with recoloured paths clipped to the original silhouette',
    (kind, variant, tier) => {
      const { fixture, svg } = setup(kind, variant, tier);
      const source = ITEM_SPRITES[fixture.componentInstance.spriteName()];
      const painted = applyItemVariant(source, kind, variant);
      const underlay = svg.querySelector('g');
      const silhouette = [...source.matchAll(/d="([^"]+)"/g)].map(match => match[1]).join('');
      expect(underlay?.getAttribute('clip-path')).toBe(`path('${silhouette}') view-box`);
      expect(svg.querySelector('clipPath')).toBeNull();
      const copies = [...svg.querySelectorAll('g > path')];
      const foreground = [...svg.querySelectorAll(':scope > path')];
      const fills = [...painted.matchAll(/fill="(#[0-9a-f]{6})"/gi)].map(match => match[1]);
      expect(copies).toHaveLength(fills.length);
      expect(foreground).toHaveLength(fills.length);
      expect(svg.children[0]).toBe(underlay);
      copies.forEach((path, index) => {
        expect(path.getAttribute('d')).toBe(foreground[index].getAttribute('d'));
        expect(path.getAttribute('fill')).toBe(fills[index]);
        expect(path.getAttribute('stroke')).toBe(fills[index]);
        expect(path.getAttribute('stroke-width')).toBe('0.5');
        expect(foreground[index].getAttribute('stroke')).toBeNull();
      });
      expect(source).not.toMatch(/clipPath|stroke|<g/);
      expect(painted).not.toMatch(/clipPath|stroke|<g/);
    },
  );

  it('keeps clipping independent of document URLs, instances and size changes', () => {
    const first = setup('chest-emerald');
    const second = setup('chest-emerald');
    const clip = first.svg.querySelector('g')?.getAttribute('clip-path');
    expect(second.svg.querySelector('g')?.getAttribute('clip-path')).toBe(clip);
    expect(clip).not.toContain('url(');
    expect(first.svg.querySelector('[id]')).toBeNull();
    first.fixture.componentRef.setInput('size', 96);
    first.fixture.detectChanges();
    expect(first.svg.querySelector('g')?.getAttribute('clip-path')).toBe(clip);
    first.fixture.componentRef.setInput('variant', 'azure');
    first.fixture.componentRef.setInput('kind', 'shield');
    first.fixture.componentRef.setInput('tier', 3);
    first.fixture.detectChanges();
    expect(first.svg.querySelector('g')?.getAttribute('clip-path')).not.toBe(clip);
    expect(first.svg.getAttribute('width')).toBe('96');
  });

  it('does not reuse a variant cache entry when different kinds resolve to one sprite', () => {
    const untyped = setup('shield1' as ItemKind, 'azure');
    const shield = setup('shield', 'azure');
    const fills = (svg: SVGSVGElement) =>
      [...svg.querySelectorAll(':scope > path')].map(path => path.getAttribute('fill'));
    expect(fills(untyped.svg)).toEqual(
      [...ITEM_SPRITES['shield1'].matchAll(/fill="(#[0-9a-f]{6})"/gi)].map(match => match[1]),
    );
    expect(fills(shield.svg)).toEqual(
      [
        ...applyItemVariant(ITEM_SPRITES['shield1'], 'shield', 'azure').matchAll(
          /fill="(#[0-9a-f]{6})"/gi,
        ),
      ].map(match => match[1]),
    );
    expect(fills(shield.svg)).not.toEqual(fills(untyped.svg));
  });

  it('keeps all shipped sprites within the filled-path seam contract', () => {
    for (const [name, sprite] of Object.entries(ITEM_SPRITES)) {
      expect(sprite, name).toMatch(/^(?:\s*<path d="[^"]+" fill="#[0-9a-f]{6}" \/>)+\s*$/i);
    }
  });

  it('does not turn label or invalid variant values into trusted SVG markup', () => {
    const { fixture, svg } = setup('ai-token');
    fixture.componentRef.setInput('label', '<script>alert(1)</script>');
    fixture.componentRef.setInput('variant', '"><script>alert(1)</script>');
    fixture.detectChanges();
    expect(svg.querySelectorAll('script')).toHaveLength(0);
    expect(svg.getAttribute('aria-label')).toBe('<script>alert(1)</script>');
    expect(svg.getAttribute('role')).toBe('img');
    expect(svg.querySelector('g path')?.getAttribute('fill')).toBe('#467273');
  });
});
