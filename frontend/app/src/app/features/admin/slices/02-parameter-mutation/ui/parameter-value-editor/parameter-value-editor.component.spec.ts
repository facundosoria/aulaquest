import { signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n, spanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  createParameterValueDraft,
  ParameterValueDraft,
  ParameterValueSource,
} from '../../data-access/parameter-value-draft';
import { ParameterValueEditorComponent } from './parameter-value-editor.component';

describe('ParameterValueEditorComponent', () => {
  let fixture: ComponentFixture<ParameterValueEditorComponent>;
  let host: HTMLElement;
  let draft: ParameterValueDraft;
  let showErrors: WritableSignal<boolean>;

  async function render(source: ParameterValueSource, locked = false): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [ParameterValueEditorComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    showErrors = signal(false);
    draft = createParameterValueDraft(signal(source), showErrors, spanishI18n());
    fixture = TestBed.createComponent(ParameterValueEditorComponent);
    fixture.componentRef.setInput('draft', draft);
    fixture.componentRef.setInput('locked', locked);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
  }

  function typeInto(field: HTMLInputElement, text: string): void {
    field.value = text;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function input(selector: string): HTMLInputElement {
    const field = host.querySelector<HTMLInputElement>(selector);
    if (!field) throw new Error(`"${selector}" not rendered`);
    return field;
  }

  it('writes a numeric value into the draft, and a blank field as undefined', async () => {
    await render({ key: 'PAR-13', value: 3 });
    const field = input('input[aria-label="Nuevo valor numérico"]');

    typeInto(field, '7');
    expect(draft.draftValue()).toBe(7);

    typeInto(field, '');
    expect(draft.draftValue()).toBeUndefined();
  });

  it('shows the unit and prefix of the parameter next to the number', async () => {
    await render({ key: 'PAR-04', value: 10 });

    expect(host.querySelector('.prefix-badge')?.textContent?.trim()).toBe('±');
    expect(host.querySelector('.unit-badge')?.textContent?.trim()).toBe('%');
  });

  it('offers the PAR-15 frequencies in a select and keeps the chosen one', async () => {
    await render({ key: 'PAR-15', value: 'mensual' });
    const select = host.querySelector<HTMLSelectElement>('generic-select select');
    if (!select) throw new Error('PAR-15 select not rendered');

    select.value = 'anual';
    select.dispatchEvent(new Event('change'));

    expect(select.options.length).toBe(5);
    expect(draft.draftValue()).toBe('anual');
  });

  it('edits each field of an object value under its own id', async () => {
    await render({ key: 'PAR-01', value: { easy: 100, medium: 250, hard: 500 } });

    typeInto(input('#field-medium'), '300');

    expect(draft.draftValue()).toEqual({ easy: 100, medium: 300, hard: 500 });
  });

  it('adds a named option and writes its name and value into the draft', async () => {
    await render({ key: 'PAR-01', value: { easy: 100, medium: 250, hard: 500 } });
    const addButton = Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes('Agregar opción'),
    );

    addButton?.click();
    fixture.detectChanges();
    typeInto(input('.extra-row input[type="text"]'), 'Ultra');
    typeInto(input('.extra-row input[type="number"]'), '900');

    expect(draft.finalValue()).toEqual({ easy: 100, medium: 250, hard: 500, ultra: 900 });
  });

  function levelCurve(count: number): Record<string, number> {
    return Object.fromEntries(
      Array.from({ length: count }, (_, index) => [`level_${index + 1}`, index * 100]),
    );
  }

  function deleteButton(key: string): HTMLButtonElement {
    const button = host
      .querySelector(`#field-${key}`)
      ?.closest('.field-group')
      ?.querySelector<HTMLButtonElement>('button');
    if (!button) throw new Error(`no delete button for "${key}"`);
    return button;
  }

  /** The single note under the grid that tells why some entry cannot be deleted. */
  function reasonNote(): string {
    return host.querySelector('.delete-reason')?.textContent?.trim() ?? '';
  }

  it('reminds that the level curve has between one and ten levels', async () => {
    await render({ key: 'PAR-09', value: levelCurve(10) });

    expect(host.querySelector('.level-curve-hint')?.textContent).toContain('entre 1 y 10 niveles');
  });

  it('lets a level be deleted and renumbers the rest', async () => {
    await render({ key: 'PAR-09', value: levelCurve(10) });

    expect(deleteButton('level_4').disabled).toBe(false);
    expect(deleteButton('level_4').getAttribute('aria-describedby')).toBeNull();
    deleteButton('level_4').click();
    fixture.detectChanges();

    expect(Object.keys(draft.draftValue() as object).length).toBe(9);
    expect(host.querySelector('#field-level_10')).toBeNull();
  });

  it('locks level 1 at 0 XP, undeletable and uneditable, and says why in one note', async () => {
    await render({ key: 'PAR-09', value: levelCurve(10) });

    expect(deleteButton('level_1').disabled).toBe(true);
    expect(input('#field-level_1').disabled).toBe(true);
    expect(input('#field-level_2').disabled).toBe(false);
    expect(host.querySelectorAll('.delete-reason').length).toBe(1);
    expect(reasonNote()).toContain('arranca en 0 XP');
    expect(deleteButton('level_1').getAttribute('aria-describedby')).toBe('delete-reason');
    // The locked field is described by the same note, so it is announced when the field is reached.
    expect(input('#field-level_1').getAttribute('aria-describedby')).toBe('delete-reason');
    expect(input('#field-level_2').getAttribute('aria-describedby')).toBeNull();
  });

  it('describes the locked level 1 by the note and by the error of the value, in that order', async () => {
    await render({ key: 'PAR-09', value: { level_1: 0, level_2: 0 } });
    showErrors.set(true);
    fixture.detectChanges();

    expect(input('#field-level_1').getAttribute('aria-describedby')).toBe(
      'delete-reason value-error',
    );
    expect(input('#field-level_2').getAttribute('aria-describedby')).toBe('value-error');
  });

  it('prefixes the description ids of a locked field like the rest of its ids', async () => {
    await render({ key: 'PAR-09', value: levelCurve(3) });
    fixture.componentRef.setInput('idPrefix', 'course-');
    fixture.detectChanges();

    expect(input('#course-field-level_1').getAttribute('aria-describedby')).toBe(
      'course-delete-reason',
    );
    expect(host.querySelector('#course-delete-reason')).not.toBeNull();
  });

  it('lets a stored level 1 that is not 0 be edited, so it can be fixed', async () => {
    await render({ key: 'PAR-09', value: { level_1: 100, level_2: 500 } });

    expect(input('#field-level_1').disabled).toBe(false);
  });

  it('never leaves the curve empty: the only level is level 1 and cannot be deleted', async () => {
    await render({ key: 'PAR-09', value: levelCurve(1) });

    expect(deleteButton('level_1').disabled).toBe(true);
    expect(reasonNote()).toContain('arranca en 0 XP');
  });

  it('shows the delete of a base difficulty disabled and says why, and leaves a custom one free', async () => {
    await render({ key: 'PAR-01', value: { easy: 100, medium: 250, hard: 500, ultra: 900 } });

    expect(deleteButton('easy').disabled).toBe(true);
    expect(host.querySelectorAll('.delete-reason').length).toBe(1);
    expect(reasonNote()).toContain('dificultades base');
    const reasonId = deleteButton('easy').getAttribute('aria-describedby');
    expect(reasonId).toBe('delete-reason');
    expect(host.querySelector(`#${reasonId}`)?.textContent).toContain('dificultades base');
    expect(deleteButton('ultra').disabled).toBe(false);
    expect(deleteButton('ultra').getAttribute('aria-describedby')).toBeNull();
  });

  it('says that the difficulties sort themselves by XP', async () => {
    await render({ key: 'PAR-01', value: { easy: 100, medium: 250, hard: 500 } });

    expect(host.textContent).toContain('se ordenan solas por el XP');
  });

  it('shows no delete button on a parameter whose options cannot be changed', async () => {
    await render({ key: 'PAR-03', value: { mandatory: 100, optional: 50 } });

    expect(host.querySelector('.field-label-row button')).toBeNull();
  });

  it('disables every control while locked', async () => {
    await render({ key: 'PAR-01', value: { easy: 100, medium: 250, hard: 500 } }, true);

    const controls = Array.from(host.querySelectorAll<HTMLInputElement>('input, button'));
    expect(controls.length).toBeGreaterThan(0);
    expect(controls.every(control => control.disabled)).toBe(true);
  });

  it('shows the problems of the draft only once its container turns errors on', async () => {
    await render({ key: 'PAR-13', value: 3 });
    typeInto(input('input[aria-label="Nuevo valor numérico"]'), '');

    expect(host.querySelector('.field-error-msg')).toBeNull();

    showErrors.set(true);
    fixture.detectChanges();

    expect(host.querySelector('.field-error-msg')?.textContent?.trim()).toBe(
      'El valor es obligatorio.',
    );
  });

  it('gives the focus to the field of an option, saved or just added, and reports a missing one', async () => {
    await render({ key: 'PAR-01', value: { easy: 100, medium: 250 } });
    draft.addOption();
    draft.setExtraName(draft.extras()[0].id, 'Ultra');
    fixture.detectChanges();

    expect(fixture.componentInstance.focusField('medium')).toBe(true);
    expect(document.activeElement).toBe(input('#field-medium'));
    expect(fixture.componentInstance.focusField('ultra')).toBe(true);
    expect(document.activeElement).toBe(input('.extra-row input[type="number"]'));
    expect(fixture.componentInstance.focusField('nope')).toBe(false);
    expect(fixture.componentInstance.focusField(undefined)).toBe(false);
  });

  it('prefixes the ids of its controls so two editors can coexist', async () => {
    await render({ key: 'PAR-01', value: { easy: 100 } });
    fixture.componentRef.setInput('idPrefix', 'course-');
    fixture.detectChanges();

    expect(host.querySelector('#course-field-easy')).not.toBeNull();
    expect(host.querySelector('#field-easy')).toBeNull();
  });
});
