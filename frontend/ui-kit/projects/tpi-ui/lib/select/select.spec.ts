// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { GenericSelect } from './select';

describe('GenericSelect', () => {
  it('renders choices, label, and selected model value', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.componentRef.setInput('label', 'Role');
    fixture.componentRef.setInput('options', [
      { value: 'student', label: 'Student' },
      { value: 'teacher', label: 'Teacher', disabled: true },
    ]);
    fixture.componentRef.setInput('value', 'student');
    fixture.detectChanges();
    const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
    expect(select.value).toBe('student');
    expect(select.options).toHaveLength(2);
    expect(select.options[1].disabled).toBe(true);
    expect(select.labels).toHaveLength(1);
    expect(select.labels[0].textContent?.trim()).toBe('Role');
  });

  it('updates the model on change and marks errors invalid', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.componentRef.setInput('error', 'Choose a role');
    fixture.componentRef.setInput('options', [{ value: 'student', label: 'Student' }]);
    fixture.detectChanges();
    const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
    select.value = 'student';
    select.dispatchEvent(new Event('change'));
    expect(fixture.componentInstance.value()).toBe('student');
    expect(select.getAttribute('aria-invalid')).toBe('true');
  });

  it('describes the control with the hint, and with the error ahead of it', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.componentRef.setInput('hint', 'Pick one');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const select = host.querySelector('select') as HTMLSelectElement;
    const describedBy = () =>
      (select.getAttribute('aria-describedby') ?? '')
        .split(' ')
        .map(id => host.querySelector(`#${id}`)?.textContent);
    expect(describedBy()).toEqual(['Pick one']);

    fixture.componentRef.setInput('error', 'Choose a role');
    fixture.detectChanges();
    expect(describedBy()).toEqual(['Choose a role', 'Pick one']);
  });

  it('keeps the live region mounted, and puts the error ahead of the hint', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const region = host.querySelector('.tpi-messages') as HTMLElement;
    expect(region.getAttribute('aria-live')).toBe('polite');
    expect(region.children).toHaveLength(0);

    fixture.componentRef.setInput('hint', 'Pick one');
    fixture.componentRef.setInput('error', 'Choose a role');
    fixture.detectChanges();
    expect(host.querySelector('.tpi-messages')).toBe(region);
    expect([...region.children].map(el => el.textContent)).toEqual(['Choose a role', 'Pick one']);
  });

  it('gives each instance its own ids', () => {
    const ids = [1, 2].map(() => {
      const fixture = TestBed.createComponent(GenericSelect);
      fixture.componentRef.setInput('label', 'Role');
      fixture.componentRef.setInput('error', 'Required');
      fixture.detectChanges();
      const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
      return [select.id, select.getAttribute('aria-describedby')];
    });
    expect(ids[0][0]).not.toBe(ids[1][0]);
    expect(ids[0][1]).not.toBe(ids[1][1]);
  });

  it('renders no label element when the label is empty', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('label')).toBeNull();
    expect((host.querySelector('select') as HTMLSelectElement).labels).toHaveLength(0);
  });

  describe('initial and programmatic value', () => {
    const options = [
      { value: 'ALL', label: 'All' },
      { value: 'SOME', label: 'Some' },
    ];

    function setup(inputs: Record<string, unknown>) {
      const fixture = TestBed.createComponent(GenericSelect);
      for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
      fixture.detectChanges();
      const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
      return { fixture, select };
    }

    it('shows the option matching a value known before the first render', () => {
      const { select } = setup({ options, placeholder: 'Pick', value: 'ALL' });
      expect(select.options[select.selectedIndex].textContent?.trim()).toBe('All');
      expect(select.value).toBe('ALL');
    });

    it('keeps the selection when options change and the value still exists', () => {
      const { fixture, select } = setup({ options, placeholder: 'Pick', value: 'SOME' });
      fixture.componentRef.setInput('options', [{ value: 'NEW', label: 'New' }, ...options]);
      fixture.detectChanges();
      expect(select.value).toBe('SOME');
    });

    it('follows programmatic value changes', () => {
      const { fixture, select } = setup({ options, placeholder: 'Pick', value: 'ALL' });
      fixture.componentRef.setInput('value', 'SOME');
      fixture.detectChanges();
      expect(select.value).toBe('SOME');
    });

    it('shows the placeholder when the value is empty', () => {
      const { select } = setup({ options, placeholder: 'Pick', value: '' });
      expect(select.value).toBe('');
      expect(select.options[select.selectedIndex].textContent?.trim()).toBe('Pick');
    });

    it('selects nothing when there is no placeholder and the value is empty', () => {
      const { select } = setup({ options, value: '', required: true });
      expect(select.selectedIndex).toBe(-1);
      expect(select.validity.valueMissing).toBe(true);
    });

    it('selects nothing when the value matches no option', () => {
      const { select } = setup({ options, value: 'GONE' });
      expect(select.selectedIndex).toBe(-1);
    });

    it('clears the selection when the value is reset without a placeholder', () => {
      const { fixture, select } = setup({ options, value: 'SOME' });
      fixture.componentRef.setInput('value', '');
      fixture.detectChanges();
      expect(select.selectedIndex).toBe(-1);
      expect(fixture.componentInstance.value()).toBe('');
    });

    it('still updates the model on user change', () => {
      const { fixture, select } = setup({ options, placeholder: 'Pick', value: 'ALL' });
      select.value = 'SOME';
      select.dispatchEvent(new Event('change'));
      expect(fixture.componentInstance.value()).toBe('SOME');
    });

    it('selects the placeholder when it appears after the first render', () => {
      const { fixture, select } = setup({ options, value: '' });
      fixture.componentRef.setInput('placeholder', 'Pick');
      fixture.detectChanges();
      expect(select.options[select.selectedIndex]?.textContent?.trim()).toBe('Pick');
    });

    it('selects nothing when the placeholder goes away with an empty value', () => {
      const { fixture, select } = setup({ options, placeholder: 'Pick', value: '' });
      fixture.componentRef.setInput('placeholder', '');
      fixture.detectChanges();
      expect(select.selectedIndex).toBe(-1);
    });
  });

  it('renders grouped options as optgroups', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.componentRef.setInput('label', 'Nodo');
    fixture.componentRef.setInput('groups', [
      { label: 'Unidad 1', options: [{ value: 'a', label: 'A' }] },
      { label: 'Unidad 2', options: [{ value: 'b', label: 'B' }] },
    ]);
    fixture.detectChanges();
    const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
    const groups = select.querySelectorAll('optgroup');
    expect(groups).toHaveLength(2);
    expect(groups[0].label).toBe('Unidad 1');
    expect(groups[0].querySelectorAll('option')).toHaveLength(1);
  });

  it('uses grouped options over flat options and preserves native disabled state', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.componentRef.setInput('options', [{ value: 'flat', label: 'Flat' }]);
    fixture.componentRef.setInput('groups', [
      { label: 'Group', options: [{ value: 'grouped', label: 'Grouped', disabled: true }] },
    ]);
    fixture.detectChanges();
    const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
    expect(select.options).toHaveLength(1);
    expect(select.options[0].value).toBe('grouped');
    expect(select.options[0].disabled).toBe(true);
  });

  it('clears a stale selection when groups replace the selected option', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.componentRef.setInput('groups', [
      { label: 'First group', options: [{ value: 'a', label: 'A' }] },
    ]);
    fixture.componentRef.setInput('value', 'a');
    fixture.detectChanges();
    const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
    expect(select.value).toBe('a');

    fixture.componentRef.setInput('groups', [
      { label: 'Second group', options: [{ value: 'b', label: 'B' }] },
    ]);
    fixture.detectChanges();
    expect(select.selectedIndex).toBe(-1);
    expect(fixture.componentInstance.value()).toBe('a');
  });

  it('names the control with ariaLabel when there is no visible label', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.componentRef.setInput('ariaLabel', 'Elegir cohorte');
    fixture.detectChanges();
    const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
    expect(select.getAttribute('aria-label')).toBe('Elegir cohorte');
  });

  describe('rich listbox variant', () => {
    const options = [
      {
        value: 'math',
        label: 'Mathematics',
        badge: { label: '3', ariaLabel: '3 unread', tone: 'danger', appearance: 'solid' },
      },
      { value: 'history', label: 'History', disabled: true },
      { value: 'science', label: 'Science', marker: '★' },
    ];

    function setup() {
      const fixture = TestBed.createComponent(GenericSelect);
      fixture.componentRef.setInput('variant', 'listbox');
      fixture.componentRef.setInput('label', 'Course');
      fixture.componentRef.setInput('options', options);
      fixture.componentRef.setInput('value', 'math');
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      const trigger = host.querySelector('[role="combobox"]') as HTMLButtonElement;
      return { fixture, host, trigger };
    }

    it('emits touch only when focus leaves the trigger and its popup', () => {
      const { fixture, host, trigger } = setup();
      const touched = vi.fn();
      fixture.componentInstance.touch.subscribe(touched);
      trigger.click();
      fixture.detectChanges();
      const listbox = host.querySelector('[role="listbox"]') as HTMLElement;
      trigger.dispatchEvent(new FocusEvent('blur', { relatedTarget: listbox }));
      expect(touched).not.toHaveBeenCalled();
      trigger.dispatchEvent(new FocusEvent('blur', { relatedTarget: document.body }));
      expect(touched).toHaveBeenCalledTimes(1);
    });

    it('says in Spanish that there is nothing to pick, and lets the consumer change the text', () => {
      const { fixture, host, trigger } = setup();
      fixture.componentRef.setInput('options', []);
      fixture.componentRef.setInput('value', '');
      fixture.detectChanges();
      trigger.click();
      fixture.detectChanges();

      expect(host.querySelector('.tpi-select-empty')?.textContent?.trim()).toBe(
        'No hay opciones disponibles',
      );

      fixture.componentRef.setInput('emptyLabel', 'Sin cursos');
      fixture.detectChanges();

      expect(host.querySelector('.tpi-select-empty')?.textContent?.trim()).toBe('Sin cursos');
    });

    it('keeps the selected label in the trigger and exposes badges and selection only in the list', () => {
      const { fixture, host, trigger } = setup();
      expect(host.querySelector('select')).toBeNull();
      expect(trigger.textContent).toContain('Mathematics');
      expect(trigger.textContent).not.toContain('3');
      expect(trigger.labels?.[0].textContent).toBe('Course');
      trigger.click();
      fixture.detectChanges();
      const rows = host.querySelectorAll('[role="option"]');
      expect(rows).toHaveLength(3);
      expect(rows[0].getAttribute('aria-label')).toBe('Mathematics, 3 unread');
      expect(rows[0].getAttribute('aria-selected')).toBe('true');
      expect(rows[0].querySelector('.tpi-badge-solid.tpi-badge-danger')).toBeTruthy();
      expect(
        rows[0].querySelector('generic-icon')?.querySelector('svg')?.getAttribute('aria-hidden'),
      ).toBe('true');
      expect(rows[1].getAttribute('aria-disabled')).toBe('true');
      expect(rows[2].textContent).toContain('★');
      expect(trigger.getAttribute('aria-expanded')).toBe('true');
      expect(trigger.getAttribute('aria-controls')).toBe(
        host.querySelector('[role="listbox"]')?.id,
      );
    });

    it('navigates enabled options, selects with Enter, and updates the model', () => {
      const { fixture, host, trigger } = setup();
      trigger.click();
      fixture.detectChanges();
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-activedescendant')).toBe(
        (host.querySelectorAll('[role="option"]')[2] as HTMLElement).id,
      );
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('science');
      expect(trigger.getAttribute('aria-expanded')).toBe('false');
      expect(trigger.textContent).toContain('Science');
    });

    it('supports Home, End, type-ahead, Escape, and disabled-option protection', () => {
      const { fixture, host, trigger } = setup();
      trigger.click();
      fixture.detectChanges();
      (host.querySelectorAll('[role="option"]')[1] as HTMLElement).click();
      expect(fixture.componentInstance.value()).toBe('math');
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'End', bubbles: true }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-activedescendant')).toBe(
        (host.querySelectorAll('[role="option"]')[2] as HTMLElement).id,
      );
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', bubbles: true }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-activedescendant')).toBe(
        (host.querySelectorAll('[role="option"]')[0] as HTMLElement).id,
      );
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 's', bubbles: true }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-activedescendant')).toBe(
        (host.querySelectorAll('[role="option"]')[2] as HTMLElement).id,
      );
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-expanded')).toBe('false');
      expect(fixture.componentInstance.value()).toBe('math');
    });

    it('opens without moving selection on ArrowDown or ArrowUp when closed', () => {
      const { fixture, host, trigger } = setup();
      expect(trigger.getAttribute('aria-expanded')).toBe('false');
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-expanded')).toBe('true');
      expect(trigger.getAttribute('aria-activedescendant')).toBe(
        (host.querySelectorAll('[role="option"]')[0] as HTMLElement).id,
      );

      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-expanded')).toBe('false');

      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-expanded')).toBe('true');
      expect(trigger.getAttribute('aria-activedescendant')).toBe(
        (host.querySelectorAll('[role="option"]')[0] as HTMLElement).id,
      );
    });

    it('prevents default on mousedown on the listbox container to avoid closing on non-focusable click', () => {
      const { fixture, host, trigger } = setup();
      trigger.click();
      fixture.detectChanges();
      const listbox = host.querySelector('[role="listbox"]') as HTMLElement;
      const mousedown = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
      listbox.dispatchEvent(mousedown);
      expect(mousedown.defaultPrevented).toBe(true);
    });

    it('supports typeahead containing spaces while active, and space selects when inactive', () => {
      const { fixture, host, trigger } = setup();
      fixture.componentRef.setInput('options', [
        { value: 'ny', label: 'New York' },
        { value: 'nm', label: 'New Mexico' },
        { value: 'la', label: 'Los Angeles' },
      ]);
      fixture.componentRef.setInput('value', 'la');
      fixture.detectChanges();
      trigger.click();
      fixture.detectChanges();

      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'n', bubbles: true }));
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'e', bubbles: true }));
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'w', bubbles: true }));
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: ' ', bubbles: true }));
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'y', bubbles: true }));
      fixture.detectChanges();

      expect(trigger.getAttribute('aria-activedescendant')).toBe(
        (host.querySelectorAll('[role="option"]')[0] as HTMLElement).id,
      );
      expect(trigger.getAttribute('aria-expanded')).toBe('true');

      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('ny');
      expect(trigger.getAttribute('aria-expanded')).toBe('false');
    });

    it('does not choose an empty value on Enter when activeIndex is -1', () => {
      const { fixture, trigger } = setup();
      fixture.componentRef.setInput('options', [
        { value: '', label: 'None', disabled: true },
        { value: 'other', label: 'Other', disabled: true },
      ]);
      fixture.detectChanges();
      trigger.click();
      fixture.detectChanges();
      expect(trigger.hasAttribute('aria-activedescendant')).toBe(false);
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('math');
    });

    it('renders groups and preserves error and hint associations', () => {
      const { fixture, host, trigger } = setup();
      fixture.componentRef.setInput('groups', [
        { label: 'Semester one', options: [{ value: 'math', label: 'Mathematics' }] },
      ]);
      fixture.componentRef.setInput('error', 'Choose a course');
      fixture.componentRef.setInput('hint', 'Only enrolled courses');
      fixture.detectChanges();
      trigger.click();
      fixture.detectChanges();
      expect(host.querySelector('.tpi-select-group-label')?.textContent).toBe('Semester one');
      expect(host.querySelectorAll('[role="option"]')).toHaveLength(1);
      expect(trigger.getAttribute('aria-invalid')).toBe('true');
      const ids = (trigger.getAttribute('aria-describedby') ?? '').split(' ');
      expect(ids.map(id => host.querySelector(`#${id}`)?.textContent)).toEqual([
        'Choose a course',
        'Only enrolled courses',
      ]);
    });

    it('closes when disabled and ignores stale clicks and keyboard events', () => {
      const { fixture, host, trigger } = setup();
      const changed = vi.fn();
      fixture.componentInstance.value.subscribe(changed);
      trigger.click();
      fixture.detectChanges();
      const stale = host.querySelectorAll<HTMLElement>('[role="option"]')[2];
      fixture.componentRef.setInput('disabled', true);
      stale.click();
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'End', bubbles: true }));
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
      fixture.detectChanges();
      expect(host.querySelector('[role="listbox"]')).toBeNull();
      expect(trigger.getAttribute('aria-expanded')).toBe('false');
      expect(changed).not.toHaveBeenCalled();
    });

    it('keeps the active option identity across reorder and repairs removal or disabling', () => {
      const { fixture, host, trigger } = setup();
      trigger.click();
      fixture.detectChanges();
      const original = host.querySelector('[role="option"]');
      const id = trigger.getAttribute('aria-activedescendant');
      fixture.componentRef.setInput('options', [...options].reverse());
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-activedescendant')).toBe(id);
      expect(host.querySelectorAll('[role="option"]')[2]).toBe(original);
      fixture.componentRef.setInput('options', [{ value: 'science', label: 'Science' }]);
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-activedescendant')).toBe(
        host.querySelector('[role="option"]')?.id,
      );
      fixture.componentRef.setInput('options', [
        { value: 'science', label: 'Science', disabled: true },
      ]);
      fixture.detectChanges();
      expect(trigger.hasAttribute('aria-activedescendant')).toBe(false);
    });

    it('names groups and lets the user select the empty placeholder again', () => {
      const { fixture, host, trigger } = setup();
      fixture.componentRef.setInput('placeholder', 'Pick a course');
      fixture.componentRef.setInput('groups', [{ label: 'Semester', options }]);
      fixture.detectChanges();
      trigger.click();
      fixture.detectChanges();
      const group = host.querySelector('[role="group"]')!;
      expect(host.querySelector('#' + group.getAttribute('aria-labelledby'))?.textContent).toBe(
        'Semester',
      );
      expect(group.querySelectorAll('[role="option"]')).toHaveLength(3);
      (host.querySelector('[role="option"]') as HTMLElement).click();
      fixture.detectChanges();
      expect(fixture.componentInstance.value()).toBe('');
      expect(trigger.textContent).toContain('Pick a course');
    });

    it('dismisses on focus leaving but not movement within the component', () => {
      const { fixture, host, trigger } = setup();
      trigger.click();
      fixture.detectChanges();
      trigger.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: host }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-expanded')).toBe('true');
      trigger.dispatchEvent(
        new FocusEvent('focusout', { bubbles: true, relatedTarget: document.body }),
      );
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-expanded')).toBe('false');
    });

    it('scrolls the active descendant into view after End and type-ahead', () => {
      const { fixture, host, trigger } = setup();
      fixture.componentRef.setInput(
        'options',
        Array.from({ length: 20 }, (_, index) => ({
          value: String(index),
          label: index === 19 ? 'Zoology' : `Course ${index}`,
        })),
      );
      fixture.detectChanges();
      trigger.click();
      fixture.detectChanges();
      const last = host.querySelectorAll<HTMLElement>('[role="option"]')[19];
      const scroll = vi.fn();
      last.scrollIntoView = scroll;
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'End', bubbles: true }));
      fixture.detectChanges();
      expect(scroll).toHaveBeenCalledWith({ block: 'nearest' });
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Home', bubbles: true }));
      fixture.detectChanges();
      scroll.mockClear();
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'z', bubbles: true }));
      fixture.detectChanges();
      expect(scroll).toHaveBeenCalledWith({ block: 'nearest' });
    });

    it('closes on Tab and outside pointer presses without changing the value', () => {
      const { fixture, trigger } = setup();
      trigger.click();
      fixture.detectChanges();
      trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', bubbles: true }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-expanded')).toBe('false');
      trigger.click();
      fixture.detectChanges();
      document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
      fixture.detectChanges();
      expect(trigger.getAttribute('aria-expanded')).toBe('false');
      expect(fixture.componentInstance.value()).toBe('math');
    });
  });

  describe('inline', () => {
    const options = [
      { value: 'out', label: 'System.out' },
      { value: 'err', label: 'System.err' },
      { value: 'in', label: 'in' },
    ];
    function setup(inputs: Record<string, unknown>) {
      const fixture = TestBed.createComponent(GenericSelect);
      for (const [name, value] of Object.entries(inputs)) {
        fixture.componentRef.setInput(name, value);
      }
      fixture.detectChanges();
      return { fixture, host: fixture.nativeElement as HTMLElement };
    }

    it('keeps a block select at the full width by default', () => {
      const { host } = setup({ label: 'Role', options });
      expect(host.classList.contains('is-inline')).toBe(false);
      expect(host.style.getPropertyValue('--tpi-chars')).toBe('');
      expect(getComputedStyle(host).display).toBe('block');
    });

    it('flows on the line and keeps the hint and error for assistive technology only', () => {
      const { host } = setup({
        label: 'Blank 1',
        inline: true,
        options,
        error: 'Wrong',
        hint: 'Pick',
      });
      const select = host.querySelector('select') as HTMLSelectElement;
      expect(getComputedStyle(host).display).toBe('inline-block');
      expect(host.querySelector('.tpi-messages')?.classList.contains('tpi-sr-only')).toBe(true);
      expect(select.getAttribute('aria-describedby')?.split(' ')).toHaveLength(2);
      expect(select.getAttribute('aria-invalid')).toBe('true');
    });

    it('counts an emoji once, like GenericInput does, when fitting its longest option', () => {
      const { host } = setup({
        inline: true,
        options: [{ value: 'a', label: '🇦🇷 Argentina' }],
      });
      // The flag is two code points (four UTF-16 units): 2 + 1 space + 9 letters.
      expect(host.style.getPropertyValue('--tpi-chars')).toBe('12');
    });

    it('fits its longest option or placeholder so choosing one does not resize it', () => {
      const { fixture, host } = setup({ inline: true, options });
      expect(host.style.getPropertyValue('--tpi-chars')).toBe('10');
      fixture.componentRef.setInput('placeholder', 'Choose the stream');
      fixture.detectChanges();
      expect(host.style.getPropertyValue('--tpi-chars')).toBe('17');
      fixture.componentRef.setInput('value', 'in');
      fixture.detectChanges();
      expect(host.style.getPropertyValue('--tpi-chars')).toBe('17');
    });

    it('fits the options of every group', () => {
      const { host } = setup({
        inline: true,
        groups: [
          { label: 'Streams', options },
          { label: 'Other', options: [{ value: 'x', label: 'Runtime.getRuntime()' }] },
        ],
      });
      expect(host.style.getPropertyValue('--tpi-chars')).toBe('20');
    });

    it('uses chars as a fixed width, inline or not', () => {
      expect(
        setup({ inline: true, options, chars: 4 }).host.style.getPropertyValue('--tpi-chars'),
      ).toBe('4');
      const block = setup({ options, chars: 8 }).host;
      expect(block.classList.contains('has-chars')).toBe(true);
      expect(block.style.getPropertyValue('--tpi-chars')).toBe('8');
    });

    it('fits an empty-value option the native select still renders', () => {
      const { host } = setup({
        inline: true,
        placeholder: 'Elegí',
        options: [{ value: '', label: '(ninguno, sin stream)' }, ...options],
      });
      expect(host.style.getPropertyValue('--tpi-chars')).toBe('21');
    });

    it('accepts chars as a plain attribute string and drops invalid values', () => {
      const { fixture, host } = setup({ options, chars: '8' });
      expect(host.style.getPropertyValue('--tpi-chars')).toBe('8');
      fixture.componentRef.setInput('chars', '');
      fixture.detectChanges();
      expect(host.classList.contains('has-chars')).toBe(false);
      expect(host.style.getPropertyValue('--tpi-chars')).toBe('');
    });

    it('works with the listbox variant', () => {
      const { host } = setup({
        label: 'Blank 1',
        inline: true,
        labelHidden: true,
        variant: 'listbox',
        options,
      });
      const trigger = host.querySelector('button[role="combobox"]') as HTMLButtonElement;
      expect(host.classList.contains('is-inline')).toBe(true);
      expect(trigger.labels?.[0]?.textContent).toBe('Blank 1');
      expect(trigger.labels?.[0]?.classList.contains('tpi-sr-only')).toBe(true);
    });
  });

  it('hides the label visually and keeps it as the accessible name', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.componentRef.setInput('label', 'Role');
    fixture.componentRef.setInput('labelHidden', true);
    fixture.detectChanges();
    const select = fixture.nativeElement.querySelector('select') as HTMLSelectElement;
    expect(select.labels[0].classList.contains('tpi-sr-only')).toBe(true);
    expect(select.labels[0].textContent).toBe('Role');
    expect(select.hasAttribute('aria-label')).toBe(false);
  });
});

