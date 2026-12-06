import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { TimeseriesBar, TimeseriesChartComponent } from './timeseries-chart.component';

function bar(overrides: Partial<TimeseriesBar> = {}): TimeseriesBar {
  return {
    key: '2026-09-28',
    label: '28/09',
    shortLabel: '28/09',
    value: 1.8,
    amount: 'US$ 1,80',
    isIncomplete: false,
    state: 'closed',
    details: [
      { term: 'Costo exacto', value: 'US$ 1,8000' },
      { term: 'Llamadas', value: '150' },
    ],
    ...overrides,
  };
}

describe('TimeseriesChartComponent', () => {
  let fixture: ComponentFixture<TimeseriesChartComponent>;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const cols = (): HTMLElement[] => Array.from(host().querySelectorAll<HTMLElement>('.col'));
  const buttons = (): HTMLButtonElement[] =>
    Array.from(host().querySelectorAll<HTMLButtonElement>('.col-button'));

  beforeEach(() => {
    TestBed.configureTestingModule({ imports: [TimeseriesChartComponent] });
    fixture = TestBed.createComponent(TimeseriesChartComponent);
  });

  it('draws one column per period, oldest first, with its amount over it and its period under it', () => {
    fixture.componentRef.setInput('bars', [
      bar(),
      bar({ key: '2026-10-05', label: '05/10 (parcial)', shortLabel: '05/10', amount: 'US$ 3,20' }),
    ]);
    fixture.detectChanges();

    expect(cols().map(col => col.querySelector('.col-label')?.textContent?.trim())).toEqual([
      '28/09',
      '05/10',
    ]);
    expect(cols().map(col => col.querySelector('.col-amount')?.textContent?.trim())).toEqual([
      'US$ 1,80',
      'US$ 3,20',
    ]);
  });

  it('reads each column as its full period and amount, state included', () => {
    fixture.componentRef.setInput('bars', [
      bar({
        label: '05/10 (parcial)',
        shortLabel: '05/10',
        isIncomplete: true,
        state: 'partial',
      }),
    ]);
    fixture.detectChanges();

    expect(buttons()[0].getAttribute('aria-label')).toBe('05/10 (parcial), US$ 1,80');
    expect(cols()[0].classList).toContain('is-incomplete');
  });

  it('names the list of columns after the heading of the page', () => {
    fixture.componentRef.setInput('bars', [bar()]);
    fixture.componentRef.setInput('labelledBy', 'h-chart');
    fixture.detectChanges();

    expect(host().querySelector('ul.cols')?.getAttribute('aria-labelledby')).toBe('h-chart');
  });

  describe('detail of a period', () => {
    beforeEach(() => {
      fixture.componentRef.setInput('bars', [
        bar(),
        bar({ key: '2026-10-05', label: '05/10 (parcial)', shortLabel: '05/10' }),
      ]);
      fixture.detectChanges();
    });

    it('starts closed', () => {
      expect(host().querySelector('.detail')).toBeNull();
      expect(buttons().map(button => button.getAttribute('aria-pressed'))).toEqual([
        'false',
        'false',
      ]);
    });

    it('opens the exact figures of the picked period under the chart, one at a time', () => {
      buttons()[1].click();
      fixture.detectChanges();

      expect(host().querySelectorAll('.detail')).toHaveLength(1);
      expect(host().querySelector('.detail-title')?.textContent?.trim()).toBe('05/10 (parcial)');
      expect(host().querySelector('.detail')?.textContent).toContain('US$ 1,8000');

      buttons()[0].click();
      fixture.detectChanges();

      expect(host().querySelectorAll('.detail')).toHaveLength(1);
      expect(host().querySelector('.detail-title')?.textContent?.trim()).toBe('28/09');
    });

    it('points the picked column at its figures', () => {
      buttons()[0].click();
      fixture.detectChanges();

      const detail = host().querySelector('.detail')!;
      expect(buttons()[0].getAttribute('aria-pressed')).toBe('true');
      expect(buttons()[0].getAttribute('aria-controls')).toBe(detail.id);
      expect(buttons()[1].hasAttribute('aria-controls')).toBe(false);
    });

    it('closes it again with the same column', () => {
      buttons()[0].click();
      fixture.detectChanges();
      buttons()[0].click();
      fixture.detectChanges();

      expect(host().querySelector('.detail')).toBeNull();
    });

    it('closes it when other periods come in', () => {
      buttons()[0].click();
      fixture.detectChanges();

      fixture.componentRef.setInput('bars', [bar({ key: '2026-10-12', label: '12/10' })]);
      fixture.detectChanges();

      expect(host().querySelector('.detail')).toBeNull();
    });
  });

  describe('legend', () => {
    const items = (): HTMLElement[] =>
      Array.from(host().querySelectorAll<HTMLElement>('.legend .legend-item'));

    it('draws no legend when it is given no states', () => {
      fixture.componentRef.setInput('bars', [bar()]);
      fixture.detectChanges();

      expect(host().querySelector('.legend')).toBeNull();
    });

    it('names each state with one word, as a labelled list', () => {
      fixture.componentRef.setInput('bars', [bar()]);
      fixture.componentRef.setInput('legendLabel', 'Referencias del gráfico');
      fixture.componentRef.setInput('legend', [
        {
          key: 'closed',
          label: 'Cerrado',
          description: 'suma todos sus días.',
          isIncomplete: false,
        },
        { key: 'partial', label: 'Parcial', description: 'sigue en curso.', isIncomplete: true },
      ]);
      fixture.detectChanges();

      const legend = host().querySelector('ul.legend')!;
      expect(legend.getAttribute('aria-label')).toBe('Referencias del gráfico');
      expect(items().map(item => item.textContent?.trim())).toEqual(['Cerrado', 'Parcial']);
    });

    it('paints each state with a color of its own and hides the swatch from screen readers', () => {
      fixture.componentRef.setInput('bars', [bar()]);
      fixture.componentRef.setInput('legend', [
        { key: 'closed', label: 'Cerrado', description: '', isIncomplete: false },
        { key: 'partial', label: 'Parcial', description: '', isIncomplete: true },
        { key: 'clipped', label: 'Recortado', description: '', isIncomplete: true },
      ]);
      fixture.detectChanges();

      const swatches = items().map(item => item.querySelector('.legend-swatch')!);
      expect(swatches.map(swatch => swatch.classList.contains('tone-partial'))).toEqual([
        false,
        true,
        false,
      ]);
      expect(swatches.map(swatch => swatch.classList.contains('tone-clipped'))).toEqual([
        false,
        false,
        true,
      ]);
      expect(swatches.every(swatch => swatch.getAttribute('aria-hidden') === 'true')).toBe(true);
    });

    it('paints a column with the tone of its state', () => {
      fixture.componentRef.setInput('bars', [
        bar({ key: 'a', state: 'partial', isIncomplete: true }),
        bar({ key: 'b', state: 'clipped', isIncomplete: true }),
      ]);
      fixture.detectChanges();

      expect(cols()[0].classList).toContain('tone-partial');
      expect(cols()[1].classList).toContain('tone-clipped');
    });
  });

  /** Height (percent of the track) of every column, as rendered. */
  const heights = (): number[] =>
    Array.from(host().querySelectorAll<HTMLElement>('.col-bar')).map(col =>
      parseFloat(col.style.blockSize),
    );

  it('sizes the columns against the scale it is given, so a page keeps the whole-range scale', () => {
    fixture.componentRef.setInput('bars', [bar({ value: 3 })]);
    fixture.componentRef.setInput('scale', 12);
    fixture.detectChanges();

    expect(heights()).toEqual([25]);
  });

  it('sizes every column against the most expensive period when no scale is given', () => {
    fixture.componentRef.setInput('bars', [
      bar({ value: 1 }),
      bar({ key: '2026-10-05', label: '05/10', value: 4 }),
    ]);
    fixture.detectChanges();

    expect(heights()).toEqual([25, 100]);
  });

  it('draws flat columns against a scale of one when every period is zero', () => {
    fixture.componentRef.setInput('bars', [
      bar({ value: 0 }),
      bar({ key: '2026-10-05', label: '05/10', value: 0 }),
    ]);
    fixture.detectChanges();

    expect(heights()).toEqual([0, 0]);
  });
});
