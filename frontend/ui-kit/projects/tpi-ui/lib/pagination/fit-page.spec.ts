import { Component, signal, viewChild } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericFitPage } from './fit-page';

@Component({
  imports: [GenericFitPage],
  template: `<div
    genericFitPage
    [itemWidth]="200"
    [itemHeight]="100"
    [gap]="10"
    [footerHeight]="60"
    [maxColumns]="maxColumns()"
  ></div>`,
})
class FitHost {
  readonly maxColumns = signal(5);
  readonly fit = viewChild.required(GenericFitPage);
}

describe('GenericFitPage', () => {
  afterEach(() => {
    TestBed.resetTestingModule();
    vi.unstubAllGlobals();
  });

  it('measures rows and columns with reserved pager space and disconnects on destroy', async () => {
    let deliver: ResizeObserverCallback = () => undefined;
    const disconnect = vi.fn();
    vi.stubGlobal(
      'ResizeObserver',
      class {
        constructor(callback: ResizeObserverCallback) {
          deliver = callback;
        }
        observe = vi.fn();
        disconnect = disconnect;
      },
    );
    const fixture = TestBed.createComponent(FitHost);
    fixture.detectChanges();
    await fixture.whenStable();
    const fit = fixture.componentInstance.fit();
    const emitted = vi.fn();
    fit.capacityChange.subscribe(emitted);
    expect(fit.capacity()).toBeNull();
    const resize = (width: number, height: number) => {
      deliver([{ contentRect: { width, height } } as ResizeObserverEntry], {} as ResizeObserver);
      fixture.detectChanges();
    };
    resize(620, 390);
    expect(fit.capacity()).toEqual({ columns: 3, rows: 3, pageSize: 9 });
    expect(emitted).toHaveBeenLastCalledWith({ columns: 3, rows: 3, pageSize: 9 });
    resize(621, 391);
    expect(emitted).toHaveBeenCalledTimes(1);
    fixture.componentInstance.maxColumns.set(1);
    fixture.detectChanges();
    expect(fit.capacity()?.pageSize).toBe(3);
    resize(100, 50);
    expect(fit.capacity()?.pageSize).toBe(1);
    fixture.destroy();
    expect(disconnect).toHaveBeenCalledTimes(1);
  });

  it('does not require ResizeObserver support', async () => {
    vi.stubGlobal('ResizeObserver', undefined);
    const fixture = TestBed.createComponent(FitHost);
    fixture.detectChanges();
    await fixture.whenStable();
    expect(fixture.componentInstance.fit().capacity()).toBeNull();
  });
});