describe('GenericSelect form-field scale', () => {
  function render(inputs: Record<string, unknown>) {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.componentRef.setInput('label', 'Role');
    fixture.componentRef.setInput('options', [{ value: 'a', label: 'A' }]);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('keeps the regular scale by default and applies the large one with size="lg" unless inline', () => {
    expect(render({}).querySelector('.tpi-field')?.classList).not.toContain('tpi-field-lg');
    expect(
      render({ size: 'lg', inline: true }).querySelector('.tpi-field')?.classList,
    ).not.toContain('tpi-field-lg');
    for (const variant of ['native', 'listbox']) {
      const el = render({ size: 'lg', variant });
      expect(el.querySelector('.tpi-field')?.classList, variant).toContain('tpi-field-lg');
      expect(el.querySelector('.tpi-control'), variant).toBeTruthy();
    }
  });

  it('reads the large box from the shared control tokens', () => {
    const css = readFileSync('projects/tpi-ui/lib/select/select.css', 'utf8') as string;
    expect(css).toMatch(/\.tpi-field-lg \.tpi-control\s*{[^}]*--control-height: 44px/);
  });

  it('keeps the empty messages row mounted as a polite live region that takes no text', () => {
    const empty = render({}).querySelector('.tpi-messages') as HTMLElement;
    expect(empty).toBeTruthy();
    expect(empty.getAttribute('aria-live')).toBe('polite');
    expect(empty.children).toHaveLength(0);
    expect(empty.textContent?.trim()).toBe('');
  });

  it('announces an error that appears later inside the region that was already mounted', () => {
    const fixture = TestBed.createComponent(GenericSelect);
    fixture.componentRef.setInput('label', 'Role');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const region = host.querySelector('.tpi-messages');
    fixture.componentRef.setInput('error', 'Required');
    fixture.detectChanges();
    expect(host.querySelector('.tpi-messages')).toBe(region);
    expect(region?.textContent).toContain('Required');
  });

  it('shows and announces a hint or an error', () => {
    const el = render({ error: 'Required', hint: 'Pick one' });
    const select = el.querySelector('select') as HTMLSelectElement;
    expect(el.querySelector('.tpi-messages[aria-live="polite"]')).toBeTruthy();
    expect(select.getAttribute('aria-invalid')).toBe('true');
    expect(select.getAttribute('aria-describedby')).toContain(el.querySelector('.tpi-err')!.id);
  });

  it('keeps the label tied to the control at both scales', () => {
    const select = render({ size: 'lg' }).querySelector('select') as HTMLSelectElement;
    expect(select.labels[0].textContent?.trim()).toBe('Role');
  });

  describe('listbox look and menu width', () => {
    const css = readFileSync('projects/tpi-ui/lib/select/select.css', 'utf8') as string;
    /** The declarations of every rule that ends in `selector`, one after the other. */
    const rule = (selector: string): string =>
      [...css.matchAll(new RegExp(`^${selector.replace(/[.[\]'=]/g, '\\$&')} \\{([^}]*)\\}`, 'gm'))]
        .map(match => match[1])
        .join('\n');
    const options = [
      { value: 'recent', label: 'Más recientes' },
      { value: 'uses', label: 'Menos usos restantes' },
    ];

    function setup(inputs: Record<string, unknown> = {}) {
      const fixture = TestBed.createComponent(GenericSelect);
      fixture.componentRef.setInput('variant', 'listbox');
      fixture.componentRef.setInput('label', 'Ordenar por');
      fixture.componentRef.setInput('options', options);
      fixture.componentRef.setInput('value', 'recent');
      for (const [name, value] of Object.entries(inputs))
        fixture.componentRef.setInput(name, value);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      const trigger = host.querySelector('[role="combobox"]') as HTMLButtonElement;
      const open = () => {
        trigger.click();
        fixture.detectChanges();
        return host.querySelector('[role="listbox"]') as HTMLElement;
      };
      return { fixture, host, trigger, open };
    }

    it("keeps today's look as the default of every --tpi-select-* variable", () => {
      expect(rule('.tpi-select-trigger')).toContain(
        'background: var(--tpi-select-trigger-bg, var(--control-bg))',
      );
      expect(rule('.tpi-select-trigger')).toContain(
        'font-size: var(--tpi-select-trigger-font-size, var(--fs-ui))',
      );
      expect(rule('.tpi-select-trigger')).toContain(
        'font-weight: var(--tpi-select-trigger-font-weight, 400)',
      );
      const menu = rule('.tpi-select-listbox');
      expect(menu).toContain('gap: var(--tpi-select-menu-gap, 0)');
      expect(menu).toContain('padding: var(--tpi-select-menu-padding, 4px)');
      expect(menu).toContain('border-radius: var(--tpi-select-menu-radius, var(--radius-control))');
      expect(menu).toContain('background: var(--tpi-menu-surface, var(--bg-app))');
      expect(menu).toContain(
        'box-shadow: var(--tpi-select-menu-shadow, 0 8px 24px rgb(0 0 0 / 12%))',
      );
      const option = rule('.tpi-select-option');
      expect(option).toContain('padding: var(--tpi-select-option-padding, 6px 10px)');
      expect(option).toContain('font-size: var(--tpi-select-option-font-size, inherit)');
      const chosen = rule(".tpi-select-option[aria-selected='true']");
      expect(chosen).toContain('var(--tpi-select-option-selected-bg, transparent)');
      expect(chosen).toContain('font-weight: var(--tpi-select-option-selected-weight, 400)');
      expect(rule('.tpi-select-check')).toContain('color: var(--tpi-select-check-color, inherit)');
    });

    it('draws the tint of the chosen option as an image, so the active fill is not reset', () => {
      expect(rule(".tpi-select-option[aria-selected='true']")).toContain('background-image:');
      expect(rule(".tpi-select-option[aria-selected='true']")).not.toMatch(/background:/);
      expect(rule('.tpi-select-option.tpi-select-active')).toContain('background-color:');
    });

    it('spaces the options of a group with the same gap as the menu', () => {
      const group = rule(".tpi-select-listbox > [role='group']");
      expect(group).toContain('display: grid');
      expect(group).toContain('gap: var(--tpi-select-menu-gap, 0)');
      // The rule needs the options to be inside the group, a direct child of the menu.
      const { open } = setup({
        groups: [{ label: 'Orden', options }],
        options: [],
        value: 'recent',
      });
      const listbox = open();
      const group1 = listbox.querySelector(':scope > [role="group"]') as HTMLElement;
      expect(group1.querySelectorAll(':scope > [role="option"]')).toHaveLength(2);
      expect(listbox.querySelectorAll(':scope > [role="option"]')).toHaveLength(0);
    });

    it('is as wide as the control by default and as its longest option with menuWidth content', () => {
      expect(setup().open().classList).not.toContain('is-content');
      const wide = setup({ menuWidth: 'content' }).open();
      expect(wide.classList).toContain('is-content');
      const body = rule('.tpi-select-listbox.is-content');
      expect(body).toContain('width: max-content');
      expect(body).toContain('min-width: 100%');
      expect(body).toContain('max-width: min(60ch, 90vw)');
    });

    describe('alignment of a menu as wide as its content', () => {
      /** jsdom lays nothing out: fake the control box, the width of the menu and of the window. */
      function fakeGeometry(geometry: {
        left: number;
        right: number;
        menu: number;
        viewport: number;
      }) {
        vi.spyOn(Element.prototype, 'getBoundingClientRect').mockImplementation(function (
          this: Element,
        ) {
          return this.classList.contains('tpi-select-listbox-root')
            ? ({ left: geometry.left, right: geometry.right } as DOMRect)
            : ({} as DOMRect);
        });
        vi.spyOn(HTMLElement.prototype, 'offsetWidth', 'get').mockReturnValue(geometry.menu);
        vi.spyOn(Element.prototype, 'clientWidth', 'get').mockReturnValue(geometry.viewport);
      }

      function openWith(
        geometry: { left: number; right: number; menu: number; viewport: number },
        inputs: Record<string, unknown> = { menuWidth: 'content' },
      ) {
        const { fixture, trigger } = setup(inputs);
        fakeGeometry(geometry);
        trigger.click();
        fixture.detectChanges();
        fixture.detectChanges();
        return {
          fixture,
          trigger,
          listbox: fixture.nativeElement.querySelector('[role="listbox"]') as HTMLElement,
        };
      }

      afterEach(() => vi.restoreAllMocks());

      it('stays on the left edge of the control when it fits in the window', () => {
        const { listbox } = openWith({ left: 100, right: 250, menu: 215, viewport: 962 });
        expect(listbox.classList).not.toContain('align-end');
      });

      it('aligns to the right edge of the control when it would run past the window', () => {
        const { listbox } = openWith({ left: 820, right: 954, menu: 215, viewport: 962 });
        expect(listbox.classList).toContain('align-end');
      });

      it('stays on the left when aligning to the right would run past the left edge of the window', () => {
        const { listbox } = openWith({ left: 820, right: 900, menu: 950, viewport: 962 });
        expect(listbox.classList).not.toContain('align-end');
      });

      it('does not align a menu as wide as the control', () => {
        const { listbox } = openWith({ left: 820, right: 954, menu: 215, viewport: 962 }, {});
        expect(listbox.classList).not.toContain('align-end');
      });

      it('measures again when the options change while the menu is open', () => {
        const { fixture, listbox } = openWith({ left: 820, right: 954, menu: 100, viewport: 962 });
        expect(listbox.classList).not.toContain('align-end');
        vi.restoreAllMocks();
        fakeGeometry({ left: 820, right: 954, menu: 215, viewport: 962 });
        fixture.componentRef.setInput('options', [
          ...options,
          { value: 'long', label: 'Una opción con un nombre mucho más largo' },
        ]);
        fixture.detectChanges();
        fixture.detectChanges();
        expect(listbox.classList).toContain('align-end');
      });

      it('also aligns an inline select, whose menu is already as wide as its content', () => {
        const wide = openWith(
          { left: 820, right: 954, menu: 215, viewport: 962 },
          { inline: true },
        );
        expect(wide.listbox.classList).toContain('is-content');
        expect(wide.listbox.classList).toContain('align-end');
        const narrow = openWith(
          { left: 100, right: 250, menu: 215, viewport: 962 },
          { inline: true },
        );
        expect(narrow.listbox.classList).not.toContain('align-end');
      });

      it('measures again when the window is resized while the menu is open', () => {
        const { fixture, listbox } = openWith({ left: 820, right: 954, menu: 215, viewport: 1200 });
        expect(listbox.classList).not.toContain('align-end');
        vi.restoreAllMocks();
        fakeGeometry({ left: 820, right: 954, menu: 215, viewport: 962 });
        window.dispatchEvent(new Event('resize'));
        fixture.detectChanges();
        expect(listbox.classList).toContain('align-end');
        vi.restoreAllMocks();
        fakeGeometry({ left: 820, right: 954, menu: 215, viewport: 1400 });
        window.dispatchEvent(new Event('resize'));
        fixture.detectChanges();
        expect(listbox.classList).not.toContain('align-end');
      });

      it('stops listening to the window when the menu is closed', () => {
        const { fixture, trigger } = openWith({ left: 820, right: 954, menu: 215, viewport: 1200 });
        trigger.click();
        fixture.detectChanges();
        vi.restoreAllMocks();
        fakeGeometry({ left: 820, right: 954, menu: 215, viewport: 962 });
        window.dispatchEvent(new Event('resize'));
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[role="listbox"]')).toBeNull();
        expect(fixture.componentInstance['alignEnd']()).toBe(false);
      });

      it('goes back to the left edge when it is opened again with room', () => {
        const { fixture, trigger } = openWith({ left: 820, right: 954, menu: 215, viewport: 962 });
        trigger.click();
        fixture.detectChanges();
        vi.restoreAllMocks();
        fakeGeometry({ left: 100, right: 250, menu: 215, viewport: 962 });
        trigger.click();
        fixture.detectChanges();
        fixture.detectChanges();
        expect(fixture.nativeElement.querySelector('[role="listbox"]').classList).not.toContain(
          'align-end',
        );
      });
    });

    it('keeps the roles and the chosen option announced once', () => {
      const { open } = setup({ menuWidth: 'content' });
      const listbox = open();
      const chosen = listbox.querySelector('[aria-selected="true"]') as HTMLElement;
      expect(listbox.getAttribute('role')).toBe('listbox');
      expect(chosen.getAttribute('role')).toBe('option');
      expect(chosen.getAttribute('aria-label')).toBe('Más recientes');
      // The check is the decorative icon: its svg is aria-hidden and the host adds no name.
      const check = chosen.querySelector('.tpi-select-check') as HTMLElement;
      expect(check.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
      expect(check.getAttribute('aria-label')).toBeNull();
      expect(listbox.querySelectorAll('.tpi-select-check')).toHaveLength(1);
    });
  });
});
