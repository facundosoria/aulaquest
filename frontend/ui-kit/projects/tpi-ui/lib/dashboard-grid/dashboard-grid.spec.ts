import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericDashboardGrid } from './dashboard-grid';
import {
  DASHBOARD_GRID_ENGINE_LOADER,
  DashboardGridEngineModule,
} from './dashboard-grid-engine-loader';
import { GenericDashboardItem } from './dashboard-grid-item';
import { GenericDashboardLayoutItem } from './dashboard-grid.models';

@Component({
  standalone: true,
  imports: [GenericDashboardGrid, GenericDashboardItem],
  template: `
    <generic-dashboard-grid
      [(layout)]="layout"
      [loading]="loading()"
      [float]="float()"
      [draggable]="draggable()"
      [resizable]="resizable()"
    >
      @for (item of layout(); track item.id) {
        @if (!hiddenIds().includes(item.id)) {
          <div [genericDashboardItem]="item">
            <div class="grid-stack-item-content">{{ item.id }}</div>
          </div>
        }
      }
    </generic-dashboard-grid>
  `,
})
class TestHost {
  readonly layout = signal<readonly GenericDashboardLayoutItem[]>([
    { id: 'challenges', x: 0, y: 0, w: 2, h: 1, minW: 1, maxW: 2 },
    { id: 'calendar', x: 2, y: 0, w: 2, h: 2, minW: 1, maxW: 2, minH: 1, maxH: 2 },
  ]);
  readonly loading = signal(false);
  readonly float = signal(false);
  readonly draggable = signal(true);
  readonly resizable = signal(false);
  readonly hiddenIds = signal<readonly string[]>([]);
}

