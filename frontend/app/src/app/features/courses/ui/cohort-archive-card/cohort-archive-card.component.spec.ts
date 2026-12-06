import { ComponentFixture, TestBed } from '@angular/core/testing';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { CohortStatus } from '../../data-access/course-cohort.models';
import { CohortArchiveCardComponent } from './cohort-archive-card.component';

describe('CohortArchiveCardComponent', () => {
  let fixture: ComponentFixture<CohortArchiveCardComponent>;
  let component: CohortArchiveCardComponent;

  function render(inputs: {
    status?: CohortStatus;
    canWrite?: boolean;
    endsInFuture?: boolean;
    archiving?: boolean;
    archiveError?: string;
  }): void {
    fixture.componentRef.setInput('status', inputs.status ?? 'ACTIVE');
    fixture.componentRef.setInput('canWrite', inputs.canWrite ?? true);
    fixture.componentRef.setInput('endsInFuture', inputs.endsInFuture ?? false);
    fixture.componentRef.setInput('archiving', inputs.archiving ?? false);
    fixture.componentRef.setInput('archiveError', inputs.archiveError ?? '');
    fixture.componentRef.setInput('cohortName', 'Comisión 1');
    fixture.componentRef.setInput('endDate', '2026-07-31');
    fixture.detectChanges();
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      providers: [provideSpanishI18n()],
      imports: [CohortArchiveCardComponent],
    }).compileComponents();
    fixture = TestBed.createComponent(CohortArchiveCardComponent);
    component = fixture.componentInstance;
  });

  it('explains what archiving means next to the card title, not inside it', () => {
    render({});
    const host = fixture.nativeElement as HTMLElement;
    const labels = [...host.querySelectorAll('.card-title app-help-hint button')].map(button =>
      button.getAttribute('aria-label'),
    );

    expect(labels).toEqual(['Ayuda: Archivar curso']);
    expect(host.querySelector('h3 app-help-hint')).toBeNull();
  });

  it('offers the way to the final status card when that is what the archive lacks', () => {
    const asked: unknown[] = [];
    component.goToFinalStatus.subscribe(() => asked.push(true));
    fixture.componentRef.setInput('finalStatusMissing', true);
    render({ archiveError: 'Hay alumnos sin situación académica final.' });

    const goTo = [...(fixture.nativeElement as HTMLElement).querySelectorAll('button')].find(
      button => button.textContent?.includes('Cargar situación final'),
    );
    goTo?.click();

    expect(asked.length).toBe(1);
  });

  it('does not offer that way for another refusal', () => {
    render({ archiveError: 'Hay solicitudes pendientes.' });

    expect(text()).not.toContain('Cargar situación final');
  });

  it('lets a user with write access archive an active cohort', () => {
    render({});

    expect(component.archiveDisabled()).toBe(false);
    component.openConfirmation();

    expect(component.confirmationOpen()).toBe(true);
    expect(component.confirmDisabled()).toBe(false);
  });

  it('lists every requirement checked by the backend', () => {
    render({});

    expect(text()).toContain('El curso debe estar activo.');
    expect(text()).toContain('solicitudes de matrícula pendientes');
    expect(text()).toContain('situación académica final');
    expect(text()).toContain('Cuestionarios bloqueantes entregados');
    expect(text()).toContain('sin desafíos abiertos');
    expect(text()).toContain('Sin intentos esperando nota en el evaluador.');
  });

  it('does not let a read-only user archive', () => {
    render({ canWrite: false });

    component.openConfirmation();

    expect(component.archiveDisabled()).toBe(true);
    expect(component.confirmationOpen()).toBe(false);
    expect(text()).toContain('Solo un Gestor o un profesor con permiso de edición');
  });

  const closedStatuses: readonly (readonly [CohortStatus, string])[] = [
    ['DRAFT', 'Solo se puede archivar un curso activo.'],
    ['ARCHIVED', 'El curso ya está archivado.'],
  ];

  for (const [status, hint] of closedStatuses) {
    it(`does not archive a ${status} cohort`, () => {
      render({ status });

      expect(component.archiveDisabled()).toBe(true);
      expect(text()).toContain(hint);
    });
  }

  it('asks for an extra acknowledgement while the course has not ended (CA5)', () => {
    render({ endsInFuture: true });
    component.openConfirmation();
    fixture.detectChanges();

    expect(document.body.textContent).toContain('La cursada todavía no terminó');
    expect(component.earlyArchiveWarning()).toBe(
      'La fecha de fin es el 31/07/2026. Si archivás ahora, el curso se cierra antes de tiempo.',
    );
    expect(component.confirmDisabled()).toBe(true);

    component.earlyArchiveAcknowledged.set(true);

    expect(component.confirmDisabled()).toBe(false);
  });

  it('names the cohort in the confirmation, or falls back when it has no name', () => {
    render({});
    expect(component.confirmationQuestion()).toBe('¿Confirmás que querés archivar «Comisión 1»?');

    fixture.componentRef.setInput('cohortName', '');
    expect(component.confirmationQuestion()).toBe('¿Confirmás que querés archivar este curso?');

    fixture.componentRef.setInput('cohortName', null);
    expect(component.confirmationQuestion()).toBe('¿Confirmás que querés archivar este curso?');
  });

  it('resets the acknowledgement every time the confirmation opens', () => {
    render({ endsInFuture: true });
    component.openConfirmation();
    component.earlyArchiveAcknowledged.set(true);
    component.closeConfirmation();

    component.openConfirmation();

    expect(component.confirmDisabled()).toBe(true);
  });

  it('emits the archive and keeps the confirmation open while it is in flight', () => {
    render({});
    const emitted: unknown[] = [];
    component.archive.subscribe(() => emitted.push(true));
    component.openConfirmation();
    fixture.detectChanges();

    [...document.body.querySelectorAll<HTMLButtonElement>('[role="alertdialog"] button')]
      .find(button => button.textContent?.trim() === 'Confirmar archivado')
      ?.click();
    expect(emitted.length).toBe(1);

    fixture.componentRef.setInput('archiving', true);
    component.closeConfirmation();

    expect(component.confirmationOpen()).toBe(true);
    expect(component.confirmDisabled()).toBe(true);
  });

  it('shows why the cohort cannot be archived inside the confirmation modal', () => {
    render({
      archiveError:
        'Hay solicitudes de matrícula pendientes. Aprobalas o rechazalas antes de archivar.',
    });
    component.openConfirmation();
    fixture.detectChanges();

    expect(document.body.textContent).toContain('No se pudo archivar el curso');
    expect(document.body.textContent).toContain('Hay solicitudes de matrícula pendientes');
  });

  it('shows why the cohort cannot be archived on the card when confirmation is closed', () => {
    render({
      archiveError:
        'Hay alumnos sin situación académica final. Cargala para todos antes de archivar.',
    });
    fixture.detectChanges();

    expect(text()).toContain('No se pudo archivar el curso');
    expect(text()).toContain('Hay alumnos sin situación académica final');
  });
});
