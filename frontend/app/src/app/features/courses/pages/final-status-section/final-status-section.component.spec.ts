import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseCohortDetail } from '../../data-access/cohort-detail.models';
import { CoursesService } from '../../data-access/courses.service';
import { EnrollmentResponse, FinalAcademicStatusItem } from '../../data-access/enrollment.models';
import { CohortFinalStatusCardComponent } from '../../ui/cohort-final-status-card/cohort-final-status-card.component';
import { FinalStatusSectionComponent } from './final-status-section.component';

function enrollment(id: string, extra: Partial<EnrollmentResponse> = {}): EnrollmentResponse {
  return {
    id,
    courseCohortId: 'cohort-1',
    studentId: `student-${id}`,
    studentNumber: `4${id}`,
    status: 'VALIDATED',
    enrollmentType: 'INVITATION',
    active: true,
    createdAt: '2026-03-01T00:00:00Z',
    ...extra,
  };
}

describe('FinalStatusSectionComponent', () => {
  let fixture: ComponentFixture<FinalStatusSectionComponent>;
  let component: FinalStatusSectionComponent;
  let facade: CohortContextFacade;
  const service = {
    getValidatedEnrollments: vi.fn<(id: string) => Observable<EnrollmentResponse[]>>(),
    setFinalAcademicStatuses:
      vi.fn<(id: string, items: FinalAcademicStatusItem[]) => Observable<EnrollmentResponse[]>>(),
  };

  const cohort: CourseCohortDetail = {
    id: 'cohort-1',
    courseBaseId: 'base-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-04-01',
    endDate: '2026-07-31',
    professorRole: 'PROFESSOR',
    settings: { displayName: 'Comisión 1', maxStudents: 40 },
  };

  function setContext(status: CourseCohortDetail['status'], canWrite: boolean): void {
    facade.setCohort({ ...cohort, status });
    facade.setMembership({
      courseCohortId: cohort.id,
      role: canWrite ? 'PROFESSOR' : 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite,
    });
  }

  function render(inputs: { mode?: 'panel' | 'link'; openOnArrival?: boolean } = {}): HTMLElement {
    fixture = TestBed.createComponent(FinalStatusSectionComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('mode', inputs.mode ?? 'panel');
    fixture.componentRef.setInput('openOnArrival', inputs.openOnArrival ?? false);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  beforeEach(async () => {
    service.getValidatedEnrollments.mockReset();
    service.setFinalAcademicStatuses.mockReset();
    service.getValidatedEnrollments.mockReturnValue(
      of([enrollment('a'), enrollment('b', { finalAcademicStatus: 'REGULAR' })]),
    );
    await TestBed.configureTestingModule({
      imports: [FinalStatusSectionComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        CohortContextFacade,
        { provide: CoursesService, useValue: service },
      ],
    }).compileComponents();
    facade = TestBed.inject(CohortContextFacade);
    setContext('ACTIVE', true);
  });

  it('counts every validated student and opens the panel from the button', () => {
    const host = render();

    expect(service.getValidatedEnrollments).toHaveBeenCalledWith('cohort-1');
    expect(host.textContent).toContain('falta 1 de 2 alumnos');
    expect(component.panelOpen()).toBe(false);

    host.querySelector<HTMLButtonElement>('app-final-status-summary .action button')?.click();
    fixture.detectChanges();

    expect(component.panelOpen()).toBe(true);
  });

  it('opens the panel on arrival from the archive', () => {
    const host = render({ openOnArrival: true });

    expect(component.panelOpen()).toBe(true);
    expect(host.querySelector('generic-drawer [footer].final-status-actions')).not.toBeNull();
    expect(host.querySelector('app-cohort-final-status-card .card-footer-action')).toBeNull();
  });

  it('keeps cancel and save in the drawer footer and wires both actions', () => {
    const host = render({ openOnArrival: true });
    const footer = host.querySelector<HTMLElement>('generic-drawer [footer]')!;
    const buttons = (): HTMLButtonElement[] => [...footer.querySelectorAll('button')];

    expect(buttons()[1].disabled).toBe(true);
    const card = fixture.debugElement.query(By.directive(CohortFinalStatusCardComponent));
    (card.componentInstance as CohortFinalStatusCardComponent).choose('a', 'PROMOTED');
    fixture.detectChanges();

    expect(footer.textContent).toContain('Cambios sin guardar: 1.');
    expect(buttons()[1].disabled).toBe(false);
    service.setFinalAcademicStatuses.mockReturnValueOnce(
      of([enrollment('a', { finalAcademicStatus: 'PROMOTED' })]),
    );
    buttons()[1].click();
    fixture.detectChanges();
    expect(service.setFinalAcademicStatuses).toHaveBeenCalledWith('cohort-1', [
      { enrollmentId: 'a', finalAcademicStatus: 'PROMOTED' },
    ]);

    buttons()[0].click();
    fixture.detectChanges();
    expect(component.panelOpen()).toBe(false);
  });

  it('links to the grades page in link mode, with no panel', () => {
    const host = render({ mode: 'link' });

    expect(host.querySelector('app-final-status-summary a')?.getAttribute('href')).toBe(
      '/courses/cohort-1/grades?finalStatus=open',
    );
    expect(host.querySelector('generic-drawer')).toBeNull();
  });

  it('reads nothing and shows nothing without write access', () => {
    setContext('ACTIVE', false);
    const host = render();

    expect(service.getValidatedEnrollments).not.toHaveBeenCalled();
    expect(host.textContent?.trim()).toBe('');
  });

  it('reads nothing once the course is archived', () => {
    setContext('ARCHIVED', true);
    render();

    expect(service.getValidatedEnrollments).not.toHaveBeenCalled();
  });

  it('shows nothing for a course without approved students', () => {
    service.getValidatedEnrollments.mockReturnValue(of([]));
    const host = render();

    expect(host.querySelector('app-final-status-summary')).toBeNull();
  });

  it('says it could not count when the read fails', () => {
    service.getValidatedEnrollments.mockReturnValue(
      throwError(() => new HttpErrorResponse({ status: 0 })),
    );
    const host = render();

    expect(host.textContent).toContain('No pudimos saber cuántos alumnos');
    expect(component.loadError()).not.toBe('');
  });

  it('saves, patches the list in place and tells the host', () => {
    const saved: unknown[] = [];
    render();
    component.saved.subscribe(() => saved.push(true));
    service.getValidatedEnrollments.mockClear();
    service.setFinalAcademicStatuses.mockReturnValueOnce(
      of([enrollment('a', { finalAcademicStatus: 'PROMOTED' })]),
    );

    component.save([{ enrollmentId: 'a', finalAcademicStatus: 'PROMOTED' }]);
    fixture.detectChanges();

    expect(service.setFinalAcademicStatuses).toHaveBeenCalledWith('cohort-1', [
      { enrollmentId: 'a', finalAcademicStatus: 'PROMOTED' },
    ]);
    expect(component.missing()).toBe(0);
    // The answer carries the updated rows: no second read.
    expect(service.getValidatedEnrollments).not.toHaveBeenCalled();
    expect(
      TestBed.inject(ToastService)
        .toasts()
        .map(toast => toast.message)
        .join(' '),
    ).toContain('Se guardó la situación final.');
    expect(saved.length).toBe(1);
    expect(component.saving()).toBe(false);
  });

  it('keeps the refusal of the save for the panel', () => {
    render();
    service.setFinalAcademicStatuses.mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { status: 409, code: 'COURSE_ENROLLMENT_NOT_FINALIZABLE' },
          }),
      ),
    );

    component.save([{ enrollmentId: 'a', finalAcademicStatus: 'REGULAR' }]);

    expect(component.saveError()).toContain('Solo se puede cargar la situación final');
    expect(component.saving()).toBe(false);
  });

  describe('leaving with statuses picked and not saved', () => {
    function pickAStatus(): void {
      const card = fixture.debugElement.query(By.directive(CohortFinalStatusCardComponent));
      (card.componentInstance as CohortFinalStatusCardComponent).choose('a', 'REGULAR');
      fixture.detectChanges();
    }

    it('closes the panel at once when nothing is unsaved', () => {
      render({ openOnArrival: true });

      component.requestClose();

      expect(component.panelOpen()).toBe(false);
      expect(component.discardOpen()).toBe(false);
    });

    it('asks before closing the panel, and keeps everything when the professor keeps editing', () => {
      const host = render({ openOnArrival: true });
      pickAStatus();
      expect(component.hasUnsaved()).toBe(true);

      host.querySelector<HTMLButtonElement>('generic-drawer [footer] button')!.click();
      fixture.detectChanges();
      expect(component.discardOpen()).toBe(true);
      expect(component.panelOpen()).toBe(true);

      component.keepEditing();
      expect(component.discardOpen()).toBe(false);
      expect(component.panelOpen()).toBe(true);
      expect(component.hasUnsaved()).toBe(true);
    });

    it('drops the statuses and closes the panel when the professor discards them', () => {
      render({ openOnArrival: true });
      pickAStatus();
      component.requestClose();

      component.discardChanges();

      expect(component.panelOpen()).toBe(false);
      expect(component.discardOpen()).toBe(false);
      expect(component.hasUnsaved()).toBe(false);
    });

    it('lets the page be left at once when nothing is unsaved', () => {
      render();

      expect(component.confirmLeave()).toBe(true);
    });

    it('holds the page until the professor decides: keep editing stays, discard leaves', async () => {
      render({ openOnArrival: true });
      pickAStatus();
      // The statuses live in the card, so they outlast a closed panel and still hold the page.
      component.panelOpen.set(false);
      fixture.detectChanges();

      const stay = component.confirmLeave() as Promise<boolean>;
      expect(component.discardOpen()).toBe(true);
      component.keepEditing();
      expect(await stay).toBe(false);

      const leave = component.confirmLeave() as Promise<boolean>;
      component.discardChanges();
      expect(await leave).toBe(true);
      expect(component.hasUnsaved()).toBe(false);
    });
  });
});
