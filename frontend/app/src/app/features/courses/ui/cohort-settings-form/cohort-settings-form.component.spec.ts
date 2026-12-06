import { vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import {
  SystemSettingsStub,
  provideSystemSettingsTesting,
} from '../../../../core/config/system-settings/system-settings.testing';
import { provideEnglishI18n, provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  CohortSettings,
  UpdateCohortConfigurationRequest,
  readCohortSettings,
} from '../../data-access/cohort-settings.models';
import { CourseBaseResponse } from '../../data-access/course-base.models';
import { CohortSettingsFormComponent } from './cohort-settings-form.component';

describe('CohortSettingsFormComponent', () => {
  let fixture: ComponentFixture<CohortSettingsFormComponent>;
  let component: CohortSettingsFormComponent;
  let emitted: UpdateCohortConfigurationRequest[];

  const savedSettings: CohortSettings = {
    displayName: 'Comisión 1',
    description: 'Martes y jueves',
    shortDescription: 'Martes y jueves',
    longDescription: 'Martes y jueves',
    generalLinks: [],
    color: '#3A86FF',
    modality: 'PRESENTIAL',
    classDays: [],
    startTime: '18:30',
    endTime: '22:30',
    classroom: 'Aula 304',
    enrollmentStartDate: '2026-03-01',
    enrollmentDeadline: '2026-03-20',
    maxStudents: 40,
    tags: ['frontend', 'angular'],
    visibility: 'PUBLIC',
    invitationLinkTtlHours: 168,
    registrationAlertDays: 7,
    gitOrganization: 'utn-frc-piv-2026',
  };

  function render(
    inputs: {
      settings?: CohortSettings;
      readOnly?: boolean;
      submitting?: boolean;
    } = {},
  ): void {
    fixture.componentRef.setInput('settings', inputs.settings ?? savedSettings);
    fixture.componentRef.setInput('initialStartDate', '2026-04-01');
    fixture.componentRef.setInput('initialEndDate', '2026-07-31');
    fixture.componentRef.setInput('courseBaseName', 'Programación IV');
    fixture.componentRef.setInput('readOnly', inputs.readOnly ?? false);
    fixture.componentRef.setInput('submitting', inputs.submitting ?? false);
    fixture.detectChanges();
  }

  function submit(): void {
    component.submit();
  }

  function saveStatus(): string {
    return (
      (fixture.nativeElement as HTMLElement)
        .querySelector('.save-status')
        ?.textContent?.replace(/\s+/g, ' ')
        .trim() ?? ''
    );
  }

  function saveErrorCallout(): string {
    return (
      (fixture.nativeElement as HTMLElement).querySelector('generic-callout[tone="danger"]')
        ?.textContent ?? ''
    );
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortSettingsFormComponent],
      providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortSettingsFormComponent);
    component = fixture.componentInstance;
    emitted = [];
    component.saved.subscribe(changes => emitted.push(changes));
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('explains the enrollment and the invitations inside their section', () => {
    render();
    const section = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-section="enrollment"]',
    )!;
    const labels = [...section.querySelectorAll('.help-row app-help-hint button')].map(button =>
      button.getAttribute('aria-label'),
    );

    expect(labels).toEqual(['Ayuda: Inscripción', 'Ayuda: Invitaciones']);
  });

  it('shows each help next to the name of what it explains', () => {
    render();
    const names = [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll('.help-row .legend-row'),
    ].map(row => row.firstChild?.textContent?.trim());

    expect(names).toEqual(['Inscripción', 'Invitaciones']);
  });

  it('starts with the saved configuration and no pending changes', () => {
    render();

    expect(component.displayName()).toBe('Comisión 1');
    expect(component.shortDescription()).toBe('Martes y jueves');
    expect(component.color()).toBe('#3A86FF');
    expect(component.startDate()).toBe('2026-04-01');
    expect(component.hasChanges()).toBe(false);
  });

  it('emits only the fields that changed, trimmed', () => {
    render();
    component.displayName.set('  Comisión 2  ');
    component.endDate.set('2026-08-15');

    submit();

    expect(emitted).toEqual([{ endDate: '2026-08-15', settings: { displayName: 'Comisión 2' } }]);
  });

  it('sends an emptied setting as null so the backend removes it', () => {
    render();
    component.shortDescription.set('   ');
    component.color.set('');

    submit();

    expect(emitted).toEqual([
      { settings: { description: null, shortDescription: null, color: null } },
    ]);
  });

  it('does not emit and explains why when nothing changed', () => {
    render();

    submit();

    expect(emitted).toEqual([]);
    expect(component.submitHint()).toBe('No hay cambios para guardar.');
  });

  it('blocks saving an end date before the start date', () => {
    render();
    component.endDate.set('2026-03-01');

    submit();

    expect(component.datesError()).toBe('La fecha de fin no puede ser anterior a la de inicio.');
    expect(emitted).toEqual([]);
    expect(component.submitHint()).toBe('Revisá los campos marcados antes de guardar.');
  });

  it('asks for both dates when one is cleared', () => {
    render();
    component.startDate.set('');

    expect(component.datesError()).toBe('Completá la fecha de inicio y la de fin.');
  });

  it('blocks a display name longer than the backend limit', () => {
    render();
    component.displayName.set('x'.repeat(51));
    fixture.detectChanges();
    expect(component.displayNameError()).toBe('Usá como máximo 50 caracteres.');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('generic-input .tpi-err')?.textContent,
    ).toContain('Usá como máximo 50 caracteres.');

    submit();
    expect(emitted).toEqual([]);
  });

  it('allows the display name to reach its 50-character limit without an error', () => {
    render();
    const general = (fixture.nativeElement as HTMLElement).querySelector(
      '[data-section="general"]',
    )!;
    const input = general.querySelector<HTMLInputElement>('generic-input input')!;
    component.displayName.set('x'.repeat(50));
    fixture.detectChanges();
    fixture.detectChanges();
    const count = general.querySelector('.name-foot .count')?.textContent ?? '';

    expect(input.maxLength).toBe(50);
    expect(input.placeholder).toBe('Ej. PROGRAMACION');
    expect(count).toContain('50/50');
    expect(general.querySelector('generic-input .tpi-err')).toBeNull();
  });

  it('allows descriptions to reach their character limits without errors', () => {
    render();
    component.shortDescription.set('x'.repeat(150));
    component.longDescription.set('x'.repeat(1500));
    fixture.detectChanges();

    const textareas = (fixture.nativeElement as HTMLElement).querySelectorAll('generic-textarea');
    expect(textareas[0]?.querySelector('.tpi-err')).toBeNull();
    expect(textareas[1]?.querySelector('.tpi-err')).toBeNull();

    expect(component.shortDescription().length).toBe(150);
    expect(component.longDescription().length).toBe(1500);
  });

  it('allows tags to reach their 100-character maximum without an error', () => {
    render();
    component.tags.set(`${'x'.repeat(50)}, ${'y'.repeat(48)}`);
    fixture.detectChanges();

    const inputs = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLInputElement>(
      '[data-section="general"] generic-input input',
    );
    expect(inputs[1]?.maxLength).toBe(100);
    expect(component.tagsError()).toBe('');
    expect(
      (fixture.nativeElement as HTMLElement).querySelectorAll('generic-input .tpi-err').length,
    ).toBe(0);
  });

  it('never emits while read-only or saving', () => {
    render({ readOnly: true });
    component.displayName.set('Otra');
    submit();

    render({ submitting: true });
    submit();

    expect(component.locked()).toBe(true);
    expect(emitted).toEqual([]);
  });

  it('discards the pending changes', () => {
    render();
    component.displayName.set('Otra');
    component.startDate.set('2026-05-01');

    component.discard();

    expect(component.displayName()).toBe('Comisión 1');
    expect(component.startDate()).toBe('2026-04-01');
    expect(component.hasChanges()).toBe(false);
  });

  it('asks before «Descartar cambios» drops the changes, and keeps them when cancelled', () => {
    render();
    component.displayName.set('Otra');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;
    const discardButton = Array.from(host.querySelectorAll('button')).find(
      button => button.textContent?.trim() === 'Descartar cambios',
    );

    discardButton?.click();
    fixture.detectChanges();

    expect(component.confirmingDiscard()).toBe(true);
    expect(component.displayName()).toBe('Otra');

    component.confirmingDiscard.set(false);
    fixture.detectChanges();
    expect(component.displayName()).toBe('Otra');
    expect(component.hasChanges()).toBe(true);
  });

  it('starts with the saved modality and enrollment rules', () => {
    render();

    expect(component.modality()).toBe('PRESENTIAL');
    expect(component.enrollmentStartDate()).toBe('2026-03-01');
    expect(component.enrollmentDeadline()).toBe('2026-03-20');
    expect(component.maxStudents()).toBe('40');
  });

  it('emits the modality and the enrollment rules that changed', () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 2, 10, 12));
    render();
    component.modality.set('HYBRID');
    component.enrollmentDeadline.set('2026-03-31');
    component.maxStudents.set('60');

    submit();

    expect(emitted).toEqual([
      { settings: { modality: 'HYBRID', enrollmentDeadline: '2026-03-31', maxStudents: 60 } },
    ]);
  });

  it('clears the enrollment period and the student limit with null', () => {
    render();
    component.enrollmentStartDate.set('');
    component.enrollmentDeadline.set('');
    component.maxStudents.set('  ');

    submit();

    expect(emitted).toEqual([
      { settings: { enrollmentStartDate: null, enrollmentDeadline: null, maxStudents: null } },
    ]);
  });

  it('shows the default invitation lifetime and alert days when the cohort stores none', () => {
    render({
      settings: { ...savedSettings, invitationLinkTtlHours: null, registrationAlertDays: null },
    });

    expect(component.invitationLinkTtlHours()).toBe('72');
    expect(component.registrationAlertDays()).toBe('7');
    expect(component.hasChanges()).toBe(false);
  });

  it('keeps the invitation defaults out of the payload when only other settings change', () => {
    render({
      settings: { ...savedSettings, invitationLinkTtlHours: null, registrationAlertDays: null },
    });
    component.shortDescription.set('Nueva descripción');

    submit();

    expect(emitted).toEqual([
      { settings: { description: 'Nueva descripción', shortDescription: 'Nueva descripción' } },
    ]);
  });

  it('emits the invitation lifetime and alert days when they change', () => {
    render();
    component.invitationLinkTtlHours.set('720');
    component.registrationAlertDays.set('10');

    submit();

    expect(emitted).toEqual([
      { settings: { invitationLinkTtlHours: 720, registrationAlertDays: 10 } },
    ]);
  });

  it('blocks an invitation lifetime out of the 1-720 range', () => {
    render();
    component.invitationLinkTtlHours.set('800');

    submit();

    expect(component.invitationLinkTtlError()).toBe('Ingresá un número entero entre 1 y 720.');
    expect(emitted).toEqual([]);
    expect(component.submitHint()).toBe('Revisá los campos marcados antes de guardar.');
  });

  it('blocks alert days out of the 1-60 range', () => {
    render();
    component.registrationAlertDays.set('90');

    submit();

    expect(component.registrationAlertDaysError()).toBe('Ingresá un número entero entre 1 y 60.');
    expect(emitted).toEqual([]);
  });

  it('discards the invitation fields back to the stored values', () => {
    render();
    component.invitationLinkTtlHours.set('24');
    component.registrationAlertDays.set('30');

    component.discard();

    expect(component.invitationLinkTtlHours()).toBe('168');
    expect(component.registrationAlertDays()).toBe('7');
    expect(component.hasChanges()).toBe(false);
  });

  it('blocks an enrollment period that closes before it opens', () => {
    render();
    component.enrollmentDeadline.set('2026-02-15');

    submit();

    expect(component.enrollmentDatesError()).toBe(
      'El cierre de la inscripción no puede ser anterior a su apertura.',
    );
    expect(emitted).toEqual([]);
  });

  describe('enrollment deadline in the past', () => {
    beforeEach(() => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date(2026, 2, 25, 12));
    });

    it('blocks moving the deadline to a day that already passed', () => {
      render();
      component.enrollmentDeadline.set('2026-03-24');

      submit();

      expect(component.enrollmentDatesError()).toBe(
        'El cierre de la inscripción no puede ser una fecha que ya pasó.',
      );
      expect(emitted).toEqual([]);
    });

    it('keeps a saved deadline that already passed valid so other settings still save', () => {
      render();
      component.modality.set('HYBRID');

      submit();

      expect(component.enrollmentDatesError()).toBe('');
      expect(emitted).toEqual([{ settings: { modality: 'HYBRID' } }]);
    });

    /** The text input of the deadline field, the one the teacher types into and leaves. */
    function deadlineInput(): HTMLInputElement {
      component.toggleSection('enrollment', true);
      fixture.detectChanges();
      const field = [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll('generic-date-field'),
      ].find(candidate =>
        candidate.querySelector('label')?.textContent?.includes('Fecha límite de inscripción'),
      );
      const input = field?.querySelector<HTMLInputElement>('input.tpi-control');
      if (!input) throw new Error('deadline input not found');
      return input;
    }

    it('does not mark an untouched saved deadline that already passed as out of range', () => {
      render();
      const input = deadlineInput();

      input.dispatchEvent(new Event('focus'));
      input.dispatchEvent(new Event('blur'));
      fixture.detectChanges();

      expect(component.enrollmentDeadlineMin()).toBe('2026-03-20');
      expect(input.getAttribute('aria-invalid')).toBeNull();
      expect(component.enrollmentDatesError()).toBe('');
    });

    it('offers today as the earliest deadline once the saved one is changed', () => {
      render();
      component.enrollmentDeadline.set('2026-04-10');

      expect(component.enrollmentDeadlineMin()).toBe('2026-03-25');
    });

    it('still refuses another past day typed over a saved deadline that passed', () => {
      render();
      component.enrollmentDeadline.set('2026-03-22');
      const input = deadlineInput();

      input.dispatchEvent(new Event('blur'));
      fixture.detectChanges();

      expect(input.getAttribute('aria-invalid')).toBe('true');
      expect(component.enrollmentDatesError()).toBe(
        'El cierre de la inscripción no puede ser una fecha que ya pasó.',
      );
    });

    it('keeps the enrollment opening as the floor when it is later than today', () => {
      render();
      component.enrollmentStartDate.set('2026-04-01');
      component.enrollmentDeadline.set('2026-04-10');

      expect(component.enrollmentDeadlineMin()).toBe('2026-04-01');
    });
  });

  it('blocks an enrollment period that closes after the cohort ends', () => {
    render();
    component.enrollmentDeadline.set('2026-08-01');

    submit();

    expect(component.enrollmentDatesError()).toBe(
      'La inscripción tiene que cerrar antes de que termine la cursada.',
    );
    expect(emitted).toEqual([]);
  });

  it('blocks a student limit that is not an integer between 1 and 350', () => {
    render();

    for (const value of ['0', '351', '12.5', 'abc']) {
      component.maxStudents.set(value);
      submit();

      expect(component.maxStudentsError()).toBe('Ingresá un número entero entre 1 y 350.');
    }
    expect(emitted).toEqual([]);
  });

  it('discards the pending enrollment changes', () => {
    render();
    component.modality.set('VIRTUAL');
    component.enrollmentStartDate.set('2026-02-01');
    component.maxStudents.set('10');

    component.discard();

    expect(component.modality()).toBe('PRESENTIAL');
    expect(component.enrollmentStartDate()).toBe('2026-03-01');
    expect(component.maxStudents()).toBe('40');
    expect(component.hasChanges()).toBe(false);
  });

  it('edits the schedule and the classroom saved at creation', () => {
    render();
    expect(component.startTime()).toBe('18:30');
    expect(component.classroom()).toBe('Aula 304');

    component.endTime.set('23:00');
    component.classroom.set('  Aula 101  ');
    submit();

    expect(emitted).toEqual([{ settings: { endTime: '23:00', classroom: 'Aula 101' } }]);
  });

  it('blocks a schedule that ends before it starts', () => {
    render();
    component.endTime.set('17:00');

    submit();

    expect(component.timesError()).toBe('El horario de fin tiene que ser posterior al de inicio.');
    expect(emitted).toEqual([]);
  });

  it('blocks a classroom longer than the backend limit', () => {
    render();
    component.classroom.set('x'.repeat(201));

    submit();

    expect(component.classroomError()).toBe('Usá como máximo 200 caracteres.');
    expect(emitted).toEqual([]);
  });

  it('initializes color from saved settings', () => {
    render({ settings: { ...savedSettings, color: '#123456' } });

    expect(component.color()).toBe('#123456');
  });

  it('shows both descriptions as textareas with a character counter', () => {
    render();

    const counters = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('generic-textarea .count'),
    ).map(counter => counter.textContent?.replace(/\s+/g, ' ').trim() ?? '');

    expect(counters.some(counter => counter.includes('150'))).toBe(true);
    expect(counters.some(counter => counter.includes('1500'))).toBe(true);
  });

  it('lets the long description be emptied without bringing the short one back', () => {
    render();
    component.longDescription.set('');

    submit();

    expect(emitted).toEqual([{ settings: { longDescription: null } }]);
  });

  it('edits and emits changes for shortDescription and longDescription', () => {
    render();
    component.shortDescription.set('Nueva desc corta');
    component.longDescription.set('Nueva desc larga');
    submit();

    expect(emitted[0].settings?.shortDescription).toBe('Nueva desc corta');
    expect(emitted[0].settings?.longDescription).toBe('Nueva desc larga');
  });

  it('starts with every section closed and keeps a single section open', () => {
    render();
    expect(component.openSection()).toBeNull();

    component.toggleSection('general', true);
    component.toggleSection('schedule', true);
    expect(component.openSection()).toBe('schedule');

    // The section that was replaced reports its close afterwards; it must not close the new one.
    component.toggleSection('general', false);
    expect(component.openSection()).toBe('schedule');

    component.toggleSection('schedule', false);
    expect(component.openSection()).toBeNull();
  });

  it('renders the sections in order', () => {
    render();
    const sections = Array.from(
      (fixture.nativeElement as HTMLElement).querySelectorAll('app-cohort-settings-section'),
    ).map(section => section.getAttribute('data-section'));

    expect(sections).toEqual([
      'general',
      'appearance',
      'schedule',
      'enrollment',
      'links',
      'streaks',
      'integrations',
      'danger',
    ]);
  });

  it('summarizes each section with the values typed in the form', () => {
    fixture.componentRef.setInput('connectedGroups', 1);
    fixture.componentRef.setInput('gitConnected', true);
    render();

    expect(component.summaries().general).toBe(
      'Comisión 1 · Programación IV · Visible para: profesores y alumnos · 2 etiquetas',
    );
    expect(component.summaries().appearance).toBe('Color: Personalizado (#3A86FF)');
    expect(component.summaries().schedule).toBe(
      'Modalidad: Presencial · Fechas: 01/04/2026–31/07/2026 · Horario: 18:30–22:30',
    );
    expect(component.summaries().enrollment).toContain('Cupo: 40');
    expect(component.summaries().links).toBe('Sin enlaces configurados');
    expect(component.summaries().integrations).toBe('2 servicios conectados');

    component.modality.set('HYBRID');
    component.color.set('#f59e0b');

    expect(component.summaries().schedule).toContain('Modalidad: Híbrida');
    expect(component.summaries().appearance).toContain('Color: Oro Épico (#F59E0B)');
  });

  it('marks the sections that hold unsaved changes in their summary', () => {
    render();
    component.endDate.set('2026-08-15');

    expect([...component.changedSections()]).toEqual(['schedule']);
    expect(component.summaries().schedule).toMatch(/^Modificado · /);
    expect(component.summaries().general).not.toContain('Modificado');
  });

  it('opens the section holding an invalid field when saving', () => {
    render();
    component.registrationAlertDays.set('90');

    submit();

    expect(component.openSection()).toBe('enrollment');
  });

  it('tells in the save bar that there are unsaved changes and only then enables saving', () => {
    const saveButton = (): HTMLButtonElement =>
      (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        '.save-bar .actions button',
      )[1];
    render();
    expect(saveStatus()).toBe('Sin cambios');
    expect(saveButton().disabled).toBe(true);

    component.displayName.set('Otra');
    fixture.detectChanges();

    expect(saveStatus()).toBe('Tenés 1 cambio sin guardar');
    expect(saveButton().disabled).toBe(false);
  });

  it('shows the save result next to the save bar and hides the bar when read-only', () => {
    fixture.componentRef.setInput('saveError', 'No tenés permiso para modificar este curso.');
    render();
    // A failed save is a danger callout above the bar, not a line of the status text.
    expect(saveErrorCallout()).toContain('No tenés permiso para modificar este curso.');

    fixture.componentRef.setInput('saveError', '');
    fixture.componentRef.setInput('saveSuccess', true);
    fixture.detectChanges();
    expect(saveStatus()).toBe('Cambios guardados');

    render({ readOnly: true });
    expect((fixture.nativeElement as HTMLElement).querySelector('.save-bar')).toBeNull();
  });

  it('does not render the AI section in course settings', () => {
    render();
    expect((fixture.nativeElement as HTMLElement).querySelector('[data-section="ai"]')).toBeNull();
  });

  it('never sends the legacy Git organization when another setting changes', () => {
    render();
    component.classroom.set('Aula 305');
    submit();

    expect(emitted).toEqual([{ settings: { classroom: 'Aula 305' } }]);
    expect(emitted[0].settings?.gitOrganization).toBeUndefined();
    expect((emitted[0] as Record<string, unknown>)['organization']).toBeUndefined();
  });

  it('counts the Git integration from the canonical linked input', () => {
    fixture.componentRef.setInput('gitConnected', true);
    render();

    expect(component.summaries().integrations).toBe('1 servicio conectado');
  });

  describe('change count', () => {
    it('starts at zero and says there are no changes', () => {
      render();

      expect(component.changeCount()).toBe(0);
      expect(saveStatus()).toBe('Sin cambios');
    });

    it('counts one change in singular and several in plural', () => {
      render();
      component.displayName.set('Otra');
      fixture.detectChanges();
      expect(component.changeCount()).toBe(1);
      expect(saveStatus()).toBe('Tenés 1 cambio sin guardar');

      component.endDate.set('2026-08-15');
      component.classroom.set('Aula 305');
      fixture.detectChanges();
      expect(component.changeCount()).toBe(3);
      expect(saveStatus()).toBe('Tenés 3 cambios sin guardar');
    });

    it('goes back to zero when a field is typed back to its saved value', () => {
      render();
      component.classroom.set('Aula 305');
      component.classroom.set('Aula 304');

      expect(component.changeCount()).toBe(0);
      expect(component.hasChanges()).toBe(false);
    });

    it('counts the short description once although its legacy copy is sent too', () => {
      render();
      component.shortDescription.set('Lunes y miércoles');

      expect(component.changes().settings?.shortDescription).toBe('Lunes y miércoles');
      expect(component.changeCount()).toBe(1);
    });

    it('does not count the default invitation values the professor never touched', () => {
      render({
        settings: { ...savedSettings, invitationLinkTtlHours: null, registrationAlertDays: null },
      });

      expect(component.changeCount()).toBe(0);
    });

    it('ignores spaces around a value that did not change', () => {
      render();
      component.displayName.set('  Comisión 1  ');

      expect(component.changeCount()).toBe(0);
    });

    it('goes back to zero after discarding', () => {
      render();
      component.displayName.set('Otra');
      component.maxStudents.set('20');

      component.discard();
      fixture.detectChanges();

      expect(component.changeCount()).toBe(0);
      expect(saveStatus()).toBe('Sin cambios');
    });

    it('builds the plural label from the count', () => {
      render();
      component.displayName.set('Otra');
      component.classroom.set('Aula 305');

      expect(component.changeCountLabel()).toBe('Tenés 2 cambios sin guardar');
    });
  });

  describe('an initial section asked by a link', () => {
    it('opens that section on the first render', () => {
      fixture.componentRef.setInput('initialSection', 'integrations');
      render();
      expect(component.openSection()).toBe('integrations');
    });

    it('keeps every section closed when no section is asked', () => {
      render();
      expect(component.openSection()).toBeNull();
    });
  });

  describe('section indicators', () => {
    function section(id: string): HTMLElement {
      return (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>(
        `app-cohort-settings-section[data-section="${id}"]`,
      )!;
    }

    it('marks only the section that holds the change', () => {
      render();
      component.classroom.set('Aula 305');
      fixture.detectChanges();

      expect(component.sectionState('schedule')).toBe('modified');
      expect(section('schedule').classList).toContain('is-modified');
      expect(section('general').classList).not.toContain('is-modified');
      expect(section('enrollment').classList).not.toContain('is-modified');
    });

    it('marks no section while nothing changed', () => {
      render();
      const marked = [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll(
          'app-cohort-settings-section.is-modified, app-cohort-settings-section.is-invalid',
        ),
      ];

      expect(marked).toEqual([]);
    });

    it('shows an invalid field over a pending change in the same section', () => {
      render();
      component.maxStudents.set('999');
      fixture.detectChanges();

      expect(component.sectionState('enrollment')).toBe('invalid');
      expect(section('enrollment').classList).toContain('is-invalid');
      expect(section('enrollment').classList).not.toContain('is-modified');
      expect(component.summaries().enrollment).toMatch(/^Con errores · /);
    });

    it('clears the error mark once the field is fixed and keeps the change mark', () => {
      render();
      component.maxStudents.set('999');
      component.maxStudents.set('30');
      fixture.detectChanges();

      expect(component.sectionState('enrollment')).toBe('modified');
      expect(section('enrollment').classList).not.toContain('is-invalid');
    });

    it('marks an invalid field even when it holds no change', () => {
      render({ settings: { ...savedSettings, startTime: '22:30', endTime: '18:30' } });

      expect(component.changeCount()).toBe(0);
      expect(component.sectionState('schedule')).toBe('invalid');
    });

    it('marks every section that holds an error', () => {
      render();
      component.displayName.set('x'.repeat(51));
      component.registrationAlertDays.set('0');

      expect([...component.invalidSections()]).toEqual(['general', 'enrollment']);
    });

    it('draws the danger zone in its own tone and never marks it', () => {
      render();
      component.displayName.set('x'.repeat(51));
      fixture.detectChanges();

      expect(section('danger').classList).toContain('is-danger');
      expect(section('danger').classList).not.toContain('is-invalid');
      expect(section('danger').classList).not.toContain('is-modified');
    });
  });

  describe('saving with invalid fields', () => {
    it('opens the first invalid section in display order and does not emit', () => {
      render();
      component.registrationAlertDays.set('90');
      component.maxStudents.set('0');

      submit();

      expect(component.openSection()).toBe('enrollment');
      expect(emitted).toEqual([]);
      expect(component.submitHint()).not.toBe('');
    });

    it('moves from the open section to the one with the error', () => {
      render();
      component.toggleSection('appearance', true);
      component.displayName.set('x'.repeat(51));

      submit();

      expect(component.openSection()).toBe('general');
    });

    it('never opens the danger zone when saving fails', () => {
      render();
      component.toggleSection('danger', true);
      component.endTime.set('17:00');

      submit();

      expect(component.openSection()).toBe('schedule');
    });

    it('focuses the invalid field inside the opened section', async () => {
      render();
      document.body.appendChild(fixture.nativeElement as HTMLElement);
      component.maxStudents.set('abc');
      fixture.detectChanges();

      submit();
      fixture.detectChanges();
      await fixture.whenStable();

      const active = document.activeElement as HTMLElement | null;
      expect(active?.closest('[data-section="enrollment"]')).toBeTruthy();
      (fixture.nativeElement as HTMLElement).remove();
    });

    it('saves normally once the errors are fixed', () => {
      render();
      component.maxStudents.set('0');
      submit();
      component.maxStudents.set('25');

      submit();

      expect(emitted).toEqual([{ settings: { maxStudents: 25 } }]);
      expect(component.submitHint()).toBe('');
    });
  });

  describe('save bar buttons', () => {
    function buttons(): HTMLButtonElement[] {
      return [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          '.save-bar .actions button',
        ),
      ];
    }

    it('disables discard and save without changes', () => {
      render();

      expect(buttons().map(button => button.disabled)).toEqual([true, true]);
    });

    it('shows save filled with the accent and discard as secondary', () => {
      render();
      component.displayName.set('Otra');
      fixture.detectChanges();
      const [discard, save] = buttons();

      expect(discard.disabled).toBe(false);
      expect(save.disabled).toBe(false);
      expect(save.className).toContain('primary');
      expect(discard.className).toContain('ghost');
    });

    it('disables both buttons while saving even with changes', () => {
      render();
      component.displayName.set('Otra');
      render({ submitting: true });

      expect(buttons().map(button => button.disabled)).toEqual([true, true]);
      expect(buttons()[1].textContent).toContain('Guardando');
    });

    it('keeps the change count while the save error is shown above the bar', () => {
      fixture.componentRef.setInput('saveError', 'No se pudo guardar.');
      render();
      component.displayName.set('Otra');
      fixture.detectChanges();

      expect(saveErrorCallout()).toContain('No se pudo guardar.');
      expect(saveStatus()).toBe('Tenés 1 cambio sin guardar');
    });
  });

  describe('labeled summaries', () => {
    it('tells who can see a private course', () => {
      render({ settings: { ...savedSettings, visibility: 'PRIVATE', tags: [] } });

      expect(component.summaries().general).toBe(
        'Comisión 1 · Programación IV · Visible para: profesores',
      );
    });

    it('falls back to the course name when the display name is empty', () => {
      render({ settings: { ...savedSettings, displayName: '', tags: [] } });

      expect(component.summaries().general).toBe(
        'Programación IV · Visible para: profesores y alumnos',
      );
    });

    it('says the color is not customized when there is none', () => {
      render({ settings: { ...savedSettings, color: '' } });

      expect(component.summaries().appearance).toBe('Color: sin personalizar');
    });

    it('leaves out the schedule parts that are not loaded', () => {
      render({ settings: { ...savedSettings, modality: '', startTime: '', endTime: '' } });

      expect(component.summaries().schedule).toBe('Fechas: 01/04/2026–31/07/2026');
    });

    it('follows the date pattern the admin configures, without shifting the day by zone', () => {
      render({ settings: { ...savedSettings, modality: '', startTime: '', endTime: '' } });
      const settings = TestBed.inject(SystemSettingsService) as unknown as SystemSettingsStub;

      settings.settings.update(current => ({
        ...current,
        dateTimeFormat: 'yyyy-MM-dd HH:mm',
        timeZone: 'Pacific/Kiritimati',
      }));

      expect(component.summaries().schedule).toBe('Fechas: 2026-04-01–2026-07-31');
    });

    it('labels the enrollment status and the capacity', () => {
      render({
        settings: { ...savedSettings, enrollmentStartDate: '', enrollmentDeadline: '' },
      });

      expect(component.summaries().enrollment).toBe('Inscripción: abierta · Cupo: 40');
    });

    it('leaves the capacity out while it is not a valid number', () => {
      render({
        settings: { ...savedSettings, enrollmentStartDate: '', enrollmentDeadline: '' },
      });
      component.maxStudents.set('abc');

      expect(component.summaries().enrollment).toBe('Con errores · Inscripción: abierta');
    });

    it('labels the closed enrollment', () => {
      render({
        settings: {
          ...savedSettings,
          enrollmentStartDate: '2020-01-01',
          enrollmentDeadline: '2020-02-01',
        },
      });

      expect(component.summaries().enrollment).toContain('Inscripción: cerrada');
    });
  });
});

