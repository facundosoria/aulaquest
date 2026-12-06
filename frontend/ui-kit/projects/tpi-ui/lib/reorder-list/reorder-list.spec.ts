import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { GenericReorderItem, GenericReorderItemActions, GenericReorderList } from './reorder-list';

const MOCK_ITEMS: GenericReorderItem[] = [
  { id: '1', label: 'Módulo 1: Introducción', description: 'Conceptos fundamentales' },
  { id: '2', label: 'Módulo 2: Arquitectura Hexagonal', description: 'Puertos y adaptadores' },
  { id: '3', label: 'Módulo 3: Testing y Vitest', description: 'TDD y tests unitarios' },
];

describe('GenericReorderList', () => {
  let fixture: ComponentFixture<GenericReorderList>;
  let component: GenericReorderList;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [GenericReorderList],
    }).compileComponents();

    fixture = TestBed.createComponent(GenericReorderList);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('items', MOCK_ITEMS);
    fixture.componentRef.setInput('ariaLabel', 'Reordenar módulos del curso');
    fixture.detectChanges();
  });

  it('renders items with drag handles, position numbers and labels', () => {
    const list = fixture.nativeElement.querySelector('ul.tpi-reorder-list');
    expect(list).toBeTruthy();
    expect(list.getAttribute('aria-label')).toBe('Reordenar módulos del curso');

    const items = fixture.nativeElement.querySelectorAll('li.tpi-reorder-item');
    expect(items.length).toBe(3);
    expect(items[0].textContent).toContain('Módulo 1: Introducción');
    expect(items[0].textContent).toContain('1');
    expect(items[0].textContent).toContain('Conceptos fundamentales');

    const handles = fixture.nativeElement.querySelectorAll('.tpi-drag-handle');
    expect(handles.length).toBe(3);
    expect(handles[0].getAttribute('aria-label')).toContain('Reordenar Módulo 1');
  });

  it('hands focus to the handle when the pressed move button becomes disabled', async () => {
    const host = fixture.nativeElement as HTMLElement;
    document.body.appendChild(host);
    const rows = (): HTMLElement[] =>
      Array.from(host.querySelectorAll<HTMLElement>('li.tpi-reorder-item'));
    const control = (row: HTMLElement, name: string) =>
      row.querySelector<HTMLButtonElement>(`[data-reorder-control="${name}"]`)!;
    const down = control(rows()[1], 'down');
    down.focus();
    down.click();
    fixture.detectChanges();
    await fixture.whenStable();
    // The moved item is now last, so its "move down" button is disabled and cannot keep focus.
    expect(control(rows()[2], 'down').disabled).toBe(true);
    expect(document.activeElement).toBe(control(rows()[2], 'handle'));
  });

  describe('when the parent replaces the items during a grab', () => {
    it('releases the grab and does not throw if the grabbed row no longer exists', () => {
      component.toggleGrab(2, new Event('keydown'));
      expect(component.grabbedIndex()).toBe(2);
      fixture.componentRef.setInput('items', [MOCK_ITEMS[0]]);
      fixture.detectChanges();
      expect(component.grabbedIndex()).toBeNull();
      expect(() => component.dropGrabbed(2)).not.toThrow();
    });

    it('releases the grab when a background refresh brings a different order', () => {
      component.toggleGrab(0, new Event('keydown'));
      fixture.componentRef.setInput('items', [MOCK_ITEMS[2], MOCK_ITEMS[1], MOCK_ITEMS[0]]);
      fixture.detectChanges();
      expect(component.grabbedIndex()).toBeNull();
    });

    it('keeps the grab when the parent applies the order the list just emitted', () => {
      component.toggleGrab(0, new Event('keydown'));
      component.moveGrabbedDown(new Event('keydown'));
      const emitted = [...component.currentItems()];
      fixture.componentRef.setInput('items', emitted);
      fixture.detectChanges();
      expect(component.grabbedIndex()).toBe(1);
    });

    it('announces that the grab was released, so the live region does not keep describing it', () => {
      fixture.componentRef.setInput('labels', {
        cancelled: (label: string) => `CANCELLED ${label}`,
      });
      component.toggleGrab(0, new Event('keydown'));
      component.moveGrabbedDown(new Event('keydown'));
      // A poll delivers the original order again: it differs from the list the user just moved.
      fixture.componentRef.setInput('items', [...MOCK_ITEMS]);
      fixture.detectChanges();
      expect(component.grabbedIndex()).toBeNull();
      expect(component.announcement()).toBe(`CANCELLED ${MOCK_ITEMS[0].label}`);
    });

    it('forgets a mouse drag that started before a refresh shrank the list', () => {
      const dragEvent = () => new Event('drag', { cancelable: true }) as DragEvent;
      component.onDragStart(2, dragEvent());
      fixture.componentRef.setInput('items', [MOCK_ITEMS[0]]);
      fixture.detectChanges();
      expect(component.draggedIndex()).toBeNull();
      expect(component.dragOverIndex()).toBeNull();
      expect(() => component.onDrop(0, dragEvent())).not.toThrow();
      expect(component.currentItems()).toEqual([MOCK_ITEMS[0]]);
    });

    it('does not move the wrong row when a refresh reorders the list during a mouse drag', () => {
      const dragEvent = () => new Event('drag', { cancelable: true }) as DragEvent;
      const emitted = vi.fn();
      component.reordered.subscribe(emitted);
      component.onDragStart(0, dragEvent());
      fixture.componentRef.setInput('items', [MOCK_ITEMS[2], MOCK_ITEMS[1], MOCK_ITEMS[0]]);
      fixture.detectChanges();
      component.onDrop(1, dragEvent());
      expect(emitted).not.toHaveBeenCalled();
      expect(component.currentItems().map(item => item.id)).toEqual(['3', '2', '1']);
    });

    it('does not emit for a drop whose order matches the refreshed items', () => {
      const emitted = vi.fn();
      component.reordered.subscribe(emitted);
      component.toggleGrab(0, new Event('keydown'));
      fixture.componentRef.setInput('items', [...MOCK_ITEMS]);
      fixture.detectChanges();
      component.toggleGrab(0, new Event('keydown'));
      component.toggleGrab(0, new Event('keydown'));
      expect(emitted).not.toHaveBeenCalled();
    });
  });

  it('toggles keyboard grab mode with Space, moves with ArrowDown, and drops with Space', () => {
    let reorderedList: GenericReorderItem[] | undefined;
    component.reordered.subscribe(items => (reorderedList = items));

    const handles = fixture.nativeElement.querySelectorAll(
      '.tpi-drag-handle',
    ) as NodeListOf<HTMLButtonElement>;

    // Grab first item
    handles[0].dispatchEvent(new KeyboardEvent('keydown', { key: ' ', cancelable: true }));
    fixture.detectChanges();

    expect(component.grabbedIndex()).toBe(0);
    const firstItem = fixture.nativeElement.querySelectorAll('li.tpi-reorder-item')[0];
    expect(firstItem.getAttribute('aria-grabbed')).toBe('true');
    expect(component.announcement()).toContain('Tomado "Módulo 1: Introducción"');

    // Move down
    handles[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    fixture.detectChanges();

    expect(component.grabbedIndex()).toBe(1);
    expect(component.currentItems()[0].id).toBe('2');
    expect(component.currentItems()[1].id).toBe('1');
    expect(component.announcement()).toContain('Movido "Módulo 1: Introducción", posición 2 de 3');

    // Drop item
    handles[0].dispatchEvent(new KeyboardEvent('keydown', { key: ' ', cancelable: true }));
    fixture.detectChanges();

    expect(component.grabbedIndex()).toBeNull();
    expect(reorderedList).toBeTruthy();
    expect(reorderedList![0].id).toBe('2');
    expect(reorderedList![1].id).toBe('1');
  });

  it('announces the grabbed item and returns focus to its handle on Escape after moving', async () => {
    document.body.appendChild(fixture.nativeElement);
    const handles = fixture.nativeElement.querySelectorAll(
      '.tpi-drag-handle',
    ) as NodeListOf<HTMLButtonElement>;
    const first = handles[0];

    first.focus();
    first.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));
    first.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    first.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    fixture.detectChanges();
    first.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', cancelable: true }));
    await fixture.whenStable();

    expect(component.announcement()).toContain('Módulo 1');
    expect(document.activeElement?.getAttribute('aria-label')).toContain('Reordenar Módulo 1');
    fixture.nativeElement.remove();
  });

  it('settles the previous move when another item is grabbed', () => {
    const emitted: GenericReorderItem[][] = [];
    component.reordered.subscribe(items => emitted.push(items));
    const handles = fixture.nativeElement.querySelectorAll(
      '.tpi-drag-handle',
    ) as NodeListOf<HTMLButtonElement>;

    handles[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));
    handles[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    fixture.detectChanges();
    handles[2].click();
    fixture.detectChanges();

    expect(emitted.map(items => items.map(item => item.id))).toEqual([['2', '1', '3']]);
    expect(component.grabbedIndex()).toBe(2);
  });

  it('cancels keyboard grab and restores initial order on Escape', () => {
    const handles = fixture.nativeElement.querySelectorAll(
      '.tpi-drag-handle',
    ) as NodeListOf<HTMLButtonElement>;

    // Grab first item
    handles[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));
    fixture.detectChanges();
    expect(component.grabbedIndex()).toBe(0);

    // Move down
    handles[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    fixture.detectChanges();
    expect(component.currentItems()[0].id).toBe('2');

    // Cancel with Escape
    handles[0].dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', cancelable: true }));
    fixture.detectChanges();

    expect(component.grabbedIndex()).toBeNull();
    expect(component.currentItems()[0].id).toBe('1');
    expect(component.announcement()).toContain('Reordenamiento cancelado');
  });

  it('keeps the grab-start snapshot when the parent applies a button reorder during the grab', () => {
    component.reordered.subscribe(items => fixture.componentRef.setInput('items', items));
    component.toggleGrab(1, new Event('keydown'));
    component.moveUp(1);
    fixture.detectChanges();
    expect(component.currentItems().map(item => item.id)).toEqual(['2', '1', '3']);
    component.cancelGrab(new Event('keydown'));
    fixture.detectChanges();
    expect(component.currentItems().map(item => item.id)).toEqual(['1', '2', '3']);
  });

  it('moves items using explicit Up and Down buttons', () => {
    let reorderedList: GenericReorderItem[] | undefined;
    component.reordered.subscribe(items => (reorderedList = items));

    const moveButtons = fixture.nativeElement.querySelectorAll(
      '.tpi-move-btn',
    ) as NodeListOf<HTMLButtonElement>;
    // Button 0: Item 0 Up (disabled)
    // Button 1: Item 0 Down
    expect(moveButtons[0].disabled).toBe(true);

    moveButtons[1].click();
    fixture.detectChanges();

    expect(reorderedList).toBeTruthy();
    expect(reorderedList![0].id).toBe('2');
    expect(reorderedList![1].id).toBe('1');
  });

  it('handles HTML5 drag and drop events', () => {
    let reorderedList: GenericReorderItem[] | undefined;
    component.reordered.subscribe(items => (reorderedList = items));

    const mockDragStartEvent = {
      dataTransfer: { effectAllowed: '', setData: vi.fn() },
    } as unknown as DragEvent;

    const mockDropEvent = {
      preventDefault: vi.fn(),
    } as unknown as DragEvent;

    // Drag start on item 0
    component.onDragStart(0, mockDragStartEvent);
    expect(component.draggedIndex()).toBe(0);

    // Drop on item 2
    component.onDrop(2, mockDropEvent);
    fixture.detectChanges();

    expect(component.draggedIndex()).toBeNull();
    expect(reorderedList).toBeTruthy();
    expect(reorderedList![2].id).toBe('1');
  });

  it('disables all interactions when disabled input is true', () => {
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();

    const handles = fixture.nativeElement.querySelectorAll(
      '.tpi-drag-handle',
    ) as NodeListOf<HTMLButtonElement>;
    expect(handles[0].disabled).toBe(true);

    component.moveUp(1);
    expect(component.currentItems()[0].id).toBe('1');
  });

  it('never moves a disabled item when a neighbour is reordered', () => {
    fixture.componentRef.setInput('items', [
      { id: 'a', label: 'A' },
      { id: 'b', label: 'B', disabled: true },
      { id: 'c', label: 'C' },
    ]);
    fixture.detectChanges();
    component.moveDown(0);
    component.moveUp(2);
    expect(component.currentItems().map(item => item.id)).toEqual(['a', 'b', 'c']);
  });

  it('ignores a drop onto a disabled item', () => {
    fixture.componentRef.setInput('items', [
      { id: 'a', label: 'A' },
      { id: 'b', label: 'B', disabled: true },
      { id: 'c', label: 'C' },
    ]);
    fixture.detectChanges();
    const reordered = vi.fn();
    component.reordered.subscribe(reordered);

    component.onDragStart(0, { dataTransfer: { setData: vi.fn() } } as unknown as DragEvent);
    component.onDrop(1, { preventDefault: vi.fn() } as unknown as DragEvent);

    expect(component.currentItems().map(item => item.id)).toEqual(['a', 'b', 'c']);
    expect(reordered).not.toHaveBeenCalled();
    expect(component.draggedIndex()).toBeNull();
  });

  it('uses the labels input for announcements and accessible names', () => {
    fixture.componentRef.setInput('labels', {
      grabbed: (label: string, position: number, total: number) =>
        `Grabbed ${label} ${position}/${total}`,
      moveUp: (label: string) => `Move ${label} up`,
    });
    fixture.detectChanges();

    const up = fixture.nativeElement.querySelectorAll('.tpi-move-btn')[2] as HTMLButtonElement;
    expect(up.getAttribute('aria-label')).toContain('Move ');
    expect(up.getAttribute('aria-label')).toContain(' up');

    component.toggleGrab(1, new Event('click'));
    expect(component.announcement()).toBe(`Grabbed ${MOCK_ITEMS[1].label} 2/3`);
  });
});

