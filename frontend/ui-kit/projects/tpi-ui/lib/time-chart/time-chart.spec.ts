import { ErrorHandler } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericTimeChart, resolveChartTokens } from './time-chart';
import { TIME_CHART_ENGINE_LOADER } from './time-chart-engine-loader';

const renderer = vi.hoisted(() => ({
  setOption: vi.fn(),
  dispose: vi.fn(),
  resize: vi.fn(),
  on: vi.fn(),
  group: '',
}));
const connect = vi.hoisted(() => vi.fn());
vi.mock('echarts/core', () => ({ use: vi.fn(), connect: vi.fn(), init: () => renderer }));

/** Lets the loader promise and the code awaiting it run to completion. */
const settle = () => new Promise<void>(resolve => setTimeout(resolve));

describe('GenericTimeChart', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    // Specs never download the real engine chunk; individual specs override this loader.
    TestBed.configureTestingModule({
      providers: [
        {
          provide: TIME_CHART_ENGINE_LOADER,
          useValue: () => Promise.resolve({ init: () => renderer, connect }),
        },
      ],
    });
    vi.stubGlobal(
      'ResizeObserver',
      class {
        observe(): void {
          /* Resize behavior is verified by the browser integration. */
        }
        disconnect(): void {
          /* Cleanup is verified through chart disposal below. */
        }
      },
    );
  });

  it('loads the chart engine only once a chart is rendered', async () => {
    const init = vi.fn(() => renderer);
    const load = vi.fn(() => Promise.resolve({ init, connect: vi.fn() }));
    TestBed.configureTestingModule({
      providers: [{ provide: TIME_CHART_ENGINE_LOADER, useValue: load }],
    });
    const fixture = TestBed.createComponent(GenericTimeChart);
    fixture.componentRef.setInput('caption', 'Events');
    fixture.componentRef.setInput('description', 'Events over time');
    fixture.componentRef.setInput('options', {});
    expect(load).not.toHaveBeenCalled();
    fixture.detectChanges();
    await settle();
    expect(load).toHaveBeenCalledOnce();
    expect(init).toHaveBeenCalledOnce();
    expect(renderer.setOption).toHaveBeenCalled();
  });

  it('connects the chart to its sync group once the engine has loaded', async () => {
    const fixture = TestBed.createComponent(GenericTimeChart);
    fixture.componentRef.setInput('caption', 'Events');
    fixture.componentRef.setInput('description', 'Events over time');
    fixture.componentRef.setInput('options', {});
    fixture.componentRef.setInput('syncGroup', 'shared-time-axis');
    fixture.detectChanges();
    await settle();
    expect(renderer.group).toBe('shared-time-axis');
    expect(connect).toHaveBeenCalledWith('shared-time-axis');
    fixture.destroy();
  });

  it('does not connect a chart that has no sync group', async () => {
    const fixture = TestBed.createComponent(GenericTimeChart);
    fixture.componentRef.setInput('caption', 'Events');
    fixture.componentRef.setInput('description', 'Events over time');
    fixture.componentRef.setInput('options', {});
    fixture.detectChanges();
    await settle();
    expect(connect).not.toHaveBeenCalled();
    fixture.destroy();
  });

  it('reports a failed engine load and leaves no chart behind', async () => {
    const error = new Error('chunk failed to load');
    const handleError = vi.fn();
    TestBed.configureTestingModule({
      providers: [
        { provide: TIME_CHART_ENGINE_LOADER, useValue: () => Promise.reject(error) },
        { provide: ErrorHandler, useValue: { handleError } },
      ],
    });
    const fixture = TestBed.createComponent(GenericTimeChart);
    fixture.componentRef.setInput('caption', 'Events');
    fixture.componentRef.setInput('description', 'Events over time');
    fixture.componentRef.setInput('options', {});
    fixture.detectChanges();
    await settle();
    expect(handleError).toHaveBeenCalledExactlyOnceWith(error);
    expect(renderer.on).not.toHaveBeenCalled();
    expect(renderer.setOption).not.toHaveBeenCalled();
    expect(fixture.nativeElement.querySelector('figcaption').textContent).toBe('Events');
    fixture.destroy();
    expect(renderer.dispose).not.toHaveBeenCalled();
  });

  it('stays quiet when the load fails after the component was destroyed', async () => {
    const handleError = vi.fn();
    let failLoad!: (error: Error) => void;
    TestBed.configureTestingModule({
      providers: [
        {
          provide: TIME_CHART_ENGINE_LOADER,
          useValue: () => new Promise((_, reject) => (failLoad = reject)),
        },
        { provide: ErrorHandler, useValue: { handleError } },
      ],
    });
    const fixture = TestBed.createComponent(GenericTimeChart);
    fixture.componentRef.setInput('caption', 'Events');
    fixture.componentRef.setInput('description', 'Events over time');
    fixture.componentRef.setInput('options', {});
    fixture.detectChanges();
    fixture.destroy();
    failLoad(new Error('offline'));
    await settle();
    expect(handleError).not.toHaveBeenCalled();
  });

  it('never initializes the chart when the component is destroyed during the load', async () => {
    const init = vi.fn(() => renderer);
    let finishLoad!: (engine: { init: typeof init; connect: () => void }) => void;
    const load = vi.fn(
      () =>
        new Promise<{ init: typeof init; connect: () => void }>(resolve => (finishLoad = resolve)),
    );
    TestBed.configureTestingModule({
      providers: [{ provide: TIME_CHART_ENGINE_LOADER, useValue: load }],
    });
    const fixture = TestBed.createComponent(GenericTimeChart);
    fixture.componentRef.setInput('caption', 'Events');
    fixture.componentRef.setInput('description', 'Events over time');
    fixture.componentRef.setInput('options', {});
    fixture.detectChanges();
    expect(load).toHaveBeenCalledOnce();
    fixture.destroy();
    finishLoad({ init, connect: vi.fn() });
    await settle();
    expect(init).not.toHaveBeenCalled();
    expect(renderer.setOption).not.toHaveBeenCalled();
  });

  it('renders a translated figure name and alternative without modifying consumer options', async () => {
    const fixture = TestBed.createComponent(GenericTimeChart);
    const options = { series: [{ type: 'bar', data: [1] }], color: ['var(--tpi-primary)'] };
    fixture.componentRef.setInput('caption', 'Recorded changes');
    fixture.componentRef.setInput('description', 'Use View events to inspect the records');
    fixture.componentRef.setInput('options', options);
    fixture.detectChanges();
    await settle();
    expect(fixture.nativeElement.querySelector('figcaption').textContent).toBe('Recorded changes');
    expect(
      fixture.nativeElement.querySelector('[role="img"]').getAttribute('aria-label'),
    ).toContain('View events');
    expect(renderer.setOption).toHaveBeenCalled();
    expect(options.color).toEqual(['var(--tpi-primary)']);
    fixture.destroy();
    expect(renderer.dispose).toHaveBeenCalledOnce();
  });

  it('emits the selected series identity and original data only for series items', async () => {
    const fixture = TestBed.createComponent(GenericTimeChart);
    fixture.componentRef.setInput('caption', 'Events');
    fixture.componentRef.setInput('description', 'Events over time');
    fixture.componentRef.setInput('options', {});
    const selected = vi.fn();
    fixture.componentInstance.pointSelected.subscribe(selected);
    fixture.detectChanges();
    await settle();
    const click = renderer.on.mock.calls[0][1];
    click({ componentType: 'legend', dataIndex: 0 });
    expect(selected).not.toHaveBeenCalled();
    const data = { value: [1, 2], recordId: 'record-1' };
    click({ componentType: 'series', seriesId: 'stable-series', dataIndex: 2, data });
    expect(selected).toHaveBeenCalledWith({ seriesId: 'stable-series', dataIndex: 2, data });
    fixture.destroy();
  });

  it('resolves nested theme tokens while preserving functions and null gaps', () => {
    const callback = () => 'label';
    const style = {
      getPropertyValue: (key: string) => (key === '--tpi-primary' ? 'resolved-color' : ''),
    };
    expect(
      resolveChartTokens(
        { color: ['var(--tpi-primary)'], label: callback, data: [null, 0] },
        style,
      ),
    ).toEqual({ color: ['resolved-color'], label: callback, data: [null, 0] });
    expect(resolveChartTokens('var(--missing)', style)).toBe('var(--missing)');
  });
});
