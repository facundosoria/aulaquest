import { ComponentFixture, TestBed } from '@angular/core/testing';
import { outputToObservable } from '@angular/core/rxjs-interop';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { MultiSelectDropdownComponent } from './multi-select-dropdown.component';

describe('MultiSelectDropdownComponent', () => {
  let fixture: ComponentFixture<MultiSelectDropdownComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [MultiSelectDropdownComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(MultiSelectDropdownComponent);
  });

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

  function setInputs(values: {
    label?: string;
    options?: { value: string; label: string }[];
    groups?: { name: string; options: { value: string; label: string }[] }[];
    selected?: string[];
    emptyLabel?: string;
    single?: boolean;
  }): void {
    if (values.single !== undefined) fixture.componentRef.setInput('single', values.single);
    if (values.label !== undefined) fixture.componentRef.setInput('label', values.label);
    if (values.options !== undefined) fixture.componentRef.setInput('options', values.options);
    if (values.groups !== undefined) fixture.componentRef.setInput('groups', values.groups);
    if (values.selected !== undefined) fixture.componentRef.setInput('selected', values.selected);
    if (values.emptyLabel !== undefined)
      fixture.componentRef.setInput('emptyLabel', values.emptyLabel);
    fixture.detectChanges();
  }

  /** Opens the popover, so the checkbox markup the tests interact with is rendered. */
  function open(): void {
    host().querySelector<HTMLButtonElement>('.dropdown-trigger')?.click();
    fixture.detectChanges();
  }

  it('init_noSelection_rendersLabelAndEmptyTrigger', () => {
    setInputs({ label: 'Rol', options: [{ value: 'ADMIN', label: 'Administrador' }] });

    const text = host().textContent ?? '';
    expect(text).toContain('Rol');
    expect(text).toContain('Todos');
  });

  it('layout_usesTheKitFieldAndControlClasses', () => {
    setInputs({ label: 'Rol', options: [{ value: 'ADMIN', label: 'Administrador' }] });

    expect(host().querySelector('.field-container')?.classList.contains('tpi-field')).toBe(true);
    expect(host().querySelector('.dropdown-trigger')?.classList.contains('tpi-control')).toBe(true);
  });

  it('triggerLabel_selectionReported_showsCount', () => {
    setInputs({
      label: 'Rol',
      options: [
        { value: 'ADMIN', label: 'Administrador' },
        { value: 'GESTOR', label: 'Gestor' },
      ],
      selected: ['ADMIN'],
    });

    expect(host().querySelector('.trigger-text')?.textContent?.trim()).toBe('1 seleccionado de 2');
  });

  it('toggle_allValuesEmitted_onCheckboxChange', () => {
    const emitted: string[][] = [];
    outputToObservable(fixture.componentInstance.selectionChange).subscribe(values =>
      emitted.push(values),
    );
    setInputs({
      label: 'Estado',
      options: [{ value: 'ACTIVE', label: 'Activo' }],
      selected: [],
    });
    open();

    host().querySelector<HTMLInputElement>('.popover-body input[type="checkbox"]')?.click();
    expect(emitted).toEqual([['ACTIVE']]);
  });

  it('toggle_all_emitsAllValues', () => {
    const emitted: string[][] = [];
    outputToObservable(fixture.componentInstance.selectionChange).subscribe(values =>
      emitted.push(values),
    );
    setInputs({
      label: 'Eventos',
      options: [
        { value: 'A', label: 'Uno' },
        { value: 'B', label: 'Dos' },
      ],
      selected: [],
    });
    open();

    host().querySelector<HTMLInputElement>('.popover-header input[type="checkbox"]')?.click();
    expect(emitted).toEqual([['A', 'B']]);
  });

  it('clear_withSelection_emitsEmpty', () => {
    const emitted: string[][] = [];
    outputToObservable(fixture.componentInstance.selectionChange).subscribe(values =>
      emitted.push(values),
    );
    setInputs({
      label: 'Rol',
      options: [{ value: 'ADMIN', label: 'Administrador' }],
      selected: ['ADMIN'],
    });
    open();

    host().querySelector<HTMLButtonElement>('.clear-link-btn')?.click();
    expect(emitted).toEqual([[]]);
  });

  it('groups_withCategories_rendersCategoryHeaders', () => {
    setInputs({
      label: 'Eventos',
      groups: [{ name: 'Parámetros', options: [{ value: 'P', label: 'Cambio de parámetro' }] }],
    });
    open();

    const text = host().textContent ?? '';
    expect(text).toContain('Parámetros');
    expect(host().querySelector('.category-header')).not.toBeNull();
  });

  describe('single', () => {
    const PERIODS = [
      { value: '24h', label: 'Últimas 24 horas' },
      { value: '7d', label: 'Últimos 7 días' },
    ];

    it('open_single_rendersRadiosWithoutSelectAllNorClear', () => {
      setInputs({ label: 'Fecha', options: PERIODS, selected: ['7d'], single: true });
      open();

      const inputs = host().querySelectorAll<HTMLInputElement>('.popover-body input');
      expect(inputs).toHaveLength(2);
      inputs.forEach(input => expect(input.type).toBe('radio'));
      expect(host().querySelector('.popover-header')).toBeNull();
      expect(host().querySelector('.clear-link-btn')).toBeNull();
    });

    it('open_single_radiosShareOneNameSoTheBrowserKeepsOneChoice', () => {
      setInputs({ label: 'Fecha', options: PERIODS, selected: ['7d'], single: true });
      open();

      const names = Array.from(
        host().querySelectorAll<HTMLInputElement>('.popover-body input'),
        input => input.name,
      );
      expect(new Set(names).size).toBe(1);
      expect(names[0]).not.toBe('');
    });

    it('pick_single_emitsOnlyThatValueAndClosesThePopover', () => {
      const emitted: string[][] = [];
      outputToObservable(fixture.componentInstance.selectionChange).subscribe(values =>
        emitted.push(values),
      );
      setInputs({ label: 'Fecha', options: PERIODS, selected: ['7d'], single: true });
      open();

      host().querySelectorAll<HTMLInputElement>('.popover-body input')[0]?.click();
      fixture.detectChanges();

      expect(emitted).toEqual([['24h']]);
      expect(host().querySelector('.dropdown-popover')).toBeNull();
      expect(host().querySelector('.dropdown-trigger')?.getAttribute('aria-expanded')).toBe(
        'false',
      );
    });

    it('pick_single_returnsTheFocusToTheTrigger', () => {
      document.body.appendChild(host());
      setInputs({ label: 'Fecha', options: PERIODS, selected: ['7d'], single: true });
      open();

      host().querySelectorAll<HTMLInputElement>('.popover-body input')[0]?.click();

      expect(document.activeElement).toBe(host().querySelector('.dropdown-trigger'));
      host().remove();
    });

    it('triggerLabel_single_showsTheLabelOfTheChoiceNotACount', () => {
      setInputs({ label: 'Fecha', options: PERIODS, selected: ['7d'], single: true });

      expect(host().querySelector('.trigger-text')?.textContent?.trim()).toBe('Últimos 7 días');
    });

    it('triggerLabel_singleWithoutChoice_showsTheEmptyLabel', () => {
      setInputs({ label: 'Fecha', options: PERIODS, selected: [], single: true });

      expect(host().querySelector('.trigger-text')?.textContent?.trim()).toBe('Todos');
    });

    it('open_notSingle_stillRendersCheckboxesSelectAllAndClear', () => {
      setInputs({ label: 'Fecha', options: PERIODS, selected: [] });
      open();

      const inputs = host().querySelectorAll<HTMLInputElement>('.popover-body input');
      inputs.forEach(input => expect(input.type).toBe('checkbox'));
      expect(host().querySelector('.popover-header')).not.toBeNull();
      expect(host().querySelector('.clear-link-btn')).not.toBeNull();
    });

    it('pick_notSingle_keepsThePopoverOpenForTheNextChoice', () => {
      setInputs({ label: 'Fecha', options: PERIODS, selected: [] });
      open();

      host().querySelectorAll<HTMLInputElement>('.popover-body input')[0]?.click();
      fixture.detectChanges();

      expect(host().querySelector('.dropdown-popover')).not.toBeNull();
    });
  });

  describe('focus', () => {
    const TYPES = [
      { value: 'coins', label: 'Monedas' },
      { value: 'lives', label: 'Vidas' },
    ];

    /** Presses the mouse on `element`; true when the dropdown kept the focus where it was. */
    function press(element: Element): boolean {
      const event = new MouseEvent('mousedown', { bubbles: true, cancelable: true });
      element.dispatchEvent(event);
      return event.defaultPrevented;
    }

    it('mousedown_onTheTextOfAnOption_keepsTheFocusSoTheClickChecksTheBox', () => {
      setInputs({ label: 'Tipo', options: TYPES, selected: [] });
      open();
      const option = host().querySelector('.popover-body .checkbox-option')!;

      expect(press(option.querySelector('span')!)).toBe(true);
      expect(press(host().querySelector('.popover-body')!)).toBe(true);
    });

    it('mousedown_onACheckboxOrAButton_focusesItAsUsual', () => {
      setInputs({ label: 'Tipo', options: TYPES, selected: [] });
      open();

      expect(press(host().querySelector('.popover-body input')!)).toBe(false);
      expect(press(host().querySelector('.clear-link-btn')!)).toBe(false);
    });

    it('focusOut_toAnotherControl_closesThePopover', () => {
      const other = document.createElement('button');
      document.body.append(other);
      try {
        setInputs({ label: 'Tipo', options: TYPES, selected: [] });
        open();

        host()
          .querySelector('.dropdown-trigger')
          ?.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: other }));
        fixture.detectChanges();
        expect(host().querySelector('.dropdown-popover')).toBeNull();
      } finally {
        other.remove();
      }
    });
  });
});