@Component({
  imports: [GenericReorderList, GenericReorderItemActions],
  template: `
    <generic-reorder-list [items]="items" ariaLabel="Foros" [disabled]="off()" showPosition="false">
      <ng-template
        genericReorderItemActions
        let-item
        let-index="index"
        let-disabled="disabled"
        let-listDisabled="listDisabled"
      >
        @if (!fewerActions() || item.id !== 'a') {
          <button
            type="button"
            class="menu"
            [attr.data-state]="index + ':' + disabled"
            [attr.data-list-disabled]="listDisabled"
          >
            {{ item.label }}
          </button>
        }
      </ng-template>
    </generic-reorder-list>
  `,
})
class ActionsHost {
  items: GenericReorderItem[] = [
    { id: 'a', label: 'A' },
    { id: 'b', label: 'B' },
    { id: 'd', label: 'D' },
    { id: 'c', label: 'C', disabled: true },
  ];
  off = signal(false);
  fewerActions = signal(false);
}

@Component({
  imports: [GenericReorderList, GenericReorderItemActions],
  template: `
    <generic-reorder-list [items]="items" ariaLabel="Foros">
      <ng-template genericReorderItemActions let-item let-index="index">
        @if (index > 0) {
          <button type="button" class="promote">Promote</button>
        }
        <button type="button" class="delete">Delete</button>
      </ng-template>
    </generic-reorder-list>
  `,
})
class ConditionalActionsHost {
  items: GenericReorderItem[] = [
    { id: 'a', label: 'A' },
    { id: 'b', label: 'B' },
    { id: 'c', label: 'C' },
  ];
}

