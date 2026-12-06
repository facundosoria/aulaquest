import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericProgress } from './progress';

describe('GenericProgress', () => {
  const roleElement = (inputs: Record<string, unknown>): HTMLElement => {
    const fixture = TestBed.createComponent(GenericProgress);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    return fixture.nativeElement.querySelector('[role="progressbar"], [role="meter"]');
  };

  it('should announce valueText as aria-valuetext in every variant', () => {
    for (const variant of [{}, { segmented: true }, { hearts: true }]) {
      const element = roleElement({ value: 100, max: 100, valueText: '135,4 %', ...variant });
      expect(element.getAttribute('aria-valuetext'), JSON.stringify(variant)).toBe('135,4 %');
    }
  });

  it('should not add aria-valuetext by default', () => {
    // Hearts stay under the default cap of 10: compact hearts announce value/max on their own.
    for (const variant of [{}, { segmented: true }, { hearts: true, max: 5, value: 2 }]) {
      const element = roleElement({ value: 40, max: 100, ...variant });
      expect(element.hasAttribute('aria-valuetext'), JSON.stringify(variant)).toBe(false);
    }
  });

  it('should keep the bar clamped to max while aria-valuenow keeps the given value', () => {
    const element = roleElement({ value: 135.4, max: 100, valueText: '135,4 %' });
    expect(element.getAttribute('aria-valuenow')).toBe('135.4');
    expect((element.firstElementChild as HTMLElement).style.width).toBe('100%');
  });

  it('places a large percentage beside the continuous bar while retaining its accessible name', () => {
    const fixture = TestBed.createComponent(GenericProgress);
    fixture.componentRef.setInput('value', 72);
    fixture.componentRef.setInput('label', 'Completion');
    fixture.componentRef.setInput('showPercent', true);
    fixture.componentRef.setInput('valueSize', 'large');
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[role="progressbar"]')?.getAttribute('aria-label')).toBe('Completion');
    expect(el.querySelector('.tpi-progress-large-value > .tpi-num')?.textContent).toContain('72%');
  });

  it('names the progressbar via ariaLabel without rendering a visual label element', () => {
    const fixture = TestBed.createComponent(GenericProgress);
    fixture.componentRef.setInput('value', 50);
    fixture.componentRef.setInput('ariaLabel', 'Custom Accessible Name');
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.querySelector('[role="progressbar"]')?.getAttribute('aria-label')).toBe(
      'Custom Accessible Name',
    );
    expect(el.querySelector('.label')).toBeNull();
  });

  it('draws a stacked bar with a segment per level and lists them in its text alternative', () => {
    const fixture = TestBed.createComponent(GenericProgress);
    fixture.componentRef.setInput('label', 'Total');
    fixture.componentRef.setInput('stack', [
      { value: 6, tone: 'success', label: 'Fácil' },
      { value: 3, tone: 'gold', label: 'Media' },
      { value: 1, tone: 'danger', label: 'Difícil' },
    ]);
    fixture.detectChanges();
    const bar = fixture.nativeElement.querySelector('[role="img"]') as HTMLElement;
    expect(bar.getAttribute('aria-label')).toBe('Total: Fácil: 6, Media: 3, Difícil: 1');
    const parts = bar.querySelectorAll<HTMLElement>('.part');
    expect(Array.from(parts).map(part => part.style.width)).toEqual(['60%', '30%', '10%']);
    expect(fixture.nativeElement.querySelector('[role="progressbar"]')).toBeNull();
  });

  it('skips empty levels in the stacked bar', () => {
    const fixture = TestBed.createComponent(GenericProgress);
    fixture.componentRef.setInput('stack', [
      { value: 0, tone: 'success', label: 'Fácil' },
      { value: 2, tone: 'danger', label: 'Difícil' },
    ]);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('.part').length).toBe(1);
  });

  it('lays the stacked bar out inside the progress line, so it keeps its height', () => {
    const fixture = TestBed.createComponent(GenericProgress);
    fixture.componentRef.setInput('stack', [{ value: 1, tone: 'success', label: 'Fácil' }]);
    fixture.detectChanges();
    expect(
      fixture.nativeElement.querySelector('.tpi-progress-line > .tpi-bar.stack'),
    ).not.toBeNull();
  });

  describe('hearts mode and compact hearts cap (#484)', () => {
    it('renders normal hearts when round(max) <= maxDrawnHearts below the cap and with showValue false', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 5);
      fixture.componentRef.setInput('value', 3);
      fixture.componentRef.setInput('showValue', false);
      fixture.detectChanges();

      const el: HTMLElement = fixture.nativeElement;
      expect(el.querySelectorAll('svg').length).toBe(5);
      expect(el.querySelectorAll('svg.tpi-lost').length).toBe(2);
      expect(el.querySelector('.count')).toBeNull();
      expect(fixture.componentInstance.compactHearts()).toBe(false);
    });

    it('renders normal hearts exactly at the cap with showValue false and true', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 10);
      fixture.componentRef.setInput('value', 7);
      fixture.componentRef.setInput('showValue', false);
      fixture.detectChanges();

      const el: HTMLElement = fixture.nativeElement;
      expect(el.querySelectorAll('svg').length).toBe(10);
      expect(el.querySelectorAll('svg.tpi-lost').length).toBe(3);
      expect(el.querySelector('.count')).toBeNull();
      expect(fixture.componentInstance.compactHearts()).toBe(false);

      fixture.componentRef.setInput('showValue', true);
      fixture.detectChanges();
      expect(el.querySelector('.count')?.textContent?.trim()).toBe('7/10');
    });

    it('renders one filled heart and visible text when max > cap with value > 0, even with showValue false', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 20);
      fixture.componentRef.setInput('value', 5);
      fixture.componentRef.setInput('showValue', false);
      fixture.detectChanges();

      const el: HTMLElement = fixture.nativeElement;
      const svgs = el.querySelectorAll('svg');
      expect(svgs.length).toBe(1);
      expect(svgs[0].classList.contains('tpi-lost')).toBe(false);
      expect(el.querySelector('.count')?.textContent?.trim()).toBe('5/20');
      expect(fixture.componentInstance.compactHearts()).toBe(true);
    });

    it('renders one lost heart with visible text when max > cap and value = 0', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 15);
      fixture.componentRef.setInput('value', 0);
      fixture.componentRef.setInput('showValue', false);
      fixture.detectChanges();

      const el: HTMLElement = fixture.nativeElement;
      const svgs = el.querySelectorAll('svg');
      expect(svgs.length).toBe(1);
      expect(svgs[0].classList.contains('tpi-lost')).toBe(true);
      expect(el.querySelector('.count')?.textContent?.trim()).toBe('0/15');
      expect(fixture.componentInstance.compactHearts()).toBe(true);
    });

    it('draws zero hearts when max = 0 and does not activate compact mode', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 0);
      fixture.componentRef.setInput('value', 0);
      fixture.detectChanges();

      const el: HTMLElement = fixture.nativeElement;
      expect(el.querySelectorAll('svg').length).toBe(0);
      expect(fixture.componentInstance.compactHearts()).toBe(false);
    });

    it('shows the real unclamped value in compact mode when value > max', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 120);
      fixture.componentRef.setInput('value', 150);
      fixture.detectChanges();

      const el: HTMLElement = fixture.nativeElement;
      const svgs = el.querySelectorAll('svg');
      expect(svgs.length).toBe(1);
      expect(svgs[0].classList.contains('tpi-lost')).toBe(false);
      expect(el.querySelector('.count')?.textContent?.trim()).toBe('150/120');
      expect(fixture.componentInstance.compactHearts()).toBe(true);
    });

    it('respects a custom maxDrawnHearts threshold', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('maxDrawnHearts', 4);
      fixture.componentRef.setInput('max', 4);
      fixture.componentRef.setInput('value', 2);
      fixture.detectChanges();

      const el: HTMLElement = fixture.nativeElement;
      expect(el.querySelectorAll('svg').length).toBe(4);
      expect(fixture.componentInstance.compactHearts()).toBe(false);

      fixture.componentRef.setInput('max', 5);
      fixture.detectChanges();
      expect(el.querySelectorAll('svg').length).toBe(1);
      expect(fixture.componentInstance.compactHearts()).toBe(true);
      expect(el.querySelector('.count')?.textContent?.trim()).toBe('2/5');
    });

    it('coerces invalid maxDrawnHearts (0, -3, NaN, 2.7) without throwing and never draws more hearts than the cap', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);

      // 0 coerces to 1
      fixture.componentRef.setInput('maxDrawnHearts', 0);
      fixture.componentRef.setInput('max', 5);
      fixture.componentRef.setInput('value', 3);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelectorAll('svg').length).toBe(1);
      expect(fixture.componentInstance.compactHearts()).toBe(true);

      fixture.componentRef.setInput('max', 1);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelectorAll('svg').length).toBe(1);
      expect(fixture.componentInstance.compactHearts()).toBe(false);

      // -3 coerces to 1
      fixture.componentRef.setInput('maxDrawnHearts', -3);
      fixture.componentRef.setInput('max', 5);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelectorAll('svg').length).toBe(1);
      expect(fixture.componentInstance.compactHearts()).toBe(true);

      // NaN coerces to 1
      fixture.componentRef.setInput('maxDrawnHearts', NaN);
      fixture.componentRef.setInput('max', 5);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelectorAll('svg').length).toBe(1);
      expect(fixture.componentInstance.compactHearts()).toBe(true);

      // 2.7 coerces to 2
      fixture.componentRef.setInput('maxDrawnHearts', 2.7);
      fixture.componentRef.setInput('max', 2);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelectorAll('svg').length).toBe(2);
      expect(fixture.componentInstance.compactHearts()).toBe(false);

      fixture.componentRef.setInput('max', 3);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelectorAll('svg').length).toBe(1);
      expect(fixture.componentInstance.compactHearts()).toBe(true);
    });

    it('treats Infinity as no cap and fills the compact heart with the rounded value', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('maxDrawnHearts', Infinity);
      fixture.componentRef.setInput('max', 30);
      fixture.componentRef.setInput('value', 3);
      fixture.detectChanges();
      expect(fixture.componentInstance.compactHearts()).toBe(false);
      expect(fixture.nativeElement.querySelectorAll('svg').length).toBe(30);

      fixture.componentRef.setInput('maxDrawnHearts', 10);
      fixture.componentRef.setInput('max', 11);
      fixture.componentRef.setInput('value', 0.4);
      fixture.detectChanges();
      expect(fixture.componentInstance.compactHearts()).toBe(true);
      expect(fixture.componentInstance.heartSlots()).toEqual([false]);

      fixture.componentRef.setInput('value', 0.6);
      fixture.detectChanges();
      expect(fixture.componentInstance.heartSlots()).toEqual([true]);
    });

    it('announces value/max as aria-valuetext in compact mode unless valueText is set', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 120);
      fixture.componentRef.setInput('value', 150);
      fixture.detectChanges();
      const meter = () => fixture.nativeElement.querySelector('[role="meter"]') as HTMLElement;
      expect(meter().getAttribute('aria-valuetext')).toBe('150/120');

      fixture.componentRef.setInput('valueText', '150 vidas');
      fixture.detectChanges();
      expect(meter().getAttribute('aria-valuetext')).toBe('150 vidas');

      // An empty valueText would announce nothing, so the compact count still applies.
      fixture.componentRef.setInput('valueText', '');
      fixture.detectChanges();
      expect(meter().getAttribute('aria-valuetext')).toBe('150/120');

      fixture.componentRef.setInput('valueText', null);
      fixture.componentRef.setInput('max', 5);
      fixture.componentRef.setInput('value', 3);
      fixture.detectChanges();
      expect(meter().hasAttribute('aria-valuetext')).toBe(false);
    });

    it('keeps raw aria-valuenow and aria-valuemax in compact mode with role="meter"', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 120);
      fixture.componentRef.setInput('value', 150);
      fixture.componentRef.setInput('label', 'Vidas restantes');
      fixture.detectChanges();

      const meter = fixture.nativeElement.querySelector('[role="meter"]');
      expect(meter).not.toBeNull();
      expect(meter?.getAttribute('aria-valuenow')).toBe('150');
      expect(meter?.getAttribute('aria-valuemax')).toBe('120');
      expect(meter?.getAttribute('aria-valuemin')).toBe('0');
      expect(meter?.getAttribute('aria-label')).toBe('Vidas restantes');
    });

    it('ensures heart svgs remain aria-hidden="true" in both normal and compact modes', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 3);
      fixture.componentRef.setInput('value', 2);
      fixture.detectChanges();

      const normalSvgs = fixture.nativeElement.querySelectorAll('svg');
      expect(normalSvgs.length).toBe(3);
      normalSvgs.forEach((svg: SVGElement) => {
        expect(svg.getAttribute('aria-hidden')).toBe('true');
      });

      fixture.componentRef.setInput('max', 25);
      fixture.detectChanges();
      const compactSvg = fixture.nativeElement.querySelector('svg');
      expect(compactSvg?.getAttribute('aria-hidden')).toBe('true');
    });

    it('renders max=100000 quickly with exactly one svg', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 100000);
      fixture.componentRef.setInput('value', 50000);
      const start = performance.now();
      fixture.detectChanges();
      const elapsed = performance.now() - start;

      const el: HTMLElement = fixture.nativeElement;
      const svgs = el.querySelectorAll('svg');
      expect(svgs.length).toBe(1);
      expect(el.querySelector('.count')?.textContent?.trim()).toBe('50000/100000');
      expect(elapsed).toBeLessThan(1000);
    });

    it('applies the compact class to .tpi-hearts only when max > cap', () => {
      const fixture = TestBed.createComponent(GenericProgress);
      fixture.componentRef.setInput('hearts', true);
      fixture.componentRef.setInput('max', 10);
      fixture.componentRef.setInput('value', 5);
      fixture.detectChanges();

      const heartsEl = fixture.nativeElement.querySelector('.tpi-hearts') as HTMLElement;
      expect(heartsEl.classList.contains('compact')).toBe(false);
      expect(Array.from(heartsEl.classList).sort()).toEqual(['size-md', 'tpi-hearts']);

      fixture.componentRef.setInput('max', 11);
      fixture.detectChanges();
      expect(heartsEl.classList.contains('compact')).toBe(true);
      expect(Array.from(heartsEl.classList).sort()).toEqual(['compact', 'size-md', 'tpi-hearts']);
    });
  });
});
