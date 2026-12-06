import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericDropdown } from './dropdown';

describe('GenericDropdown', () => {
  it('exposes disclosure state and emits enabled choices', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    const item = { id: 'edit', label: 'Edit' };
    fixture.componentRef.setInput('items', [
      item,
      { id: 'delete', label: 'Delete', disabled: true },
    ]);
    fixture.detectChanges();
    const selected = vi.fn();
    fixture.componentInstance.itemSelect.subscribe(selected);
    const trigger = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    trigger.click();
    fixture.detectChanges();
    expect(trigger.getAttribute('aria-expanded')).toBe('true');
    const menu = document.querySelector('[role="menu"]') as HTMLElement;
    expect(trigger.getAttribute('aria-controls')).toBe(menu.id);
    const choices = document.querySelectorAll('[role="menuitem"]') as NodeListOf<HTMLButtonElement>;
    expect(choices[1].disabled).toBe(true);
    choices[0].click();
    fixture.detectChanges();
    expect(selected).toHaveBeenCalledWith(item);
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
  });

  it('shows only the ⋮ icon and names the trigger with the label when iconOnly', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.componentRef.setInput('iconOnly', true);
    fixture.componentRef.setInput('label', 'Acciones de Ana');
    fixture.detectChanges();
    const trigger = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(trigger.getAttribute('aria-label')).toBe('Acciones de Ana');
    expect(trigger.classList).toContain('tpi-btn-icon');
    expect(trigger.querySelector('generic-icon')).toBeTruthy();
    expect(trigger.textContent?.trim()).toBe('');
  });

  it('supports a 44px touch target for icon-only triggers', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.componentRef.setInput('iconOnly', true);
    fixture.componentRef.setInput('iconOnlyTouchTarget', true);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('button')?.classList).toContain(
      'tpi-btn-icon-touch',
    );
  });

  it('keeps a disabled trigger focusable and described without opening by pointer or keyboard', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.componentRef.setInput('disabled', true);
    fixture.componentRef.setInput('label', 'Moderator actions');
    fixture.componentRef.setInput('ariaDescribedBy', 'read-only-reason');
    fixture.detectChanges();
    document.body.appendChild(fixture.nativeElement);
    const trigger = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    trigger.focus();
    expect(document.activeElement).toBe(trigger);
    expect(trigger.getAttribute('aria-disabled')).toBe('true');
    expect(trigger.getAttribute('aria-describedby')).toBe('read-only-reason');
    expect(trigger.textContent).toContain('Moderator actions');
    trigger.click();
    trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    trigger.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
    fixture.nativeElement.remove();
  });

  it('closes an open menu and safely returns focus when it becomes disabled', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    const selected = vi.fn();
    fixture.componentInstance.itemSelect.subscribe(selected);
    fixture.componentRef.setInput('items', [{ id: 'edit', label: 'Edit' }]);
    fixture.detectChanges();
    document.body.appendChild(fixture.nativeElement);
    const trigger = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    trigger.click();
    fixture.detectChanges();
    const item = document.querySelector('[role="menuitem"]') as HTMLButtonElement;
    item.focus();
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(document.activeElement).toBe(trigger);
    fixture.componentInstance.pick({ id: 'edit', label: 'Edit' });
    expect(selected).not.toHaveBeenCalled();
    fixture.nativeElement.remove();
  });

  it('does not pull the focus from another field when it becomes disabled', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.componentRef.setInput('items', [{ id: 'edit', label: 'Edit' }]);
    fixture.detectChanges();
    document.body.appendChild(fixture.nativeElement);
    const other = document.createElement('input');
    document.body.appendChild(other);
    (fixture.nativeElement.querySelector('button') as HTMLButtonElement).click();
    fixture.detectChanges();
    other.focus();
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(document.activeElement).toBe(other);
    other.remove();
    fixture.nativeElement.remove();
  });

  it('moves focus with the keyboard and returns it to the trigger on Escape', async () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.componentRef.setInput('items', [
      { id: 'a', label: 'A' },
      { id: 'b', label: 'B', disabled: true },
      { id: 'c', label: 'C' },
    ]);
    fixture.detectChanges();
    document.body.appendChild(fixture.nativeElement);
    const trigger = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    const press = (key: string) =>
      (document.activeElement ?? trigger).dispatchEvent(
        new KeyboardEvent('keydown', { key, bubbles: true }),
      );

    trigger.focus();
    press('ArrowDown');
    await fixture.whenStable();
    expect(document.activeElement?.textContent?.trim()).toBe('A');
    press('ArrowDown');
    expect(document.activeElement?.textContent?.trim()).toBe('C');
    press('ArrowDown');
    expect(document.activeElement?.textContent?.trim()).toBe('A');
    press('End');
    expect(document.activeElement?.textContent?.trim()).toBe('C');
    press('Escape');
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(document.activeElement).toBe(trigger);
    fixture.nativeElement.remove();
  });

  it('keeps Escape from reaching a surrounding drawer or modal', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.componentRef.setInput('items', [{ id: 'a', label: 'A' }]);
    fixture.detectChanges();
    document.body.appendChild(fixture.nativeElement);
    const documentEscape = vi.fn();
    document.addEventListener('keydown', documentEscape);
    fixture.componentInstance.toggle();
    fixture.detectChanges();
    document
      .querySelector<HTMLElement>('[role="menuitem"]')!
      .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect(fixture.componentInstance.open()).toBe(false);
    expect(documentEscape).not.toHaveBeenCalled();
    document.removeEventListener('keydown', documentEscape);
    fixture.nativeElement.remove();
  });

  it('closes after a document click outside', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.detectChanges();
    fixture.componentInstance.toggle();
    fixture.detectChanges();
    document.body.dispatchEvent(new MouseEvent('click', { bubbles: true }));
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('Tab closes the menu and focuses the trigger without cancelling the key', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.componentRef.setInput('items', [{ id: 'a', label: 'A' }]);
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
    fixture.componentInstance.toggle();
    fixture.detectChanges();
    const event = new KeyboardEvent('keydown', { key: 'Tab', bubbles: true, cancelable: true });
    document.querySelector('[role="menuitem"]')!.dispatchEvent(event);
    expect(event.defaultPrevented).toBe(false);
    expect(fixture.componentInstance.open()).toBe(false);
    expect(document.activeElement).toBe(fixture.nativeElement.querySelector('button'));
    fixture.nativeElement.remove();
  });

  it('sets a destructive entry apart only when it follows regular ones', () => {
    const dividers = (items: { id: string; label: string; danger?: boolean }[]) => {
      const fixture = TestBed.createComponent(GenericDropdown);
      fixture.componentRef.setInput('items', items);
      fixture.detectChanges();
      (fixture.nativeElement.querySelector('button') as HTMLButtonElement).click();
      fixture.detectChanges();
      const marked = [...document.querySelectorAll('[role="menu"] li')].map(li =>
        li.classList.contains('has-divider'),
      );
      fixture.destroy();
      return marked;
    };
    expect(
      dividers([
        { id: 'edit', label: 'Editar' },
        { id: 'copy', label: 'Duplicar' },
        { id: 'del', label: 'Archivar', danger: true },
      ]),
    ).toEqual([false, false, true]);
    expect(dividers([{ id: 'del', label: 'Archivar', danger: true }])).toEqual([false]);
    expect(
      dividers([
        { id: 'a', label: 'Archivar', danger: true },
        { id: 'b', label: 'Borrar', danger: true },
      ]),
    ).toEqual([false, false]);
  });
});

