import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericLiveAnnouncer } from '../a11y/live-announcer';
import { GenericWidget } from '../widget/widget';
import { analyzeBentoGrid, GenericWidgetLayout, packBentoLayout } from '../widget/widget.models';
import { toGridReorder } from './reorder-indices';
import { GenericWidgetGrid, GenericWidgetGridReorder } from './widget-grid';
import { GenericWidgetSlot } from './widget-slot';

@Component({
  imports: [GenericWidgetGrid],
  template: `
    <generic-widget-grid [empty]="empty" [labels]="labels" (addRequested)="requests = requests + 1">
      <span class="child">uno</span>
      <span class="child">dos</span>
    </generic-widget-grid>
  `,
})
class Host {
  empty = false;
  labels = {};
  requests = 0;
}

@Component({
  imports: [GenericWidgetGrid, GenericWidget],
  template: `
    <generic-widget-grid [reorderable]="reorderable()">
      @for (w of widgets(); track w) {
        <generic-widget [title]="w" size="medium">contenido</generic-widget>
      }
    </generic-widget-grid>
  `,
})
class ReorderHost {
  reorderable = signal(false);
  widgets = signal(['Uno', 'Dos', 'Tres']);
}

describe('GenericWidgetGrid', () => {
  function render(setup: (host: Host) => void = () => undefined) {
    const fixture = TestBed.createComponent(Host);
    setup(fixture.componentInstance);
    fixture.detectChanges();
    return { fixture, el: fixture.nativeElement as HTMLElement };
  }

  it('should project the widgets inside a named group', () => {
    const { el } = render();
    const grid = el.querySelector('.grid') as HTMLElement;
    expect(grid.getAttribute('role')).toBe('group');
    expect(grid.getAttribute('aria-label')).toBe('Widgets');
    expect(grid.querySelectorAll('.child').length).toBe(2);
    expect(el.querySelector('.empty')).toBeNull();
  });

  it('should draw the dashed add box instead of the widgets when empty', () => {
    const { el } = render(host => (host.empty = true));
    expect(el.querySelector('.grid')).toBeNull();
    expect(el.querySelector('.empty')?.textContent?.trim()).toBe(
      'Hacé clic acá para agregar widgets',
    );
  });

  it('should keep the empty box a real button and ask to add on click', () => {
    const { fixture, el } = render(host => (host.empty = true));
    const box = el.querySelector('.empty') as HTMLButtonElement;
    expect(box.tagName).toBe('BUTTON');
    expect(box.type).toBe('button');
    box.click();
    expect(fixture.componentInstance.requests).toBe(1);
  });

  it('should override the texts with labels', () => {
    const { el } = render(host => {
      host.labels = { grid: 'Summary', empty: 'Click to add' };
    });
    expect(el.querySelector('.grid')?.getAttribute('aria-label')).toBe('Summary');
    const empty = render(host => {
      host.empty = true;
      host.labels = { empty: 'Click to add' };
    });
    expect(empty.el.querySelector('.empty')?.textContent?.trim()).toBe('Click to add');
  });

  describe('reorderable', () => {
    function renderWidgets(reorderable: boolean) {
      const fixture = TestBed.createComponent(ReorderHost);
      fixture.componentInstance.reorderable.set(reorderable);
      fixture.detectChanges();
      return { fixture, el: fixture.nativeElement as HTMLElement };
    }

    it('should not make the widgets draggable by default', () => {
      const { el } = renderWidgets(false);
      expect(el.querySelector('.widget-grip')).toBeNull();
      expect(el.querySelector('.widget-head.is-reorderable')).toBeNull();
    });

    it('should show a grip and use the header as handle in every widget when reorderable', () => {
      const { el } = renderWidgets(true);
      expect(el.querySelectorAll('.widget-head.is-reorderable').length).toBe(3);
      expect(el.querySelectorAll('.widget-grip').length).toBe(3);
      expect(el.querySelector('.widget-grip')?.getAttribute('aria-label')).toContain('Mover Uno');
    });

    it('should follow the reorderable input at runtime', () => {
      const { fixture, el } = renderWidgets(false);
      fixture.componentInstance.reorderable.set(true);
      fixture.detectChanges();
      expect(el.querySelectorAll('.widget-grip').length).toBe(3);
      fixture.componentInstance.reorderable.set(false);
      fixture.detectChanges();
      expect(el.querySelector('.widget-grip')).toBeNull();
    });

    it('should keep working when the consumer adds, moves and removes widgets', async () => {
      const { fixture, el } = renderWidgets(true);
      fixture.componentInstance.widgets.set(['Tres', 'Uno', 'Cuatro']);
      fixture.detectChanges();
      await Promise.resolve();
      const titles = [...el.querySelectorAll('.widget-title')].map(t => t.textContent?.trim());
      expect(titles).toEqual(['Tres', 'Uno', 'Cuatro']);
      expect(el.querySelectorAll('.widget-grip').length).toBe(3);
    });

    it('should give the headers their touch scrolling back when reordering turns off', () => {
      const { fixture, el } = renderWidgets(true);
      const headers = [...el.querySelectorAll<HTMLElement>('.widget-head')];
      expect(headers.map(header => header.style.touchAction)).toEqual(['pan-y', 'pan-y', 'pan-y']);
      fixture.componentInstance.reorderable.set(false);
      fixture.detectChanges();
      expect(headers.map(header => header.style.touchAction)).toEqual(['', '', '']);
    });

    it('should give a removed widget its touch scrolling back', async () => {
      const { fixture, el } = renderWidgets(true);
      const first = el.querySelector('.widget-head') as HTMLElement;
      fixture.componentInstance.widgets.set(['Dos', 'Tres']);
      fixture.detectChanges();
      await Promise.resolve();
      expect(first.style.touchAction).toBe('');
    });

    it('should not show the grip on a widget outside a grid', () => {
      const widget = TestBed.createComponent(GenericWidget);
      widget.componentRef.setInput('title', 'Suelto');
      widget.detectChanges();
      expect((widget.nativeElement as HTMLElement).querySelector('.widget-grip')).toBeNull();
    });
  });

  describe('toGridReorder', () => {
    it('reports nothing when the widget did not change place', () => {
      expect(toGridReorder([0, 1, 2], 1, 1)).toBeNull();
    });

    it('keeps the indices when every child is a widget', () => {
      expect(toGridReorder([0, 1, 2, 3], 3, 0)).toEqual({ previousIndex: 3, currentIndex: 0 });
    });

    it('maps the CDK indices back to the grid when a child has no header', () => {
      // Children: widget, plain node, widget, widget. The CDK sees three items.
      expect(toGridReorder([0, 2, 3], 2, 0)).toEqual({ previousIndex: 3, currentIndex: 0 });
      expect(toGridReorder([0, 2, 3], 0, 1)).toEqual({ previousIndex: 0, currentIndex: 2 });
    });

    it('falls back to the given index when it is outside the known positions', () => {
      expect(toGridReorder([0, 1], 0, 5)).toEqual({ previousIndex: 0, currentIndex: 5 });
    });
  });

  describe('Bento customization & packing', () => {
    @Component({
      imports: [GenericWidgetGrid, GenericWidgetSlot, GenericWidget],
      template: `
        <generic-widget-grid
          [reorderable]="true"
          [(customizing)]="customizing"
          (reordered)="moves.push($event)"
        >
          @for (item of items(); track item.id) {
            <div
              genericWidgetSlot
              [layout]="item.layout"
              (layoutChange)="resized.push([item.id, $event])"
            >
              <generic-widget [title]="item.title" [layout]="item.layout">Contenido</generic-widget>
            </div>
          }
        </generic-widget-grid>
      `,
    })
    class BentoHost {
      customizing = signal(true);
      items = signal<{ id: string; title: string; layout: GenericWidgetLayout }[]>([
        { id: 'a', title: 'Uno', layout: '1x1' },
        { id: 'b', title: 'Dos', layout: '2x1' },
        { id: 'c', title: 'Tres', layout: '2x2' },
      ]);
      moves: GenericWidgetGridReorder[] = [];
      resized: [string, GenericWidgetLayout][] = [];
    }

    it('should apply Bento slot spans and render customize controls when customizing is active', () => {
      const fixture = TestBed.createComponent(BentoHost);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;

      const slots = el.querySelectorAll<HTMLElement>('[genericWidgetSlot]');
      expect(slots.length).toBe(3);
      expect(slots[0].getAttribute('data-layout')).toBe('1x1');
      expect(slots[2].getAttribute('data-layout')).toBe('2x2');
      expect(slots[2].style.getPropertyValue('--widget-cols')).toBe('2');
      expect(slots[2].style.getPropertyValue('--widget-rows')).toBe('2');
      expect(el.querySelectorAll('.widget-custom-bar').length).toBe(3);
      expect(el.querySelectorAll('.widget-resize-handle').length).toBe(3);
    });

    it('should emit reordered when pressing arrow keys on a widget grip button', () => {
      const fixture = TestBed.createComponent(BentoHost);
      fixture.detectChanges();
      const el = fixture.nativeElement as HTMLElement;
      const firstGrip = el.querySelector('.widget-grip') as HTMLButtonElement;

      firstGrip.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
      expect(fixture.componentInstance.moves).toEqual([{ previousIndex: 0, currentIndex: 1 }]);
    });

    it('should neither move nor announce when the grip is already at that edge', () => {
      const fixture = TestBed.createComponent(BentoHost);
      fixture.detectChanges();
      const announce = vi.spyOn(TestBed.inject(GenericLiveAnnouncer), 'announce');
      const firstGrip = (fixture.nativeElement as HTMLElement).querySelector(
        '.widget-grip',
      ) as HTMLButtonElement;

      firstGrip.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', bubbles: true }));
      expect(fixture.componentInstance.moves).toEqual([]);
      expect(announce).not.toHaveBeenCalled();

      firstGrip.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
      expect(announce).toHaveBeenCalledTimes(1);
    });

    it('should neither move nor announce when the last grip is pressed towards the end', () => {
      const fixture = TestBed.createComponent(BentoHost);
      fixture.detectChanges();
      const announce = vi.spyOn(TestBed.inject(GenericLiveAnnouncer), 'announce');
      const grips = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        '.widget-grip',
      );
      const lastGrip = grips[grips.length - 1];

      for (const key of ['End', 'ArrowRight', 'ArrowDown']) {
        lastGrip.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
      }
      expect(fixture.componentInstance.moves).toEqual([]);
      expect(announce).not.toHaveBeenCalled();
    });

    it('should detect 1+2+2 row-flow holes and pack items cleanly without holes', () => {
      const broken = [
        { id: 'm', layout: '1x1' as const },
        { id: 'c', layout: '2x1' as const },
        { id: 'e', layout: '2x1' as const },
      ];
      expect(analyzeBentoGrid(broken, 4).holes).toBe(1);

      const packed = packBentoLayout([...broken, { id: 'a', layout: '1x1' as const }], 4);
      expect(packed.map(item => item.id)).toEqual(['m', 'c', 'a', 'e']);
      expect(analyzeBentoGrid(packed, 4).holes).toBe(0);
    });
  });
});
