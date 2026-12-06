import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { vi } from 'vitest';

import { I18nPort } from '../../../../../../core/i18n';
import { provideSwitchableI18n } from '../../../../../../core/i18n/i18n-testing';
import { periodDays } from '../../../../utils/date-range.util';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import {
  MetricAvailability,
  ReportConfig,
  ReportMetric,
  ReportMetricInfo,
} from '../../../../data-access/reports.models';
import {
  TEMPLATE_NAME_REQUIRED_MESSAGE,
  TemplateSaveRequest,
} from '../../data-access/report-builder.models';
import { REPORT_CONFIG_ERROR_MESSAGES } from '../../data-access/report-config.validation';
import {
  COURSE_REQUIRED_MESSAGE,
  FUTURE_DATE_MESSAGE,
  ReportConfigFormComponent,
  UNKNOWN_AVAILABILITY_REASON,
  metricUnavailableReason,
} from './report-config-form.component';

const CATALOG: ReportMetricInfo[] = [
  { metric: 'ACTIVE_STUDENTS', sourceTeam: 'T03', availability: 'AVAILABLE', note: null },
  { metric: 'APPROVAL_RATE', sourceTeam: 'T03', availability: 'AVAILABLE', note: null },
  { metric: 'RISK_DISTRIBUTION', sourceTeam: 'T12', availability: 'AVAILABLE', note: null },
];

