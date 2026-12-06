import { HttpErrorResponse, HttpResourceRef } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Observable, of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { CourseCohortDetail } from '../../data-access/cohort-detail.models';
import {
  CohortParametersConfiguration,
  CohortParametersPatchRequest,
} from '../../data-access/cohort-parameters.models';
import { CoursesService } from '../../data-access/courses.service';
import { CohortParametersEditorComponent } from '../../ui/cohort-parameters-editor/cohort-parameters-editor.component';
import { CohortParametersPageComponent } from './cohort-parameters-page.component';

const es = spanishI18n();

class CoursesServiceStub {
  readonly reload = vi.fn<() => void>();
  readonly value = signal<CohortParametersConfiguration | undefined>(undefined);
  readonly error = signal<unknown>(null);
  readonly loading = signal(false);
  readonly requestedIds: (string | null | undefined)[] = [];
  getCohortParametersResource = vi.fn(
    (
      cohortId: () => string | null | undefined,
    ): HttpResourceRef<CohortParametersConfiguration | undefined> => {
      this.requestedIds.push(cohortId());
      // Like httpResource: value() throws while the resource is in an error state.
      return {
        value: () => {
          if (this.error()) throw new Error('Resource is currently in an error state');
          return this.value();
        },
        hasValue: () => !this.error() && this.value() !== undefined,
        isLoading: this.loading,
        error: this.error,
        reload: this.reload,
      } as unknown as HttpResourceRef<CohortParametersConfiguration | undefined>;
    },
  );
  patchCohortParameters =
    vi.fn<
      (
        id: string,
        revision: number,
        payload: CohortParametersPatchRequest,
      ) => Observable<CohortParametersConfiguration>
    >();
  restoreCohortParameter =
    vi.fn<
      (id: string, key: string, revision: number) => Observable<CohortParametersConfiguration>
    >();
}

