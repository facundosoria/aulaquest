import { TestBed } from '@angular/core/testing';
import { afterAll, afterEach, beforeEach, describe, expect, it } from 'vitest';
import { GenericChart, GenericChartPoint } from './chart';

const points = (count: number, label = (i: number) => `D${i + 1}`): GenericChartPoint[] =>
  Array.from({ length: count }, (_, i) => ({ label: label(i), value: (i % 7) + 1 }));

describe('GenericChart', () => {
  const render = (inputs: Record<string, unknown>) => {
    const fixture = TestBed.createComponent(GenericChart);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    const texts = (selector: string) =>
      Array.from(root.querySelectorAll(selector), el => el.textContent?.trim() ?? '');
    return { fixture, root, texts };
  };

  describe('accessible name', () => {
    const name = (inputs: Record<string, unknown>) =>
      render(inputs).root.querySelector('svg')?.getAttribute('aria-label');

    it('should list every point up to 24 points', () => {
      const listed = name({ data: points(24) });
      expect(listed?.split(', ')).toHaveLength(24);
      expect(listed?.startsWith('D1 1, D2 2')).toBe(true);
    });

    it('should summarise the chart from 25 points on instead of listing them', () => {
      expect(name({ data: points(366) })).toBe('366 valores, máximo 7');
      expect(name({ data: points(25) })).toBe('25 valores, máximo 7');
    });

    it('should start the summary with the caption and format the maximum', () => {
      expect(
        name({
          data: points(40),
          caption: 'Costo por día',
          valueFormat: (value: number) => `US$ ${value.toFixed(2)}`,
        }),
      ).toBe('Costo por día, 40 valores, máximo US$ 7.00');
    });

    it('should let the consumer word the summary', () => {
      expect(
        name({
          data: points(30),
          summaryText: (count: number, max: string) => `${count} values, highest ${max}`,
        }),
      ).toBe('30 values, highest 7');
    });

    it('should leave the name empty when there are no points', () => {
      expect(name({ data: [] })).toBe('');
    });
  });

  describe('valueFormat', () => {
    const money = (value: number) => `$${value.toFixed(2)}`;

    it('should format the value labels, the titles and the accessible name of a bar chart', () => {
      const { root, texts } = render({
        data: [
          { label: 'Lun', value: 1.8 },
          { label: 'Mar', value: 3 },
        ],
        valueFormat: money,
      });
      expect(texts('.tpi-chart-value')).toEqual(['$1.80', '$3.00']);
      expect(texts('rect.tpi-chart-bar title')).toEqual(['Lun: $1.80', 'Mar: $3.00']);
      expect(root.querySelector('svg')?.getAttribute('aria-label')).toBe('Lun $1.80, Mar $3.00');
    });

    it('should print raw numbers when no format is given', () => {
      const { texts } = render({ data: [{ label: 'Lun', value: 1.8 }] });
      expect(texts('.tpi-chart-value')).toEqual(['1.8']);
    });

    it('should format the legend and the total of a donut', () => {
      const { texts } = render({
        type: 'donut',
        data: [
          { label: 'A', value: 1 },
          { label: 'B', value: 2 },
        ],
        valueFormat: money,
      });
      expect(texts('.tpi-chart-total')).toEqual(['$3.00']);
      expect(texts('text.tpi-chart-label')).toEqual(['A · $1.00', 'B · $2.00']);
    });
  });

  describe('donut legend', () => {
    const layout = (count: number) => {
      const { root } = render({ type: 'donut', data: points(count) });
      const viewHeight = Number(root.querySelector('svg')?.getAttribute('viewBox')?.split(' ')[3]);
      const swatches = Array.from(root.querySelectorAll('rect'), r => Number(r.getAttribute('y')));
      return { viewHeight, swatches };
    };

    it('should keep the default viewBox height and fit five entries inside it', () => {
      const { viewHeight, swatches } = layout(5);
      expect(viewHeight).toBe(160);
      expect(swatches).toHaveLength(5);
      expect(Math.min(...swatches)).toBeGreaterThanOrEqual(0);
      expect(Math.max(...swatches) + 12).toBeLessThanOrEqual(160);
    });

    it('should tighten the legend so eight entries still fit in the default viewBox', () => {
      const { viewHeight, swatches } = layout(8);
      expect(viewHeight).toBe(160);
      expect(swatches[1] - swatches[0]).toBeGreaterThanOrEqual(16);
      expect(Math.min(...swatches)).toBeGreaterThanOrEqual(0);
      expect(Math.max(...swatches) + 12).toBeLessThanOrEqual(160);
    });

    it('should grow the viewBox so every entry of a longer legend is drawn', () => {
      const { viewHeight, swatches } = layout(12);
      expect(viewHeight).toBeGreaterThan(160);
      expect(swatches[1] - swatches[0]).toBe(16);
      expect(Math.min(...swatches)).toBeGreaterThanOrEqual(0);
      expect(Math.max(...swatches) + 12).toBeLessThanOrEqual(viewHeight);
    });

    it('should keep an explicit height literal however long the legend is', () => {
      const svg = (count: number) =>
        render({ type: 'donut', height: 160, data: points(count) }).root.querySelector('svg')!;
      expect(svg(8).style.height).toBe('160px');
      expect(svg(12).style.height).toBe('160px');
    });

    it('should leave bar charts at the default height', () => {
      const { root } = render({ data: points(8) });
      expect(root.querySelector('svg')?.getAttribute('viewBox')).toBe('0 0 300 160');
    });
  });

  describe('max', () => {
    const barHeights = (root: HTMLElement) =>
      Array.from(root.querySelectorAll('rect.tpi-chart-bar'), bar =>
        Number(bar.getAttribute('height')),
      );

    it('should scale to the largest value by default', () => {
      const { root } = render({ data: points(2).map((p, i) => ({ ...p, value: [2, 4][i] })) });
      const [small, large] = barHeights(root);
      expect(large).toBeCloseTo(112, 5);
      expect(small).toBeCloseTo(56, 5);
    });

    it('should use a fixed max so charts can share a scale', () => {
      const { root } = render({
        data: points(2).map((p, i) => ({ ...p, value: [2, 4][i] })),
        max: 10,
      });
      const [small, large] = barHeights(root);
      expect(large).toBeCloseTo(44.8, 5);
      expect(small).toBeCloseTo(22.4, 5);
    });

    it('should draw a value above max at the top of the scale, inside the chart', () => {
      const { root, texts } = render({
        data: [
          { label: 'a', value: 20 },
          { label: 'b', value: 5 },
        ],
        max: 10,
      });
      const bar = root.querySelector('rect.tpi-chart-bar') as SVGRectElement;
      const value = root.querySelector('.tpi-chart-value') as SVGTextElement;
      expect(Number(bar.getAttribute('y'))).toBeCloseTo(24, 5);
      expect(Number(bar.getAttribute('height'))).toBeCloseTo(112, 5);
      expect(Number(value.getAttribute('y'))).toBeGreaterThan(0);
      expect(texts('.tpi-chart-value')[0]).toBe('20');
    });

    it('should keep a line point above max inside the chart', () => {
      const { root } = render({
        type: 'line',
        data: [
          { label: 'a', value: 20 },
          { label: 'b', value: 5 },
        ],
        max: 10,
      });
      const dot = root.querySelector('circle.tpi-chart-dot') as SVGCircleElement;
      expect(Number(dot.getAttribute('cy'))).toBeCloseTo(24, 5);
    });

    it('should ignore a max that is not positive', () => {
      const { root } = render({ data: [{ label: 'a', value: 4 }], max: 0 });
      expect(barHeights(root)[0]).toBeCloseTo(112, 5);
    });
  });

  describe('showValues', () => {
    it('should show the values of a few bars in auto mode', () => {
      expect(render({ data: points(5) }).texts('.tpi-chart-value')).toHaveLength(5);
    });

    it('should hide the values when they would overlap in auto mode', () => {
      expect(render({ data: points(80) }).texts('.tpi-chart-value')).toHaveLength(0);
    });

    it('should force the values on or off', () => {
      expect(render({ data: points(80), showValues: true }).texts('.tpi-chart-value')).toHaveLength(
        80,
      );
      expect(render({ data: points(5), showValues: false }).texts('.tpi-chart-value')).toHaveLength(
        0,
      );
    });
  });

  describe('labelMode', () => {
    const labels = (count: number) => points(count, i => `2026-${String(i).padStart(3, '0')}`);

    it('should show every label when there are few columns', () => {
      expect(render({ data: points(7) }).texts('text.tpi-chart-label')).toHaveLength(7);
    });

    it('should thin the labels in auto mode so they do not overlap', () => {
      const { root, texts } = render({ data: labels(40) });
      const shown = texts('text.tpi-chart-label');
      expect(shown.length).toBeGreaterThan(0);
      expect(shown.length).toBeLessThan(40);
      expect(shown[0]).toBe('2026-000');

      const xs = Array.from(root.querySelectorAll('text.tpi-chart-label'), el =>
        Number(el.getAttribute('x')),
      );
      const textWidth = '2026-000'.length * 6;
      for (let i = 1; i < xs.length; i++)
        expect(xs[i] - xs[i - 1]).toBeGreaterThanOrEqual(textWidth);
    });

    it('should keep every label of a 366-day range apart', () => {
      const { root } = render({ data: labels(366) });
      const xs = Array.from(root.querySelectorAll('text.tpi-chart-label'), el =>
        Number(el.getAttribute('x')),
      );
      expect(xs.length).toBeGreaterThan(0);
      expect(xs.length).toBeLessThan(40);
      for (let i = 1; i < xs.length; i++) expect(xs[i] - xs[i - 1]).toBeGreaterThanOrEqual(48);
    });

    it('should show every label in all mode', () => {
      expect(
        render({ data: labels(40), labelMode: 'all' }).texts('text.tpi-chart-label'),
      ).toHaveLength(40);
    });

    it('should keep tilted labels inside the chart, also the last one', () => {
      const { root } = render({ data: points(12, i => `Semana ${i + 1}`), labelMode: 'rotate' });
      const labels = Array.from(root.querySelectorAll('text.tpi-chart-label'));
      expect(labels.length).toBeGreaterThan(0);
      const textWidth = 'Semana 12'.length * 6;
      const last = labels[labels.length - 1];
      // A label tilted 45 degrees reaches textWidth * cos(45deg) to the right of where it starts.
      expect(Number(last.getAttribute('x')) + textWidth * 0.71).toBeLessThanOrEqual(300);
    });

    it('should rotate the labels in rotate mode', () => {
      const { root } = render({ data: labels(12), labelMode: 'rotate' });
      const label = root.querySelector('text.tpi-chart-label') as SVGTextElement;
      expect(label.getAttribute('transform')).toMatch(/^rotate\(45 /);
      expect(label.getAttribute('text-anchor')).toBe('start');
    });
  });

  describe('valueAxis', () => {
    it('should not draw an axis by default', () => {
      expect(render({ data: points(5) }).texts('.tpi-chart-tick')).toHaveLength(0);
    });

    it('should draw formatted ticks from zero up to the scale max', () => {
      const { texts } = render({
        data: [
          { label: 'a', value: 2 },
          { label: 'b', value: 8 },
        ],
        valueAxis: true,
        valueFormat: (value: number) => `${value} USD`,
      });
      expect(texts('.tpi-chart-tick')).toEqual(['0 USD', '2 USD', '4 USD', '6 USD', '8 USD']);
    });

    it('should reserve room on the left so the ticks stay inside the chart', () => {
      const withAxis = render({
        data: [{ label: 'a', value: 1000 }],
        valueAxis: true,
      }).root.querySelector('line.tpi-chart-axis') as SVGLineElement;
      expect(Number(withAxis.getAttribute('x1'))).toBeGreaterThan(24);
    });
  });

  describe('view', () => {
    const data = [
      { label: 'Lun', value: 1.5 },
      { label: 'Mar', value: 3 },
    ];

    it('should show only the drawing by default, with no selector or table', () => {
      const { root } = render({ data });
      expect(root.querySelector('svg')).not.toBeNull();
      expect(root.querySelector('table')).toBeNull();
      expect(root.querySelector('generic-segmented')).toBeNull();
    });

    it('should derive the table from the series with formatted values', () => {
      const { root, texts } = render({
        data,
        view: 'table',
        caption: 'Entregas',
        valueFormat: (value: number) => `${value} u`,
      });
      expect(root.querySelector('svg')).toBeNull();
      expect(texts('tbody th')).toEqual(['Lun', 'Mar']);
      expect(texts('tbody td')).toEqual(['1.5 u', '3 u']);
      expect(texts('thead th')).toEqual(['Categoría', 'Valor']);
      expect(root.querySelector('caption')?.textContent?.trim()).toBe('Entregas');
    });

    it('should show the drawing and the table in both mode', () => {
      const { root } = render({ data, view: 'both' });
      expect(root.querySelector('svg')).not.toBeNull();
      expect(root.querySelectorAll('tbody tr')).toHaveLength(2);
    });

    it('should switch the view from the built-in selector', () => {
      const { fixture, root } = render({ data, viewSelector: true });
      const buttons = Array.from(root.querySelectorAll('generic-segmented button'));
      expect(buttons.map(b => b.textContent?.trim())).toEqual(['Gráfico', 'Tabla', 'Ambos']);
      expect(buttons[0].getAttribute('aria-pressed')).toBe('true');
      (buttons[1] as HTMLButtonElement).click();
      fixture.detectChanges();
      expect(fixture.componentInstance.view()).toBe('table');
      expect(root.querySelector('svg')).toBeNull();
      expect(root.querySelector('table')).not.toBeNull();
    });

    it('should name the selector group and accept custom wording', () => {
      const { root } = render({
        data,
        viewSelector: true,
        viewLabels: {
          group: 'Data view',
          chart: 'Chart',
          table: 'Table',
          both: 'Both',
          labelHeader: 'Day',
          valueHeader: 'Count',
        },
        view: 'table',
      });
      expect(root.querySelector('[role="group"]')?.getAttribute('aria-label')).toBe('Data view');
      expect(root.querySelector('thead th')?.textContent?.trim()).toBe('Day');
    });
  });

  describe('edge cases', () => {
    const attributesWithNaN = (root: HTMLElement) =>
      Array.from(root.querySelectorAll('*')).flatMap(el =>
        Array.from(el.attributes)
          .filter(attribute => /NaN|Infinity/.test(attribute.value))
          .map(attribute => `${el.tagName} ${attribute.name}=${attribute.value}`),
      );

    it('should draw no NaN for no data, all zeros or a single point', () => {
      for (const data of [[], [{ label: 'a', value: 0 }], [{ label: 'a', value: 5 }]]) {
        for (const type of ['bar', 'line']) {
          const { root } = render({ type, data, valueAxis: true, labelMode: 'rotate' });
          expect(attributesWithNaN(root), `${type} ${JSON.stringify(data)}`).toEqual([]);
        }
      }
    });
  });

  describe('pixel mode (barWidth, barGap)', () => {
    const BAR = 44;
    const GAP = 82;
    const weeks = (count: number): GenericChartPoint[] =>
      Array.from({ length: count }, (_, i) => ({ label: `S${i + 1}`, value: (i + 1) * 40 }));
    const bars = (root: HTMLElement) =>
      Array.from(root.querySelectorAll('rect.tpi-chart-bar'), bar => ({
        x: Number(bar.getAttribute('x')),
        y: Number(bar.getAttribute('y')),
        w: Number(bar.getAttribute('width')),
        h: Number(bar.getAttribute('height')),
      }));
    const viewBox = (root: HTMLElement) =>
      root.querySelector('svg')!.getAttribute('viewBox')!.split(' ').map(Number);

    it('should keep the default 300x160 drawing without barWidth', () => {
      const { root } = render({ data: weeks(2) });
      expect(viewBox(root)).toEqual([0, 0, 300, 160]);
      expect(root.querySelector('svg')!.style.width).toBe('');
    });

    it('should draw every bar with the exact width in px, whatever the number of points', () => {
      for (const count of [2, 6, 12]) {
        const { root } = render({ data: weeks(count), barWidth: BAR, barGap: GAP });
        expect(bars(root).map(bar => bar.w)).toEqual(Array(count).fill(BAR));
      }
    });

    it('should lay the columns at barWidth + barGap and size the svg to that width', () => {
      const { root } = render({ data: weeks(2), barWidth: BAR, barGap: GAP });
      const [first, second] = bars(root);
      expect(second.x - first.x).toBe(BAR + GAP);
      const [, , width] = viewBox(root);
      expect(root.querySelector('svg')!.style.width).toBe(`${width}px`);
    });

    it('should let a fixed-pitch chart scroll sideways as a focusable, named region', () => {
      const { root } = render({ data: weeks(12), barWidth: BAR, barGap: GAP, caption: 'XP' });
      const canvas = root.querySelector('.tpi-chart-canvas')!;
      expect(canvas.classList.contains('tpi-chart-canvas--scroll')).toBe(true);
      expect(canvas.getAttribute('tabindex')).toBe('0');
      expect(canvas.getAttribute('aria-label')).toBe('XP');
    });

    it('should not make a responsive chart focusable', () => {
      const { root } = render({ data: weeks(3), barWidth: BAR });
      const canvas = root.querySelector('.tpi-chart-canvas')!;
      expect(canvas.classList.contains('tpi-chart-canvas--scroll')).toBe(false);
      expect(canvas.hasAttribute('tabindex')).toBe(false);
    });

    it('should use the height as the real height of the drawing, so 1 unit is 1 px', () => {
      const { root } = render({ data: weeks(3), barWidth: BAR, barGap: 20, height: 200 });
      expect(viewBox(root)[3]).toBe(200);
      expect(root.querySelector('svg')!.style.height).toBe('200px');
    });

    it('should not draw a bar for a zero value and clip a value above a fixed max to the top', () => {
      const { root } = render({
        data: [
          { label: 'S1', value: 0 },
          { label: 'S2', value: 5000 },
          { label: 'S3', value: 250 },
        ],
        barWidth: BAR,
        barGap: 20,
        max: 500,
        showValues: true,
      });
      const [zero, over, half] = bars(root);
      expect(zero.h).toBe(0);
      // Top padding of the plot area is 24: the clipped bar stops there, not above the chart.
      expect(over.y).toBe(24);
      expect(half.h).toBeCloseTo(over.h / 2);
      expect(root.querySelectorAll('.tpi-chart-value')[1].textContent?.trim()).toBe('5000');
    });

    it('should fall back to the responsive layout with a negative or non-finite barGap', () => {
      for (const barGap of [-10, Number.NaN]) {
        const { root } = render({ data: weeks(3), barWidth: BAR, barGap });
        expect(root.querySelector('svg')!.style.width).toBe('');
        expect(bars(root).map(bar => bar.w)).toEqual([BAR, BAR, BAR]);
      }
    });

    it('should leave pixel mode off when barWidth is not a positive number', () => {
      for (const barWidth of [0, -44, Number.NaN]) {
        expect(viewBox(render({ data: weeks(3), barWidth }).root)).toEqual([0, 0, 300, 160]);
      }
    });

    it('should ignore barWidth for line and donut charts', () => {
      expect(viewBox(render({ type: 'line', data: weeks(3), barWidth: BAR }).root)).toEqual([
        0, 0, 300, 160,
      ]);
      expect(viewBox(render({ type: 'donut', data: weeks(3), barWidth: BAR }).root)).toEqual([
        0, 0, 300, 160,
      ]);
    });
  });

  describe('pixel mode measurement', () => {
    type Callback = () => void;
    let observers: { callback: Callback; observed: Element[]; disconnected: boolean }[] = [];
    let width = 600;
    const original = globalThis.ResizeObserver;
    const descriptor = Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'clientWidth');

    beforeEach(() => {
      observers = [];
      width = 600;
      globalThis.ResizeObserver = class {
        private readonly entry: (typeof observers)[number];
        constructor(callback: Callback) {
          this.entry = { callback, observed: [], disconnected: false };
          observers.push(this.entry);
        }
        observe(target: Element) {
          this.entry.observed.push(target);
        }
        unobserve() {
          // Not used by the chart.
        }
        disconnect() {
          this.entry.disconnected = true;
        }
      } as unknown as typeof ResizeObserver;
      Object.defineProperty(HTMLElement.prototype, 'clientWidth', {
        configurable: true,
        get(this: HTMLElement) {
          return this.tagName === 'FIGURE' ? width : 0;
        },
      });
    });

    afterEach(() => {
      globalThis.ResizeObserver = original;
      // jsdom defines `clientWidth` on `Element.prototype`, so there is usually no own descriptor to
      // put back: delete the override instead. Left behind, it shadows every later `Element`
      // mock of `clientWidth` in the same worker (specs share globals with `isolate: false`).
      if (descriptor) Object.defineProperty(HTMLElement.prototype, 'clientWidth', descriptor);
      else Reflect.deleteProperty(HTMLElement.prototype, 'clientWidth');
    });

    afterAll(() => {
      expect(Object.getOwnPropertyDescriptor(HTMLElement.prototype, 'clientWidth')).toEqual(
        descriptor,
      );
    });

    const data: GenericChartPoint[] = [
      { label: 'S1', value: 10 },
      { label: 'S2', value: 20 },
    ];
    const viewWidth = (root: HTMLElement) =>
      Number(root.querySelector('svg')!.getAttribute('viewBox')!.split(' ')[2]);

    it('should draw at the measured width of the figure and follow its resizes', () => {
      const { fixture, root } = render({ data, barWidth: 44 });
      expect(viewWidth(root)).toBe(600);
      expect(observers[0].observed[0].tagName).toBe('FIGURE');
      width = 900;
      observers[0].callback();
      fixture.detectChanges();
      expect(viewWidth(root)).toBe(900);
    });

    it('should keep the measurement when the chart starts as a table and switches to the drawing', () => {
      const { fixture, root } = render({ data, barWidth: 44, view: 'table' });
      expect(root.querySelector('svg')).toBeNull();
      fixture.componentRef.setInput('view', 'chart');
      fixture.detectChanges();
      expect(viewWidth(root)).toBe(600);
      expect(root.querySelector('svg')!.style.visibility).toBe('');
    });

    it('should shrink a bar wider than its column so it does not cover the next one', () => {
      const twelve = Array.from({ length: 12 }, (_, i) => ({ label: `S${i + 1}`, value: i + 1 }));
      const { root } = render({ data: twelve, barWidth: 400 });
      const rects = Array.from(root.querySelectorAll('rect.tpi-chart-bar'), bar => ({
        x: Number(bar.getAttribute('x')),
        w: Number(bar.getAttribute('width')),
      }));
      expect(rects[0].w).toBeLessThan(400);
      expect(rects[0].x + rects[0].w).toBeLessThanOrEqual(rects[1].x);
    });

    it('should disconnect the observer when the chart is destroyed', () => {
      const { fixture } = render({ data, barWidth: 44 });
      fixture.destroy();
      expect(observers[0].disconnected).toBe(true);
    });
  });

  describe('per-bar tone, sublabel and chosen values', () => {
    const data: GenericChartPoint[] = [
      { label: 'S1', value: 120 },
      { label: 'S2', value: 480 },
      { label: 'S3', value: 410 },
      { label: 'S4', value: 90, tone: 'muted', sublabel: 'en curso' },
    ];

    it('should draw a muted bar with its own class', () => {
      const { root } = render({ data });
      const muted = Array.from(root.querySelectorAll('rect.tpi-chart-bar'), bar =>
        bar.classList.contains('tpi-chart-bar--muted'),
      );
      expect(muted).toEqual([false, false, false, true]);
    });

    it('should draw the sublabel and read it with the label in the name and the bar title', () => {
      const { root, texts } = render({ data });
      expect(texts('.tpi-chart-sublabel')).toEqual(['en curso']);
      expect(root.querySelector('svg')?.getAttribute('aria-label')).toBe(
        'S1 120, S2 480, S3 410, S4 (en curso) 90',
      );
      expect(texts('rect.tpi-chart-bar title')[3]).toBe('S4 (en curso): 90');
    });

    it('should read the sublabel but not draw it when the labels are rotated', () => {
      const { root, texts } = render({ data, labelMode: 'rotate' });
      expect(texts('.tpi-chart-sublabel')).toEqual([]);
      expect(root.querySelector('svg')?.getAttribute('aria-label')).toContain('S4 (en curso) 90');
    });

    it('should show the values only on the listed labels or indexes', () => {
      expect(render({ data, showValues: ['S2', 2] }).texts('.tpi-chart-value')).toEqual([
        '480',
        '410',
      ]);
      expect(render({ data, showValues: [] }).texts('.tpi-chart-value')).toEqual([]);
    });

    it('should draw no value labels for a list on line and donut charts', () => {
      expect(render({ type: 'line', data, showValues: ['S2'] }).texts('.tpi-chart-value')).toEqual(
        [],
      );
      expect(render({ type: 'donut', data, showValues: ['S2'] }).texts('.tpi-chart-value')).toEqual(
        [],
      );
    });

    it('should include the sublabel in the data table', () => {
      const { texts } = render({ data, view: 'table' });
      expect(texts('tbody th')).toEqual(['S1', 'S2', 'S3', 'S4 (en curso)']);
    });
  });
});