describe('ReportConfigFormComponent', () => {
  let fixture: ComponentFixture<ReportConfigFormComponent>;
  let component: ReportConfigFormComponent;
  let emitted: ReportConfig[];
  let saveRequests: TemplateSaveRequest[];

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ReportConfigFormComponent],
      providers: [
        provideSwitchableI18n(),
        {
          provide: AdminCourseCatalogService,
          useValue: { entries: signal([]), ensureLoaded: vi.fn() },
        },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(ReportConfigFormComponent);
    const i18n = TestBed.inject(I18nPort);
    vi.spyOn(i18n, 'has').mockImplementation(key => i18n.t(key) !== key);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('metrics', CATALOG);
    emitted = [];
    component.configSubmitted.subscribe(config => emitted.push(config));
    saveRequests = [];
    component.templateSaveRequested.subscribe(request => saveRequests.push(request));
    fixture.detectChanges();
  });

  function fillValidDefinition(): void {
    component.toggleMetric('APPROVAL_RATE', true);
    component.from.set('2026-09-01');
    component.to.set('2026-09-30');
  }

  function renderedText(): string {
    fixture.detectChanges();
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('tabs_activeTab_controlsAndLabelsTheRenderedPanel', () => {
    // GIVEN
    const host = fixture.nativeElement as HTMLElement;

    for (const id of ['metrics', 'groupBy', 'risk']) {
      // WHEN
      component.selectTab({ id });
      fixture.detectChanges();

      // THEN
      const tab = host.querySelector<HTMLElement>('[role="tab"][aria-selected="true"]');
      const panel = host.querySelector<HTMLElement>('[role="tabpanel"]');
      expect(tab).not.toBeNull();
      expect(panel).not.toBeNull();
      expect(tab?.getAttribute('aria-controls')).toBe(panel?.id);
      expect(panel?.getAttribute('aria-labelledby')).toBe(tab?.id);
    }
  });

  it('reportLimits_loadedAfterRendering_updatesOnlyTheUntouchedDefault', () => {
    // GIVEN
    fixture.componentRef.setInput('reportLimits', { minDays: 2, defaultDays: 10, maxDays: 20 });
    fixture.detectChanges();

    // WHEN / THEN
    expect(periodDays(component.from(), component.to())).toBe(10);
    component.from.set('2026-09-01');
    fixture.componentRef.setInput('reportLimits', { minDays: 3, defaultDays: 15, maxDays: 25 });
    fixture.detectChanges();
    expect(component.from()).toBe('2026-09-01');
  });

  it('reportLimits_withATemplate_preservesItsDates', () => {
    // GIVEN
    const preset: ReportConfig = {
      courseId: null,
      metrics: ['APPROVAL_RATE'],
      groupBy: [],
      riskLevels: [],
      from: '2026-09-01',
      to: '2026-09-30',
    };
    fixture.componentRef.setInput('preset', preset);
    fixture.detectChanges();

    // WHEN
    fixture.componentRef.setInput('reportLimits', { minDays: 2, defaultDays: 5, maxDays: 10 });
    fixture.detectChanges();

    // THEN
    expect(component.from()).toBe(preset.from);
    expect(component.to()).toBe(preset.to);
  });

  it('reportLimits_customMaximum_usesItForValidationAndTheError', () => {
    // GIVEN
    fillValidDefinition();
    fixture.componentRef.setInput('reportLimits', { minDays: 2, defaultDays: 5, maxDays: 10 });

    // WHEN
    component.submit();

    // THEN
    expect(emitted).toEqual([]);
    expect(component.periodLengthError()).toContain('10');
    component.to.set('2026-09-10');
    component.submit();
    expect(emitted.length).toBe(1);
  });

  it('language_changedInPlace_translatesChoicesTabsSummaryAndFieldErrors', async () => {
    // GIVEN
    fillValidDefinition();
    component.toggleDimension('WEEK', true);
    component.toggleRiskLevel('RED', true);
    component.from.set('2999-01-01');

    // WHEN
    await TestBed.inject(I18nPort).setLang('en');
    fixture.detectChanges();

    // THEN
    expect(component.metricChoices()[1].label).toBe('Pass rate');
    expect(component.dimensionChoices()[0].label).toBe('Week');
    expect(component.riskLevelChoices()[0].label).toBe('High risk');
    expect(component.tabs().map(tab => tab.label)).toEqual([
      'Metrics · 1',
      'Group by · 1',
      'Risk · 1',
    ]);
    expect(component.summary()).toContain('1 metric · by week · high risk');
    expect(component.fromError()).toBe('You cannot choose a future date.');
  });

  it('render_tabs_showOnlyTheActiveSectionChoices', () => {
    // GIVEN
    const count = (): number => {
      fixture.detectChanges();
      return (fixture.nativeElement as HTMLElement).querySelectorAll(
        '.choice-grid generic-checkbox',
      ).length;
    };

    // WHEN / THEN: one per catalog metric, then 4 dimensions, then 3 risk levels, never all at once
    expect(count()).toBe(CATALOG.length);
    expect(renderedText()).toContain('Tasa de aprobación');
    component.selectTab({ id: 'groupBy' });
    expect(count()).toBe(4);
    expect(renderedText()).not.toContain('Docente');
    component.selectTab({ id: 'risk' });
    expect(count()).toBe(3);
  });

  it('selectTab_unknownId_keepsTheActiveTab', () => {
    // GIVEN / WHEN
    component.selectTab({ id: 'teacher' });

    // THEN
    expect(component.activeTab()).toBe('metrics');
  });

  it('tabs_choices_showHowMuchIsSelectedInEachSection', () => {
    // GIVEN
    component.toggleMetric('APPROVAL_RATE', true);
    component.toggleDimension('WEEK', true);

    // WHEN
    const labels = component.tabs().map(tab => tab.label);

    // THEN
    expect(labels).toEqual(['Métricas · 1', 'Agrupar por · 1', 'Riesgo · todos']);
  });

  it('summary_nothingChosen_describesTheDefaults', () => {
    // GIVEN / WHEN / THEN
    expect(component.summary()).toBe(
      '0 métricas · sin agrupar · todos los niveles de riesgo · toda la plataforma',
    );
  });

  describe('course field', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

    it('render_course_isPickedFromTheListOfCourses_notTypedAsAnIdentifier', () => {
      expect(root().querySelector('.scope app-course-picker')).not.toBeNull();
      expect(root().textContent).not.toContain('Identificador del curso');
    });

    it('render_courseOptional_offersTheWholePlatformAndShowsItByDefault', () => {
      const input = root().querySelector<HTMLInputElement>('.scope app-course-picker input');

      expect(input?.value).toBe('Todos los cursos');
    });

    it('render_courseRequired_doesNotOfferTheWholePlatformAndSaysItIsRequired', () => {
      fixture.componentRef.setInput('requiresCourse', true);
      fixture.detectChanges();

      const input = root().querySelector<HTMLInputElement>('.scope app-course-picker input');
      expect(input?.value).toBe('');
      expect(input?.getAttribute('aria-required')).toBe('true');
    });

    it('render_courseRequired_explainsWhyAllTheCoursesAreNotOffered', () => {
      fixture.componentRef.setInput('requiresCourse', true);
      fixture.detectChanges();

      const picker = root().querySelector('.scope app-course-picker');
      expect(picker?.textContent).toContain('se generan de a un curso');
      expect(picker?.textContent).toContain('solo para administradores');
    });

    it('render_courseOptional_doesNotExplainTheOneCourseRule', () => {
      const picker = root().querySelector('.scope app-course-picker');

      expect(picker?.textContent).not.toContain('de a un curso');
    });

    it('summary_namesTheCourse_neverShowsItsIdentifier', () => {
      component.courseId.set('CURS-2W2');
      fixture.componentRef.setInput('courseNames', new Map([['CURS-2W2', 'Programación IV']]));

      expect(component.summary()).toContain('Programación IV');
      expect(component.summary()).not.toContain('CURS-2W2');
    });

    it('summary_courseWithoutAName_saysSoInsteadOfShowingTheIdentifier', () => {
      component.courseId.set('CURS-2W2');

      expect(component.summary()).toContain('curso sin nombre');
      expect(component.summary()).not.toContain('CURS-2W2');
    });
  });

  it('submit_withoutMetricsFromAnotherTab_jumpsToTheMetricsTab', () => {
    // GIVEN
    component.selectTab({ id: 'risk' });

    // WHEN
    component.submit();

    // THEN
    expect(component.activeTab()).toBe('metrics');
    expect(emitted).toEqual([]);
  });

  it('canSaveTemplatesFalse_hidesTheSaveAsTemplateButton', () => {
    // GIVEN
    const label = 'Guardar como plantilla';
    const buttons = (): string[] =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('button')).map(
        button => button.textContent?.trim() ?? '',
      );
    const before = buttons().filter(text => text === label).length;

    // WHEN
    fixture.componentRef.setInput('canSaveTemplates', false);
    fixture.detectChanges();

    // THEN
    expect(before).toBe(1);
    expect(buttons().filter(text => text === label)).toEqual([]);
  });

  it('openSaveDialog_invalidDefinition_keepsItClosed', () => {
    // GIVEN: nothing chosen yet

    // WHEN
    component.openSaveDialog();

    // THEN
    expect(component.saveDialogOpen()).toBe(false);
    expect(component.visibleErrors().length).toBeGreaterThan(0);
  });

  it('saveAsTemplate_valid_closesTheDialog', () => {
    // GIVEN
    fillValidDefinition();
    component.openSaveDialog();
    component.templateName.set('Mi plantilla');

    // WHEN
    component.saveAsTemplate();

    // THEN
    expect(saveRequests.length).toBe(1);
    expect(component.saveDialogOpen()).toBe(false);
  });

  it('render_beforeTheFirstAttempt_showsNoErrors', () => {
    // GIVEN / WHEN: nothing selected yet

    // THEN
    expect(component.visibleErrors()).toEqual([]);
    expect((fixture.nativeElement as HTMLElement).querySelector('[role="alert"]')).toBeNull();
  });

  it('period_withoutPreset_defaultsToTheLast30Days', () => {
    // GIVEN / WHEN: freshly rendered form without a template preset (or with blank preset dates)
    const fixedNow = new Date(2026, 9, 15, 12, 0, 0);
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(fixedNow);
    try {
      const fixedFixture = TestBed.createComponent(ReportConfigFormComponent);
      fixedFixture.componentRef.setInput('metrics', CATALOG);
      fixedFixture.detectChanges();
      const fixedComponent = fixedFixture.componentInstance;

      // THEN: the range covers [today - 29 days, today], 30 days with both ends included
      expect(fixedComponent.from()).toBe('2026-09-16');
      expect(fixedComponent.to()).toBe('2026-10-15');

      // AND WHEN: a preset carries empty date strings
      fixedFixture.componentRef.setInput('preset', { ...PRESET, from: '', to: '' });
      expect(fixedComponent.from()).toBe('2026-09-16');
      expect(fixedComponent.to()).toBe('2026-10-15');
    } finally {
      vi.useRealTimers();
    }
  });

  it('submit_withoutMetrics_showsNoMetricsErrorWithDefaultPeriod', () => {
    // GIVEN / WHEN: the period already defaults to the last 30 days, only metrics are missing
    component.submit();

    // THEN
    expect(emitted).toEqual([]);
    expect(component.visibleErrors()).toEqual([REPORT_CONFIG_ERROR_MESSAGES.NO_METRICS]);
    expect(renderedText()).toContain(REPORT_CONFIG_ERROR_MESSAGES.NO_METRICS);
  });

  it('submit_emptyDefinition_showsEveryErrorAndEmitsNothing', () => {
    // GIVEN: the user also clears the default period
    component.from.set('');
    component.to.set('');

    // WHEN
    component.submit();

    // THEN
    expect(emitted).toEqual([]);
    expect(component.visibleErrors()).toEqual([
      REPORT_CONFIG_ERROR_MESSAGES.NO_METRICS,
      REPORT_CONFIG_ERROR_MESSAGES.PERIOD_MISSING,
    ]);
    expect(renderedText()).toContain(REPORT_CONFIG_ERROR_MESSAGES.NO_METRICS);
  });

  it('submit_validDefinitionWithoutCourse_emitsThePlatformScope', () => {
    // GIVEN: an ADMIN may leave the course empty
    fillValidDefinition();
    component.toggleDimension('WEEK', true);
    component.toggleRiskLevel('RED', true);

    // WHEN
    component.submit();

    // THEN
    expect(emitted).toEqual([
      {
        courseId: null,
        metrics: ['APPROVAL_RATE'],
        groupBy: ['WEEK'],
        riskLevels: ['RED'],
        from: '2026-09-01',
        to: '2026-09-30',
      },
    ]);
  });

  it('submit_courseWithSpaces_emitsItTrimmed', () => {
    // GIVEN
    fillValidDefinition();
    component.courseId.set('  CURS-2W2  ');

    // WHEN
    component.submit();

    // THEN
    expect(emitted[0].courseId).toBe('CURS-2W2');
  });

  it('submit_courseRequiredAndEmpty_asksForTheCourse', () => {
    // GIVEN: a non-ADMIN never reads the whole platform
    fixture.componentRef.setInput('requiresCourse', true);
    fillValidDefinition();

    // WHEN
    component.submit();

    // THEN
    expect(emitted).toEqual([]);
    expect(component.visibleErrors()).toEqual([COURSE_REQUIRED_MESSAGE]);
  });

  it('submit_courseRequiredAndPresent_emits', () => {
    // GIVEN
    fixture.componentRef.setInput('requiresCourse', true);
    fillValidDefinition();
    component.courseId.set('CURS-2W2');

    // WHEN
    component.submit();

    // THEN
    expect(emitted.length).toBe(1);
  });

  it('submit_whileRunning_emitsNothing', () => {
    // GIVEN
    fixture.componentRef.setInput('running', true);
    fillValidDefinition();

    // WHEN
    component.submit();

    // THEN
    expect(emitted).toEqual([]);
  });

  it('toggleMetric_checkedTwice_keepsASingleEntry', () => {
    // GIVEN / WHEN
    component.toggleMetric('APPROVAL_RATE', true);
    component.toggleMetric('APPROVAL_RATE', true);

    // THEN
    expect(component.selectedMetrics()).toEqual(['APPROVAL_RATE']);
  });

  it('toggleMetric_unchecked_removesIt', () => {
    // GIVEN
    component.toggleMetric('APPROVAL_RATE', true);

    // WHEN
    component.toggleMetric('APPROVAL_RATE', false);

    // THEN
    expect(component.selectedMetrics()).toEqual([]);
  });

  const PRESET: ReportConfig = {
    courseId: 'CURS-2W2',
    metrics: ['ACTIVE_STUDENTS'],
    groupBy: ['COURSE'],
    riskLevels: ['YELLOW'],
    from: '2026-08-01',
    to: '2026-08-31',
  };

  it('preset_template_refillsEveryField', () => {
    // GIVEN / WHEN
    fixture.componentRef.setInput('preset', PRESET);

    // THEN
    expect(component.config()).toEqual(PRESET);
  });

  it('preset_newTemplateAfterEdits_replacesTheEditsAndHidesOldErrors', () => {
    // GIVEN: the user failed a run and edited the course
    component.submit();
    component.courseId.set('EDITED');

    // WHEN
    fixture.componentRef.setInput('preset', { ...PRESET });

    // THEN
    expect(component.courseId()).toBe('CURS-2W2');
    expect(component.visibleErrors()).toEqual([]);
  });

  it('preset_editingAField_doesNotChangeTheTemplate', () => {
    // GIVEN
    fixture.componentRef.setInput('preset', PRESET);

    // WHEN
    component.toggleMetric('APPROVAL_RATE', true);

    // THEN: the form copies the lists instead of mutating the template
    expect(PRESET.metrics).toEqual(['ACTIVE_STUDENTS']);
  });

  it('preset_thenEdit_submitEmitsTheEditedConfig', () => {
    // GIVEN: a template loaded into the form
    fixture.componentRef.setInput('preset', PRESET);

    // WHEN: the user edits it before running
    component.toggleMetric('APPROVAL_RATE', true);
    component.toggleDimension('WEEK', true);
    component.toggleRiskLevel('YELLOW', false);
    component.to.set('2026-08-15');
    component.submit();

    // THEN: the run carries the edits, not the template as it was saved
    expect(emitted).toEqual([
      {
        courseId: 'CURS-2W2',
        metrics: ['ACTIVE_STUDENTS', 'APPROVAL_RATE'],
        groupBy: ['COURSE', 'WEEK'],
        riskLevels: [],
        from: '2026-08-01',
        to: '2026-08-15',
      },
    ]);
  });

  it('submit_riskDistributionWithoutRiskLevel_showsTheErrorAndEmitsNothing', () => {
    // GIVEN
    fillValidDefinition();
    component.toggleMetric('RISK_DISTRIBUTION', true);

    // WHEN
    component.submit();
    fixture.detectChanges();

    // THEN: the message is announced, the form shows the group it is about and ties them
    expect(component.activeTab()).toBe('groupBy');
    const element = fixture.nativeElement as HTMLElement;
    expect(emitted).toEqual([]);
    expect(component.visibleErrors()).toEqual([REPORT_CONFIG_ERROR_MESSAGES.RISK_LEVEL_REQUIRED]);
    expect(element.querySelector('#report-config-errors')?.getAttribute('role')).toBe('alert');
    expect(element.querySelector('#report-config-errors')?.textContent).toContain(
      REPORT_CONFIG_ERROR_MESSAGES.RISK_LEVEL_REQUIRED,
    );
    expect(element.querySelector('#report-group-by')?.getAttribute('aria-describedby')).toBe(
      'report-config-errors',
    );
  });

  it('submit_riskDistributionGroupedByRiskLevel_emits', () => {
    // GIVEN
    fillValidDefinition();
    component.toggleMetric('RISK_DISTRIBUTION', true);
    component.toggleDimension('RISK_LEVEL', true);
    component.selectTab({ id: 'groupBy' });

    // WHEN
    component.submit();
    fixture.detectChanges();

    // THEN
    expect(emitted.length).toBe(1);
    expect(
      (fixture.nativeElement as HTMLElement)
        .querySelector('#report-group-by')
        ?.hasAttribute('aria-describedby'),
    ).toBe(false);
  });

  it('submit_periodOf181Days_showsPeriodTooLongAndEmitsNothing', () => {
    // GIVEN
    fillValidDefinition();
    component.from.set('2026-01-01');
    component.to.set('2026-06-30');

    // WHEN
    component.submit();
    fixture.detectChanges();

    // THEN
    const to = (fixture.nativeElement as HTMLElement).querySelectorAll('input[type="date"]')[1];
    expect(emitted).toEqual([]);
    expect(renderedText()).toContain(REPORT_CONFIG_ERROR_MESSAGES.PERIOD_TOO_LONG);
    expect(to?.getAttribute('aria-invalid')).toBe('true');
  });

  it('submit_periodOf180Days_emits', () => {
    // GIVEN
    fillValidDefinition();
    component.from.set('2026-01-01');
    component.to.set('2026-06-29');

    // WHEN
    component.submit();
    fixture.detectChanges();

    // THEN
    const to = (fixture.nativeElement as HTMLElement).querySelectorAll('input[type="date"]')[1];
    expect(emitted.length).toBe(1);
    expect(to?.hasAttribute('aria-invalid')).toBe(false);
  });

  it('submit_periodOf6Days_showsPeriodTooShortAndEmitsNothing', () => {
    // GIVEN: 25 to 30 Sep 2026 is 6 days, one under the minimum
    fillValidDefinition();
    component.from.set('2026-09-25');
    component.to.set('2026-09-30');

    // WHEN
    component.submit();
    fixture.detectChanges();

    // THEN
    const to = (fixture.nativeElement as HTMLElement).querySelectorAll('input[type="date"]')[1];
    expect(emitted).toEqual([]);
    expect(renderedText()).toContain(REPORT_CONFIG_ERROR_MESSAGES.PERIOD_TOO_SHORT);
    expect(to?.getAttribute('aria-invalid')).toBe('true');
  });

  it('submit_periodOf7Days_emits', () => {
    // GIVEN: 24 to 30 Sep 2026 is 7 days, the shortest period the backend accepts
    fillValidDefinition();
    component.from.set('2026-09-24');
    component.to.set('2026-09-30');

    // WHEN
    component.submit();
    fixture.detectChanges();

    // THEN
    const to = (fixture.nativeElement as HTMLElement).querySelectorAll('input[type="date"]')[1];
    expect(emitted.length).toBe(1);
    expect(to?.hasAttribute('aria-invalid')).toBe(false);
  });

  it('saveAsTemplate_withoutName_asksForItAndEmitsNothing', () => {
    // GIVEN
    fillValidDefinition();

    // WHEN
    component.saveAsTemplate();

    // THEN
    expect(saveRequests).toEqual([]);
    expect(component.templateNameError()).toBe(TEMPLATE_NAME_REQUIRED_MESSAGE);
  });

  it('saveAsTemplate_invalidDefinition_emitsNothing', () => {
    // GIVEN: a name but no metrics nor period
    component.templateName.set('Mi plantilla');

    // WHEN
    component.saveAsTemplate();

    // THEN
    expect(saveRequests).toEqual([]);
    expect(component.visibleErrors().length).toBeGreaterThan(0);
  });

  it('saveAsTemplate_validDefinitionAndName_emitsAndClearsTheName', () => {
    // GIVEN
    fillValidDefinition();
    component.templateName.set('  Aprobación semanal  ');
    component.templateFavorite.set(true);

    // WHEN
    component.saveAsTemplate();

    // THEN
    expect(saveRequests).toEqual([
      { name: 'Aprobación semanal', favorite: true, config: component.config() },
    ]);
    expect(component.templateName()).toBe('');
    expect(component.templateFavorite()).toBe(false);
    expect(component.templateNameError()).toBe('');
  });

  it('saveAsTemplate_whileSaving_emitsNothing', () => {
    // GIVEN
    fixture.componentRef.setInput('saving', true);
    fillValidDefinition();
    component.templateName.set('Mi plantilla');

    // WHEN
    component.saveAsTemplate();

    // THEN
    expect(saveRequests).toEqual([]);
  });

  it('render_scopeFields_haveAnAssociatedLabel', () => {
    // GIVEN / WHEN
    const controls = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement | HTMLSelectElement>(
        '.scope input, .scope select',
      ),
    );

    // THEN: WCAG 1.3.1 / 4.1.2, every field is named by its label
    expect(
      // The kit select wraps its control in the label (the visible name is its first element);
      // the kit input points to a sibling label with `for`.
      controls.map(control =>
        [...(control.labels ?? [])].map(label =>
          (label.firstElementChild ?? label).textContent?.trim(),
        ),
      ),
    ).toEqual([['Plantilla guardada'], ['Curso'], ['Desde'], ['Hasta']]);
  });

  it('typing_inTheDateField_updatesThePeriod', () => {
    // GIVEN
    const element = fixture.nativeElement as HTMLElement;
    const from = element.querySelector<HTMLInputElement>('input[type="date"]');

    // WHEN
    if (from) {
      from.value = '2026-09-01';
      from.dispatchEvent(new Event('input'));
    }

    // THEN
    expect(component.from()).toBe('2026-09-01');
  });

  /** The kit field of a period date (0 = start, 1 = end), with the error it shows. */
  function dateField(index: 0 | 1): { input: HTMLInputElement; error: HTMLElement | null } {
    const host = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>(
      '.scope generic-input',
    )[index];
    return {
      input: host.querySelector<HTMLInputElement>('input[type="date"]')!,
      error: host.querySelector<HTMLElement>('.tpi-err'),
    };
  }

  function typeDate(index: 0 | 1, value: string): void {
    const { input } = dateField(index);
    input.value = value;
    input.dispatchEvent(new Event('input'));
  }

  it('typing_aFutureDate_showsTheFieldErrorAndMarksItInvalid', () => {
    // GIVEN a valid definition and a future day typed into the start field
    fillValidDefinition();

    // WHEN
    typeDate(0, '2999-01-01');
    fixture.detectChanges();

    // THEN
    expect(component.fromError()).toBe(FUTURE_DATE_MESSAGE);
    expect(dateField(0).input.getAttribute('aria-invalid')).toBe('true');
    expect(renderedText()).toContain(FUTURE_DATE_MESSAGE);
  });

  it('dateFields_areKitInputs_soTheyAlignWithTheKitControls', () => {
    // GIVEN the form, with the kit's template picker and course input next to the two date fields
    // WHEN the period fields are read
    const fields = [dateField(0), dateField(1)];

    // THEN each one is a kit field (label above a control), named by its own label
    for (const { input } of fields) {
      expect(input.classList.contains('tpi-control')).toBe(true);
      expect(input.labels?.length).toBe(1);
      expect(input.labels![0].parentElement!.classList.contains('tpi-field')).toBe(true);
    }
  });

  it('dateFieldError_wearsTheKitErrorClassAndDescribesTheInput', () => {
    // GIVEN a valid definition and a future day typed into the start field
    fillValidDefinition();
    typeDate(0, '2999-01-01');

    // WHEN the form renders the error
    fixture.detectChanges();

    // THEN the message uses the kit's error style and is the description of the input
    const { input, error } = dateField(0);
    expect(error).not.toBeNull();
    expect(error!.classList.contains('tpi-err')).toBe(true);
    expect(error!.id).not.toBe('');
    expect(input.getAttribute('aria-describedby')).toContain(error!.id);
  });

  it('dateToError_whenTheEndIsBeforeTheStart_wearsTheKitErrorClassAndDescribesTheInput', () => {
    // GIVEN a start day and an end day typed before it
    typeDate(0, '2026-09-10');
    typeDate(1, '2026-09-01');

    // WHEN the form renders the error
    fixture.detectChanges();

    // THEN the message of the end field uses the kit's error style and describes that input
    const { input, error } = dateField(1);
    expect(error).not.toBeNull();
    expect(error!.textContent).toContain(REPORT_CONFIG_ERROR_MESSAGES.PERIOD_REVERSED);
    expect(input.getAttribute('aria-describedby')).toContain(error!.id);
  });

  it('dateToError_whenThePeriodIsTooLong_wearsTheKitErrorClassAndDescribesTheInput', () => {
    // GIVEN a period of 181 days that was sent
    fillValidDefinition();
    component.from.set('2026-01-01');
    component.to.set('2026-06-30');
    component.submit();

    // WHEN the form renders the error
    fixture.detectChanges();

    // THEN the message of the end field uses the kit's error style and describes that input
    const { input, error } = dateField(1);
    expect(error).not.toBeNull();
    expect(error!.classList.contains('tpi-err')).toBe(true);
    expect(input.getAttribute('aria-describedby')).toContain(error!.id);
  });

  it('dateToError_whenThePeriodIsTooShort_wearsTheKitErrorClassAndDescribesTheInput', () => {
    // GIVEN a period of 6 days that was sent
    fillValidDefinition();
    component.from.set('2026-09-25');
    component.to.set('2026-09-30');
    component.submit();

    // WHEN the form renders the error
    fixture.detectChanges();

    // THEN the end field says how to fix it, in the kit's error style, and describes that input
    const { input, error } = dateField(1);
    expect(error).not.toBeNull();
    expect(error!.classList.contains('tpi-err')).toBe(true);
    expect(error!.textContent).toContain(REPORT_CONFIG_ERROR_MESSAGES.PERIOD_TOO_SHORT);
    expect(input.getAttribute('aria-describedby')).toContain(error!.id);
  });

  it('dateToError_whenTheShortPeriodIsFixed_clearsTheErrorAndTheInvalidMark', () => {
    // GIVEN a period of 6 days that was sent and shows its error
    fillValidDefinition();
    component.from.set('2026-09-25');
    component.to.set('2026-09-30');
    component.submit();
    fixture.detectChanges();

    // WHEN the user moves the start back to cover 7 days
    component.from.set('2026-09-24');
    fixture.detectChanges();

    // THEN the end field is no longer invalid and the message is gone
    const { input, error } = dateField(1);
    expect(error).toBeNull();
    expect(input.hasAttribute('aria-invalid')).toBe(false);
  });

  it('saveAsTemplate_withoutName_marksTheFieldInvalidAndDescribesIt', () => {
    // GIVEN: the name field only exists inside the open dialog
    fillValidDefinition();
    component.openSaveDialog();
    fixture.detectChanges();

    // WHEN
    component.saveAsTemplate();
    fixture.detectChanges();

    // THEN
    const name = (fixture.nativeElement as HTMLElement).querySelector(
      '.save-form generic-input input',
    );
    expect(name?.getAttribute('aria-invalid')).toBe('true');
    expect(renderedText()).toContain(TEMPLATE_NAME_REQUIRED_MESSAGE);
  });

  describe('metric catalog', () => {
    const AWAITING: ReportMetricInfo = {
      metric: 'CSAT_SATISFIED_PCT',
      sourceTeam: 'T02',
      availability: 'AWAITING_CONTRACT',
      note: null,
    };

    function metricCheckbox(label: string): HTMLElement {
      const box = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLElement>('generic-checkbox'),
      ).find(candidate => (candidate.textContent ?? '').includes(label));
      if (!box) {
        throw new Error(`No metric checkbox "${label}"`);
      }
      return box;
    }

    it('shows the label of every metric of the catalog', () => {
      expect(metricCheckbox('Alumnos activos')).toBeTruthy();
      expect(metricCheckbox('Tasa de aprobación')).toBeTruthy();
    });

    /** Reasons heading the groups of unavailable metrics, in screen order. */
    function reasonHeadings(): string[] {
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll('.unavailable-reason'),
      ).map(heading => heading.textContent?.trim() ?? '');
    }

    /** Reason that names the group a metric checkbox belongs to, or null when it has none. */
    function groupReasonOf(label: string): string | null {
      const group = metricCheckbox(label).closest('.choice-grid[role="group"]');
      const headingId = group?.getAttribute('aria-labelledby');
      if (!headingId) {
        return null;
      }
      const heading = (fixture.nativeElement as HTMLElement).querySelector(`#${headingId}`);
      return heading?.textContent?.trim() ?? null;
    }

    it('disables a metric that is not available yet and says why', () => {
      // GIVEN a catalog with a survey metric awaiting the integration with Cursos
      fixture.componentRef.setInput('metrics', [...CATALOG, AWAITING]);

      // WHEN
      fixture.detectChanges();

      // THEN the reason heads its group once and names it, not the text of the checkbox
      const box = metricCheckbox('CSAT: % satisfechos');
      expect(box.querySelector<HTMLInputElement>('input')?.disabled).toBe(true);
      expect(renderedText()).toContain('No disponibles todavía');
      expect(groupReasonOf('CSAT: % satisfechos')).toBe(
        'Se habilita cuando se complete la integración con el módulo de Cursos.',
      );
      expect(box.textContent).not.toContain('Se habilita');
      expect(box.getAttribute('title')).toBeNull();
    });

    it('render_availableMetric_hasNoReason', () => {
      // GIVEN
      fixture.componentRef.setInput('metrics', [...CATALOG, AWAITING]);

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(groupReasonOf('Tasa de aprobación')).toBeNull();
      expect(reasonHeadings()).toEqual([
        'Se habilita cuando se complete la integración con el módulo de Cursos.',
      ]);
    });

    it('render_backendNoteInEnglish_showsTheSpanishReasonInstead', () => {
      // GIVEN an English note from the backend for a metric its source never supplies
      fixture.componentRef.setInput('metrics', [
        {
          metric: 'SURVEY_RESPONSES',
          sourceTeam: 'T02',
          availability: 'NOT_PROVIDED',
          note: 'The T02 contract (course-events v1) does not carry the survey responses.',
        },
      ]);

      // WHEN
      fixture.detectChanges();

      // THEN
      expect(groupReasonOf('Respuestas de encuesta')).toBe(
        'El módulo de Cursos no informa este dato.',
      );
      expect(renderedText()).not.toMatch(/\bT02\b|contract|course-events/);
    });

    it('render_retiredMetricStillInTheCatalog_hasNoCheckboxAndNoReason', () => {
      // GIVEN a catalog that still lists the AI tutor metric the builder retired
      fixture.componentRef.setInput('metrics', [
        ...CATALOG,
        { metric: 'AI_TUTOR_USAGE', sourceTeam: 'T03', availability: 'NOT_PROVIDED', note: null },
      ]);

      // WHEN
      fixture.detectChanges();

      // THEN neither a checkbox nor a group of unavailable metrics shows up for it
      expect(renderedText()).not.toContain('Uso del tutor IA');
      expect(reasonHeadings()).toEqual([]);
    });

    it('render_retiredMetricMarkedAvailable_isNeverOffered', () => {
      // GIVEN
      fixture.componentRef.setInput('metrics', [
        ...CATALOG,
        { metric: 'AI_TUTOR_USAGE', sourceTeam: 'T03', availability: 'AVAILABLE', note: null },
      ]);

      // WHEN
      fixture.detectChanges();

      // THEN the others stay and only the retired one is left out
      expect(renderedText()).not.toContain('Uso del tutor IA');
      expect(renderedText()).toContain('Tasa de aprobación');
      expect(renderedText()).toContain('Alumnos activos');
    });

    it('preset_withARetiredMetric_dropsItFromTheSelectionAndFromTheReportItSends', () => {
      // GIVEN a saved template that still names the retired metric next to a valid one
      fixture.componentRef.setInput('preset', {
        metrics: ['APPROVAL_RATE', 'AI_TUTOR_USAGE'],
        groupBy: [],
        riskLevels: [],
      });
      fixture.detectChanges();

      // WHEN
      component.from.set('2026-09-01');
      component.to.set('2026-09-30');
      component.submit();

      // THEN it is not selected, not counted and not sent; the valid one is untouched
      expect(component.selectedMetrics()).toEqual(['APPROVAL_RATE']);
      expect(emitted.length).toBe(1);
      expect(emitted[0].metrics).toEqual(['APPROVAL_RATE']);
    });

    it('render_unavailableMetrics_groupsThemByReasonWithTheAwaitingOnesFirst', () => {
      // GIVEN metrics of three sources, the one that is never supplied listed first
      fixture.componentRef.setInput('metrics', [
        { metric: 'XP_EARNED', sourceTeam: 'T03', availability: 'NOT_PROVIDED', note: null },
        AWAITING,
        { ...AWAITING, metric: 'SURVEY_RESPONSES' },
        {
          metric: 'LATE_SUBMISSIONS',
          sourceTeam: 'T05',
          availability: 'AWAITING_CONTRACT',
          note: null,
        },
      ]);

      // WHEN
      fixture.detectChanges();

      // THEN each reason shows once and both survey metrics share theirs
      expect(reasonHeadings()).toEqual([
        'Se habilita cuando se complete la integración con el módulo de Cursos.',
        'Se habilita cuando se complete la integración con el módulo de Prácticos.',
        'El módulo de Desafíos no informa este dato.',
      ]);
      expect(groupReasonOf('Respuestas de encuesta')).toBe(groupReasonOf('CSAT: % satisfechos'));
    });

    it('renders unavailable metric as checked when preset includes it and allows unchecking', () => {
      fixture.componentRef.setInput('metrics', [...CATALOG, AWAITING]);
      fixture.componentRef.setInput('preset', {
        metrics: ['CSAT_SATISFIED_PCT'],
        groupBy: [],
        riskLevels: [],
      });
      fixture.detectChanges();

      const box = metricCheckbox('CSAT: % satisfechos');
      const input = box.querySelector<HTMLInputElement>('input');
      expect(input?.disabled).toBe(false);
      expect(input?.checked).toBe(true);
    });

    it('allows unchecking an unavailable metric if it was loaded from a preset', () => {
      fixture.componentRef.setInput('metrics', [...CATALOG, AWAITING]);
      fixture.componentRef.setInput('preset', {
        metrics: ['CSAT_SATISFIED_PCT', 'APPROVAL_RATE'],
        groupBy: [],
        riskLevels: [],
      });
      fixture.detectChanges();

      const box = metricCheckbox('CSAT: % satisfechos');
      const input = box.querySelector<HTMLInputElement>('input');
      expect(input?.disabled).toBe(false);
      expect(input?.checked).toBe(true);

      component.toggleMetric('CSAT_SATISFIED_PCT', false);
      fixture.detectChanges();

      expect(component.selectedMetrics()).not.toContain('CSAT_SATISFIED_PCT');
      expect(component.selectedMetrics()).toContain('APPROVAL_RATE');
      expect(input?.disabled).toBe(true);
      expect(input?.checked).toBe(false);
    });

    it('never selects a metric that is not available', () => {
      fixture.componentRef.setInput('metrics', [...CATALOG, AWAITING]);
      fixture.detectChanges();

      component.toggleMetric('CSAT_SATISFIED_PCT', true);

      expect(component.selectedMetrics()).not.toContain('CSAT_SATISFIED_PCT');
    });

    it('uses a neutral translated name for an unknown metric', () => {
      fixture.componentRef.setInput('metrics', [
        { metric: 'NEW_METRIC', sourceTeam: 'T12', availability: 'AVAILABLE', note: null },
      ]);
      fixture.detectChanges();

      expect(metricCheckbox('Otra métrica')).toBeTruthy();
      expect(renderedText()).not.toContain('NEW_METRIC');
    });
  });

  describe('survey metrics', () => {
    const SURVEY_CATALOG: ReportMetricInfo[] = [
      { metric: 'CSAT_SATISFIED_PCT', sourceTeam: 'T02', availability: 'AVAILABLE', note: null },
      { metric: 'SURVEY_RESPONSES', sourceTeam: 'T02', availability: 'AVAILABLE', note: null },
      { metric: 'PROMOTION_RATE', sourceTeam: 'T02', availability: 'AVAILABLE', note: null },
      { metric: 'DROPOUT_RATE', sourceTeam: 'T02', availability: 'AVAILABLE', note: null },
      { metric: 'LATE_SUBMISSIONS', sourceTeam: 'T05', availability: 'AVAILABLE', note: null },
    ];

    /** Definition loaded as a template would, so a choice can come ticked from before. */
    function presetWith(overrides: Partial<ReportConfig>): void {
      fixture.componentRef.setInput('preset', {
        courseId: null,
        metrics: ['CSAT_SATISFIED_PCT'],
        groupBy: [],
        riskLevels: [],
        from: '2026-09-01',
        to: '2026-09-30',
        ...overrides,
      });
    }

    /** Inputs of the checkboxes of the section on screen, in screen order. */
    function sectionInputs(tab: 'groupBy' | 'risk'): HTMLInputElement[] {
      component.selectTab({ id: tab });
      fixture.detectChanges();
      return Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
          '.choice-grid generic-checkbox input',
        ),
      );
    }

    beforeEach(() => {
      fixture.componentRef.setInput('metrics', [...CATALOG, ...SURVEY_CATALOG]);
      fixture.detectChanges();
    });

    it('render_surveyMetricChosen_onlyTheCourseCanBeGroupedBy', () => {
      // GIVEN
      component.toggleMetric('CSAT_SATISFIED_PCT', true);

      // WHEN
      const [week, challenge, riskLevel, course] = sectionInputs('groupBy');

      // THEN
      expect([week.disabled, challenge.disabled, riskLevel.disabled, course.disabled]).toEqual([
        true,
        true,
        true,
        false,
      ]);
      expect(renderedText()).toContain(
        'Con métricas de encuesta, promoción, abandono o entregas tardías, solo se puede agrupar por curso: cada una se calcula para el curso correspondiente.',
      );
    });

    it('render_withoutSurveyMetric_everyGroupingCanBeChosen', () => {
      // GIVEN
      component.toggleMetric('APPROVAL_RATE', true);

      // WHEN
      const inputs = sectionInputs('groupBy');

      // THEN
      expect(inputs.map(input => input.disabled)).toEqual([false, false, false, false]);
      expect(renderedText()).not.toContain('Con métricas de encuesta');
    });

    it('render_surveyMetricUnticked_theGroupingsCanBeChosenAgain', () => {
      // GIVEN
      component.toggleMetric('CSAT_SATISFIED_PCT', true);
      expect(sectionInputs('groupBy')[0].disabled).toBe(true);

      // WHEN
      component.toggleMetric('CSAT_SATISFIED_PCT', false);
      fixture.detectChanges();

      // THEN
      expect(sectionInputs('groupBy').map(input => input.disabled)).toEqual([
        false,
        false,
        false,
        false,
      ]);
    });

    it('render_metricsTab_surveyMetricChosen_saysThePeriodDoesNotApply', () => {
      // GIVEN
      expect(renderedText()).not.toContain('El período del reporte no se aplica a ellas.');

      // WHEN
      component.toggleMetric('SURVEY_RESPONSES', true);

      // THEN
      expect(renderedText()).toContain('El período del reporte no se aplica a ellas.');
    });

    it('submit_surveyMetricGroupedByWeek_showsTheErrorOnTheGroupingTabAndEmitsNothing', () => {
      // GIVEN a template whose grouping is already ticked: it stays enabled so it can be undone
      presetWith({ groupBy: ['WEEK'] });
      fixture.detectChanges();
      const inputs = sectionInputs('groupBy');
      expect(inputs[0].disabled).toBe(false);
      component.selectTab({ id: 'metrics' });

      // WHEN
      component.submit();
      fixture.detectChanges();

      // THEN
      expect(emitted).toEqual([]);
      expect(component.activeTab()).toBe('groupBy');
      expect(component.visibleErrors()).toEqual([
        'Las métricas de encuesta, de promoción y abandono y de entregas tardías solo se pueden agrupar por «Curso» o dejar sin agrupar.',
      ]);
      expect(
        (fixture.nativeElement as HTMLElement)
          .querySelector('#report-group-by')
          ?.getAttribute('aria-describedby'),
      ).toBe('report-cohort-group-hint report-config-errors');
    });

    it('submit_surveyMetricFilteredByRisk_showsTheErrorOnTheRiskTabAndEmitsNothing', () => {
      // GIVEN
      presetWith({ riskLevels: ['RED'] });
      fixture.detectChanges();
      const inputs = sectionInputs('risk');
      expect(inputs.map(input => input.disabled)).toEqual([false, true, true]);
      component.selectTab({ id: 'metrics' });

      // WHEN
      component.submit();
      fixture.detectChanges();

      // THEN
      expect(emitted).toEqual([]);
      expect(component.activeTab()).toBe('risk');
      expect(component.visibleErrors()).toEqual([
        'Las métricas de encuesta, de promoción y abandono y de entregas tardías no admiten filtrar por nivel de riesgo.',
      ]);
      const fieldset = (fixture.nativeElement as HTMLElement).querySelector('fieldset');
      expect(fieldset?.getAttribute('aria-describedby')).toBe(
        'report-risk-hint report-config-errors',
      );
      expect(renderedText()).toContain(
        'Las métricas de encuesta, de promoción y abandono y de entregas tardías no se pueden filtrar por nivel',
      );
    });

    it('render_riskTab_withoutSurveyMetric_keepsTheDefaultHintAndEnabledLevels', () => {
      // GIVEN
      component.toggleMetric('APPROVAL_RATE', true);

      // WHEN
      const inputs = sectionInputs('risk');

      // THEN
      expect(inputs.map(input => input.disabled)).toEqual([false, false, false]);
      expect(renderedText()).toContain('Sin selección se incluyen todos los niveles.');
      expect(
        (fixture.nativeElement as HTMLElement)
          .querySelector('fieldset')
          ?.hasAttribute('aria-describedby'),
      ).toBe(false);
    });

    it('submit_surveyMetricWithRiskDistribution_showsTheConflictOnTheMetricsTab', () => {
      // GIVEN
      fillValidDefinition();
      component.toggleMetric('CSAT_SATISFIED_PCT', true);
      component.toggleMetric('RISK_DISTRIBUTION', true);
      component.selectTab({ id: 'risk' });

      // WHEN
      component.submit();
      fixture.detectChanges();

      // THEN
      expect(emitted).toEqual([]);
      expect(component.activeTab()).toBe('metrics');
      expect(component.visibleErrors()).toEqual([
        '«Distribución de riesgo» no se puede combinar con métricas de encuesta, de promoción y abandono ni de entregas tardías: una agrupa por nivel de riesgo y las otras solo por curso.',
      ]);
    });

    it('submit_surveyMetricGroupedByCourse_emits', () => {
      // GIVEN
      fillValidDefinition();
      component.toggleMetric('CSAT_SATISFIED_PCT', true);
      component.toggleDimension('COURSE', true);

      // WHEN
      component.submit();

      // THEN
      expect(emitted.length).toBe(1);
      expect(emitted[0].groupBy).toEqual(['COURSE']);
      expect(emitted[0].metrics).toEqual(['APPROVAL_RATE', 'CSAT_SATISFIED_PCT']);
    });

    describe('late submissions', () => {
      it('render_lateSubmissionsChosen_onlyTheCourseCanBeGroupedBy', () => {
        // GIVEN
        component.toggleMetric('LATE_SUBMISSIONS', true);

        // WHEN
        const [week, challenge, riskLevel, course] = sectionInputs('groupBy');

        // THEN
        expect([week.disabled, challenge.disabled, riskLevel.disabled, course.disabled]).toEqual([
          true,
          true,
          true,
          false,
        ]);
        expect(renderedText()).toContain(
          'Con métricas de encuesta, promoción, abandono o entregas tardías, solo se puede agrupar por curso',
        );
      });

      it('render_lateSubmissionsChosen_noRiskLevelCanBeAdded', () => {
        // GIVEN
        component.toggleMetric('LATE_SUBMISSIONS', true);

        // WHEN
        const inputs = sectionInputs('risk');

        // THEN
        expect(inputs.map(input => input.disabled)).toEqual([true, true, true]);
      });

      it('render_metricsTab_lateSubmissionsChosen_saysItComesFromPracticalsAndThePeriodDoesNotApply', () => {
        // GIVEN
        const lateHint =
          'Las entregas tardías se calculan por curso con lo que informa Prácticos y se actualizan cada pocos minutos. El período del reporte no se aplica a ellas.';
        expect(renderedText()).not.toContain(lateHint);

        // WHEN
        component.toggleMetric('LATE_SUBMISSIONS', true);

        // THEN
        expect(renderedText()).toContain(lateHint);
        expect(renderedText()).not.toContain('Las métricas de encuesta se calculan por curso');
      });
    });

    describe('promotion and dropout', () => {
      it('render_promotionRateChosen_onlyTheCourseCanBeGroupedBy', () => {
        // GIVEN
        component.toggleMetric('PROMOTION_RATE', true);

        // WHEN
        const [week, challenge, riskLevel, course] = sectionInputs('groupBy');

        // THEN
        expect([week.disabled, challenge.disabled, riskLevel.disabled, course.disabled]).toEqual([
          true,
          true,
          true,
          false,
        ]);
        expect(renderedText()).toContain(
          'Con métricas de encuesta, promoción, abandono o entregas tardías, solo se puede agrupar por curso',
        );
      });

      it('render_dropoutRateChosen_noRiskLevelCanBeAdded', () => {
        // GIVEN
        component.toggleMetric('DROPOUT_RATE', true);

        // WHEN
        const inputs = sectionInputs('risk');

        // THEN
        expect(inputs.map(input => input.disabled)).toEqual([true, true, true]);
        expect(renderedText()).toContain(
          'Las métricas de encuesta, de promoción y abandono y de entregas tardías no se pueden filtrar por nivel',
        );
      });

      it('render_metricsTab_outcomeMetricChosen_saysThePeriodDoesNotApplyAndNotTheSurveyOne', () => {
        // GIVEN
        const outcomeHint =
          'Promoción y abandono se calculan por curso, una vez archivado el curso correspondiente. El período del reporte no se aplica a estas métricas.';
        expect(renderedText()).not.toContain(outcomeHint);

        // WHEN
        component.toggleMetric('PROMOTION_RATE', true);

        // THEN
        expect(renderedText()).toContain(outcomeHint);
        expect(renderedText()).not.toContain('Las métricas de encuesta se calculan por curso');
      });

      it('render_metricsTab_surveyAndOutcomeChosen_saysBothHints', () => {
        // GIVEN / WHEN
        component.toggleMetric('CSAT_SATISFIED_PCT', true);
        component.toggleMetric('DROPOUT_RATE', true);

        // THEN
        expect(renderedText()).toContain('Las métricas de encuesta se calculan por curso');
        expect(renderedText()).toContain('Promoción y abandono se calculan por curso');
      });

      it('submit_outcomeMetricGroupedByWeek_showsTheErrorOnTheGroupingTabAndEmitsNothing', () => {
        // GIVEN a template whose grouping is already ticked: it stays enabled so it can be undone
        presetWith({ metrics: ['PROMOTION_RATE'], groupBy: ['WEEK'] });
        fixture.detectChanges();
        component.selectTab({ id: 'metrics' });

        // WHEN
        component.submit();
        fixture.detectChanges();

        // THEN
        expect(emitted).toEqual([]);
        expect(component.activeTab()).toBe('groupBy');
        expect(component.visibleErrors()).toEqual([
          'Las métricas de encuesta, de promoción y abandono y de entregas tardías solo se pueden agrupar por «Curso» o dejar sin agrupar.',
        ]);
      });

      it('submit_outcomeMetricFilteredByRisk_showsTheErrorOnTheRiskTabAndEmitsNothing', () => {
        // GIVEN
        presetWith({ metrics: ['DROPOUT_RATE'], riskLevels: ['RED'] });
        fixture.detectChanges();
        component.selectTab({ id: 'metrics' });

        // WHEN
        component.submit();
        fixture.detectChanges();

        // THEN
        expect(emitted).toEqual([]);
        expect(component.activeTab()).toBe('risk');
        expect(component.visibleErrors()).toEqual([
          'Las métricas de encuesta, de promoción y abandono y de entregas tardías no admiten filtrar por nivel de riesgo.',
        ]);
      });

      it('submit_outcomeMetricWithRiskDistribution_showsTheConflictOnTheMetricsTab', () => {
        // GIVEN
        fillValidDefinition();
        component.toggleMetric('PROMOTION_RATE', true);
        component.toggleMetric('RISK_DISTRIBUTION', true);
        component.selectTab({ id: 'risk' });

        // WHEN
        component.submit();
        fixture.detectChanges();

        // THEN
        expect(emitted).toEqual([]);
        expect(component.activeTab()).toBe('metrics');
        expect(component.visibleErrors()).toEqual([
          '«Distribución de riesgo» no se puede combinar con métricas de encuesta, de promoción y abandono ni de entregas tardías: una agrupa por nivel de riesgo y las otras solo por curso.',
        ]);
      });

      it('submit_outcomeMetricGroupedByCourse_emits', () => {
        // GIVEN
        fillValidDefinition();
        component.toggleMetric('PROMOTION_RATE', true);
        component.toggleMetric('DROPOUT_RATE', true);
        component.toggleDimension('COURSE', true);

        // WHEN
        component.submit();

        // THEN
        expect(emitted.length).toBe(1);
        expect(emitted[0].groupBy).toEqual(['COURSE']);
        expect(emitted[0].metrics).toEqual(['APPROVAL_RATE', 'PROMOTION_RATE', 'DROPOUT_RATE']);
      });
    });
  });

  describe('metricUnavailableReason', () => {
    /** Source of every metric, as `ReportMetricCatalog` of the backend declares it. */
    const BACKEND_SOURCES: [ReportMetric, string][] = [
      ['ACTIVE_STUDENTS', 'T03'],
      ['WEEKLY_ACTIVITY', 'T03'],
      ['RESOLUTION_PACE', 'T03'],
      ['APPROVAL_RATE', 'T03'],
      ['FAILURE_RATE', 'T03'],
      ['AVG_RESOLUTION_TIME', 'T03'],
      ['AI_TUTOR_USAGE', 'T03'],
      ['XP_EARNED', 'T03'],
      ['RISK_DISTRIBUTION', 'T12'],
      ['CSAT_SATISFIED_PCT', 'T02'],
      ['CSAT_DETRACTOR_PCT', 'T02'],
      ['SURVEY_RESPONSES', 'T02'],
      ['SURVEY_ABSTENTIONS', 'T02'],
      ['PROMOTION_RATE', 'T02'],
      ['DROPOUT_RATE', 'T02'],
      ['LATE_SUBMISSIONS', 'T05'],
    ];

    function entry(
      metric: ReportMetric,
      sourceTeam: string,
      availability: MetricAvailability,
      note: string | null = null,
    ): ReportMetricInfo {
      return { metric, sourceTeam, availability, note };
    }

    it('metricUnavailableReason_available_returnsEmptyEvenWithANote', () => {
      // GIVEN
      const info = entry('XP_EARNED', 'T03', 'AVAILABLE', 'Approximate: T10 owns the exact XP.');

      // WHEN
      const reason = metricUnavailableReason(info);

      // THEN
      expect(reason).toBe('');
    });

    it('metricUnavailableReason_awaitingContract_namesTheModuleOfTheSource', () => {
      // GIVEN
      const lateSubmissions = entry('LATE_SUBMISSIONS', 'T05', 'AWAITING_CONTRACT');
      const promotionRate = entry('PROMOTION_RATE', 'T02', 'AWAITING_CONTRACT');

      // WHEN
      const lateReason = metricUnavailableReason(lateSubmissions);
      const promotionReason = metricUnavailableReason(promotionRate);

      // THEN
      expect(lateReason).toBe(
        'Se habilita cuando se complete la integración con el módulo de Prácticos.',
      );
      expect(promotionReason).toBe(
        'Se habilita cuando se complete la integración con el módulo de Cursos.',
      );
    });

    it('metricUnavailableReason_notProvidedWithoutOwnReason_saysTheSourceDoesNotSupplyIt', () => {
      // GIVEN
      const info = entry('SURVEY_RESPONSES', 'T02', 'NOT_PROVIDED');

      // WHEN
      const reason = metricUnavailableReason(info);

      // THEN
      expect(reason).toBe('El módulo de Cursos no informa este dato.');
    });

    it('metricUnavailableReason_aiTutorNotProvided_usesItsOwnReason', () => {
      // GIVEN
      const info = entry('AI_TUTOR_USAGE', 'T03', 'NOT_PROVIDED');

      // WHEN
      const reason = metricUnavailableReason(info);

      // THEN
      expect(reason).toBe(
        'El módulo de Desafíos no informa si se usó el tutor IA en cada intento.',
      );
    });

    it('metricUnavailableReason_ownBackofficeSource_namesTheBackoffice', () => {
      // GIVEN
      const info = entry('RISK_DISTRIBUTION', 'T12', 'AWAITING_CONTRACT');

      // WHEN
      const reason = metricUnavailableReason(info);

      // THEN
      expect(reason).toBe(
        'Se habilita cuando se complete la integración con el módulo de Backoffice.',
      );
    });

    it('metricUnavailableReason_availabilityTheScreenDoesNotKnow_givesANeutralReason', () => {
      // GIVEN a state the backend could add later, outside the typed union
      const info = entry('ACTIVE_STUDENTS', 'T03', 'DEPRECATED' as MetricAvailability);

      // WHEN
      const reason = metricUnavailableReason(info);

      // THEN
      expect(reason).toBe(UNKNOWN_AVAILABILITY_REASON);
    });

    it('metricUnavailableReason_sourceNamedLikeAPrototypeMember_isTreatedAsUnknown', () => {
      // GIVEN
      const info = entry('ACTIVE_STUDENTS', 'toString', 'AWAITING_CONTRACT');

      // WHEN
      const reason = metricUnavailableReason(info);

      // THEN
      expect(reason).toBe('Se habilita cuando se complete la integración con su fuente de datos.');
    });

    it('metricUnavailableReason_unknownSource_neverShowsItsCode', () => {
      // GIVEN
      const awaiting = entry('ACTIVE_STUDENTS', 'T13', 'AWAITING_CONTRACT');
      const notProvided = entry('ACTIVE_STUDENTS', 'T13', 'NOT_PROVIDED');

      // WHEN
      const awaitingReason = metricUnavailableReason(awaiting);
      const notProvidedReason = metricUnavailableReason(notProvided);

      // THEN
      expect(awaitingReason).toBe(
        'Se habilita cuando se complete la integración con su fuente de datos.',
      );
      expect(notProvidedReason).toBe('Su fuente de datos no informa este dato.');
    });

    it('metricUnavailableReason_wholeBackendCatalog_hasNoInternalCodesNorEnglish', () => {
      // GIVEN every metric of the backend, unavailable for both reasons, with an English note
      const reasons: string[] = [];

      // WHEN
      for (const [metric, sourceTeam] of BACKEND_SOURCES) {
        for (const availability of ['AWAITING_CONTRACT', 'NOT_PROVIDED'] as const) {
          reasons.push(
            metricUnavailableReason(
              entry(
                metric,
                sourceTeam,
                availability,
                `Waiting for the agreed contract with ${sourceTeam}.`,
              ),
            ),
          );
        }
      }

      // THEN no reason is empty, codes or English, and each known source shows its module
      for (const reason of reasons) {
        expect(reason).not.toBe('');
        expect(reason).not.toMatch(
          /\b(?:tema\s*\d{1,2}|t\d{1,2})\b|PAR-\d|\b(?:the|contract|waiting)\b/i,
        );
      }
      expect(reasons).toContain(
        'Se habilita cuando se complete la integración con el módulo de Desafíos.',
      );
      expect(reasons).toContain('El módulo de Cursos no informa este dato.');
      expect(reasons).toContain(
        'Se habilita cuando se complete la integración con el módulo de Prácticos.',
      );
    });
  });
});
