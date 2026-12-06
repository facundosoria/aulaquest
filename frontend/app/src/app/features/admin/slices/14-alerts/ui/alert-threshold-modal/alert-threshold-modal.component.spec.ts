import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { expect, it, vi } from 'vitest';

import { provideEnglishI18n, provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { AlertThreshold } from '../../data-access/alerts.models';
import { AlertThresholdModalComponent } from './alert-threshold-modal.component';

describe('AlertThresholdModalComponent', () => {
  let component: AlertThresholdModalComponent;
  let fixture: ComponentFixture<AlertThresholdModalComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AlertThresholdModalComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AdminCourseCatalogService,
          useValue: { entries: signal([]), ensureLoaded: vi.fn() },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(AlertThresholdModalComponent);
    component = fixture.componentInstance;
  });

  describe('drawer', () => {
    const threshold: AlertThreshold = {
      id: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: null,
      minValue: 10,
      maxValue: 80,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    };
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

    function open(initial: AlertThreshold | null): void {
      fixture.componentRef.setInput('isOpen', true);
      fixture.componentRef.setInput('initialThreshold', initial);
      fixture.detectChanges();
    }

    it('editing_opensTheFormInsideADrawer', () => {
      open(threshold);

      expect(root().querySelector('generic-drawer')).not.toBeNull();
      expect(root().querySelector('app-side-panel')).toBeNull();
      expect(root().textContent).toContain('Editar umbral de alerta');
    });

    it('creating_usesTheSameDrawerWithItsOwnTitle', () => {
      open(null);

      expect(root().querySelector('generic-drawer')).not.toBeNull();
      expect(root().textContent).toContain('Nuevo umbral de alerta');
    });

    it('closed_nothingIsRendered', () => {
      fixture.componentRef.setInput('isOpen', false);
      fixture.detectChanges();

      expect(root().querySelector('generic-drawer')).toBeNull();
    });

    it('cancel_inTheFooter_closesIt', () => {
      open(threshold);
      const closed = vi.fn();
      component.modalClosed.subscribe(closed);

      const cancel = Array.from(root().querySelectorAll('[footer] button')).find(
        button => button.textContent?.trim() === 'Cancelar',
      ) as HTMLButtonElement;
      cancel.click();

      expect(closed).toHaveBeenCalledTimes(1);
    });

    it('submit_whileSaving_doesNotEmitASecondSave', () => {
      open(threshold);
      fixture.componentRef.setInput('isSaving', true);
      fixture.detectChanges();
      const saved = vi.fn();
      component.save.subscribe(saved);

      root()
        .querySelector('form')!
        .dispatchEvent(new Event('submit', { cancelable: true }));

      expect(saved).not.toHaveBeenCalled();
    });

    it('saveError_isShownInsideTheDrawer', () => {
      open(threshold);
      fixture.componentRef.setInput('saveError', 'Ya existe un umbral configurado.');
      fixture.detectChanges();

      const callout = root().querySelector('generic-drawer generic-callout');
      expect(callout?.textContent).toContain('Ya existe un umbral configurado.');
    });

    it('saveError_none_showsNoCallout', () => {
      open(threshold);

      expect(root().querySelector('generic-drawer generic-callout')).toBeNull();
    });

    it('save_inTheFooter_emitsTheThreshold', () => {
      open(threshold);
      const saved = vi.fn();
      component.save.subscribe(saved);

      const save = Array.from(root().querySelectorAll('[footer] button')).find(
        button => button.textContent?.trim() === 'Guardar',
      ) as HTMLButtonElement;
      save.click();

      expect(saved).toHaveBeenCalledWith(
        expect.objectContaining({ indicator: 'FAILURE_RATE', minValue: 10, maxValue: 80 }),
      );
    });
  });

  it('validate_minGreaterThanMax_returnsError', () => {
    // GIVEN
    component.minValue.set(50);
    component.maxValue.set(20);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('El valor mínimo no puede ser mayor que el valor máximo.');
  });

  it('validate_bothBoundariesNull_returnsError', () => {
    // GIVEN
    component.minValue.set(null);
    component.maxValue.set(null);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('Debés especificar al menos un límite (mínimo o máximo).');
  });

  it('validate_negativeMinValue_returnsError', () => {
    // GIVEN
    component.minValue.set(-5);
    component.maxValue.set(20);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('El valor mínimo no puede ser negativo.');
    expect(component.minError()).toBe('El valor mínimo no puede ser negativo.');
  });

  it('validate_negativeMaxValue_returnsError', () => {
    // GIVEN
    component.minValue.set(0);
    component.maxValue.set(-1);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('El valor máximo no puede ser negativo.');
    expect(component.maxError()).toBe('El valor máximo no puede ser negativo.');
  });

  it('validate_percentageExceeding100_returnsError', () => {
    // GIVEN
    component.indicator.set('FAILURE_RATE');
    component.minValue.set(10);
    component.maxValue.set(120);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('El porcentaje máximo no puede superar el 100%.');
    expect(component.maxError()).toBe('El porcentaje máximo no puede superar el 100%.');
  });

  it('validate_inactivityDaysExceeding100_isAccepted', () => {
    // GIVEN
    component.indicator.set('INACTIVITY_DAYS');
    component.minValue.set(0);
    component.maxValue.set(180);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBeNull();
  });

  it('validate_nonNumericInput_returnsError', () => {
    // GIVEN
    component.onMinChange('abc');

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('Ingresá un número válido.');
    expect(component.minError()).toBe('Ingresá un número válido.');
  });

  describe('course field', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

    function open(): void {
      fixture.componentRef.setInput('isOpen', true);
      fixture.detectChanges();
    }

    it('course_isPickedFromTheListOfCourses_notTypedAsAnIdentifier', () => {
      open();

      expect(host().querySelector('app-course-picker')).not.toBeNull();
      expect(host().querySelector('input[name="courseId"]')).toBeNull();
    });

    it('course_offersTheWholePlatformAsTheDefault', () => {
      open();

      const input = host().querySelector<HTMLInputElement>('app-course-picker input');
      expect(input?.value).toBe('Todos los cursos');
    });

    it('course_pickingOneKeepsItsIdAndShowsTheFormErrors', () => {
      // WHEN
      component.onCourseIdChange('c-redes');

      // THEN
      expect(component.courseId()).toBe('c-redes');
      expect(component.showErrors()).toBe(true);
      expect(component.globalError()).toBeNull();
    });

    it('noLimitError_isOnlyShownAfterAttemptingSave', () => {
      // GIVEN
      component.minValue.set(null);
      component.maxValue.set(null);
      component.onCourseIdChange('c-redes');

      // WHEN - before saving
      expect(component.globalError()).toBeNull();

      // WHEN - after saving attempt
      component.onSave();

      // THEN
      expect(component.globalError()).toBe(
        'Debés especificar al menos un límite (mínimo o máximo).',
      );
    });

    it('course_pickingTheWholePlatformSavesAGlobalThreshold', () => {
      // GIVEN
      let saved: unknown = null;
      component.save.subscribe(request => (saved = request));
      component.onCourseIdChange('c-redes');
      component.onCourseIdChange('');
      component.minValue.set(5);

      // WHEN
      component.onSave();

      // THEN
      expect(saved).toMatchObject({ courseId: null });
    });

    it('course_cannotBeChangedWhileEditing', () => {
      fixture.componentRef.setInput('initialThreshold', {
        id: 'th-1',
        indicator: 'FAILURE_RATE',
        courseId: 'c-redes',
        minValue: 0,
        maxValue: 30,
        enabled: true,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      } satisfies AlertThreshold);
      open();

      expect(host().querySelector<HTMLInputElement>('app-course-picker input')?.disabled).toBe(
        true,
      );
    });
  });

  it('validate_duplicateGlobalThresholdInCreateMode_returnsError', () => {
    // GIVEN
    const existing: AlertThreshold[] = [
      {
        id: 'th-1',
        indicator: 'FAILURE_RATE',
        courseId: null,
        minValue: 0,
        maxValue: 30,
        enabled: true,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      },
    ];
    fixture.componentRef.setInput('existingThresholds', existing);
    fixture.componentRef.setInput('initialThreshold', null);
    component.indicator.set('FAILURE_RATE');
    component.courseId.set('');
    component.minValue.set(5);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('Ya existe un umbral global para el indicador "Tasa de reprobación".');
    expect(component.duplicateError()).toBe(
      'Ya existe un umbral global para el indicador "Tasa de reprobación".',
    );
  });

  it('validate_duplicateCourseThresholdInCreateMode_returnsError', () => {
    // GIVEN
    const existing: AlertThreshold[] = [
      {
        id: 'th-1',
        indicator: 'INACTIVITY_DAYS',
        courseId: 'CURS-1',
        minValue: 0,
        maxValue: 14,
        enabled: true,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      },
    ];
    fixture.componentRef.setInput('existingThresholds', existing);
    fixture.componentRef.setInput('initialThreshold', null);
    fixture.componentRef.setInput('courseNames', new Map([['CURS-1', 'Programación IV']]));
    component.indicator.set('INACTIVITY_DAYS');
    component.courseId.set('CURS-1');
    component.minValue.set(7);

    // WHEN
    const error = component.validationError();

    // THEN: the course is named, never shown by its identifier
    expect(error).toBe(
      'Ya existe un umbral para el indicador "Días de inactividad" en el curso "Programación IV".',
    );
  });

  it('validate_duplicateCourseThresholdWithAnUnknownName_doesNotShowTheIdentifier', () => {
    // GIVEN
    const existing: AlertThreshold[] = [
      {
        id: 'th-1',
        indicator: 'INACTIVITY_DAYS',
        courseId: 'CURS-1',
        minValue: 0,
        maxValue: 14,
        enabled: true,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      },
    ];
    fixture.componentRef.setInput('existingThresholds', existing);
    fixture.componentRef.setInput('initialThreshold', null);
    component.indicator.set('INACTIVITY_DAYS');
    component.courseId.set('CURS-1');
    component.minValue.set(7);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe(
      'Ya existe un umbral para el indicador "Días de inactividad" en el curso elegido.',
    );
    expect(error).not.toContain('CURS-1');
  });

  it('validate_sameThresholdInEditMode_isAccepted', () => {
    // GIVEN
    const existing: AlertThreshold = {
      id: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: null,
      minValue: 0,
      maxValue: 30,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    };
    fixture.componentRef.setInput('isOpen', true);
    fixture.componentRef.setInput('initialThreshold', existing);
    fixture.componentRef.setInput('existingThresholds', [existing]);
    fixture.detectChanges();

    // WHEN
    const duplicate = component.duplicateError();

    // THEN
    expect(duplicate).toBe('');
    expect(component.validationError()).toBeNull();
  });

  it('onSave_validForm_emitsPayload', () => {
    // GIVEN
    let emittedPayload: unknown;
    component.save.subscribe(p => {
      emittedPayload = p;
    });

    component.indicator.set('FAILURE_RATE');
    component.courseId.set('CURS-2W2');
    component.minValue.set(0);
    component.maxValue.set(30);
    component.enabled.set(true);

    // WHEN
    component.onSave();

    // THEN
    expect(emittedPayload).toEqual({
      indicator: 'FAILURE_RATE',
      courseId: 'CURS-2W2',
      minValue: 0,
      maxValue: 30,
      durationMinutes: null,
      enabled: true,
    });
  });

  it('initialThreshold_existingThresholdProvided_prefillsFields', () => {
    // GIVEN
    const existing: AlertThreshold = {
      id: 'th-1',
      indicator: 'INACTIVITY_DAYS',
      courseId: 'CURS-1',
      minValue: 1,
      maxValue: 10,
      durationMinutes: 45,
      enabled: false,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    };

    // WHEN
    fixture.componentRef.setInput('isOpen', true);
    fixture.componentRef.setInput('initialThreshold', existing);
    fixture.detectChanges();

    // THEN
    expect(component.indicator()).toBe('INACTIVITY_DAYS');
    expect(component.courseId()).toBe('CURS-1');
    expect(component.minValue()).toBe(1);
    expect(component.maxValue()).toBe(10);
    expect(component.durationMinutes()).toBe(45);
    expect(component.durationText()).toBe('45');
    expect(component.enabled()).toBe(false);
  });

  it('initialThreshold_nullProvided_resetsForm', () => {
    // GIVEN
    component.indicator.set('INACTIVITY_DAYS');
    component.courseId.set('CURS-OLD');
    component.minValue.set(5);
    component.durationMinutes.set(30);

    // WHEN
    fixture.componentRef.setInput('isOpen', true);
    fixture.componentRef.setInput('initialThreshold', null);
    fixture.detectChanges();

    // THEN
    expect(component.indicator()).toBe('FAILURE_RATE');
    expect(component.courseId()).toBe('');
    expect(component.minValue()).toBeNull();
    expect(component.durationMinutes()).toBeNull();
  });

  it('validate_durationMinutesLessThan15_returnsError', () => {
    // GIVEN
    component.onDurationChange('10');

    // WHEN
    const error = component.durationError();

    // THEN
    expect(error).toBe('La duración debe ser de al menos 15 minutos y múltiplo de 15.');
  });

  it('validate_durationMinutesNotMultipleOf15_returnsError', () => {
    // GIVEN
    component.onDurationChange('20');

    // WHEN
    const error = component.durationError();

    // THEN
    expect(error).toBe('La duración debe ser de al menos 15 minutos y múltiplo de 15.');
  });

  it('validate_durationMinutesValidMultiple_hasNoError', () => {
    // GIVEN
    component.onDurationChange('45');

    // WHEN
    const error = component.durationError();

    // THEN
    expect(error).toBe('');
    expect(component.durationMinutes()).toBe(45);
  });

  describe('duration on edit (an explicit null clears it, tpi-backoffice#303)', () => {
    const withDuration = (durationMinutes: number | null): AlertThreshold => ({
      id: 'th-1',
      indicator: 'INACTIVITY_DAYS',
      courseId: 'CURS-1',
      minValue: 1,
      maxValue: 10,
      durationMinutes,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    });

    function openEditing(existing: AlertThreshold): void {
      fixture.componentRef.setInput('isOpen', true);
      fixture.componentRef.setInput('initialThreshold', existing);
      fixture.detectChanges();
    }

    it('edit_clearingAnExistingDuration_sendsAnExplicitNull', () => {
      // GIVEN a threshold that has a 45 minute duration
      openEditing(withDuration(45));
      let payload: unknown;
      component.save.subscribe(p => {
        payload = p;
      });

      // WHEN the duration is emptied and saved
      component.onDurationChange('');
      fixture.detectChanges();
      const saveButton = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
        '[footer] generic-button[variant="primary"] button',
      );
      expect(saveButton?.disabled).toBe(false);
      component.onSave();

      // THEN the form stays valid and the payload carries the null that clears the duration
      expect(component.durationError()).toBe('');
      expect(component.validationError()).toBeNull();
      expect(payload).toEqual({
        indicator: 'INACTIVITY_DAYS',
        courseId: 'CURS-1',
        minValue: 1,
        maxValue: 10,
        durationMinutes: null,
        enabled: true,
      });
    });

    it('edit_changingTheDuration_sendsTheNewValue', () => {
      // GIVEN
      openEditing(withDuration(45));
      let payload: unknown;
      component.save.subscribe(p => {
        payload = p;
      });

      // WHEN
      component.onDurationChange('30');
      component.onSave();

      // THEN
      expect(component.durationError()).toBe('');
      expect(payload).toEqual({
        indicator: 'INACTIVITY_DAYS',
        courseId: 'CURS-1',
        minValue: 1,
        maxValue: 10,
        durationMinutes: 30,
        enabled: true,
      });
    });

    it('edit_unchangedDuration_canStillBeSaved', () => {
      // GIVEN
      openEditing(withDuration(45));
      const emitted = vi.fn();
      component.save.subscribe(emitted);

      // WHEN
      component.onSave();

      // THEN
      expect(component.durationError()).toBe('');
      expect(emitted).toHaveBeenCalledTimes(1);
    });

    it('edit_thresholdThatNeverHadADuration_emptyDurationStaysValid', () => {
      // GIVEN a threshold without duration: sending null on update keeps it without one
      openEditing(withDuration(null));
      let payload: { durationMinutes?: number | null } | undefined;
      component.save.subscribe(p => {
        payload = p;
      });

      // WHEN
      component.onDurationChange('');
      component.onSave();

      // THEN
      expect(component.durationError()).toBe('');
      expect(payload?.durationMinutes).toBeNull();
    });

    it('create_emptyDuration_stillMeansNoLimitAndSendsNull', () => {
      // GIVEN
      fixture.componentRef.setInput('isOpen', true);
      fixture.componentRef.setInput('initialThreshold', null);
      fixture.detectChanges();
      let payload: { durationMinutes?: number | null } | undefined;
      component.save.subscribe(p => {
        payload = p;
      });
      component.minValue.set(5);

      // WHEN
      component.onDurationChange('');
      component.onSave();

      // THEN
      expect(component.durationError()).toBe('');
      expect(payload?.durationMinutes).toBeNull();
    });
  });

  describe('duration field (kit stepper on multiples of 15)', () => {
    const DURATION_ERROR = 'La duración debe ser de al menos 15 minutos y múltiplo de 15.';
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

    /** The field the "Duración" label points to, as a screen reader finds it. */
    const durationField = (): HTMLInputElement => {
      const label = Array.from(root().querySelectorAll('label')).find(found =>
        found.textContent?.includes('Duración'),
      )!;
      return root().querySelector<HTMLInputElement>(`#${label.getAttribute('for')}`)!;
    };
    const stepButton = (name: string): HTMLButtonElement =>
      root().querySelector<HTMLButtonElement>(`button[aria-label="${name}"]`)!;
    const plus = (): HTMLButtonElement => stepButton('Aumentar 15 minutos');
    const minus = (): HTMLButtonElement => stepButton('Disminuir 15 minutos');

    function openCreating(): void {
      fixture.componentRef.setInput('isOpen', true);
      fixture.componentRef.setInput('initialThreshold', null);
      fixture.detectChanges();
    }

    function typeDuration(text: string): void {
      const field = durationField();
      field.value = text;
      field.dispatchEvent(new Event('input'));
      fixture.detectChanges();
    }

    function press(button: HTMLButtonElement): void {
      button.click();
      fixture.detectChanges();
    }

    /** The duration the form holds, the number on screen and whether the field is flagged invalid. */
    function shown(): { minutes: number | null; displayed: string; invalid: boolean } {
      return {
        minutes: component.durationMinutes(),
        displayed: durationField().value,
        invalid: durationField().getAttribute('aria-invalid') === 'true',
      };
    }

    it('render_durationField_passesTheStepRuleAndTheLabelsToTheKit', () => {
      // WHEN the form is open
      openCreating();

      // THEN the native field steps by 15 from 15, the visible label names the field and the
      // buttons say how much they move
      expect(durationField().getAttribute('min')).toBe('15');
      expect(durationField().getAttribute('step')).toBe('15');
      expect(durationField().type).toBe('number');
      expect(plus()).not.toBeNull();
      expect(minus()).not.toBeNull();
    });

    it('render_form_validatesItselfSoTheNativeStepDoesNotBlockEnter', () => {
      // WHEN the form is open
      openCreating();

      // THEN the browser does not validate it (the component does, with its own messages)
      expect(root().querySelector('form')!.hasAttribute('novalidate')).toBe(true);
    });

    it.each([
      ['', 15],
      ['7', 15],
      ['0', 15],
      ['15', 30],
      ['16', 30],
    ])('plus_from%s_goesToTheNextMultipleOf15 (%s)', (typed, expected) => {
      // GIVEN a duration typed by hand (or none)
      openCreating();
      typeDuration(typed);

      // WHEN + is pressed
      press(plus());

      // THEN the form value and the number on screen show the next multiple, and it is valid
      expect(shown()).toEqual({ minutes: expected, displayed: String(expected), invalid: false });
      expect(component.durationError()).toBe('');
    });

    it.each([
      ['31', 30],
      ['30', 15],
      ['20', 15],
      ['16', 15],
    ])('minus_from%s_goesToThePreviousMultipleOf15 (%s)', (typed, expected) => {
      // GIVEN a duration typed by hand
      openCreating();
      typeDuration(typed);

      // WHEN − is pressed
      press(minus());

      // THEN it lands on the previous multiple of 15
      expect(shown()).toEqual({ minutes: expected, displayed: String(expected), invalid: false });
    });

    it.each(['15', '7', '0'])('minus_atOrBelowTheMinimum%s_isDisabled', typed => {
      // GIVEN a duration at or below the shortest valid one
      openCreating();
      typeDuration(typed);

      // THEN − has nothing to lower, so it never leaves an invalid number
      expect(minus().disabled).toBe(true);
    });

    it('plus_onAnEmptyField_startsAtTheMinimumAndKeepsMinusForClearing', () => {
      // GIVEN the duration field is empty (no duration)
      openCreating();
      expect(component.durationMinutes()).toBeNull();

      // WHEN + is pressed
      press(plus());

      // THEN it starts at 15 and − is off, so 15 is the lowest the buttons go
      expect(shown()).toEqual({ minutes: 15, displayed: '15', invalid: false });
      expect(minus().disabled).toBe(true);

      // AND WHEN the field is emptied again
      typeDuration('');

      // THEN it means no duration, not 15
      expect(component.durationMinutes()).toBeNull();
      expect(component.durationError()).toBe('');
    });

    it('typedNonMultiple_showsTheErrorUntilAStepFixesIt', () => {
      // GIVEN a duration typed by hand off the step
      openCreating();
      component.onMinChange('5');
      typeDuration('20');

      // THEN the field is flagged, the message is the existing one and the save is blocked
      expect(shown().invalid).toBe(true);
      expect(component.durationError()).toBe(DURATION_ERROR);
      expect(component.validationError()).toBe(DURATION_ERROR);

      // WHEN + is pressed
      press(plus());

      // THEN the duration becomes valid and the form can be saved
      expect(shown()).toEqual({ minutes: 30, displayed: '30', invalid: false });
      expect(component.validationError()).toBeNull();
    });

    it('editing_stepsFromTheStoredDuration', () => {
      // GIVEN a threshold being edited with a 45 minute duration
      fixture.componentRef.setInput('isOpen', true);
      fixture.componentRef.setInput('initialThreshold', {
        id: 'th-1',
        indicator: 'INACTIVITY_DAYS',
        courseId: 'CURS-1',
        minValue: 1,
        maxValue: 10,
        durationMinutes: 45,
        enabled: true,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      } satisfies AlertThreshold);
      fixture.detectChanges();

      // WHEN − is pressed
      press(minus());

      // THEN the edit form holds the previous multiple
      expect(shown()).toEqual({ minutes: 30, displayed: '30', invalid: false });
    });

    it('stepButtons_whenPressed_doNotSaveTheForm', () => {
      // GIVEN the form is open and a listener on save
      openCreating();
      const saved = vi.fn();
      component.save.subscribe(saved);
      typeDuration('30');

      // WHEN − and + are pressed
      press(minus());
      press(plus());

      // THEN they only move the duration
      expect(saved).not.toHaveBeenCalled();
    });
  });

  it('render_creationMode_rendersCreateButtonLabel', () => {
    // GIVEN
    fixture.componentRef.setInput('isOpen', true);
    fixture.componentRef.setInput('initialThreshold', null);
    fixture.detectChanges();

    // WHEN
    const submitBtn = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '[footer] generic-button[variant="primary"] button',
    );

    // THEN
    expect(submitBtn?.textContent?.trim()).toBe('Crear umbral');
  });

  it('render_editMode_rendersSaveButtonLabel', () => {
    // GIVEN
    const existing: AlertThreshold = {
      id: 'th-1',
      indicator: 'FAILURE_RATE',
      courseId: null,
      minValue: 0,
      maxValue: 30,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    };
    fixture.componentRef.setInput('isOpen', true);
    fixture.componentRef.setInput('initialThreshold', existing);
    fixture.detectChanges();

    // WHEN
    const submitBtn = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '[footer] generic-button[variant="primary"] button',
    );

    // THEN
    expect(submitBtn?.textContent?.trim()).toBe('Guardar');
  });

  it('validate_infinityMinValue_returnsError', () => {
    // GIVEN
    component.minValue.set(Infinity);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('Ingresá un número válido.');
    expect(component.minError()).toBe('Ingresá un número válido.');
  });

  it('validate_negativeInfinityMinValue_returnsError', () => {
    // GIVEN
    component.minValue.set(-Infinity);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('Ingresá un número válido.');
    expect(component.minError()).toBe('Ingresá un número válido.');
  });

  it('validate_infinityMaxValue_returnsError', () => {
    // GIVEN
    component.maxValue.set(Infinity);

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('Ingresá un número válido.');
    expect(component.maxError()).toBe('Ingresá un número válido.');
  });

  it('validate_exponential1e999_returnsError', () => {
    // GIVEN
    component.onMinChange('1e999');

    // WHEN
    const error = component.validationError();

    // THEN
    expect(error).toBe('Ingresá un número válido.');
    expect(component.minError()).toBe('Ingresá un número válido.');
  });

  it('onMinChange_commaDecimal_normalizesToDotNumber', () => {
    // GIVEN / WHEN
    component.onMinChange('0,5');

    // THEN
    expect(component.minValue()).toBe(0.5);
    expect(component.minError()).toBe('');
  });

  it('onMinChange_dotDecimal_preservesMinTextWithoutGlitch', () => {
    // GIVEN / WHEN
    component.onMinChange('0.');

    // THEN
    expect(component.minText()).toBe('0.');
    expect(component.minValue()).toBe(0);
    expect(component.minError()).toBe('');
  });

  it('duplicateDetection_caseInsensitiveCourse_returnsError', () => {
    // GIVEN
    const existing: AlertThreshold[] = [
      {
        id: 'th-1',
        indicator: 'FAILURE_RATE',
        courseId: 'CURS-2W2',
        minValue: 0,
        maxValue: 30,
        enabled: true,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      },
    ];
    fixture.componentRef.setInput('existingThresholds', existing);
    fixture.componentRef.setInput('initialThreshold', null);
    fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programación IV']]));
    component.indicator.set('FAILURE_RATE');
    component.courseId.set('curs-2w2');
    component.minValue.set(5);

    // WHEN
    const error = component.duplicateError();

    // THEN: the course is named by the threshold that already exists, not by what was typed
    expect(error).toBe(
      'Ya existe un umbral para el indicador "Tasa de reprobación" en el curso "Programación IV".',
    );
  });

  it('duplicateError_courseWithoutNameInCatalog_fallsBackToGenericDuplicatePickedCourse', () => {
    // GIVEN
    const existing: AlertThreshold[] = [
      {
        id: 'th-1',
        indicator: 'FAILURE_RATE',
        courseId: 'CURS-UNKNOWN',
        minValue: 0,
        maxValue: 30,
        enabled: true,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      },
    ];
    fixture.componentRef.setInput('existingThresholds', existing);
    fixture.componentRef.setInput('initialThreshold', null);
    fixture.componentRef.setInput('courseNames', new Map());
    component.indicator.set('FAILURE_RATE');
    component.courseId.set('curs-unknown');
    component.minValue.set(5);

    // WHEN
    const error = component.duplicateError();

    // THEN
    expect(error).toBe(
      'Ya existe un umbral para el indicador "Tasa de reprobación" en el curso elegido.',
    );
  });

  it('durationError_nonIntegerDuration_returnsInvalidNumber', () => {
    // GIVEN
    component.durationMinutes.set(15.5);

    // WHEN
    const error = component.durationError();

    // THEN
    expect(error).toBe('Ingresá un número válido.');
  });

  it('durationError_durationBelow15_returnsDurationMinMultiple', () => {
    // GIVEN
    component.durationMinutes.set(10);

    // WHEN
    const error = component.durationError();

    // THEN
    expect(error).toBe('La duración debe ser de al menos 15 minutos y múltiplo de 15.');
  });

  it('durationError_durationNotMultipleOf15_returnsDurationMinMultiple', () => {
    // GIVEN
    component.durationMinutes.set(20);

    // WHEN
    const error = component.durationError();

    // THEN
    expect(error).toBe('La duración debe ser de al menos 15 minutos y múltiplo de 15.');
  });

  it('onMinChange_emptyString_clearsMinValueAndKeepsText', () => {
    // GIVEN
    component.minValue.set(25);
    component.minText.set('25');

    // WHEN
    component.onMinChange('   ');

    // THEN
    expect(component.minValue()).toBeNull();
    expect(component.minText()).toBe('   ');
    expect(component.showErrors()).toBe(true);
  });

  it('onMaxChange_emptyString_clearsMaxValueAndKeepsText', () => {
    // GIVEN
    component.maxValue.set(80);
    component.maxText.set('80');

    // WHEN
    component.onMaxChange('   ');

    // THEN
    expect(component.maxValue()).toBeNull();
    expect(component.maxText()).toBe('   ');
    expect(component.showErrors()).toBe(true);
  });

  it('onDurationChange_emptyString_clearsDurationAndKeepsText', () => {
    // GIVEN
    component.durationMinutes.set(30);
    component.durationText.set('30');

    // WHEN
    component.onDurationChange('   ');

    // THEN
    expect(component.durationMinutes()).toBeNull();
    expect(component.durationText()).toBe('   ');
    expect(component.showErrors()).toBe(true);
  });

  it('onIndicatorChange_withUnknownIndicator_doesNotUpdateIndicator', () => {
    // GIVEN
    component.indicator.set('FAILURE_RATE');

    // WHEN
    component.onIndicatorChange('UNKNOWN_INDICATOR_XYZ');

    // THEN
    expect(component.indicator()).toBe('FAILURE_RATE');
  });

  it('showErrors_initiallyFalseOnModalOpen_calloutNotRendered', () => {
    // GIVEN
    fixture.componentRef.setInput('isOpen', true);
    fixture.componentRef.setInput('initialThreshold', null);
    fixture.detectChanges();

    // WHEN / THEN
    expect(component.showErrors()).toBe(false);
    const callout = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');
    expect(callout).toBeNull();
  });

  it('showErrors_afterSubmitAttempt_rendersCalloutForGlobalError', () => {
    // GIVEN
    fixture.componentRef.setInput('isOpen', true);
    fixture.componentRef.setInput('initialThreshold', null);
    fixture.detectChanges();

    // WHEN
    component.onSave();
    fixture.detectChanges();

    // THEN
    expect(component.showErrors()).toBe(true);
    const callout = (fixture.nativeElement as HTMLElement).querySelector('generic-callout');
    expect(callout).toBeTruthy();
    expect(callout?.textContent?.trim()).toContain(
      'Debés especificar al menos un límite (mínimo o máximo).',
    );
  });

  it('indicatorOptions_creationMode_excludesIndicatorsWithoutOperationalTelemetry', () => {
    // GIVEN
    fixture.componentRef.setInput('initialThreshold', null);

    // WHEN
    const options = component.indicatorOptions();
    const values = options.map(o => o.value);

    // THEN
    expect(values).toEqual(['FAILURE_RATE', 'INACTIVITY_DAYS', 'HIGH_RISK_STUDENTS_RATE']);
    expect(values).not.toContain('DROPOUT_RATE');
    expect(values).not.toContain('CSAT_SATISFACTION');
    expect(values).not.toContain('CSAT_DETRACTORS');
  });

  it('indicatorOptions_editMode_includesAllIndicatorsForHistoricalPreservation', () => {
    // GIVEN
    const existing: AlertThreshold = {
      id: 'th-hist',
      indicator: 'DROPOUT_RATE',
      courseId: null,
      minValue: 0,
      maxValue: 15,
      enabled: true,
      createdAt: '2026-10-07T12:00:00Z',
      updatedAt: null,
    };
    fixture.componentRef.setInput('initialThreshold', existing);

    // WHEN
    const options = component.indicatorOptions();
    const values = options.map(o => o.value);

    // THEN
    expect(values).toContain('DROPOUT_RATE');
    expect(values).toContain('CSAT_SATISFACTION');
    expect(values).toContain('CSAT_DETRACTORS');
  });
});

