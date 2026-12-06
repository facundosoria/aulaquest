import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import {
  ReportConfig,
  ReportMetricInfo,
  ReportTemplate,
} from '../../../../data-access/reports.models';
import { TemplateSaveRequest } from '../../data-access/report-builder.models';
import { REPORT_CONFIG_ERROR_MESSAGES } from '../../data-access/report-config.validation';
import { ReportConfigFormComponent } from './report-config-form.component';

const CATALOG: ReportMetricInfo[] = [
  { metric: 'ACTIVE_STUDENTS', sourceTeam: 'T03', availability: 'AVAILABLE', note: null },
  { metric: 'APPROVAL_RATE', sourceTeam: 'T03', availability: 'AVAILABLE', note: null },
  {
    metric: 'CSAT_SATISFIED_PCT',
    sourceTeam: 'T02',
    availability: 'AWAITING_CONTRACT',
    note: null,
  },
];

const TEMPLATE: ReportTemplate = {
  id: 7,
  name: 'Aprobación semanal',
  courseId: 'CURS-2W2',
  config: {
    courseId: 'CURS-2W2',
    metrics: ['APPROVAL_RATE'],
    groupBy: [],
    riskLevels: [],
    from: '2026-08-01',
    to: '2026-08-31',
  },
  favorite: false,
};

/** Input types that block implicit submission (HTML spec 4.10.21.2). */
const IMPLICIT_SUBMISSION_BLOCKERS: readonly string[] = [
  'text',
  'search',
  'url',
  'tel',
  'email',
  'password',
  'date',
  'month',
  'week',
  'time',
  'datetime-local',
  'number',
];

const RISK_CHOICES: readonly string[] = ['Riesgo alto', 'Riesgo medio', 'Riesgo bajo'];

const VALID_CONFIG: ReportConfig = {
  courseId: 'CURS-2W2',
  metrics: ['APPROVAL_RATE'],
  groupBy: [],
  riskLevels: [],
  from: '2026-09-01',
  to: '2026-09-30',
};

/**
 * Keyboard use of the report builder form (HU16). Every spec drives the
 * rendered DOM, never acts through a component method, and asserts the effect on this
 * component. What the UI kit already guarantees (roving tabindex and arrow keys
 * of GenericTabs, the Escape listener of GenericModal, the native `disabled` of
 * GenericCheckbox) is the mechanism, not the subject under test.
 *
 * Limits of the runner (jsdom, synthetic events): there is no real Tab key, and
 * a synthetic keydown triggers no native activation. So Enter is reproduced as
 * the browser's implicit submission (see `pressEnter`), Space on a checkbox as
 * the `click` it fires, and focus order as the DOM order of the tabbable
 * elements.
 */
