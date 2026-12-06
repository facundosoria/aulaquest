import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { INSIGNIA_ART, INSIGNIA_KINDS } from './insignia-art';
import { GenericInsigniaIcon } from './insignia-icon';

describe('GenericInsigniaIcon', () => {
  it('should keep every art on an 8x8 grid', () => {
    for (const kind of INSIGNIA_KINDS) {
      expect(INSIGNIA_ART[kind]).toHaveLength(8);
      expect(INSIGNIA_ART[kind].every(row => row.length === 8)).toBe(true);
    }
  });

  it('should draw one rect per filled pixel, tinted from the base colour', () => {
    const fixture = TestBed.createComponent(GenericInsigniaIcon);
    fixture.componentRef.setInput('kind', 'heart');
    fixture.componentRef.setInput('color', 'rgb(255, 0, 0)');
    fixture.detectChanges();

    const filled = INSIGNIA_ART.heart.join('').replace(/\./g, '').length;
    const rects: SVGRectElement[] = [...fixture.nativeElement.querySelectorAll('rect')];
    expect(rects).toHaveLength(filled);
    expect(rects.some(r => r.style.fill === 'rgb(255, 0, 0)')).toBe(true);
  });

  it('should be decorative unless a label is given', () => {
    const fixture = TestBed.createComponent(GenericInsigniaIcon);
    fixture.componentRef.setInput('kind', 'crown');
    fixture.detectChanges();
    const svg: SVGElement = fixture.nativeElement.querySelector('svg');
    expect(svg.getAttribute('aria-hidden')).toBe('true');

    fixture.componentRef.setInput('label', 'Zona de élite');
    fixture.detectChanges();
    expect(svg.getAttribute('aria-label')).toBe('Zona de élite');
    expect(svg.getAttribute('role')).toBe('img');
  });
});