describe('AlertThresholdModalComponent in English', () => {
  it('says the indicators, the units and the form errors in English', async () => {
    await TestBed.configureTestingModule({
      imports: [AlertThresholdModalComponent],
      providers: [
        provideEnglishI18n(),
        {
          provide: AdminCourseCatalogService,
          useValue: { entries: signal([]), ensureLoaded: vi.fn() },
        },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(AlertThresholdModalComponent);
    const component = fixture.componentInstance;
    fixture.componentRef.setInput('existingThresholds', [
      {
        id: 'th-1',
        indicator: 'FAILURE_RATE',
        courseId: null,
        minValue: 0,
        maxValue: 30,
        enabled: true,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      },
    ]);

    expect(component.indicatorOptions().map(option => option.label)).toContain('Failure rate');
    component.indicator.set('INACTIVITY_DAYS');
    expect(component.validationError()).toBe('Set at least one limit (minimum or maximum).');

    component.indicator.set('FAILURE_RATE');
    component.minValue.set(5);
    expect(component.duplicateError()).toBe(
      'A global threshold for the indicator "Failure rate" already exists.',
    );

    component.indicator.set('INACTIVITY_DAYS');
    expect(component.currentUnitText()).toBe('days');
    component.minValue.set(-1);
    expect(component.minError()).toBe('The minimum value cannot be negative.');
  });
});

describe('AlertThresholdModalComponent errors in English', () => {
  it('says every limit error and the duplicate of a course in English', async () => {
    await TestBed.configureTestingModule({
      imports: [AlertThresholdModalComponent],
      providers: [
        provideEnglishI18n(),
        {
          provide: AdminCourseCatalogService,
          useValue: { entries: signal([]), ensureLoaded: vi.fn() },
        },
      ],
    }).compileComponents();
    const fixture = TestBed.createComponent(AlertThresholdModalComponent);
    const component = fixture.componentInstance;

    component.indicator.set('FAILURE_RATE');
    component.minValue.set(Number.NaN);
    expect(component.minError()).toBe('Enter a valid number.');
    component.minValue.set(120);
    expect(component.minError()).toBe('The minimum percentage cannot be over 100%.');
    component.maxValue.set(150);
    expect(component.maxError()).toBe('The maximum percentage cannot be over 100%.');
    component.minValue.set(40);
    component.maxValue.set(20);
    expect(component.minError()).toBe(
      'The minimum value cannot be greater than the maximum value.',
    );

    fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programming IV']]));
    fixture.componentRef.setInput('existingThresholds', [
      {
        id: 'th-1',
        indicator: 'INACTIVITY_DAYS',
        courseId: 'CURS-2W2',
        minValue: null,
        maxValue: 14,
        enabled: true,
        createdAt: '2026-10-07T12:00:00Z',
        updatedAt: null,
      },
    ]);
    component.indicator.set('INACTIVITY_DAYS');
    component.courseId.set('CURS-2W2');
    expect(component.duplicateError()).toBe(
      'A threshold for the indicator "Days of inactivity" already exists in the course "Programming IV".',
    );
  });
});