describe('ReportConfigFormComponent keyboard', () => {
  let fixture: ComponentFixture<ReportConfigFormComponent>;
  let component: ReportConfigFormComponent;
  let element: HTMLElement;
  let emitted: ReportConfig[];
  let saveRequests: TemplateSaveRequest[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ReportConfigFormComponent],
      providers: [
        provideSpanishI18n(),
        {
          provide: AdminCourseCatalogService,
          useValue: {
            entries: signal([
              {
                id: 'CURS-2W2',
                name: 'Programación IV',
                status: 'ACTIVE',
                startDate: '2026-03-02',
                endDate: '2026-07-10',
              },
            ]),
            ensureLoaded: vi.fn(),
          },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(ReportConfigFormComponent);
    component = fixture.componentInstance;
    element = fixture.nativeElement as HTMLElement;
    fixture.componentRef.setInput('metrics', CATALOG);
    // With no templates the picker is disabled and would drop out of the focus order.
    fixture.componentRef.setInput('templates', [TEMPLATE]);
    emitted = [];
    component.configSubmitted.subscribe(config => emitted.push(config));
    saveRequests = [];
    component.templateSaveRequested.subscribe(request => saveRequests.push(request));
    fixture.detectChanges();
  });

  function query<T extends HTMLElement>(selector: string): T {
    const found = element.querySelector<T>(selector);
    if (!found) {
      throw new Error(`No element "${selector}"`);
    }
    return found;
  }

  /**
   * Visible name of a kit field, read from its `<label>`. GenericSelect wraps the
   * control in the label (the name is its first element); GenericInput points a
   * sibling label at the control with `for`.
   */
  function fieldName(control: HTMLElement): string {
    const label = (control as HTMLInputElement | HTMLSelectElement).labels?.[0];
    return ((label?.firstElementChild ?? label)?.textContent ?? '').trim();
  }

  /**
   * The text, date or select control a label names, a kit field or a native one. The kit generates
   * its ids, so none is stable.
   */
  function field<T extends HTMLInputElement | HTMLSelectElement = HTMLInputElement>(
    name: string,
  ): T {
    const found = Array.from(
      element.querySelectorAll<T>('input:not([type="checkbox"]), select'),
    ).find(control => fieldName(control) === name);
    if (!found) {
      throw new Error(`No field "${name}"`);
    }
    return found;
  }

  function typeInto(name: string, value: string): void {
    const control = field(name);
    control.value = value;
    control.dispatchEvent(new Event('input', { bubbles: true }));
    fixture.detectChanges();
  }

  /** Opens the list of courses and picks one by the name it shows. */
  function pickCourse(name: string): void {
    field('Curso').click();
    fixture.detectChanges();
    Array.from(element.querySelectorAll<HTMLElement>('app-course-picker [role="option"]'))
      .find(option => option.textContent?.trim() === name)!
      .click();
    fixture.detectChanges();
  }

  /** Name of a kit checkbox: the first line of its text, without the description under it. */
  function checkboxName(box: Element | null | undefined): string {
    return (box?.querySelector('.tpi-check-text')?.firstElementChild?.textContent ?? '').trim();
  }

  function checkboxInput(label: string): HTMLInputElement {
    const box = Array.from(element.querySelectorAll<HTMLElement>('generic-checkbox')).find(
      candidate => (candidate.textContent ?? '').includes(label),
    );
    const input = box?.querySelector<HTMLInputElement>('input[type="checkbox"]');
    if (!input) {
      throw new Error(`No checkbox "${label}"`);
    }
    return input;
  }

  /** Space on a focused checkbox: the browser fires `click`, which a disabled control ignores. */
  function pressSpaceOn(input: HTMLInputElement): void {
    input.click();
    fixture.detectChanges();
  }

  function fillValidDefinition(): void {
    pressSpaceOn(checkboxInput('Tasa de aprobación'));
    pickCourse('Programación IV');
    typeInto('Desde', '2026-09-01');
    typeInto('Hasta', '2026-09-30');
  }

  function pressKey(target: EventTarget, key: string): boolean {
    const notCancelled = target.dispatchEvent(
      new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }),
    );
    fixture.detectChanges();
    return notCancelled;
  }

  /**
   * Enter in a text field, as the browser's implicit submission (HTML spec
   * 4.10.21.2): unless a handler cancels the keydown, the form's default button
   * is clicked, and a disabled one blocks the submit. The default button is the
   * first submit button among the form's controls: a `<button>` whose type is
   * `submit` (also when the attribute is missing) or an `<input>` of type
   * `submit`, inside the form or associated through `form="..."`, visible or
   * not. Image buttons are left out: `form.elements` never lists them. A form
   * without a submit button is submitted unless it has more than one field
   * that blocks implicit submission (text, date...). jsdom does not do this on
   * a synthetic keydown, so the helper does.
   */
  function pressEnter(field: HTMLElement): void {
    if (!pressKey(field, 'Enter')) {
      return;
    }
    const form = field.closest('form');
    if (!form) {
      return;
    }
    const controls = Array.from(form.elements);
    const defaultButton = controls.find(
      (control): control is HTMLButtonElement | HTMLInputElement =>
        (control instanceof HTMLButtonElement && control.type === 'submit') ||
        (control instanceof HTMLInputElement && control.type === 'submit'),
    );
    const blockingFields = controls.filter(
      control =>
        control instanceof HTMLInputElement && IMPLICIT_SUBMISSION_BLOCKERS.includes(control.type),
    );
    if (defaultButton) {
      defaultButton.click();
    } else if (blockingFields.length <= 1) {
      form.requestSubmit();
    }
    fixture.detectChanges();
  }

  function saveDialogTrigger(): HTMLButtonElement {
    return query<HTMLButtonElement>('.actions button[type="button"]');
  }

  function openSaveDialog(): void {
    saveDialogTrigger().click();
    fixture.detectChanges();
  }

  function activeTabButton(): HTMLElement {
    return query<HTMLElement>('[role="tab"][aria-selected="true"]');
  }

  function activeTabLabel(): string {
    return (activeTabButton().textContent ?? '').trim();
  }

  function panelChoices(): string[] {
    return Array.from(element.querySelectorAll<HTMLElement>('.tab-panel generic-checkbox')).map(
      checkboxName,
    );
  }

  /** A short name for a tabbable element, so the expected order reads like the screen. */
  function describeControl(control: HTMLElement): string {
    if (control.getAttribute('role') === 'tab') {
      return `tab:${(control.textContent ?? '').trim()}`;
    }
    if (control instanceof HTMLInputElement && control.type === 'checkbox') {
      return `checkbox:${checkboxName(control.closest('generic-checkbox'))}`;
    }
    if (control instanceof HTMLInputElement || control instanceof HTMLSelectElement) {
      return `field:${fieldName(control)}`;
    }
    return `button:${control.getAttribute('aria-label') ?? (control.textContent ?? '').trim()}`;
  }

  function controlsOf(root: HTMLElement): HTMLElement[] {
    return Array.from(
      root.querySelectorAll<HTMLElement>('input, select, textarea, button, [tabindex]'),
    );
  }

  /**
   * The chevron that opens a course list is a mouse shortcut of its combobox, left out of the tab
   * sequence on purpose: from the keyboard the list opens with the arrow keys on the input.
   */
  function isListToggle(control: HTMLElement): boolean {
    return control.matches('app-searchable-select button.chevron-btn');
  }

  /**
   * Tabbable elements in DOM order: the order Tab follows when no tabindex is
   * positive. Leaves out what a browser never focuses: disabled controls,
   * negative tabindex, and anything that is, or sits inside, `[hidden]` or
   * `[inert]`. Hiding through CSS is out of reach, jsdom computes no layout.
   */
  function tabOrder(root: HTMLElement): string[] {
    return controlsOf(root)
      .filter(
        control =>
          !control.matches(':disabled') &&
          control.tabIndex >= 0 &&
          !control.closest('[hidden], [inert]'),
      )
      .map(describeControl);
  }

  describe('enter', () => {
    it('render_form_hasGenerateReportAsItsOnlySubmitButton', () => {
      // GIVEN / WHEN
      const buttons = Array.from(query('form.report-config').querySelectorAll('button')).filter(
        button => button.getAttribute('role') !== 'tab' && !isListToggle(button),
      );

      // THEN: implicit submission needs a submit button, and Enter must not open the save dialog
      expect(buttons.map(button => [button.type, button.textContent?.trim()])).toEqual([
        ['button', 'Guardar como plantilla'],
        ['submit', 'Generar reporte'],
      ]);
    });

    it('enter_inAFieldOfAValidDefinition_submitsItThroughTheDefaultButton', () => {
      // GIVEN
      fillValidDefinition();

      // WHEN
      pressEnter(field('Curso'));

      // THEN
      expect(emitted).toEqual([VALID_CONFIG]);
      expect(element.querySelector('#report-config-errors')).toBeNull();
    });

    it('enter_inAFieldOfAnInvalidDefinition_emitsNothingAndShowsTheErrors', () => {
      // GIVEN: a course but no metric nor period
      pickCourse('Programación IV');
      typeInto('Desde', '');
      typeInto('Hasta', '');

      // WHEN
      pressEnter(field('Curso'));

      // THEN
      const errors = query('#report-config-errors');
      expect(emitted).toEqual([]);
      expect(errors.getAttribute('role')).toBe('alert');
      expect(errors.textContent).toContain(REPORT_CONFIG_ERROR_MESSAGES.NO_METRICS);
      expect(errors.textContent).toContain(REPORT_CONFIG_ERROR_MESSAGES.PERIOD_MISSING);
      expect(field('Curso').value).toBe('Programación IV');
    });

    it('enter_inAFieldWithDefaultPeriodButNoMetrics_showsOnlyNoMetricsError', () => {
      // GIVEN: a course with the default period, but no metric chosen
      pickCourse('Programación IV');

      // WHEN
      pressEnter(field('Curso'));

      // THEN
      const errors = query('#report-config-errors');
      expect(emitted).toEqual([]);
      expect(errors.getAttribute('role')).toBe('alert');
      expect(errors.textContent).toContain(REPORT_CONFIG_ERROR_MESSAGES.NO_METRICS);
      expect(errors.textContent).not.toContain(REPORT_CONFIG_ERROR_MESSAGES.PERIOD_MISSING);
    });

    it('enter_whileAReportIsRunning_emitsNothingBecauseTheDefaultButtonIsDisabled', () => {
      // GIVEN
      fillValidDefinition();
      fixture.componentRef.setInput('running', true);
      fixture.detectChanges();

      // WHEN
      pressEnter(field('Hasta'));

      // THEN
      expect(query<HTMLButtonElement>('form.report-config button[type="submit"]').disabled).toBe(
        true,
      );
      expect(emitted).toEqual([]);
    });

    it('enter_inTheTemplateNameField_submitsTheSaveFormAndSavesTheTemplate', () => {
      // GIVEN: today the save form has no submit button, so Enter saves only because the name is
      // its single text field. Not asserted: a submit button in the form must keep this spec green.
      fillValidDefinition();
      openSaveDialog();
      typeInto('Nombre de la plantilla', 'Mi plantilla');

      // WHEN
      pressEnter(field('Nombre de la plantilla'));

      // THEN
      expect(saveRequests).toEqual([
        { name: 'Mi plantilla', favorite: false, config: VALID_CONFIG },
      ]);
      expect(element.querySelector('generic-modal')).toBeNull();
      expect(emitted).toEqual([]);
    });
  });

  describe('tabs', () => {
    it('arrowKeys_onTheTabStrip_showThePanelOfTheNewTab', () => {
      // GIVEN: the metrics panel
      expect(panelChoices()).toEqual([
        'Alumnos activos',
        'Tasa de aprobación',
        'CSAT: % satisfechos',
      ]);

      // WHEN
      pressKey(activeTabButton(), 'ArrowRight');

      // THEN
      expect(activeTabLabel()).toBe('Agrupar por · ninguna');
      expect(panelChoices()).toEqual(['Semana', 'Desafío', 'Nivel de riesgo', 'Curso']);
      expect(query('[role="tabpanel"]').getAttribute('aria-label')).toBe('Agrupar por · ninguna');

      // WHEN
      pressKey(activeTabButton(), 'ArrowRight');

      // THEN
      expect(activeTabLabel()).toBe('Riesgo · todos');
      expect(panelChoices()).toEqual(RISK_CHOICES);
      expect(query('[role="tabpanel"]').getAttribute('aria-label')).toBe('Riesgo · todos');

      // WHEN
      pressKey(activeTabButton(), 'ArrowLeft');

      // THEN
      expect(activeTabLabel()).toBe('Agrupar por · ninguna');
      expect(panelChoices()).toEqual(['Semana', 'Desafío', 'Nivel de riesgo', 'Curso']);
    });

    it('arrowKeys_afterChoosingInAPanel_keepTheChoicesOfTheOtherPanels', () => {
      // GIVEN
      pressSpaceOn(checkboxInput('Tasa de aprobación'));
      pressKey(activeTabButton(), 'ArrowRight');
      pressSpaceOn(checkboxInput('Semana'));

      // WHEN
      pressKey(activeTabButton(), 'ArrowLeft');

      // THEN
      expect(activeTabLabel()).toBe('Métricas · 1');
      expect(checkboxInput('Tasa de aprobación').checked).toBe(true);
      expect(checkboxInput('Alumnos activos').checked).toBe(false);

      // WHEN
      pressKey(activeTabButton(), 'ArrowRight');

      // THEN
      expect(activeTabLabel()).toBe('Agrupar por · 1');
      expect(checkboxInput('Semana').checked).toBe(true);
      expect(checkboxInput('Desafío').checked).toBe(false);
    });
  });

  describe('unavailable metric', () => {
    it('space_onAnUnavailableMetric_reachesADisabledControlAndSelectsNothing', () => {
      // GIVEN
      const unavailable = checkboxInput('CSAT: % satisfechos');

      // WHEN: the activation Space fires on a disabled control
      pressSpaceOn(unavailable);

      // THEN
      expect(unavailable.disabled).toBe(true);
      expect(unavailable.checked).toBe(false);
      expect(activeTabLabel()).toBe('Métricas · 0');
    });

    it('space_onAnAvailableMetric_selectsIt', () => {
      // GIVEN: the control case, the same activation does select an available metric
      const available = checkboxInput('Tasa de aprobación');

      // WHEN
      pressSpaceOn(available);

      // THEN
      expect(available.disabled).toBe(false);
      expect(available.checked).toBe(true);
      expect(activeTabLabel()).toBe('Métricas · 1');
    });
  });

  describe('save dialog', () => {
    it('escape_inTheSaveDialog_closesItWithoutSavingAndKeepsTheForm', () => {
      // GIVEN: an open dialog with a name already typed
      fillValidDefinition();
      openSaveDialog();
      typeInto('Nombre de la plantilla', 'Mi plantilla');
      expect(query('[role="dialog"]')).toBeTruthy();

      // WHEN
      pressKey(field('Nombre de la plantilla'), 'Escape');

      // THEN
      expect(element.querySelector('generic-modal')).toBeNull();
      expect(saveRequests).toEqual([]);
      expect(emitted).toEqual([]);
      expect(field('Curso').value).toBe('Programación IV');
      expect(field('Desde').value).toBe('2026-09-01');
      expect(field('Hasta').value).toBe('2026-09-30');
      expect(checkboxInput('Tasa de aprobación').checked).toBe(true);
      expect(element.querySelector('#report-config-errors')).toBeNull();
    });

    it('escape_thenReopen_startsWithAnEmptyName', () => {
      // GIVEN: a dialog dismissed with a name typed
      fillValidDefinition();
      openSaveDialog();
      typeInto('Nombre de la plantilla', 'Mi plantilla');
      pressKey(field('Nombre de la plantilla'), 'Escape');

      // WHEN
      openSaveDialog();

      // THEN
      expect(field('Nombre de la plantilla').value).toBe('');
      expect(saveRequests).toEqual([]);
    });
  });

  /**
   * Dialog focus comes from `GenericModal` (@2026-p4-fe/ui 0.7.1, 2026-PIV-TPI-UI-KIT#56): it moves
   * focus into the dialog when it opens, keeps Tab inside it and gives focus back to whatever had it
   * before, here the "Guardar como plantilla" button. Focus lands on the dialog itself, so a screen
   * reader announces its name first; marking the name field `autofocus` would land it there instead.
   */
  describe('dialog focus', () => {
    it('should move the focus into the save dialog when it opens', async () => {
      // GIVEN: focus on the trigger, as when a keyboard user reaches it with Tab
      fillValidDefinition();
      saveDialogTrigger().focus();

      // WHEN
      openSaveDialog();
      await fixture.whenStable();

      // THEN
      expect(query('[role="dialog"]').contains(document.activeElement)).toBe(true);
    });

    it('should give the focus back to "Guardar como plantilla" when the dialog closes', async () => {
      // GIVEN: an open dialog that took the focus away from the trigger
      fillValidDefinition();
      saveDialogTrigger().focus();
      openSaveDialog();
      await fixture.whenStable();
      expect(document.activeElement).not.toBe(saveDialogTrigger());

      // WHEN
      pressKey(document.activeElement ?? element, 'Escape');
      fixture.detectChanges();
      await fixture.whenStable();

      // THEN
      expect(element.querySelector('generic-modal [role="dialog"]')).toBeNull();
      expect(document.activeElement).toBe(saveDialogTrigger());
    });
  });

  describe('focus order', () => {
    it('focusOrder_form_isTheDomOrderOfItsTabbableControlsWithoutSkippingFields', () => {
      // GIVEN / WHEN
      const form = query('form.report-config');

      // THEN: scope row, the active tab, its choices (the unavailable one is disabled), actions
      expect(tabOrder(form)).toEqual([
        'field:Plantilla guardada',
        'field:Curso',
        'field:Desde',
        'field:Hasta',
        'tab:Métricas · 0',
        'checkbox:Alumnos activos',
        'checkbox:Tasa de aprobación',
        'button:Guardar como plantilla',
        'button:Generar reporte',
      ]);
    });

    it('focusOrder_form_hasNoPositiveTabindexAndRemovesNoFieldFromTheTabSequence', () => {
      // GIVEN / WHEN: the tabs are left out, their tabindex belongs to the kit (roving tabindex)
      const controls = controlsOf(query('form.report-config'));
      const ours = controls.filter(
        control => control.getAttribute('role') !== 'tab' && !isListToggle(control),
      );

      // THEN
      expect(controls.filter(control => control.tabIndex > 0)).toEqual([]);
      expect(ours.filter(control => control.tabIndex < 0)).toEqual([]);
    });

    it('focusOrder_everyTabPanel_keepsItsChoicesBetweenTheTabAndTheActions', () => {
      // GIVEN
      const form = query('form.report-config');

      // WHEN
      pressKey(activeTabButton(), 'ArrowRight');
      const groupByOrder = tabOrder(form);
      pressKey(activeTabButton(), 'ArrowRight');
      const riskOrder = tabOrder(form);

      // THEN
      expect(groupByOrder.slice(4)).toEqual([
        'tab:Agrupar por · ninguna',
        'checkbox:Semana',
        'checkbox:Desafío',
        'checkbox:Nivel de riesgo',
        'checkbox:Curso',
        'button:Guardar como plantilla',
        'button:Generar reporte',
      ]);
      expect(riskOrder.slice(4)).toEqual([
        'tab:Riesgo · todos',
        ...RISK_CHOICES.map(choice => `checkbox:${choice}`),
        'button:Guardar como plantilla',
        'button:Generar reporte',
      ]);
    });

    it('focusOrder_saveDialog_isTheDomOrderOfItsControlsWithoutPositiveTabindex', () => {
      // GIVEN
      fillValidDefinition();
      openSaveDialog();

      // WHEN
      const dialog = query('[role="dialog"]');

      // THEN
      expect(tabOrder(dialog)).toEqual([
        'button:Cerrar',
        'field:Nombre de la plantilla',
        'checkbox:Marcar como favorita',
        'button:Cancelar',
        'button:Guardar plantilla',
      ]);
      expect(controlsOf(dialog).filter(control => control.tabIndex !== 0)).toEqual([]);
    });
  });
});