describe('CohortSettingsFormComponent in English', () => {
  it('labels the summaries and the save bar in English', async () => {
    await TestBed.configureTestingModule({
      imports: [CohortSettingsFormComponent],
      providers: [provideEnglishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    const fixture = TestBed.createComponent(CohortSettingsFormComponent);
    const component = fixture.componentInstance;
    fixture.componentRef.setInput('settings', {
      ...readCohortSettings({
        displayName: 'Section 1',
        visibility: 'PRIVATE',
        modality: 'VIRTUAL',
      }),
    });
    fixture.componentRef.setInput('initialStartDate', '2026-04-01');
    fixture.componentRef.setInput('initialEndDate', '2026-07-31');
    fixture.detectChanges();

    expect(component.summaries().general).toBe('Section 1 · Visible to: professors');
    expect(component.summaries().schedule).toContain('Modality: ');
    expect(component.changeCountLabel()).toBe('You have 0 unsaved changes');

    component.displayName.set('Section 2');
    fixture.detectChanges();

    expect(component.summaries().general).toMatch(/^Modified · /);
    expect(component.changeCountLabel()).toBe('You have 1 unsaved change');
  });
});

describe('CohortSettingsFormComponent subject', () => {
  let fixture: ComponentFixture<CohortSettingsFormComponent>;
  let component: CohortSettingsFormComponent;
  let emitted: UpdateCohortConfigurationRequest[];

  const subjects: CourseBaseResponse[] = [
    { id: 'base-prog', institutionId: 'inst-1', name: 'Programación IV', createdAt: '2026-01-01' },
    { id: 'base-eng', institutionId: 'inst-1', name: 'Inglés I', createdAt: '2026-01-01' },
    { id: 'base-arq', institutionId: 'inst-1', name: 'Arquitectura', createdAt: '2026-01-01' },
  ];

  function render(
    inputs: {
      courseBases?: CourseBaseResponse[];
      currentId?: string;
      currentName?: string;
      displayName?: string;
      readOnly?: boolean;
      unavailable?: boolean;
      loading?: boolean;
    } = {},
  ): void {
    fixture.componentRef.setInput(
      'settings',
      readCohortSettings({ displayName: inputs.displayName ?? '' }),
    );
    fixture.componentRef.setInput('initialStartDate', '2026-04-01');
    fixture.componentRef.setInput('initialEndDate', '2026-07-31');
    fixture.componentRef.setInput('courseBaseName', inputs.currentName ?? 'Programación IV');
    fixture.componentRef.setInput('initialCourseBaseId', inputs.currentId ?? 'base-prog');
    fixture.componentRef.setInput('courseBases', inputs.courseBases ?? subjects);
    fixture.componentRef.setInput('courseBasesUnavailable', inputs.unavailable ?? false);
    fixture.componentRef.setInput('courseBasesLoading', inputs.loading ?? false);
    fixture.componentRef.setInput('readOnly', inputs.readOnly ?? false);
    fixture.detectChanges();
  }

  function subjectSelect(): HTMLSelectElement {
    return (fixture.nativeElement as HTMLElement).querySelector('.subject-select select')!;
  }

  function retryButton(): HTMLButtonElement | null {
    return (fixture.nativeElement as HTMLElement).querySelector(
      '.three-columns generic-button button',
    );
  }

  function subjectField(): string {
    return (
      (fixture.nativeElement as HTMLElement)
        .querySelector('.subject-select')
        ?.textContent?.replace(/\s+/g, ' ')
        .trim() ?? ''
    );
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CohortSettingsFormComponent],
      providers: [provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortSettingsFormComponent);
    component = fixture.componentInstance;
    emitted = [];
    component.saved.subscribe(changes => emitted.push(changes));
  });

  it('offers the active subjects sorted by name, starting on the current one', () => {
    render();

    expect(component.subjectOptions().map(option => option.label)).toEqual([
      'Arquitectura',
      'Inglés I',
      'Programación IV',
    ]);
    expect(component.courseBaseId()).toBe('base-prog');
    expect(component.hasChanges()).toBe(false);
  });

  it('keeps a deactivated current subject as the first option', () => {
    render({ currentId: 'base-old', currentName: 'Programación III' });

    expect(component.subjectOptions()[0]).toEqual({
      value: 'base-old',
      label: 'Programación III',
    });
    expect(component.subjectOptions().length).toBe(4);
    expect(component.hasChanges()).toBe(false);
  });

  it('sends the new subject and marks the general section as modified', () => {
    render();
    component.courseBaseId.set('base-eng');
    fixture.detectChanges();

    expect(component.sectionState('general')).toBe('modified');
    expect(component.changeCount()).toBe(1);

    component.submit();

    expect(emitted).toEqual([{ courseBaseId: 'base-eng' }]);
  });

  it('sends the subject together with the other changes', () => {
    render();
    component.courseBaseId.set('base-arq');
    component.endDate.set('2026-08-15');

    component.submit();

    expect(emitted).toEqual([{ courseBaseId: 'base-arq', endDate: '2026-08-15' }]);
  });

  it('sends nothing when the current subject is picked again', () => {
    render();
    component.courseBaseId.set('base-eng');
    component.courseBaseId.set('base-prog');

    expect(component.hasChanges()).toBe(false);
    expect(component.changes()).toEqual({});
  });

  it('tells what moving the course keeps, naming the subject picked', () => {
    render();

    expect(subjectField()).toContain('Materia');
    expect(subjectField()).toContain('Se mantienen sus alumnos, profesores y contenido.');

    component.courseBaseId.set('base-eng');
    fixture.detectChanges();

    expect(subjectField()).toContain('el curso pasa a «Inglés I»');
  });

  it('uses the subject picked in the summary when the course has no display name', () => {
    render();
    component.courseBaseId.set('base-eng');
    fixture.detectChanges();

    expect(component.subjectName()).toBe('Inglés I');
    expect(component.summaries().general).toContain('Inglés I');
  });

  it('shows the subject picked beside the display name in the summary', () => {
    render({ displayName: 'Comisión 1' });
    component.courseBaseId.set('base-eng');
    fixture.detectChanges();

    expect(component.summaries().general).toContain('Comisión 1 · Inglés I');
  });

  it('restores the saved subject when the changes are discarded', () => {
    render();
    component.courseBaseId.set('base-eng');

    component.discard();

    expect(component.courseBaseId()).toBe('base-prog');
    expect(component.hasChanges()).toBe(false);
  });

  it('cannot be changed while the course is read only', () => {
    render({ readOnly: true });

    expect(subjectSelect().disabled).toBe(true);
  });

  it('explains that only the current subject is offered when the list could not be read', () => {
    render({ courseBases: [], unavailable: true });

    expect(component.subjectOptions()).toEqual([{ value: 'base-prog', label: 'Programación IV' }]);
    expect(subjectSelect().disabled).toBe(true);
    expect(subjectField()).toContain('No pudimos cargar las materias.');
  });

  it('offers to read the subjects again after they failed', () => {
    render({ courseBases: [], unavailable: true });
    let retries = 0;
    component.subjectsRetry.subscribe(() => retries++);

    retryButton()!.click();

    expect(retries).toBe(1);
  });

  it('offers no retry while the subjects are fine or the course is read only', () => {
    render();
    expect(retryButton()).toBeNull();

    render({ courseBases: [], unavailable: true, readOnly: true });
    expect(retryButton()).toBeNull();
  });

  it('says it is reading the subjects and waits for them', () => {
    render({ courseBases: [], loading: true });

    expect(subjectSelect().disabled).toBe(true);
    expect(subjectField()).toContain('Buscando las materias…');
  });

  it('is enabled when there is another subject to pick', () => {
    render();

    expect(subjectSelect().disabled).toBe(false);
  });
});