describe('CohortParametersPageComponent', () => {
  let fixture: ComponentFixture<CohortParametersPageComponent>;
  let component: CohortParametersPageComponent;
  let facade: CohortContextFacade;
  let service: CoursesServiceStub;
  let successToast: ReturnType<typeof vi.fn>;

  const cohort: CourseCohortDetail = {
    id: 'cohort-1',
    courseBaseId: 'base-1',
    courseBaseName: 'Programación IV',
    status: 'ACTIVE',
    startDate: '2026-04-01',
    endDate: '2026-07-31',
    professorRole: 'PROFESSOR',
    settings: { displayName: 'Comisión 1' },
  };

  const saved: CohortParametersConfiguration = {
    courseCohortId: 'cohort-1',
    revision: 4,
    parameters: {
      'PAR-03': {
        value: { optional: 80, mandatory: 120 },
        globalVersion: 1,
        mode: 'OVERRIDDEN',
        overridden: true,
        basedOnGlobalVersion: 1,
        updatedBy: 'teacher',
        updatedAt: '2026-10-18T10:00:00Z',
      },
    },
  };

  const payload: CohortParametersPatchRequest = {
    parameters: { 'PAR-03': { optional: 80, mandatory: 120 } },
  };

  function withMembership(canWrite: boolean): void {
    facade.setMembership({
      courseCohortId: cohort.id,
      role: canWrite ? 'PROFESSOR' : 'PROFESSOR_READ_ONLY',
      canRead: true,
      canWrite,
    });
  }

  function editor(): CohortParametersEditorComponent | null {
    return (
      (fixture.debugElement.query(By.directive(CohortParametersEditorComponent))
        ?.componentInstance as CohortParametersEditorComponent | undefined) ?? null
    );
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  function failSaveWith(status: number): void {
    service.patchCohortParameters.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status })),
    );
    component.saveParameters(payload);
  }

  beforeEach(async () => {
    service = new CoursesServiceStub();
    successToast = vi.fn();
    await TestBed.configureTestingModule({
      imports: [CohortParametersPageComponent],
      providers: [
        provideSpanishI18n(),
        CohortContextFacade,
        { provide: ToastService, useValue: { success: successToast } },
        { provide: CoursesService, useValue: service },
      ],
    }).compileComponents();

    facade = TestBed.inject(CohortContextFacade);
    facade.setCohort(cohort);
    withMembership(true);
    service.value.set({ courseCohortId: 'cohort-1', revision: 3, parameters: {} });

    fixture = TestBed.createComponent(CohortParametersPageComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  it('reads the parameters of the current cohort and shows the editable editor', () => {
    expect(service.requestedIds).toEqual(['cohort-1']);
    expect(editor()).not.toBeNull();
    expect(editor()!.readOnly()).toBe(false);
    expect(editor()!.configuration()?.revision).toBe(3);
    expect(text()).toContain('Consultá y modificá los parámetros del curso.');
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('.parameters-page > generic-callout'),
    ).toBeNull();
    // The streaks moved to their own section of the settings screen.
    expect(
      (fixture.nativeElement as HTMLElement).querySelector('app-cohort-streak-settings-editor'),
    ).toBeNull();
  });

  it('shows nothing to edit until the cohort is loaded', () => {
    facade.setCohort(null);
    fixture.detectChanges();

    expect(editor()).toBeNull();
  });

  it('saves an override without reloading the table and announces success', () => {
    service.patchCohortParameters.mockReturnValueOnce(of(saved));

    component.saveParameters(payload);

    expect(service.patchCohortParameters).toHaveBeenCalledWith('cohort-1', 3, payload);
    expect(component.parametersConfiguration()).toEqual(saved);
    expect(service.reload).not.toHaveBeenCalled();
    expect(component.mutationSuccessVersion()).toBe(1);
    expect(successToast).toHaveBeenCalledWith(es.t('courses.parameters.saveSuccessToast'));
    expect(component.isSavingParameters()).toBe(false);
    expect(component.parametersError()).toBeNull();
  });

  it('restores a parameter to its default without reloading the resource', () => {
    const restored: CohortParametersConfiguration = { ...saved, revision: 5, parameters: {} };
    service.restoreCohortParameter.mockReturnValueOnce(of(restored));

    component.restoreParameter('PAR-03');

    expect(service.restoreCohortParameter).toHaveBeenCalledWith('cohort-1', 'PAR-03', 3);
    expect(component.parametersConfiguration()).toEqual(restored);
    expect(service.reload).not.toHaveBeenCalled();
    expect(successToast).toHaveBeenCalledWith(es.t('courses.parameters.restoreSuccessToast'));
  });

  it('wires the editor outputs to the save, restore and retry actions', () => {
    service.patchCohortParameters.mockReturnValueOnce(of(saved));
    service.restoreCohortParameter.mockReturnValueOnce(of(saved));

    editor()!.saveRequested.emit(payload);
    editor()!.restoreRequested.emit('PAR-03');
    editor()!.retryRequested.emit();

    expect(service.patchCohortParameters).toHaveBeenCalledTimes(1);
    expect(service.restoreCohortParameter).toHaveBeenCalledTimes(1);
    expect(service.reload).toHaveBeenCalledTimes(1);
  });

  it('ignores a second request while one is still saving', () => {
    const pending = new Subject<CohortParametersConfiguration>();
    service.patchCohortParameters.mockReturnValueOnce(pending);

    component.saveParameters(payload);
    fixture.detectChanges();
    component.saveParameters(payload);
    component.restoreParameter('PAR-03');

    expect(component.isSavingParameters()).toBe(true);
    expect(editor()!.saving()).toBe(true);
    expect(service.patchCohortParameters).toHaveBeenCalledTimes(1);
    expect(service.restoreCohortParameter).not.toHaveBeenCalled();

    pending.next(saved);
    pending.complete();

    expect(component.isSavingParameters()).toBe(false);
  });

  it('does not save or restore before the configuration is loaded', () => {
    service.value.set(undefined);

    component.saveParameters(payload);
    component.restoreParameter('PAR-03');

    expect(service.patchCohortParameters).not.toHaveBeenCalled();
    expect(service.restoreCohortParameter).not.toHaveBeenCalled();
  });

  it('maps each failed change to a message and keeps the editor usable', () => {
    const cases: [number, string][] = [
      [400, 'invalid'],
      [403, 'forbidden'],
      [503, 'unavailable'],
      [500, 'generic'],
    ];
    for (const [status, key] of cases) {
      failSaveWith(status);
      expect(component.parametersMutationError()).toBe(es.t(`courses.parameters.errors.${key}`));
      expect(component.isSavingParameters()).toBe(false);
    }
    expect(service.reload).not.toHaveBeenCalled();
  });

  it('reads the configuration again when the revision is stale', () => {
    failSaveWith(409);
    expect(component.parametersMutationError()).toBe(es.t('courses.parameters.errors.conflict'));

    service.restoreCohortParameter.mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 428 })),
    );
    component.restoreParameter('PAR-03');
    expect(component.parametersMutationError()).toBe(
      es.t('courses.parameters.errors.revisionRequired'),
    );

    expect(service.reload).toHaveBeenCalledTimes(2);
  });

  it('clears the previous error once a change goes through', () => {
    failSaveWith(400);
    service.patchCohortParameters.mockReturnValueOnce(of(saved));

    component.saveParameters(payload);

    expect(component.parametersMutationError()).toBeNull();
  });

  it('explains a failed load and falls back to a generic message', () => {
    service.error.set(new HttpErrorResponse({ status: 503 }));
    expect(component.parametersError()).toBe(es.t('courses.parameters.errors.unavailable'));

    service.error.set(new HttpErrorResponse({ status: 403 }));
    expect(component.parametersError()).toBe(es.t('courses.parameters.errors.forbidden'));

    service.error.set(new Error('offline'));
    expect(component.parametersError()).toBe(es.t('courses.parameters.errors.loadGeneric'));
  });

  it('shows the load error instead of breaking when the backend is unavailable', () => {
    service.error.set(new HttpErrorResponse({ status: 503 }));

    expect(() => fixture.detectChanges()).not.toThrow();

    expect(component.parametersConfiguration()).toBeUndefined();
    expect(editor()!.loading()).toBe(false);
    expect(editor()!.error()).toBe(es.t('courses.parameters.errors.unavailable'));
    expect(text()).toContain(es.t('courses.parameters.errorTitle'));
    expect(text()).not.toContain(es.t('courses.parameters.loading'));
  });

  it('shows the parameters again once a retry succeeds', () => {
    service.error.set(new HttpErrorResponse({ status: 503 }));
    fixture.detectChanges();

    service.error.set(null);
    fixture.detectChanges();

    expect(component.parametersConfiguration()?.revision).toBe(3);
    expect(component.parametersError()).toBeNull();
  });

  it('locks the parameters of an archived cohort and explains why', () => {
    facade.setCohort({ ...cohort, status: 'ARCHIVED' });
    fixture.detectChanges();

    component.saveParameters(payload);
    component.restoreParameter('PAR-03');

    expect(editor()!.readOnly()).toBe(true);
    expect(text()).toContain(es.t('courses.settings.readOnlyArchived'));
    expect(service.patchCohortParameters).not.toHaveBeenCalled();
    expect(service.restoreCohortParameter).not.toHaveBeenCalled();
  });

  it('shows the parameters read-only to a professor without write access', () => {
    withMembership(false);
    fixture.detectChanges();

    component.saveParameters(payload);

    expect(editor()!.readOnly()).toBe(true);
    expect(text()).toContain(es.t('courses.settings.readOnlyAccess'));
    expect(service.patchCohortParameters).not.toHaveBeenCalled();
  });
});
