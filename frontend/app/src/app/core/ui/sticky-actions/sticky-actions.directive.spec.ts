import { vi } from 'vitest';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { FakeResizeObserver } from '../../testing/fake-resize-observer';
import { STICKY_ACTIONS_HEIGHT, StickyActionsDirective } from './sticky-actions.directive';

@Component({
  imports: [StickyActionsDirective],
  template: `
    <footer appStickyActions></footer>
  `,
})
class HostComponent {}

/** The same editor bar in a side panel: only stuck to the page when it is hosted on one. */
@Component({
  imports: [StickyActionsDirective],
  template: `
    <footer [appStickyActions]="onPage()"></footer>
  `,
})
class PanelHostComponent {
  readonly onPage = signal(false);
}

describe('StickyActionsDirective', () => {
  const root = document.documentElement;

  beforeEach(() => {
    FakeResizeObserver.latest = undefined;
    vi.stubGlobal('ResizeObserver', FakeResizeObserver);
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    root.style.removeProperty(STICKY_ACTIONS_HEIGHT);
  });

  const create = (): { fixture: ComponentFixture<HostComponent>; bar: HTMLElement } => {
    const fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    const bar = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
      '[appStickyActions]',
    )!;
    return { fixture, bar };
  };

  it('publishesTheHeightOfTheBarOnTheDocumentRoot_whenItIsMeasured', () => {
    const { bar } = create();
    // The test runner does no layout: the height is given to the bar.
    Object.defineProperty(bar, 'offsetHeight', { configurable: true, get: () => 64 });

    FakeResizeObserver.latest!.report();

    expect(FakeResizeObserver.latest!.observed).toEqual([bar]);
    expect(root.style.getPropertyValue(STICKY_ACTIONS_HEIGHT)).toBe('64px');
  });

  it('removesTheHeight_whenTheBarLeavesThePage', () => {
    const { fixture, bar } = create();
    Object.defineProperty(bar, 'offsetHeight', { configurable: true, get: () => 64 });
    FakeResizeObserver.latest!.report();

    fixture.destroy();

    expect(FakeResizeObserver.latest!.observed).toEqual([]);
    expect(root.style.getPropertyValue(STICKY_ACTIONS_HEIGHT)).toBe('');
  });

  it('publishesNothing_forABarThatIsNotStuckToThePage', () => {
    const fixture = TestBed.createComponent(PanelHostComponent);
    fixture.detectChanges();
    const bar = (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('footer')!;
    Object.defineProperty(bar, 'offsetHeight', { configurable: true, get: () => 64 });

    FakeResizeObserver.latest!.report();
    fixture.detectChanges();

    expect(root.style.getPropertyValue(STICKY_ACTIONS_HEIGHT)).toBe('');

    fixture.componentInstance.onPage.set(true);
    fixture.detectChanges();

    expect(root.style.getPropertyValue(STICKY_ACTIONS_HEIGHT)).toBe('64px');
    fixture.destroy();
  });

  it('keepsTheBarStillOnScreen_whenAnotherOneLeaves', () => {
    const first = create();
    Object.defineProperty(first.bar, 'offsetHeight', { configurable: true, get: () => 64 });
    const firstObserver = FakeResizeObserver.latest!;
    firstObserver.report();
    const second = create();
    Object.defineProperty(second.bar, 'offsetHeight', { configurable: true, get: () => 80 });
    FakeResizeObserver.latest!.report();

    second.fixture.destroy();

    expect(root.style.getPropertyValue(STICKY_ACTIONS_HEIGHT)).toBe('64px');
    first.fixture.destroy();
  });
});
