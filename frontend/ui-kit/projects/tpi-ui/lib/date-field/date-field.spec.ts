import { OverlayContainer } from '@angular/cdk/overlay';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { GenericDateField } from './date-field';

describe('GenericDateField', () => {
  let fixture: ComponentFixture<GenericDateField>;
  let component: GenericDateField;
  let overlayContainer: OverlayContainer;

  const el = () => fixture.nativeElement as HTMLElement;
  const input = () => el().querySelector<HTMLInputElement>('input')!;
  const trigger = () => el().querySelector<HTMLButtonElement>('.tpi-popover-trigger')!;
  const dialog = () =>
    overlayContainer.getContainerElement().querySelector<HTMLElement>('[role=dialog]');
  const days = () => Array.from(dialog()?.querySelectorAll<HTMLButtonElement>('button.day') ?? []);
  const day = (iso: string) =>
    days().find(button => button.getAttribute('aria-label') === labelOf(iso))!;
  const title = () => dialog()?.querySelector('.calendar-title')?.textContent?.trim();
  /** Lets render, the popover's focus handling and the microtask that follows it finish. */
  const settle = async () => {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
  };
  const type = async (text: string) => {
    input().focus();
    input().value = text;
    input().setSelectionRange(text.length, text.length);
    input().dispatchEvent(new Event('input', { bubbles: true }));
    await settle();
  };
  const paste = async (text: string, inputType = 'insertFromPaste') => {
    input().focus();
    input().value = text;
    input().setSelectionRange(text.length, text.length);
    input().dispatchEvent(new InputEvent('input', { bubbles: true, inputType }));
    await settle();
  };
  const set = async (inputs: Record<string, unknown>) => {
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    await settle();
  };
  const open = async () => {
    trigger().focus();
    trigger().click();
    await settle();
  };
  const press = async (key: string, init: KeyboardEventInit = {}) => {
    const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true, ...init });
    (document.activeElement as HTMLElement).dispatchEvent(event);
    await settle();
    return event;
  };
  /** The accessible name a day gets in es-AR, e.g. "jueves, 22 de octubre de 2026". */
  const labelOf = (iso: string) =>
    new Intl.DateTimeFormat('es-AR', {
      weekday: 'long',
      day: 'numeric',
      month: 'long',
      year: 'numeric',
      timeZone: 'UTC',
    }).format(new Date(`${iso}T00:00:00Z`));

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [GenericDateField] }).compileComponents();
    overlayContainer = TestBed.inject(OverlayContainer);
    fixture = TestBed.createComponent(GenericDateField);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('label', 'Inicio');
    document.body.appendChild(fixture.nativeElement);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    fixture.nativeElement.remove();
    overlayContainer.getContainerElement().innerHTML = '';
  });

  describe('field', () => {
    it('has a visible label tied to the input, a placeholder and a numeric keyboard', () => {
      expect(el().querySelector('label')?.getAttribute('for')).toBe(input().id);
      expect(input().placeholder).toBe('dd/mm/aaaa');
      expect(input().getAttribute('inputmode')).toBe('numeric');
      expect(input().getAttribute('aria-label')).toBeNull();
    });

    it('falls back to dateLabel as the accessible name without a visible label', async () => {
      await set({ label: '' });
      expect(el().querySelector('label')).toBeNull();
      expect(input().getAttribute('aria-label')).toBe('Fecha');
    });

    it('marks the label as required and forwards required and disabled', async () => {
      await set({ required: true, disabled: true });
      expect(el().querySelector('label')?.classList).toContain('tpi-req');
      expect(input().required).toBe(true);
      expect(input().disabled).toBe(true);
      expect(trigger().disabled).toBe(true);
    });

    it('describes the field with the hint and, when there is one, the error', async () => {
      await set({ hint: 'Cualquier día hábil', error: 'Obligatorio' });
      const ids = input().getAttribute('aria-describedby')!.split(' ');
      expect(ids).toEqual([
        el().querySelector('.tpi-err')!.id,
        el().querySelector('.tpi-hint')!.id,
      ]);
      expect(input().getAttribute('aria-invalid')).toBe('true');
    });
  });

  describe('typing', () => {
    it('lays digits out as dd/mm/yyyy and sets the value once the date is complete', async () => {
      await type('2');
      expect(input().value).toBe('2');
      await type('221');
      expect(input().value).toBe('22/1');
      expect(component.value()).toBe('');
      await type('22102026');
      expect(input().value).toBe('22/10/2026');
      expect(component.value()).toBe('2026-10-22');
    });

    it('clears the value again when the text stops being a complete date', async () => {
      await type('22/10/2026');
      expect(component.value()).toBe('2026-10-22');
      await type('22/10/202');
      expect(component.value()).toBe('');
    });

    it('keeps the caret among the digits when the slashes are inserted', async () => {
      input().value = '2210';
      input().setSelectionRange(2, 2); // 22|10: the caret is after the day
      input().dispatchEvent(new Event('input', { bubbles: true }));
      expect(input().value).toBe('22/10');
      expect(input().selectionStart).toBe(2);
    });

    it('never accepts an impossible date, whatever the order of the numbers', async () => {
      await type('31/04/2026');
      expect(component.value()).toBe('');
      await type('03/25/2026');
      expect(component.value()).toBe('');
    });

    it('shows a built-in message only after the field was left', async () => {
      await type('31/04/2026');
      expect(el().querySelector('.tpi-err')).toBeNull();
      input().dispatchEvent(new Event('blur'));
      await settle();
      expect(el().querySelector('.tpi-err')?.textContent).toBe('Fecha inválida');
      expect(input().getAttribute('aria-invalid')).toBe('true');
      expect(input().getAttribute('aria-describedby')).toContain(
        el().querySelector('.tpi-err')!.id,
      );
    });

    it('rejects a date outside min and max with its own message', async () => {
      await set({ min: '2026-03-01', max: '2026-07-31' });
      await type('01/08/2026');
      input().dispatchEvent(new Event('blur'));
      await settle();
      expect(component.value()).toBe('');
      expect(el().querySelector('.tpi-err')?.textContent).toBe('Fecha fuera de rango');
      await type('31/07/2026');
      expect(component.value()).toBe('2026-07-31');
      expect(el().querySelector('.tpi-err')).toBeNull();
    });

    it('lets the host error win over the built-in messages', async () => {
      await set({ error: 'Elegí una fecha del cuatrimestre' });
      await type('31/04/2026');
      input().dispatchEvent(new Event('blur'));
      await settle();
      expect(el().querySelector('.tpi-err')?.textContent).toBe('Elegí una fecha del cuatrimestre');
    });
  });

  describe('paste', () => {
    it('reads a pasted d/m/yyyy date instead of mixing its digits', async () => {
      await paste('1/2/2026');
      expect(input().value).toBe('01/02/2026');
      expect(component.value()).toBe('2026-02-01');
    });

    it('reads a pasted ISO date, with or without a time', async () => {
      await paste('2026-10-22');
      expect(input().value).toBe('22/10/2026');
      expect(component.value()).toBe('2026-10-22');
      await paste('2027-01-05T09:30');
      expect(input().value).toBe('05/01/2027');
      expect(component.value()).toBe('2027-01-05');
    });

    it('reads a dropped date the same way', async () => {
      await paste('3-4-2026', 'insertFromDrop');
      expect(input().value).toBe('03/04/2026');
    });

    it('puts the caret at the end of a pasted date', async () => {
      await paste('2026-10-22');
      expect(input().selectionStart).toBe(10);
    });

    it('does not reinterpret typed text as a paste', async () => {
      await paste('1/2/2026', 'insertText');
      expect(input().value).toBe('12/20/26'); // the digit mask, as for any typed text
      expect(component.value()).toBe('');
    });
  });

  describe('native forms', () => {
    it('sends the ISO value through a hidden input and keeps the text input unnamed', async () => {
      await set({ name: 'start' });
      const hidden = () => el().querySelector<HTMLInputElement>('input[type=hidden]')!;
      expect(hidden().name).toBe('start');
      expect(hidden().value).toBe('');
      expect(input().hasAttribute('name')).toBe(false);
      await type('22102026');
      expect(hidden().value).toBe('2026-10-22');
      await type('22/1');
      expect(hidden().value).toBe('');
    });

    it('renders no hidden input without a name', () => {
      expect(el().querySelector('input[type=hidden]')).toBeNull();
    });

    it('is invalid for native validation while the text is not a usable date, even if required', async () => {
      await set({ required: true });
      expect(input().checkValidity()).toBe(false); // empty and required
      await type('22/1');
      expect(input().validity.customError).toBe(true);
      expect(input().validationMessage).toBe('Fecha inválida');
      await type('22/10/2026');
      expect(input().checkValidity()).toBe(true);
    });

    it('flags a date outside min and max to native validation', async () => {
      await set({ min: '2026-03-01', max: '2026-07-31' });
      await type('01/08/2026');
      expect(input().validationMessage).toBe('Fecha fuera de rango');
      await type('31/07/2026');
      expect(input().checkValidity()).toBe(true);
    });
  });

  describe('value', () => {
    it('always shows dd/mm/yyyy, whatever the locale of the page', async () => {
      fixture.componentRef.setInput('value', '2026-03-05');
      await set({ locale: 'en-US' });
      expect(input().value).toBe('05/03/2026');
    });

    it('follows writes from the host and empties when the host clears it', async () => {
      fixture.componentRef.setInput('value', '2026-10-22');
      await settle();
      expect(input().value).toBe('22/10/2026');
      component.value.set('');
      await settle();
      expect(input().value).toBe('');
    });

    it('keeps half-typed text while the value is still empty', async () => {
      await type('22/1');
      expect(component.value()).toBe('');
      expect(input().value).toBe('22/1');
    });
  });

  describe('calendar', () => {
    it('opens a named, non-modal dialog from a named button', async () => {
      expect(trigger().getAttribute('aria-label')).toBe('Elegir fecha');
      expect(trigger().getAttribute('aria-haspopup')).toBe('dialog');
      expect(dialog()).toBeNull();
      await open();
      expect(trigger().getAttribute('aria-expanded')).toBe('true');
      expect(dialog()?.getAttribute('aria-label')).toBe('Elegir fecha');
      expect(dialog()?.querySelector('[role=grid]')).not.toBeNull();
    });

    it('names the month and the days of years 1-99 as typed, not as 19xx', async () => {
      fixture.componentRef.setInput('value', '0005-03-01');
      await open();
      expect(title()).not.toContain('1905');
      expect(day('0005-03-01')).toBeDefined();
      expect(day('0005-03-01').getAttribute('aria-label')).toBe(labelOf('0005-03-01'));
    });

    it('lists the weekdays Monday first and names the month', async () => {
      fixture.componentRef.setInput('value', '2026-10-22');
      await open();
      const headers = Array.from(dialog()!.querySelectorAll('th')).map(th => th.textContent);
      expect(headers).toEqual(['lun', 'mar', 'mié', 'jue', 'vie', 'sáb', 'dom']);
      expect(title()).toBe('octubre de 2026');
      expect(days()).toHaveLength(31);
      expect(dialog()!.querySelector('[role=grid]')!.getAttribute('aria-labelledby')).toBe(
        dialog()!.querySelector('.calendar-title')!.id,
      );
    });

    it('puts the first of October 2026 on a Thursday', async () => {
      fixture.componentRef.setInput('value', '2026-10-22');
      await open();
      const firstRow = dialog()!.querySelector('tbody tr')!;
      const cells = Array.from(firstRow.querySelectorAll('td'));
      expect(cells.map(td => td.querySelector('button')?.textContent?.trim() ?? '')).toEqual([
        '',
        '',
        '',
        '1',
        '2',
        '3',
        '4',
      ]);
    });

    it('moves the focus to the selected day and marks it', async () => {
      fixture.componentRef.setInput('value', '2026-10-22');
      await open();
      expect(document.activeElement).toBe(day('2026-10-22'));
      expect(day('2026-10-22').getAttribute('tabindex')).toBe('0');
      expect(day('2026-10-21').getAttribute('tabindex')).toBe('-1');
      expect(day('2026-10-22').closest('td')?.getAttribute('aria-selected')).toBe('true');
    });

    it('opens on today, with a non-colour cue, when nothing is selected', async () => {
      await open();
      const today = days().find(button => button.getAttribute('aria-current') === 'date');
      expect(today).toBeDefined();
      expect(today?.classList).toContain('is-today');
      expect(document.activeElement).toBe(today);
    });

    it('picks a day, writes dd/mm/yyyy, closes and returns the focus to the button', async () => {
      fixture.componentRef.setInput('value', '2026-10-22');
      await open();
      day('2026-10-28').click();
      await settle();
      expect(component.value()).toBe('2026-10-28');
      expect(input().value).toBe('28/10/2026');
      expect(dialog()).toBeNull();
      expect(trigger().getAttribute('aria-expanded')).toBe('false');
      expect(document.activeElement).toBe(trigger());
    });

    it('closes with Escape and returns the focus to the button without changing the value', async () => {
      fixture.componentRef.setInput('value', '2026-10-22');
      await open();
      await press('Escape');
      expect(dialog()).toBeNull();
      expect(document.activeElement).toBe(trigger());
      expect(component.value()).toBe('2026-10-22');
    });

    it('changes month with the buttons and keeps one tab stop in the new month', async () => {
      fixture.componentRef.setInput('value', '2026-10-31');
      await open();
      dialog()!.querySelector<HTMLButtonElement>('button.nav:last-of-type')!.click();
      await settle();
      expect(title()).toBe('noviembre de 2026');
      expect(days()).toHaveLength(30);
      expect(days().filter(button => button.tabIndex === 0)).toHaveLength(1);
      expect(day('2026-11-30').tabIndex).toBe(0);
      dialog()!.querySelector<HTMLButtonElement>('button.nav')!.click();
      await settle();
      expect(title()).toBe('octubre de 2026');
    });

    it('honours a different locale for month and weekday names only', async () => {
      fixture.componentRef.setInput('value', '2026-10-22');
      await set({ locale: 'en-US' });
      await open();
      expect(title()).toBe('October 2026');
      expect(dialog()!.querySelector('th')!.textContent).toBe('Mon');
      expect(input().value).toBe('22/10/2026');
    });
  });

  describe('calendar keyboard', () => {
    beforeEach(async () => {
      fixture.componentRef.setInput('value', '2026-10-22'); // a Thursday
      await open();
    });

    it('moves by day and by week with the arrows', async () => {
      await press('ArrowRight');
      expect(document.activeElement).toBe(day('2026-10-23'));
      await press('ArrowLeft');
      await press('ArrowLeft');
      expect(document.activeElement).toBe(day('2026-10-21'));
      await press('ArrowDown');
      expect(document.activeElement).toBe(day('2026-10-28'));
      await press('ArrowUp');
      await press('ArrowUp');
      expect(document.activeElement).toBe(day('2026-10-14'));
    });

    it('crosses into the neighbour month', async () => {
      for (let i = 0; i < 10; i++) await press('ArrowRight');
      expect(title()).toBe('noviembre de 2026');
      expect(document.activeElement).toBe(day('2026-11-01'));
    });

    it('goes to the start and the end of the week with Home and End', async () => {
      await press('Home');
      expect(document.activeElement).toBe(day('2026-10-19'));
      await press('End');
      expect(document.activeElement).toBe(day('2026-10-25'));
    });

    it('changes month with PageUp and PageDown, and year with Shift', async () => {
      await press('PageDown');
      expect(title()).toBe('noviembre de 2026');
      expect(document.activeElement).toBe(day('2026-11-22'));
      await press('PageUp');
      await press('PageUp');
      expect(title()).toBe('septiembre de 2026');
      await press('PageDown', { shiftKey: true });
      expect(title()).toBe('septiembre de 2027');
      expect(document.activeElement).toBe(day('2027-09-22'));
    });

    it('prevents the default of the keys it handles and ignores the rest', async () => {
      expect((await press('ArrowRight')).defaultPrevented).toBe(true);
      expect((await press('a')).defaultPrevented).toBe(false);
      expect((await press('ArrowRight', { ctrlKey: true })).defaultPrevented).toBe(false);
    });

    it('picks the focused day when its button is activated', async () => {
      await press('ArrowRight');
      (document.activeElement as HTMLButtonElement).click();
      await settle();
      expect(component.value()).toBe('2026-10-23');
    });
  });

  describe('min and max', () => {
    beforeEach(async () => {
      fixture.componentRef.setInput('value', '2026-07-30');
      await set({ min: '2026-03-01', max: '2026-07-31' });
      await open();
    });

    it('disables the days outside the range and refuses to pick them', async () => {
      expect(title()).toBe('julio de 2026');
      expect(day('2026-07-31').disabled).toBe(false);
      component.pick('2026-08-01');
      expect(component.value()).toBe('2026-07-30');
    });

    it('keeps the arrows inside the range', async () => {
      await press('ArrowRight');
      expect(document.activeElement).toBe(day('2026-07-31'));
      await press('ArrowRight');
      expect(document.activeElement).toBe(day('2026-07-31'));
      expect(title()).toBe('julio de 2026');
    });

    it('moves the focus into the grid when the month button it was on reaches the range end', async () => {
      const [previous] = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('.nav'));
      for (let i = 0; i < 4; i++) {
        previous.focus();
        previous.click();
        await settle();
      }
      expect(previous.disabled).toBe(true);
      expect(document.activeElement).not.toBe(previous);
      expect(dialog()!.contains(document.activeElement)).toBe(true);
      expect(document.activeElement).toBe(day('2026-03-30'));
    });

    it('turns the month buttons off at the edges of the range', async () => {
      const [previous, next] = Array.from(dialog()!.querySelectorAll<HTMLButtonElement>('.nav'));
      expect(next.disabled).toBe(true);
      expect(previous.disabled).toBe(false);
      for (let i = 0; i < 4; i++) {
        previous.click();
        await settle();
      }
      expect(title()).toBe('marzo de 2026');
      expect(previous.disabled).toBe(true);
    });

    it('opens on the nearest allowed day when the selection is outside the range', async () => {
      await press('Escape');
      component.value.set('2026-12-25');
      await set({ min: '2026-11-02', max: '2026-11-30' });
      await open();
      expect(title()).toBe('noviembre de 2026');
      expect(document.activeElement).toBe(day('2026-11-30'));
      expect(day('2026-11-01').disabled).toBe(true);
    });
  });
});
