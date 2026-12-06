import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericStatusIcon } from './status-icon';

describe('GenericStatusIcon', () => {
  function setup(tone: string, inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericStatusIcon);
    fixture.componentRef.setInput('tone', tone);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return fixture;
  }

  it('should expose the tone as a host class and stay decorative', () => {
    const el = setup('success').nativeElement;
    expect(el.className).toContain('tone-success');
    expect(el.getAttribute('aria-hidden')).toBe('true');
  });

  it('should draw a check glyph for success and a dot glyph for info', () => {
    expect(setup('success').nativeElement.querySelector('path')?.getAttribute('d')).toBe(
      'm8 12 3 3 5-6',
    );
    expect(setup('info').nativeElement.querySelector('path')?.getAttribute('d')).toBe(
      'M12 16v-4M12 8h.01',
    );
  });

  it('uses a dash instead of an info glyph for a neutral status', () => {
    expect(setup('neutral').nativeElement.querySelector('path.glyph')?.getAttribute('d')).toBe(
      'M8 12h8',
    );
  });

  it('should fall back to the warning triangle for warning and danger', () => {
    for (const tone of ['warning', 'danger']) {
      const paths = setup(tone).nativeElement.querySelectorAll('path');
      expect(paths[0].getAttribute('d')).toContain('m21.73 18-8-14');
    }
  });

  it('should apply the size to both dimensions', () => {
    const svg: SVGElement = setup('info', { size: 30 }).nativeElement.querySelector('svg');
    expect(svg.style.width).toBe('30px');
    expect(svg.style.height).toBe('30px');
  });

  it('should stay a line glyph unless the appearance is solid', () => {
    expect(setup('info').nativeElement.classList.contains('is-solid')).toBe(false);
    const el: HTMLElement = setup('info', { appearance: 'solid' }).nativeElement;
    expect(el.classList.contains('is-solid')).toBe(true);
    expect(el.getAttribute('aria-hidden')).toBe('true');
  });

  it('should mark one filled shape and one glyph for every tone', () => {
    for (const tone of ['neutral', 'info', 'success', 'warning', 'danger']) {
      const el: HTMLElement = setup(tone, { appearance: 'solid' }).nativeElement;
      expect(el.querySelectorAll('.shape'), tone).toHaveLength(1);
      expect(el.querySelectorAll('.glyph'), tone).toHaveLength(1);
    }
  });
});
