import { ComponentFixture, TestBed } from '@angular/core/testing';

import { GenericMenuItem } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { AuthoringContextMenuComponent } from './authoring-context-menu.component';

const ITEMS: GenericMenuItem[] = [
  { id: 'new-file', label: 'Crear archivo' },
  { id: 'new-folder', label: 'Crear carpeta', disabled: true },
  { id: 'delete', label: 'Eliminar', danger: true },
];

describe('AuthoringContextMenuComponent', () => {
  let fixture: ComponentFixture<AuthoringContextMenuComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AuthoringContextMenuComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(AuthoringContextMenuComponent);
    fixture.componentRef.setInput('items', ITEMS);
    fixture.detectChanges();
  });

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function menuItems(): HTMLButtonElement[] {
    return Array.from(host().querySelectorAll<HTMLButtonElement>('[role="menuitem"]'));
  }

  function enabledItems(): HTMLButtonElement[] {
    return menuItems().filter(item => !item.disabled);
  }

  function press(key: string): void {
    host().dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
  }

  it('renders one action per menu item', () => {
    expect(menuItems().map(item => item.textContent?.trim())).toEqual([
      'Crear archivo',
      'Crear carpeta',
      'Eliminar',
    ]);
  });

  it('marks the disabled item as disabled', () => {
    expect(menuItems()[0].disabled).toBe(false);
    expect(menuItems()[1].disabled).toBe(true);
    expect(menuItems()[2].disabled).toBe(false);
  });

  it('focuses the first enabled item once rendered', () => {
    expect(document.activeElement).toBe(enabledItems()[0]);
  });

  it('emits the picked item id', () => {
    const picked: string[] = [];
    fixture.componentInstance.picked.subscribe(id => picked.push(id));

    menuItems()[2].click();

    expect(picked).toEqual(['delete']);
  });

  it('never emits for a disabled item', () => {
    const picked: string[] = [];
    fixture.componentInstance.picked.subscribe(id => picked.push(id));

    menuItems()[1].click();

    expect(picked).toEqual([]);
  });

  it('moves focus between enabled items with the arrow keys and the edges', () => {
    enabledItems()[0].focus();

    press('ArrowDown');
    expect(document.activeElement).toBe(enabledItems()[1]);

    press('ArrowDown');
    expect(document.activeElement).toBe(enabledItems()[0]);

    press('ArrowUp');
    expect(document.activeElement).toBe(enabledItems()[1]);

    press('Home');
    expect(document.activeElement).toBe(enabledItems()[0]);

    press('End');
    expect(document.activeElement).toBe(enabledItems()[1]);
  });

  it('dismisses on Escape and on Tab', () => {
    const dismissed: number[] = [];
    fixture.componentInstance.dismissed.subscribe(() => dismissed.push(1));

    press('Escape');
    expect(dismissed).toEqual([1]);

    press('Tab');
    expect(dismissed).toEqual([1, 1]);
  });

  it('prevents the default action on Escape', () => {
    const event = new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true });
    host().dispatchEvent(event);

    expect(event.defaultPrevented).toBe(true);
  });

  it('dismisses on a pointer down outside and keeps open on the inside', () => {
    const dismissed: number[] = [];
    fixture.componentInstance.dismissed.subscribe(() => dismissed.push(1));

    menuItems()[0].dispatchEvent(new Event('pointerdown', { bubbles: true }));
    expect(dismissed).toEqual([]);

    document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
    expect(dismissed).toEqual([1]);
  });
});