describe('GenericReorderList with actions that come and go', () => {
  it('returns focus to the same action even when another action appears before it', async () => {
    const fixture = TestBed.createComponent(ConditionalActionsHost);
    const host = fixture.nativeElement as HTMLElement;
    document.body.appendChild(host);
    fixture.detectChanges();
    const rows = (): HTMLElement[] =>
      Array.from(host.querySelectorAll<HTMLElement>('li.tpi-reorder-item'));
    const list = fixture.debugElement.query(By.directive(GenericReorderList))
      .componentInstance as GenericReorderList;
    // Row 0 has only "Delete"; once it moves down, "Promote" renders before it.
    const remove = rows()[0].querySelector<HTMLButtonElement>('.delete')!;
    remove.focus();
    list.moveDown(0);
    // A browser drops focus when the @for re-inserts the row; jsdom keeps it, so drop it here.
    remove.blur();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(rows()[1].textContent).toContain('A');
    expect(rows()[1].querySelector('.promote')).toBeTruthy();
    expect(document.activeElement).toBe(rows()[1].querySelector('.delete'));
  });
});

describe('GenericReorderList item actions', () => {
  function setup() {
    const fixture = TestBed.createComponent(ActionsHost);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    const rows = () => Array.from(fixture.nativeElement.querySelectorAll('li')) as HTMLElement[];
    return { fixture, rows };
  }

  it('renders the actions last in each row, with the item, index and disabled state', () => {
    const { rows } = setup();
    const buttons = Array.from(rows()[1].querySelectorAll('button'));
    expect(buttons.length).toBe(4);
    expect(buttons[3].textContent).toContain('B');
    expect(buttons[3].dataset['state']).toBe('1:false');
    expect(rows()[3].querySelector<HTMLElement>('.menu')!.dataset['state']).toBe('3:true');
  });

  it('hides the position badge with showPosition off', () => {
    const { rows } = setup();
    expect(rows()[0].querySelector('.tpi-item-position')).toBeNull();
  });

  it('does not start a drag from the actions', () => {
    const { fixture, rows } = setup();
    const event = new Event('dragstart', { bubbles: true, cancelable: true });
    rows()[0].querySelector('.menu')!.dispatchEvent(event);
    fixture.detectChanges();
    expect(event.defaultPrevented).toBe(true);
    expect(rows()[0].classList).not.toContain('is-dragged');
  });

  it('makes the actions inert only while the list is disabled', () => {
    const { fixture, rows } = setup();
    const extra = (i: number) => rows()[i].querySelector('.tpi-item-extra')!;
    expect(extra(0).hasAttribute('inert')).toBe(false);
    expect(extra(3).hasAttribute('inert')).toBe(false);
    fixture.componentInstance.off.set(true);
    fixture.detectChanges();
    expect(extra(0).hasAttribute('inert')).toBe(true);
  });

  it('returns focus to the move button after a move, with actions in the row', async () => {
    const { fixture, rows } = setup();
    const down = rows()[0].querySelectorAll('button')[2] as HTMLButtonElement;
    down.focus();
    down.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(rows()[1].textContent).toContain('A');
    expect(document.activeElement).toBe(rows()[1].querySelectorAll('button')[2]);
  });

  it('keeps focus in the moved row when the move happens from an action', async () => {
    const { fixture, rows } = setup();
    const list = fixture.debugElement.query(By.directive(GenericReorderList))
      .componentInstance as GenericReorderList;
    rows()[0].querySelector<HTMLButtonElement>('.menu')!.focus();
    list.moveDown(0);
    // A browser drops focus when the @for re-inserts the row; jsdom keeps it, so drop it here.
    (document.activeElement as HTMLElement).blur();
    fixture.detectChanges();
    await fixture.whenStable();
    expect(rows()[1].textContent).toContain('A');
    // The same action, now in the moved row: not the handle.
    expect(document.activeElement).toBe(rows()[1].querySelector('.menu'));
  });

  it('updates the index of the actions after a reorder', () => {
    const { fixture, rows } = setup();
    rows()[0].querySelector<HTMLButtonElement>('[data-reorder-control="down"]')!.click();
    fixture.detectChanges();
    expect(rows()[1].querySelector<HTMLElement>('.menu')!.dataset['state']).toBe('1:false');
  });

  it('restores the same control when the number of actions changes', async () => {
    const { fixture, rows } = setup();
    const down = rows()[0].querySelector<HTMLButtonElement>('[data-reorder-control="down"]')!;
    fixture.componentInstance.fewerActions.set(true);
    fixture.detectChanges();
    down.focus();
    down.click();
    fixture.detectChanges();
    await fixture.whenStable();
    expect((document.activeElement as HTMLElement).dataset['reorderControl']).toBe('down');
  });

  it('tells the actions when the whole list is disabled, not just the item', () => {
    const { fixture, rows } = setup();
    const state = () => rows()[3].querySelector<HTMLElement>('.menu')!.dataset['listDisabled'];
    expect(state()).toBe('false');
    fixture.componentInstance.off.set(true);
    fixture.detectChanges();
    expect(state()).toBe('true');
  });

  function grabFirstRow() {
    const { fixture, rows } = setup();
    const list = fixture.debugElement.query(By.directive(GenericReorderList))
      .componentInstance as GenericReorderList;
    const reordered = vi.fn();
    list.reordered.subscribe(reordered);
    const handle = rows()[0].querySelector<HTMLButtonElement>('.tpi-drag-handle')!;
    handle.focus();
    handle.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', cancelable: true }));
    fixture.detectChanges();
    return { fixture, rows, list, reordered, handle };
  }

  it('keeps the grab when focus leaves to nothing', () => {
    const { list, handle } = grabFirstRow();
    handle.blur();
    expect(list.grabbedIndex()).toBe(0);
  });

  it('settles the grab without emitting when focus moves away and the order is the same', () => {
    const { rows, list, reordered } = grabFirstRow();
    rows()[0].querySelector<HTMLButtonElement>('.menu')!.focus();
    expect(list.grabbedIndex()).toBeNull();
    expect(reordered).not.toHaveBeenCalled();
  });

  it('emits once when focus moves away after the grabbed item moved', async () => {
    const { fixture, rows, list, reordered, handle } = grabFirstRow();
    handle.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    fixture.detectChanges();
    await fixture.whenStable();
    rows()[1].querySelector<HTMLButtonElement>('.tpi-drag-handle')!.focus();
    rows()[1].querySelector<HTMLButtonElement>('.menu')!.focus();
    expect(list.grabbedIndex()).toBeNull();
    expect(reordered).toHaveBeenCalledTimes(1);
  });

  it('does not emit when the grabbed item returns to its starting position', async () => {
    const { fixture, rows, reordered, handle } = grabFirstRow();
    handle.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
    handle.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', cancelable: true }));
    fixture.detectChanges();
    await fixture.whenStable();
    rows()[0].querySelector<HTMLButtonElement>('.menu')!.focus();
    expect(reordered).not.toHaveBeenCalled();
  });
});