describe('GenericDropdown width and truncation', () => {
  function setup(inputs: Record<string, unknown>, triggerWidth = 330) {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.componentRef.setInput('items', [
      { id: 'a', label: 'Gestión de Desarrollo de Software' },
    ]);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const trigger = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    let width = triggerWidth;
    trigger.getBoundingClientRect = () => ({ width }) as DOMRect;
    const resize = (next: number) => {
      width = next;
      window.dispatchEvent(new Event('resize'));
      fixture.detectChanges();
    };
    return { fixture, trigger, resize };
  }

  const pane = () => document.querySelector('.cdk-overlay-pane') as HTMLElement;

  it('sizes the menu to the trigger and follows window resizes', () => {
    const { fixture, trigger, resize } = setup({ matchTriggerWidth: true });
    trigger.click();
    fixture.detectChanges();
    expect(pane().style.width).toBe('330px');
    expect(document.querySelector('.tpi-action-dropdown-menu')?.classList).toContain('is-matched');
    resize(280);
    expect(pane().style.width).toBe('280px');
    trigger.click();
    fixture.detectChanges();
  });

  it('reacts to window resizes only while a matched-width menu is open', () => {
    const { fixture, trigger } = setup({ matchTriggerWidth: true });
    const onResize = vi.spyOn(fixture.componentInstance, 'onResize');
    const resize = () => {
      window.dispatchEvent(new Event('resize'));
      fixture.detectChanges();
    };
    resize();
    expect(onResize).not.toHaveBeenCalled(); // closed: no listener
    trigger.click();
    fixture.detectChanges();
    resize();
    expect(onResize).toHaveBeenCalledTimes(1); // open and matched: listening
    trigger.click();
    fixture.detectChanges();
    resize();
    expect(onResize).toHaveBeenCalledTimes(1); // closed again: listener removed
  });

  it('does not react to window resizes without matchTriggerWidth', () => {
    const { fixture, trigger } = setup({});
    const onResize = vi.spyOn(fixture.componentInstance, 'onResize');
    trigger.click();
    fixture.detectChanges();
    window.dispatchEvent(new Event('resize'));
    fixture.detectChanges();
    expect(onResize).not.toHaveBeenCalled();
    trigger.click();
    fixture.detectChanges();
  });

  it('keeps the default menu width unless matchTriggerWidth is set', () => {
    const { fixture, trigger } = setup({});
    trigger.click();
    fixture.detectChanges();
    expect(pane().style.width).toBe('');
    expect(document.querySelector('.tpi-action-dropdown-menu')?.classList).not.toContain(
      'is-matched',
    );
    trigger.click();
    fixture.detectChanges();
  });

  it('truncates the visible label but keeps the full name and a title', () => {
    const label = 'Gestión de Desarrollo de Software 2026';
    const { fixture, trigger } = setup({ truncate: true, label });
    expect(trigger.classList).toContain('is-truncate');
    expect(trigger.getAttribute('title')).toBe(label);
    expect(trigger.textContent).toContain(label);
    expect(fixture.nativeElement.querySelector('.tpi-action-dropdown.is-truncate')).toBeTruthy();
  });

  it('does not truncate or add a title by default or with iconOnly', () => {
    const plain = setup({ label: 'Cursos' }).trigger;
    expect(plain.classList).not.toContain('is-truncate');
    expect(plain.hasAttribute('title')).toBe(false);
    const icon = setup({ truncate: true, iconOnly: true, label: 'Acciones' });
    expect(icon.trigger.hasAttribute('title')).toBe(false);
    expect(icon.trigger.getAttribute('aria-label')).toBe('Acciones');
    expect(icon.fixture.nativeElement.querySelector('.tpi-action-dropdown.is-truncate')).toBeNull();
  });

  it('names the menu with menuLabel when provided, falling back to label', () => {
    const { fixture, trigger } = setup({
      label: 'Programación IV',
      menuLabel: 'Otros cursos',
    });
    trigger.click();
    fixture.detectChanges();
    const menu = document.querySelector('[role="menu"]') as HTMLElement;
    expect(menu.getAttribute('aria-label')).toBe('Otros cursos');

    fixture.componentRef.setInput('menuLabel', '');
    fixture.detectChanges();
    expect(menu.getAttribute('aria-label')).toBe('Programación IV');
    trigger.click();
    fixture.detectChanges();
  });

  it('handles a menu whose only entry is disabled ("no other options") cleanly', () => {
    const { fixture, trigger } = setup({
      items: [{ id: 'empty', label: 'Sin otros cursos', disabled: true }],
    });
    document.body.appendChild(fixture.nativeElement);
    trigger.focus();
    trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(true);
    const item = document.querySelector('[role="menuitem"]') as HTMLButtonElement;
    expect(item.disabled).toBe(true);
    trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(fixture.componentInstance.open()).toBe(false);
    expect(document.activeElement).toBe(trigger);
    fixture.nativeElement.remove();
  });

  it('keeps keyboard behaviour with both options', () => {
    const { fixture, trigger } = setup({ matchTriggerWidth: true, truncate: true });
    trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
    fixture.detectChanges();
    expect(trigger.getAttribute('aria-expanded')).toBe('true');
    document
      .querySelector('[role="menu"]')
      ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(trigger.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(trigger);
  });
  it('defaults to ghost variant and sm size', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.detectChanges();
    const trigger = fixture.nativeElement.querySelector('button');
    expect(trigger.classList).toContain('tpi-btn-ghost');
    expect(trigger.classList).toContain('tpi-btn-sm');
  });

  it('supports primary and secondary variants and md size', () => {
    const fixture = TestBed.createComponent(GenericDropdown);
    fixture.componentRef.setInput('variant', 'primary');
    fixture.componentRef.setInput('size', 'md');
    fixture.detectChanges();
    const trigger = fixture.nativeElement.querySelector('button');
    expect(trigger.classList).toContain('tpi-btn-primary');
    expect(trigger.classList).not.toContain('tpi-btn-ghost');
    expect(trigger.classList).not.toContain('tpi-btn-sm');

    fixture.componentRef.setInput('variant', 'secondary');
    fixture.detectChanges();
    expect(trigger.classList).toContain('tpi-btn-secondary');
  });

  describe('second-level menu', () => {
    function setup() {
      const fixture = TestBed.createComponent(GenericDropdown);
      fixture.componentRef.setInput('items', [
        { id: 'a', label: 'A' },
        {
          id: 'size',
          label: 'Tamaño',
          children: [
            { id: 'mini', label: 'Mini', checked: false },
            { id: 'medium', label: 'Medio', checked: true },
            { id: 'large', label: 'Grande', checked: false },
          ],
        },
      ]);
      fixture.detectChanges();
      document.body.appendChild(fixture.nativeElement);
      const trigger = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
      trigger.click();
      fixture.detectChanges();
      const parent = () => document.querySelector('[data-item-id="size"]') as HTMLButtonElement;
      const press = (key: string) =>
        (document.activeElement ?? trigger).dispatchEvent(
          new KeyboardEvent('keydown', { key, bubbles: true }),
        );
      return { fixture, trigger, parent, press };
    }

    it('opens beside the entry with the tick on the current choice, without emitting', () => {
      const { fixture, parent } = setup();
      const selected = vi.fn();
      fixture.componentInstance.itemSelect.subscribe(selected);
      expect(parent().getAttribute('aria-haspopup')).toBe('menu');
      expect(parent().getAttribute('aria-expanded')).toBe('false');
      parent().click();
      fixture.detectChanges();
      expect(parent().getAttribute('aria-expanded')).toBe('true');
      const choices = document.querySelectorAll<HTMLElement>('[role="menuitemradio"]');
      expect([...choices].map(c => c.getAttribute('aria-checked'))).toEqual([
        'false',
        'true',
        'false',
      ]);
      expect(selected).not.toHaveBeenCalled();
      fixture.nativeElement.remove();
    });

    it('emits the picked child and closes both levels', () => {
      const { fixture, trigger, parent } = setup();
      const selected = vi.fn();
      fixture.componentInstance.itemSelect.subscribe(selected);
      parent().click();
      fixture.detectChanges();
      document.querySelector<HTMLButtonElement>('[data-item-id="large"]')?.click();
      fixture.detectChanges();
      expect(selected).toHaveBeenCalledWith(expect.objectContaining({ id: 'large' }));
      expect(fixture.componentInstance.open()).toBe(false);
      expect(document.querySelector('[role="menuitemradio"]')).toBeNull();
      expect(document.activeElement).toBe(trigger);
      fixture.nativeElement.remove();
    });

    it('opens with the right arrow and goes back with the left arrow or Escape', async () => {
      const { fixture, parent, press } = setup();
      parent().focus();
      press('ArrowRight');
      fixture.detectChanges();
      await fixture.whenStable();
      expect(document.activeElement?.textContent?.trim()).toBe('Mini');
      press('ArrowDown');
      expect(document.activeElement?.textContent?.trim()).toBe('Medio');
      press('ArrowLeft');
      fixture.detectChanges();
      expect(document.activeElement).toBe(parent());
      expect(fixture.componentInstance.open()).toBe(true);
      expect(document.querySelector('[role="menuitemradio"]')).toBeNull();
      press('ArrowRight');
      fixture.detectChanges();
      await fixture.whenStable();
      press('Escape');
      fixture.detectChanges();
      expect(document.activeElement).toBe(parent());
      expect(fixture.componentInstance.open()).toBe(true);
      fixture.nativeElement.remove();
    });

    it('keeps the submenu open and moves into it when the right arrow is pressed on an open parent', async () => {
      const { fixture, parent, press } = setup();
      parent().click();
      fixture.detectChanges();
      await fixture.whenStable();
      parent().focus();
      press('ArrowRight');
      fixture.detectChanges();
      expect(document.querySelectorAll('[role="menuitemradio"]').length).toBe(3);
      expect(document.activeElement?.textContent?.trim()).toBe('Mini');
      fixture.nativeElement.remove();
    });

    it('closes the second level when the first one closes', () => {
      const { fixture, parent } = setup();
      parent().click();
      fixture.detectChanges();
      document.body.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.open()).toBe(false);
      expect(fixture.componentInstance.submenu()).toBeNull();
      fixture.nativeElement.remove();
    });
  });

  describe('multiple', () => {
    function setup() {
      const fixture = TestBed.createComponent(GenericDropdown);
      fixture.componentRef.setInput('multiple', true);
      fixture.componentRef.setInput('items', [
        { id: 'all', label: 'Todos', checked: false },
        { id: 'a', label: 'A', checked: true },
        { id: 'b', label: 'B', checked: false },
      ]);
      fixture.detectChanges();
      document.body.appendChild(fixture.nativeElement);
      const trigger = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
      trigger.click();
      fixture.detectChanges();
      return { fixture, trigger };
    }

    it('renders ticked entries as menuitemcheckbox with a tick', () => {
      const { fixture } = setup();
      const entries = document.querySelectorAll<HTMLElement>('[role="menuitemcheckbox"]');
      expect([...entries].map(e => e.getAttribute('aria-checked'))).toEqual([
        'false',
        'true',
        'false',
      ]);
      expect(document.querySelector('[role="menuitemradio"]')).toBeNull();
      expect(entries[1].querySelector('.item-check')?.classList.contains('is-off')).toBe(false);
      expect(entries[2].querySelector('.item-check')?.classList.contains('is-off')).toBe(true);
      fixture.nativeElement.remove();
    });

    it('emits every pick and keeps the menu open', () => {
      const { fixture, trigger } = setup();
      const selected = vi.fn();
      fixture.componentInstance.itemSelect.subscribe(selected);
      document.querySelector<HTMLButtonElement>('[data-item-id="b"]')?.click();
      fixture.detectChanges();
      document.querySelector<HTMLButtonElement>('[data-item-id="a"]')?.click();
      fixture.detectChanges();
      expect(selected).toHaveBeenCalledTimes(2);
      expect(fixture.componentInstance.open()).toBe(true);
      expect(trigger.getAttribute('aria-expanded')).toBe('true');
      fixture.nativeElement.remove();
    });

    it('still closes with Escape and returns the focus to the trigger', () => {
      const { fixture, trigger } = setup();
      (document.querySelector('[data-item-id="a"]') as HTMLElement).focus();
      document.activeElement?.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }),
      );
      fixture.detectChanges();
      expect(fixture.componentInstance.open()).toBe(false);
      expect(document.activeElement).toBe(trigger);
      fixture.nativeElement.remove();
    });

    it('keeps closing after a pick by default', () => {
      const fixture = TestBed.createComponent(GenericDropdown);
      fixture.componentRef.setInput('items', [{ id: 'a', label: 'A', checked: true }]);
      fixture.detectChanges();
      (fixture.nativeElement.querySelector('button') as HTMLButtonElement).click();
      fixture.detectChanges();
      expect(document.querySelector('[role="menuitemradio"]')).not.toBeNull();
      document.querySelector<HTMLButtonElement>('[data-item-id="a"]')?.click();
      fixture.detectChanges();
      expect(fixture.componentInstance.open()).toBe(false);
    });
  });
});
