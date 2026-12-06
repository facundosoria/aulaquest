import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { GenericDrawer } from '@2026-p4-fe/ui';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import {
  ParameterToEdit,
  UpdateParameterPayload,
} from '../../data-access/parameter-mutation.models';
import { ParameterEditModalComponent } from './parameter-edit-modal.component';

/**
 * Drives the modal through its rendered template (visual inputs, form submit and
 * buttons), the way an admin uses it, instead of setting its signals by hand.
 */
describe('ParameterEditModalComponent', () => {
  let fixture: ComponentFixture<ParameterEditModalComponent>;
  let host: HTMLElement;
  let confirmed: UpdateParameterPayload[];
  let cancelledCount: number;

  const sampleParameter: ParameterToEdit = { key: 'PAR-13', value: 3, version: 1 };
  /** PAR-01 as PostgreSQL jsonb returns it: keys sorted by length, then alphabetically. */
  const jsonbOrderedPar01: ParameterToEdit = {
    key: 'PAR-01',
    value: { easy: 100, hard: 500, medium: 250 },
    version: 1,
  };
  const validReason = 'Ajuste acordado en la reunión de sprint';

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ParameterEditModalComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(ParameterEditModalComponent);
    fixture.componentRef.setInput('parameter', sampleParameter);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;

    confirmed = [];
    cancelledCount = 0;
    fixture.componentInstance.confirmed.subscribe(payload => confirmed.push(payload));
    fixture.componentInstance.cancelled.subscribe(() => cancelledCount++);
  });

  function openParameter(parameter: ParameterToEdit): void {
    fixture.componentRef.setInput('parameter', parameter);
    fixture.detectChanges();
  }

  function scalarField(): HTMLInputElement {
    const field = host.querySelector<HTMLInputElement>('input[aria-label="Nuevo valor numérico"]');
    if (!field) throw new Error('Numeric scalar input not rendered');
    return field;
  }

  function objectField(key: string): HTMLInputElement {
    const field = host.querySelector<HTMLInputElement>(`#field-${key}`);
    if (!field) throw new Error(`Field "${key}" not rendered`);
    return field;
  }

  function objectFieldLabels(): string[] {
    return Array.from(host.querySelectorAll('.object-fields-grid .field-label'), label =>
      (label.textContent ?? '').trim(),
    );
  }

  function reasonField(): HTMLTextAreaElement {
    const textareas = host.querySelectorAll('textarea');
    return textareas[textareas.length - 1];
  }

  function typeInto(field: HTMLInputElement | HTMLTextAreaElement, text: string): void {
    field.value = text;
    field.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function submitForm(): void {
    host.querySelector('form')?.dispatchEvent(new Event('submit', { cancelable: true }));
    fixture.detectChanges();
  }

  function renderedErrors(): string[] {
    return Array.from(
      host.querySelectorAll('.tpi-err, .error, .field-error-msg'),
      el => el.textContent?.trim() ?? '',
    );
  }

  function buttonWithText(text: string): HTMLButtonElement {
    const button = Array.from(host.querySelectorAll('button')).find(
      candidate => candidate.textContent?.trim() === text,
    );
    if (!button) throw new Error(`Button "${text}" not rendered`);
    return button;
  }

  it('subtitles the drawer with the catalog name of a parameter of a micro, not its key', () => {
    openParameter({
      key: 't08.coin_grants.max_amount',
      name: 'Tope de monedas por ajuste',
      value: 500,
      version: 1,
    });

    const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
      .componentInstance as GenericDrawer;
    expect(drawer.subtitle()).toBe('Tope de monedas por ajuste');
  });

  it('opens with the current value preloaded in the numeric field', () => {
    expect(scalarField().value).toBe('3');
  });

  it('offers no JSON editor: only the reason textarea is rendered', () => {
    expect(host.querySelector('details')).toBeNull();
    expect(host.textContent).not.toContain('JSON');
  });

  it('lists an object parameter in label order, not in the order jsonb returned it', () => {
    openParameter(jsonbOrderedPar01);

    expect(objectFieldLabels()).toEqual(['Fácil', 'Medio', 'Difícil']);
  });

  it('shows the unit of the parameter next to each object field', () => {
    openParameter(jsonbOrderedPar01);

    const units = Array.from(host.querySelectorAll('.unit-badge'), el => el.textContent?.trim());
    expect(units).toEqual(['XP', 'XP', 'XP']);
  });

  it('shows no validation errors before the first submit attempt', () => {
    expect(renderedErrors()).toEqual([]);
  });

  it('saves the untouched current value when only the reason is written', () => {
    typeInto(reasonField(), validReason);

    submitForm();

    expect(confirmed).toEqual([{ value: 3, reason: validReason }]);
  });

  it('emits the edited number as a number, never as a quoted string', () => {
    openParameter({ key: 'PAR-04', value: 15, version: 1 });
    typeInto(scalarField(), '16');
    typeInto(reasonField(), `  ${validReason}  `);

    submitForm();

    expect(confirmed).toEqual([{ value: 16, reason: validReason }]);
    expect(typeof confirmed[0].value).toBe('number');
  });

  it('emits an object with numeric values when one field is edited', () => {
    openParameter(jsonbOrderedPar01);
    typeInto(objectField('medium'), '300');
    typeInto(reasonField(), validReason);

    submitForm();

    expect(confirmed).toEqual([
      { value: { easy: 100, hard: 500, medium: 300 }, reason: validReason },
    ]);
  });

  it('asks the admin to fill every field when an object field is cleared', () => {
    openParameter(jsonbOrderedPar01);
    typeInto(objectField('easy'), '');
    typeInto(reasonField(), validReason);

    submitForm();

    expect(renderedErrors()).toContain('Completá todos los campos con un número.');
    expect(confirmed).toEqual([]);
  });

  it('shows the required-value error when the admin clears the number', () => {
    typeInto(scalarField(), '');
    typeInto(reasonField(), validReason);

    submitForm();

    expect(renderedErrors()).toContain('El valor es obligatorio.');
    expect(confirmed).toEqual([]);
  });

  it('allows submitting with an empty reason and emits empty string', () => {
    typeInto(scalarField(), '4');

    submitForm();

    expect(renderedErrors()).toEqual([]);
    expect(confirmed).toEqual([{ value: 4, reason: '' }]);
  });

  it('allows submitting with a short reason without minLength error', () => {
    typeInto(scalarField(), '4');
    typeInto(reasonField(), 'short');

    submitForm();

    expect(renderedErrors()).toEqual([]);
    expect(confirmed).toEqual([{ value: 4, reason: 'short' }]);
  });

  it('shows the range error when the value breaks the rule of its key (PAR-18)', () => {
    openParameter({ key: 'PAR-18', value: 5, version: 1 });
    typeInto(scalarField(), '-3');
    typeInto(reasonField(), validReason);

    submitForm();

    expect(renderedErrors().some(error => error.includes('entero mayor a 0'))).toBe(true);
    expect(confirmed).toEqual([]);
  });

  it('emits the chosen option of PAR-15 as plain text', () => {
    openParameter({ key: 'PAR-15', value: 'mensual', version: 1 });
    const select = host.querySelector<HTMLSelectElement>('generic-select select');
    if (!select) throw new Error('PAR-15 select not rendered');
    select.value = 'anual';
    select.dispatchEvent(new Event('change'));
    typeInto(reasonField(), validReason);

    submitForm();

    expect(confirmed).toEqual([{ value: 'anual', reason: validReason }]);
  });

  it('does not emit again while a submit is already in flight', () => {
    typeInto(reasonField(), validReason);
    fixture.componentRef.setInput('submitting', true);
    fixture.detectChanges();

    submitForm();

    expect(confirmed).toEqual([]);
  });

  it('keeps Guardar cambio disabled on open until a value or reason is edited', () => {
    expect(buttonWithText('Guardar cambio').disabled).toBe(true);

    typeInto(scalarField(), '4');
    expect(buttonWithText('Guardar cambio').disabled).toBe(false);
  });

  it('disables Guardar cambio and shows error when reason exceeds 500 characters', () => {
    typeInto(scalarField(), '4');
    expect(buttonWithText('Guardar cambio').disabled).toBe(false);

    typeInto(reasonField(), 'a'.repeat(501));
    expect(buttonWithText('Guardar cambio').disabled).toBe(true);
    expect(renderedErrors()).toContain('El motivo no puede superar los 500 caracteres.');
  });

  it('marks the reason as optional without required attribute', () => {
    expect(host.querySelector('.tpi-req')).toBeNull();
    expect(reasonField().required).toBe(false);
  });

  it('emits cancelled when the admin clicks the Cancelar button', () => {
    buttonWithText('Cancelar').click();

    expect(cancelledCount).toBe(1);
  });

  it('starts over when the same modal instance receives another parameter', () => {
    typeInto(scalarField(), '');
    submitForm();
    expect(renderedErrors()).not.toEqual([]);

    openParameter({ key: 'PAR-15', value: 'mensual', version: 2 });

    expect(fixture.componentInstance.draftValue()).toBe('mensual');
    expect(reasonField().value).toBe('');
    expect(renderedErrors()).toEqual([]);
  });

  describe('adding options with the + button', () => {
    const difficulties: ParameterToEdit = {
      key: 'PAR-01',
      value: { easy: 100, medium: 250, hard: 500 },
      version: 1,
    };

    function addButton(): HTMLButtonElement | null {
      return host.querySelector<HTMLButtonElement>('.add-option');
    }

    function addOption(): void {
      addButton()?.click();
      fixture.detectChanges();
    }

    function newOptionName(): HTMLInputElement {
      return host.querySelector<HTMLInputElement>('input[aria-label="Nombre de la opción nueva"]')!;
    }

    function newOptionValue(): HTMLInputElement {
      return host.querySelectorAll<HTMLInputElement>('.extra-row input[type="number"]')[0];
    }

    it('offers the + button on PAR-01, PAR-02 and PAR-09 only', () => {
      for (const key of ['PAR-01', 'PAR-02', 'PAR-09']) {
        openParameter({ key, value: { a: 1 }, version: 1 });
        expect(addButton()).not.toBeNull();
      }

      openParameter({ key: 'PAR-03', value: { mandatory: 100, optional: 50 }, version: 1 });
      expect(addButton()).toBeNull();

      openParameter({ key: 'PAR-04', value: 15, version: 1 });
      expect(addButton()).toBeNull();
    });

    it('explains difficulties and levels beside the new value only where options grow', () => {
      // GIVEN
      const helpLabels = (): (string | null)[] =>
        Array.from(
          host.querySelectorAll<HTMLButtonElement>(
            '.visual-editor-section .title-row app-help-hint button[aria-haspopup]',
          ),
          button => button.getAttribute('aria-label'),
        );

      // WHEN / THEN
      for (const key of ['PAR-01', 'PAR-02', 'PAR-09']) {
        openParameter({ key, value: { a: 1 }, version: 1 });
        expect(helpLabels()).toEqual(['Ayuda: Dificultades y niveles']);
      }

      openParameter({ key: 'PAR-03', value: { mandatory: 100, optional: 50 }, version: 1 });
      expect(helpLabels()).toEqual([]);

      openParameter({ key: 'PAR-04', value: 15, version: 1 });
      expect(helpLabels()).toEqual([]);
    });

    it('adds a row with a name and a value, and saves it next to the existing options', () => {
      openParameter(difficulties);
      addOption();
      typeInto(newOptionName(), 'Legendaria');
      typeInto(newOptionValue(), '1500');
      typeInto(reasonField(), validReason);

      submitForm();

      expect(confirmed).toEqual([
        {
          value: { easy: 100, medium: 250, hard: 500, legendaria: 1500 },
          reason: validReason,
        },
      ]);
    });

    it('removes an added option before saving', () => {
      openParameter(difficulties);
      addOption();
      host.querySelector<HTMLButtonElement>('.extra-row button[aria-label^="Eliminar"]')?.click();
      fixture.detectChanges();
      typeInto(reasonField(), validReason);

      submitForm();

      expect(host.querySelector('.extra-row')).toBeNull();
      expect(confirmed).toEqual([{ value: difficulties.value, reason: validReason }]);
    });

    it('shows the delete of the base difficulties disabled, with the reason, in PAR-01 and PAR-02', () => {
      const disabledDeletes = (): HTMLButtonElement[] =>
        Array.from(
          host.querySelectorAll<HTMLButtonElement>('button[aria-label^="Eliminar"]'),
        ).filter(button => button.disabled);

      openParameter(difficulties);
      expect(disabledDeletes().length).toBe(3);
      expect(host.querySelectorAll('.delete-reason').length).toBe(1);
      expect(host.textContent).toContain('dificultades base');

      openParameter({
        key: 'PAR-02',
        value: { low: 10, medium: 20, high: 30 },
        version: 1,
      });
      expect(disabledDeletes().length).toBe(3);
      expect(host.querySelectorAll('.delete-reason').length).toBe(1);
    });

    it('lists the difficulties from the lowest XP to the highest and places a saved one by its XP', () => {
      openParameter({
        key: 'PAR-01',
        value: { easy: 100, medium: 250, hard: 500, muy_facil: 50, extra: 300 },
        version: 1,
      });

      const labels = Array.from(host.querySelectorAll('.object-fields-grid .field-label'), label =>
        label.textContent?.trim(),
      );
      expect(labels).toEqual(['Muy facil', 'Fácil', 'Medio', 'Extra', 'Difícil']);
    });

    it('allows removing an existing custom difficulty in PAR-01', () => {
      openParameter({
        key: 'PAR-01',
        value: { easy: 100, medium: 250, hard: 500, muy_facil: 50 },
        version: 1,
      });

      const removeBtn = host.querySelector<HTMLButtonElement>(
        'button[aria-label="Eliminar Muy facil"]',
      );
      expect(removeBtn).not.toBeNull();
      removeBtn?.click();
      fixture.detectChanges();

      expect(host.querySelector('button[aria-label="Eliminar Muy facil"]')).toBeNull();
      expect(host.querySelector('#field-muy_facil')).toBeNull();

      typeInto(reasonField(), validReason);
      submitForm();

      expect(confirmed).toEqual([
        {
          value: { easy: 100, medium: 250, hard: 500 },
          reason: validReason,
        },
      ]);
    });

    describe('warning about a difficulty with less XP than the easiest one', () => {
      const low = 'Revisar el valor';
      const accept = 'Confirmar y guardar';

      function addUltraWith(xp: string): void {
        openParameter(difficulties);
        addOption();
        typeInto(newOptionName(), 'Ultra');
        typeInto(newOptionValue(), xp);
        typeInto(reasonField(), validReason);
      }

      function dialogText(): string {
        return host.querySelector('[role="alertdialog"]')?.textContent ?? '';
      }

      it('asks before saving and names every base difficulty it is below, with its XP', () => {
        addUltraWith('50');

        submitForm();

        expect(confirmed).toEqual([]);
        expect(dialogText()).toContain('“Ultra” otorga 50 XP, menos que');
        expect(dialogText()).toContain('“Fácil” (100 XP)');
        expect(dialogText()).toContain('“Medio” (250 XP)');
        expect(dialogText()).toContain('“Difícil” (500 XP)');
      });

      it('names only the base difficulties it is below when it sits between them', () => {
        addUltraWith('150');

        submitForm();

        expect(dialogText()).toContain('“Medio” (250 XP)');
        expect(dialogText()).toContain('“Difícil” (500 XP)');
        expect(dialogText()).not.toContain('“Fácil”');
      });

      it('asks even when it is only below the hardest base difficulty', () => {
        addUltraWith('300');

        submitForm();

        expect(dialogText()).toContain('menos que “Difícil” (500 XP)');
        expect(dialogText()).not.toContain('“Medio”');
        expect(confirmed).toEqual([]);
      });

      it('saves the value once the admin accepts', () => {
        addUltraWith('50');
        submitForm();

        buttonWithText(accept).click();
        fixture.detectChanges();

        expect(confirmed).toEqual([
          { value: { easy: 100, medium: 250, hard: 500, ultra: 50 }, reason: validReason },
        ]);
        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
      });

      it('goes back to the form, with everything typed, when the admin refuses', () => {
        addUltraWith('50');
        submitForm();

        buttonWithText(low).click();
        fixture.detectChanges();

        expect(confirmed).toEqual([]);
        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(newOptionValue().value).toBe('50');
        expect(reasonField().value).toBe(validReason);
      });

      it('does not ask when the new difficulty grants more than every base difficulty', () => {
        addUltraWith('600');

        submitForm();

        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(confirmed.length).toBe(1);
      });

      it('asks again if the admin submits a second time with the same low XP', () => {
        addUltraWith('50');
        submitForm();
        buttonWithText(low).click();
        fixture.detectChanges();

        submitForm();

        expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
        expect(confirmed).toEqual([]);
      });

      it('does not ask while the form still has errors', () => {
        addUltraWith('50');
        typeInto(newOptionName(), '');

        submitForm();

        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(renderedErrors()).toContain('Poné un nombre a cada opción nueva.');
      });

      it('compares PAR-02 with its own lowest difficulty', () => {
        openParameter({ key: 'PAR-02', value: { low: 10, medium: 20, high: 30 }, version: 1 });
        addOption();
        typeInto(newOptionName(), 'Tiny');
        typeInto(newOptionValue(), '5');
        typeInto(reasonField(), validReason);

        submitForm();

        expect(dialogText()).toContain('Baja');
      });
    });

    describe('while a question is open inside the panel', () => {
      const difficultiesWithUltra: ParameterToEdit = {
        key: 'PAR-01',
        value: { easy: 100, medium: 250, hard: 500 },
        version: 1,
      };

      function askAboutUltra(): void {
        openParameter(difficultiesWithUltra);
        host.querySelector<HTMLButtonElement>('.add-option')?.click();
        fixture.detectChanges();
        typeInto(
          host.querySelector<HTMLInputElement>('input[aria-label="Nombre de la opción nueva"]')!,
          'Ultra',
        );
        typeInto(
          host.querySelectorAll<HTMLInputElement>('.extra-row input[type="number"]')[0],
          '50',
        );
        typeInto(reasonField(), validReason);
        submitForm();
      }

      function formBody(): HTMLElement {
        return host.querySelector<HTMLElement>('.form-body')!;
      }

      function pressEscape(): void {
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
        fixture.detectChanges();
      }

      it('shows the question inside the panel, not as a full-screen modal', () => {
        askAboutUltra();

        expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
        expect(host.querySelector('generic-modal')).toBeNull();
      });

      it('makes the fields inert so nothing can be typed or clicked meanwhile', () => {
        askAboutUltra();

        expect(formBody().hasAttribute('inert')).toBe(true);
      });

      it('disables Guardar cambio and Cancelar while the question is open', () => {
        askAboutUltra();

        expect(buttonWithText('Guardar cambio').disabled).toBe(true);
        expect(buttonWithText('Cancelar').disabled).toBe(true);
      });

      it('ignores a second submit while the question is open', () => {
        askAboutUltra();

        submitForm();

        expect(confirmed).toEqual([]);
        expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
      });

      it('unlocks the form when the admin goes back, keeping what was typed', () => {
        askAboutUltra();

        buttonWithText('Revisar el valor').click();
        fixture.detectChanges();

        expect(formBody().hasAttribute('inert')).toBe(false);
        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(reasonField().value).toBe(validReason);
        expect(reasonField().disabled).toBe(false);
      });

      it('answers Esc as "go back" without closing the panel', () => {
        askAboutUltra();

        pressEscape();

        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(cancelledCount).toBe(0);
      });

      it('sends the focus to the XP that raised the question when the admin goes back', () => {
        askAboutUltra();

        buttonWithText('Revisar el valor').click();
        fixture.detectChanges();
        TestBed.flushEffects();

        const ultraXp = host.querySelectorAll<HTMLInputElement>(
          '.extra-row input[type="number"]',
        )[0];
        expect(document.activeElement).toBe(ultraXp);
      });
    });

    describe('closing the panel with changes that were not saved', () => {
      const withTest: ParameterToEdit = {
        key: 'PAR-01',
        value: { easy: 100, medium: 250, hard: 500, test: 11111 },
        version: 1,
      };
      const keepEditing = 'Seguir editando';
      const discard = 'Salir sin guardar';

      function removeTest(): void {
        host.querySelector<HTMLButtonElement>('button[aria-label="Eliminar Test"]')?.click();
        fixture.detectChanges();
      }

      function closeWithX(): void {
        host.querySelector<HTMLButtonElement>('button[aria-label="Cerrar edición"]')?.click();
        fixture.detectChanges();
      }

      function pressEscape(): void {
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
        fixture.detectChanges();
      }

      function dialogText(): string {
        return host.querySelector('[role="alertdialog"]')?.textContent ?? '';
      }

      it('sends the focus to the reason when the admin keeps editing', () => {
        openParameter(withTest);
        removeTest();
        closeWithX();

        buttonWithText(keepEditing).click();
        fixture.detectChanges();
        TestBed.flushEffects();

        expect(document.activeElement).toBe(reasonField());
      });

      it('describes the question with its own message for a screen reader', () => {
        openParameter(withTest);
        removeTest();
        closeWithX();

        const question = host.querySelector('[role="alertdialog"]');
        const describedBy = question?.getAttribute('aria-describedby') ?? '';

        expect(document.getElementById(describedBy)?.textContent).toContain(
          'se perderán los cambios',
        );
      });

      it('enables saving immediately after removing an option without needing a reason', () => {
        openParameter(withTest);
        expect(buttonWithText('Guardar cambio').disabled).toBe(true);

        removeTest();

        expect(buttonWithText('Guardar cambio').disabled).toBe(false);
      });

      it('submits successfully after removing an option with no reason', () => {
        openParameter(withTest);
        removeTest();

        submitForm();

        expect(confirmed.length).toBe(1);
        expect(confirmed[0].reason).toBe('');
      });

      it('asks before closing with Cancelar after removing an option', () => {
        openParameter(withTest);
        removeTest();

        buttonWithText('Cancelar').click();
        fixture.detectChanges();

        expect(cancelledCount).toBe(0);
        expect(dialogText()).toContain('Guardar cambio');
        expect(dialogText()).not.toContain('indicá el motivo');
      });

      it('asks before closing with the X button and with Escape', () => {
        openParameter(withTest);
        removeTest();

        closeWithX();
        expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
        buttonWithText(keepEditing).click();
        fixture.detectChanges();

        pressEscape();
        expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
        expect(cancelledCount).toBe(0);
        // The drawer closes itself on Esc and on its X; it must stay open while it asks.
        expect(host.querySelector('[role="dialog"]')).not.toBeNull();
      });

      it('asks before closing with a click outside the drawer', () => {
        openParameter(withTest);
        removeTest();

        host.querySelector<HTMLElement>('generic-drawer .backdrop')?.click();
        fixture.detectChanges();

        expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
        expect(host.querySelector('[role="dialog"]')).not.toBeNull();
        expect(cancelledCount).toBe(0);
      });

      it('keeps the edit, with its removal, when the admin chooses to keep editing', () => {
        openParameter(withTest);
        removeTest();
        buttonWithText('Cancelar').click();
        fixture.detectChanges();

        buttonWithText(keepEditing).click();
        fixture.detectChanges();

        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(cancelledCount).toBe(0);
        expect(host.querySelector('#field-test')).toBeNull();
      });

      it('closes the panel only when the admin agrees to discard', () => {
        openParameter(withTest);
        removeTest();
        buttonWithText('Cancelar').click();
        fixture.detectChanges();

        buttonWithText(discard).click();
        fixture.detectChanges();

        expect(cancelledCount).toBe(1);
      });

      it('does not discard when Escape closes the warning itself', () => {
        openParameter(withTest);
        removeTest();
        buttonWithText('Cancelar').click();
        fixture.detectChanges();

        pressEscape();

        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(cancelledCount).toBe(0);
      });

      it('asks when only the reason was typed', () => {
        openParameter(withTest);
        typeInto(reasonField(), 'algo');

        buttonWithText('Cancelar').click();
        fixture.detectChanges();

        expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
        expect(cancelledCount).toBe(0);
      });

      it('asks only to press Guardar cambio when the reason is already written', () => {
        openParameter(withTest);
        removeTest();
        typeInto(reasonField(), validReason);

        buttonWithText('Cancelar').click();
        fixture.detectChanges();

        expect(dialogText()).toContain('Guardar cambio');
        expect(dialogText()).not.toContain('indicá el motivo');
      });

      it('closes right away when nothing was changed', () => {
        openParameter(withTest);

        buttonWithText('Cancelar').click();
        pressEscape();

        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(cancelledCount).toBe(2);
      });

      it('hides the X and ignores the backdrop while the change is being saved', () => {
        openParameter(withTest);
        removeTest();
        fixture.componentRef.setInput('submitting', true);
        fixture.detectChanges();

        host.querySelector<HTMLElement>('generic-drawer .backdrop')?.click();
        fixture.detectChanges();

        expect(host.querySelector('button[aria-label="Cerrar edición"]')).toBeNull();
        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(host.querySelector('[role="dialog"]')).not.toBeNull();
        expect(cancelledCount).toBe(0);
      });

      it('keeps the X while the discard question is open', () => {
        openParameter(withTest);
        removeTest();
        closeWithX();

        expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();
        expect(host.querySelector('button[aria-label="Cerrar edición"]')).not.toBeNull();
      });

      it('treats the X and the backdrop as "Seguir editando" while the question is open', () => {
        openParameter(withTest);
        removeTest();
        closeWithX();
        expect(host.querySelector('[role="alertdialog"]')).not.toBeNull();

        closeWithX();
        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(host.querySelector('#field-test')).toBeNull();

        closeWithX();
        host.querySelector<HTMLElement>('generic-drawer .backdrop')?.click();
        fixture.detectChanges();

        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(cancelledCount).toBe(0);
      });

      it('leaves only through "Salir sin guardar" once the question is open', () => {
        openParameter(withTest);
        removeTest();
        closeWithX();

        buttonWithText(discard).click();
        fixture.detectChanges();

        expect(cancelledCount).toBe(1);
      });

      it('does not close or ask while the change is being saved', () => {
        openParameter(withTest);
        removeTest();
        fixture.componentRef.setInput('submitting', true);
        fixture.detectChanges();

        pressEscape();

        expect(host.querySelector('[role="alertdialog"]')).toBeNull();
        expect(cancelledCount).toBe(0);
      });
    });

    it('lets every level be deleted but level 1 when the curve has 10 levels, and explains the range', () => {
      const tenLevels: Record<string, number> = {};
      for (let i = 1; i <= 10; i++) {
        tenLevels[`level_${i}`] = (i - 1) * 1000;
      }
      openParameter({ key: 'PAR-09', value: tenLevels, version: 1 });

      const deleteButtons = Array.from(
        host.querySelectorAll<HTMLButtonElement>('button[aria-label^="Eliminar"]'),
      );
      expect(deleteButtons.length).toBe(10);
      expect(deleteButtons.filter(btn => btn.disabled).length).toBe(1);
      expect(deleteButtons[0].disabled).toBe(true);
      expect(host.querySelectorAll('.delete-reason').length).toBe(1);
      expect(host.querySelector('.delete-reason')?.textContent).toContain('arranca en 0 XP');
      expect(host.textContent).toContain('La curva debe tener entre 1 y 10 niveles.');
    });

    it('blocks the delete of level 1, the only one left, and says why', () => {
      openParameter({ key: 'PAR-09', value: { level_1: 0 }, version: 1 });

      const deleteButtons = host.querySelectorAll<HTMLButtonElement>(
        'button[aria-label^="Eliminar"]',
      );
      expect(deleteButtons.length).toBe(1);
      expect(deleteButtons[0].disabled).toBe(true);
      expect(host.textContent).toContain('arranca en 0 XP');
    });

    it('saves a curve with a single level after deleting down to the minimum', () => {
      openParameter({
        key: 'PAR-09',
        value: { level_1: 0, level_2: 1000 },
        version: 1,
      });

      host.querySelector<HTMLButtonElement>('button[aria-label="Eliminar Nivel 2"]')?.click();
      fixture.detectChanges();
      typeInto(reasonField(), validReason);
      submitForm();

      expect(confirmed).toEqual([{ value: { level_1: 0 }, reason: validReason }]);
    });

    it('disables adding a level once the level curve has 10 levels', () => {
      const tenLevels: Record<string, number> = {};
      for (let i = 1; i <= 10; i++) {
        tenLevels[`level_${i}`] = i * 1000;
      }
      openParameter({ key: 'PAR-09', value: tenLevels, version: 1 });

      expect(buttonWithText('Agregar opción').disabled).toBe(true);
    });

    it('keeps adding levels until the curve reaches 10', () => {
      const nineLevels: Record<string, number> = {};
      for (let i = 1; i <= 9; i++) {
        nineLevels[`level_${i}`] = i * 1000;
      }
      openParameter({ key: 'PAR-09', value: nineLevels, version: 1 });

      expect(buttonWithText('Agregar opción').disabled).toBe(false);
      addOption();
      expect(buttonWithText('Agregar opción').disabled).toBe(true);
    });

    it('does not enable save while a stored curve has more than 10 levels', () => {
      const elevenLevels: Record<string, number> = {};
      for (let i = 1; i <= 11; i++) {
        elevenLevels[`level_${i}`] = i * 1000;
      }
      openParameter({ key: 'PAR-09', value: elevenLevels, version: 1 });

      typeInto(reasonField(), validReason);
      expect(buttonWithText('Guardar cambio').disabled).toBe(true);
    });

    it('enables deletion of every level but the first when the level curve has 11 levels', () => {
      const elevenLevels: Record<string, number> = {};
      for (let i = 1; i <= 11; i++) {
        elevenLevels[`level_${i}`] = (i - 1) * 1000;
      }
      openParameter({ key: 'PAR-09', value: elevenLevels, version: 1 });

      const deleteButtons = Array.from(
        host.querySelectorAll<HTMLButtonElement>('button[aria-label^="Eliminar"]'),
      );
      expect(deleteButtons.length).toBe(11);
      expect(deleteButtons.filter(btn => !btn.disabled).length).toBe(10);
    });

    it('renumbers keys consecutively without gaps and keeps XP growing when removing a level in PAR-09', () => {
      const elevenLevels: Record<string, number> = {};
      for (let i = 1; i <= 11; i++) {
        elevenLevels[`level_${i}`] = (i - 1) * 1000;
      }
      openParameter({ key: 'PAR-09', value: elevenLevels, version: 1 });

      // Remove Nivel 3 (key level_3, xp 2000)
      const removeLevel3 = host.querySelector<HTMLButtonElement>(
        'button[aria-label="Eliminar Nivel 3"]',
      );
      expect(removeLevel3).not.toBeNull();
      removeLevel3?.click();
      fixture.detectChanges();

      typeInto(reasonField(), validReason);
      submitForm();

      expect(confirmed).toEqual([
        {
          value: {
            level_1: 0,
            level_2: 1000,
            level_3: 3000,
            level_4: 4000,
            level_5: 5000,
            level_6: 6000,
            level_7: 7000,
            level_8: 8000,
            level_9: 9000,
            level_10: 10000,
          },
          reason: validReason,
        },
      ]);
    });

    it('displays 422 business rule error message from backend in danger callout', () => {
      fixture.componentRef.setInput(
        'requestError',
        'El XP de cada nivel debe ser estrictamente creciente.',
      );
      fixture.detectChanges();

      const callout = host.querySelector('generic-callout[tone="danger"]');
      expect(callout?.textContent).toContain(
        'El XP de cada nivel debe ser estrictamente creciente.',
      );
    });

    it('names the next level itself on the level curve', () => {
      const eightLevels: Record<string, number> = {};
      for (let i = 1; i <= 8; i++) {
        eightLevels[`level_${i}`] = (i - 1) * 1000;
      }
      openParameter({
        key: 'PAR-09',
        value: eightLevels,
        version: 1,
      });
      addOption();
      addOption();

      expect(host.querySelectorAll('.extra-name-fixed')[0].textContent?.trim()).toBe('Nivel 9');
      expect(host.querySelectorAll('.extra-name-fixed')[1].textContent?.trim()).toBe('Nivel 10');
      expect(newOptionName()).toBeNull();

      typeInto(
        host.querySelectorAll<HTMLInputElement>('.extra-row input[type="number"]')[0],
        '8000',
      );
      typeInto(
        host.querySelectorAll<HTMLInputElement>('.extra-row input[type="number"]')[1],
        '9000',
      );
      typeInto(reasonField(), validReason);
      submitForm();

      expect(confirmed[0].value).toEqual({
        ...eightLevels,
        level_9: 8000,
        level_10: 9000,
      });
    });

    it('asks for a name, a value and a name that is not taken', () => {
      openParameter(difficulties);
      addOption();
      typeInto(reasonField(), validReason);

      submitForm();
      expect(renderedErrors()).toContain('Poné un nombre a cada opción nueva.');

      typeInto(newOptionName(), 'Fácil');
      submitForm();
      expect(renderedErrors()).toContain('Ya existe una opción llamada "Fácil".');

      typeInto(newOptionName(), 'Muy fácil');
      submitForm();
      expect(renderedErrors()).toContain('Completá el valor de cada opción nueva.');
      expect(confirmed).toEqual([]);
    });

    it('starts over when the modal receives another parameter', () => {
      openParameter(difficulties);
      addOption();

      openParameter({ key: 'PAR-02', value: { low: 10, medium: 20, high: 30 }, version: 1 });

      expect(host.querySelector('.extra-row')).toBeNull();
    });
  });

  describe('parameter metadata editing and consumer display', () => {
    it('renders read-only key and formatted affected consumer microservices', () => {
      openParameter({
        key: 'PAR-13',
        value: 3,
        version: 1,
        name: 'Vidas iniciales',
        description: 'Vidas asignadas a los alumnos',
        ownerMicroservice: 'T08_ACCOUNTING',
        consumers: ['T03_CHALLENGES'],
      });

      expect(host.querySelector('.param-key-badge')?.textContent?.trim()).toBe('PAR-13');
      const chips = Array.from(host.querySelectorAll('.affected-chips generic-badge')).map(el =>
        el.textContent?.trim(),
      );
      expect(chips).toContain('Banco y Vidas (T08)');
      expect(chips).toContain('Desafíos de Código (T03)');
    });

    it('preloads name and description into form fields', () => {
      openParameter({
        key: 'PAR-13',
        value: 3,
        version: 1,
        name: 'Vidas iniciales',
        description: 'Vidas asignadas a los alumnos',
      });

      const nameInput = host.querySelector<HTMLInputElement>(
        '.metadata-fields generic-input input',
      )!;
      const descTextarea = host.querySelector<HTMLTextAreaElement>(
        '.metadata-fields generic-textarea textarea',
      )!;

      expect(nameInput.value).toBe('Vidas iniciales');
      expect(descTextarea.value).toBe('Vidas asignadas a los alumnos');
    });

    it('emits updated name and description when submitted', () => {
      openParameter({
        key: 'PAR-13',
        value: 3,
        version: 1,
        name: 'Vidas iniciales',
        description: 'Vidas asignadas a los alumnos',
      });

      const nameInput = host.querySelector<HTMLInputElement>(
        '.metadata-fields generic-input input',
      )!;
      const descTextarea = host.querySelector<HTMLTextAreaElement>(
        '.metadata-fields generic-textarea textarea',
      )!;

      typeInto(nameInput, 'Vidas del alumno actualizadas');
      typeInto(descTextarea, 'Nueva descripción funcional detallada');
      typeInto(reasonField(), validReason);

      submitForm();

      expect(confirmed).toEqual([
        {
          value: 3,
          reason: validReason,
          name: 'Vidas del alumno actualizadas',
          description: 'Nueva descripción funcional detallada',
        },
      ]);
    });

    it('validates name cannot be cleared when parameter already had a name', () => {
      openParameter({
        key: 'PAR-13',
        value: 3,
        version: 1,
        name: 'Vidas iniciales',
      });

      const nameInput = host.querySelector<HTMLInputElement>(
        '.metadata-fields generic-input input',
      )!;
      typeInto(nameInput, '');
      submitForm();

      expect(renderedErrors()).toContain('El nombre no puede estar vacío.');
      expect(confirmed).toEqual([]);
    });

    it('emits empty string for description when cleared from existing description', () => {
      openParameter({
        key: 'PAR-13',
        value: 3,
        version: 1,
        name: 'Vidas iniciales',
        description: 'Descripción anterior',
      });

      const descTextarea = host.querySelector<HTMLTextAreaElement>(
        '.metadata-fields generic-textarea textarea',
      )!;
      typeInto(descTextarea, '');
      typeInto(reasonField(), validReason);

      submitForm();

      expect(confirmed).toEqual([
        {
          value: 3,
          reason: validReason,
          name: 'Vidas iniciales',
          description: '',
        },
      ]);
    });
  });
});

describe('ParameterEditModalComponent in English', () => {
  it('words the discard warning in English', async () => {
    await TestBed.configureTestingModule({
      imports: [ParameterEditModalComponent],
      providers: [provideEnglishI18n()],
    }).compileComponents();
    const fixture = TestBed.createComponent(ParameterEditModalComponent);
    fixture.componentRef.setInput('parameter', { key: 'PAR-13', value: 3, version: 1 });
    fixture.detectChanges();

    expect(fixture.componentInstance.discardMessage()).toBe(
      'If you leave now, your changes will be lost. To keep them, go back to the form and press “Save change”.',
    );
  });
});
