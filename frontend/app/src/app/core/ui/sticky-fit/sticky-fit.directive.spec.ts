import { vi } from 'vitest';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { FakeResizeObserver } from '../../testing/fake-resize-observer';
import { StickyFitDirective } from './sticky-fit.directive';

@Component({
  imports: [StickyFitDirective],
  template: `
    <div appStickyFit></div>
  `,
})
class HostComponent {}

describe('StickyFitDirective', () => {
  beforeEach(() => {
    FakeResizeObserver.latest = undefined;
    vi.stubGlobal('ResizeObserver', FakeResizeObserver);
  });

  afterEach(() => vi.unstubAllGlobals());

  const create = (): { fixture: ComponentFixture<HostComponent>; box: HTMLElement } => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const box = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '[appStickyFit]',
    )!;
    return { fixture, box };
  };

  it('publishesTheHeightOfTheBox_whenItIsMeasured', () => {
    const { box } = create();
    // The test runner does no layout: the height is given to the box.
    Object.defineProperty(box, 'offsetHeight', { configurable: true, get: () => 900 });

    FakeResizeObserver.latest!.report();

    expect(FakeResizeObserver.latest!.observed).toEqual([box]);
    expect(box.style.getPropertyValue('--sticky-height')).toBe('900px');
  });

  it('stopsWatching_whenTheBoxIsGone', () => {
    const { fixture } = create();

    fixture.destroy();

    expect(FakeResizeObserver.latest!.observed).toEqual([]);
  });
});