describe('GenericDashboardGrid', () => {
  function setup() {
    let onChange: (() => void) | null = null;
    const fakeGrid = {
      on: vi.fn((event: string, cb: () => void) => {
        if (event === 'change') onChange = cb;
      }),
      off: vi.fn(),
      makeWidget: vi.fn(),
      removeWidget: vi.fn(),
      update: vi.fn(),
      enableMove: vi.fn(),
      enableResize: vi.fn(),
      mode: vi.fn(),
      save: vi.fn(() => [
        { id: 'challenges', x: 0, y: 1, w: 2, h: 1 },
        { id: 'calendar', x: 2, y: 0, w: 2, h: 2 },
      ]),
      destroy: vi.fn(),
    };
    const init = vi.fn(() => fakeGrid);
    const loader = vi.fn(
      async () => ({ GridStack: { init } }) as unknown as DashboardGridEngineModule,
    );

    TestBed.configureTestingModule({
      providers: [{ provide: DASHBOARD_GRID_ENGINE_LOADER, useValue: loader }],
    });

    const fixture = TestBed.createComponent(TestHost);
    fixture.detectChanges();
    return { fixture, fakeGrid, init, loader, triggerChange: () => onChange?.() };
  }

  it('lazily loads the grid engine, initializes with LAYOUT.md defaults, and binds gs-* attributes', async () => {
    const { fixture, init, loader } = setup();
    await fixture.whenStable();

    expect(loader).toHaveBeenCalledTimes(1);
    expect(init).toHaveBeenCalledWith(
      expect.objectContaining({
        column: 4,
        cellHeight: 216,
        margin: 8,
        disableDrag: false,
        disableResize: true,
      }),
      expect.any(HTMLElement),
    );

    const el = fixture.nativeElement as HTMLElement;
    const items = el.querySelectorAll('.grid-stack-item');
    expect(items.length).toBe(2);
    expect(items[0].getAttribute('gs-id')).toBe('challenges');
    expect(items[1].getAttribute('gs-max-h')).toBe('2');
  });

  it('sets the layout mode with mode(), since gridstack 14 has no float()', async () => {
    const { fixture, fakeGrid } = setup();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(fakeGrid.mode).toHaveBeenLastCalledWith('top');

    fixture.componentInstance.float.set(true);
    fixture.detectChanges();
    expect(fakeGrid.mode).toHaveBeenLastCalledWith('float');
  });

  it('calls save(false) on change (never HTML) and updates the layout model preserving constraints', async () => {
    const { fixture, fakeGrid, triggerChange } = setup();
    await fixture.whenStable();

    triggerChange();
    fixture.detectChanges();

    expect(fakeGrid.save).toHaveBeenCalledWith(false);
    expect(fixture.componentInstance.layout()).toEqual([
      { id: 'challenges', x: 0, y: 1, w: 2, h: 1, minW: 1, maxW: 2 },
      { id: 'calendar', x: 2, y: 0, w: 2, h: 2, minW: 1, maxW: 2, minH: 1, maxH: 2 },
    ]);
  });

  it('reads omitted w/h as 1 or the item minimum instead of keeping the previous size', async () => {
    const { fixture, fakeGrid, triggerChange } = setup();
    await fixture.whenStable();

    // The engine drops `w`/`h` when they equal 1 or minW/minH.
    fakeGrid.save.mockReturnValue([
      { id: 'challenges', x: 0, y: 0, minW: 1, maxW: 2 } as never,
      { id: 'calendar', x: 1, y: 0, w: 2, minW: 1, maxW: 2, minH: 1, maxH: 2 } as never,
    ]);
    triggerChange();
    fixture.detectChanges();

    expect(fixture.componentInstance.layout()).toEqual([
      { id: 'challenges', x: 0, y: 0, w: 1, h: 1, minW: 1, maxW: 2 },
      { id: 'calendar', x: 1, y: 0, w: 2, h: 1, minW: 1, maxW: 2, minH: 1, maxH: 2 },
    ]);
  });

  it('keeps layout entries the engine does not track, in their original order', async () => {
    const { fixture, triggerChange } = setup();
    fixture.componentInstance.layout.set([
      { id: 'hidden', x: 0, y: 3, w: 1, h: 1 },
      ...fixture.componentInstance.layout(),
    ]);
    fixture.componentInstance.hiddenIds.set(['hidden']);
    fixture.detectChanges();
    await fixture.whenStable();

    triggerChange();
    fixture.detectChanges();

    expect(fixture.componentInstance.layout().map(item => item.id)).toEqual([
      'hidden',
      'challenges',
      'calendar',
    ]);
    expect(fixture.componentInstance.layout()[0]).toEqual({ id: 'hidden', x: 0, y: 3, w: 1, h: 1 });
    expect(fixture.componentInstance.layout()[1]).toMatchObject({ id: 'challenges', y: 1 });
  });

  it('relies on the engine saving the widest layout after a responsive column switch', async () => {
    const original = globalThis.ResizeObserver;
    globalThis.ResizeObserver ??= class {
      observe = vi.fn();
      unobserve = vi.fn();
      disconnect = vi.fn();
    } as unknown as typeof ResizeObserver;
    try {
      const { GridStack } = await import('./dashboard-grid-engine');
      const el = document.createElement('div');
      document.body.appendChild(el);
      const grid = GridStack.init({ column: 4, columnOpts: { columnMax: 4 } }, el);
      if (!grid) throw new Error('GridStack failed to initialize');
      for (const [id, x, y, w, h] of [
        ['a', 0, 0, 2, 1],
        ['b', 2, 0, 2, 2],
        ['c', 0, 1, 1, 1],
      ] as const) {
        const item = document.createElement('div');
        item.className = 'grid-stack-item';
        item.setAttribute('gs-id', id);
        item.setAttribute('gs-x', String(x));
        item.setAttribute('gs-y', String(y));
        item.setAttribute('gs-w', String(w));
        item.setAttribute('gs-h', String(h));
        el.appendChild(item);
        grid.makeWidget(item);
      }
      const desktop = grid.save(false);

      grid.column(1);
      expect(grid.getColumn()).toBe(1);
      expect(grid.save(false)).toEqual(desktop);

      grid.destroy();
      el.remove();
    } finally {
      globalThis.ResizeObserver = original;
    }
  });

  it('toggles move/resize reactively and destroys without removing Angular DOM', async () => {
    const { fixture, fakeGrid } = setup();
    await fixture.whenStable();

    fixture.componentInstance.resizable.set(true);
    fixture.detectChanges();
    expect(fakeGrid.enableResize).toHaveBeenLastCalledWith(true);

    fixture.destroy();
    expect(fakeGrid.off).toHaveBeenCalledWith('change');
    expect(fakeGrid.destroy).toHaveBeenCalledWith(false);
  });

  it('shows a Bento skeleton while loading and hides it once ready', async () => {
    const { fixture } = setup();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.dg-skeleton')).toBeTruthy();

    await fixture.whenStable();
    fixture.detectChanges();
    expect(el.querySelector('.dg-skeleton')).toBeNull();

    fixture.componentInstance.loading.set(true);
    fixture.detectChanges();
    expect(el.querySelectorAll('.dg-skel-card').length).toBe(2);
  });

  it('syncs external layout changes into the engine via update() without echoing engine changes', async () => {
    const { fixture, fakeGrid, triggerChange } = setup();
    await fixture.whenStable();
    fixture.detectChanges();

    expect(fakeGrid.update).not.toHaveBeenCalled();

    // Engine-originated change should not echo back into grid.update().
    triggerChange();
    fixture.detectChanges();
    expect(fakeGrid.update).not.toHaveBeenCalled();

    // External layout mutation (e.g. reset to default) should call grid.update().
    fixture.componentInstance.layout.set([
      { id: 'challenges', x: 0, y: 0, w: 2, h: 1, minW: 1, maxW: 2 },
      { id: 'calendar', x: 2, y: 0, w: 2, h: 2, minW: 1, maxW: 2, minH: 1, maxH: 2 },
    ]);
    fixture.detectChanges();

    expect(fakeGrid.update).toHaveBeenCalledTimes(1);
    expect(fakeGrid.update).toHaveBeenCalledWith(expect.any(HTMLElement), {
      x: 0,
      y: 0,
      w: 2,
      h: 1,
    });
  });
});
