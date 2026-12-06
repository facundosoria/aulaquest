import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';

import { vi } from 'vitest';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Role } from '../../../../core/models/auth.model';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { CohortParticipantsService } from '../../../courses/data-access/cohort-participants.service';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { GoalCreateRequest } from '../../data-access/course-goals-manage.models';
import { GoalFormComponent } from '../../ui/goal-form/goal-form.component';
import { catalogPage } from '../../data-access/catalog-page.testing';
import { PublishGoalPageComponent } from './publish-goal-page.component';

describe('PublishGoalPageComponent', () => {
  let fixture: ComponentFixture<PublishGoalPageComponent>;
  let http: HttpTestingController;
  const courseClosed = signal(false);
  const readOnlyProfessor = signal(false);
  const courseName = signal<string | null>('Programación IV');
  const contextResolved = signal(true);
  const contextFailed = signal(false);
  let contextRetries = 0;

  beforeEach(() => {
    courseClosed.set(false);
    readOnlyProfessor.set(false);
    courseName.set('Programación IV');
    contextResolved.set(true);
    contextFailed.set(false);
    contextRetries = 0;
  });

  async function renderAs(role: Role): Promise<void> {
    await TestBed.configureTestingModule({
      imports: [PublishGoalPageComponent],
      providers: [
        provideRouter([]),
        provideSpanishI18n(),
        { provide: SystemSettingsService, useValue: createSystemSettingsStub() },
        provideHttpClient(),
        provideHttpClientTesting(),
        // The enrolled count only feeds an advisory warning; the goal-form spec covers it.
        {
          provide: CohortParticipantsService,
          useValue: {
            getCohortParticipantsResource: (): {
              value: () => undefined;
              error: () => undefined;
            } => ({
              value: (): undefined => undefined,
              error: (): undefined => undefined,
            }),
          },
        },
        courseMarketContextDouble(courseClosed, {
          name: courseName,
          readOnly: readOnlyProfessor,
          resolved: contextResolved,
          failed: contextFailed,
          retry: () => contextRetries++,
        }),
      ],
    }).compileComponents();

    TestBed.inject(TokenStoreService).setFromMe(meWithRole(role));
    http = TestBed.inject(HttpTestingController);

    fixture = TestBed.createComponent(PublishGoalPageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.detectChanges();
  }

  afterEach(() => {
    try {
      http.verify();
    } finally {
      TestBed.resetTestingModule();
    }
  });

  async function settle(): Promise<void> {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  it('renders forbidden state for a STUDENT and makes no request', async () => {
    await renderAs('STUDENT');
    expect(textOf(fixture)).toContain('No tenés permisos para gestionar esta vitrina');
    http.expectNone(() => true);
  });

  it('loads catalog and templates for a PROFESSOR and renders the form', async () => {
    await renderAs('PROFESSOR');

    http
      .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
      .flush(catalogPage([]));
    http.expectOne('/api/market/templates').flush([]);
    await settle();

    expect(textOf(fixture)).toContain('Nueva meta colectiva');
    expect(textOf(fixture)).toContain('Título');
    expect(textOf(fixture)).toContain('Tipo de beneficio');
  });

  describe('unsaved changes', () => {
    async function renderForm(): Promise<void> {
      await renderAs('PROFESSOR');
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(catalogPage([]));
      http.expectOne('/api/market/templates').flush([]);
      await settle();
    }

    function typeTitle(value: string): void {
      const form = fixture.debugElement.query(By.directive(GoalFormComponent));
      (form.componentInstance as GoalFormComponent).title.set(value);
      fixture.detectChanges();
    }

    it('leaves without asking while the form is untouched', async () => {
      await renderForm();

      expect(fixture.componentInstance.canLeave('/courses/C1/market/goals')).toBe(true);
      expect(elementOf(fixture).querySelector('generic-confirm-modal')).toBeNull();
    });

    it('asks before leaving with changes and stays when the user keeps editing', async () => {
      await renderForm();
      typeTitle('Meta a medias');

      expect(fixture.componentInstance.canLeave('/courses/C1/market/goals')).toBe(false);
      fixture.detectChanges();
      expect(textOf(fixture)).toContain('Tenés cambios sin guardar. ¿Salir igual?');

      fixture.componentInstance.leave.stay();
      fixture.detectChanges();
      expect(elementOf(fixture).querySelector('generic-confirm-modal')).toBeNull();
    });

    it('arms the browser prompt only while there are changes', async () => {
      await renderForm();
      const probe = (): boolean => {
        const event = new Event('beforeunload', { cancelable: true });
        window.dispatchEvent(event);
        return event.defaultPrevented;
      };
      expect(probe()).toBe(false);

      typeTitle('Meta a medias');
      TestBed.tick();
      expect(probe()).toBe(true);
    });

    it('does not ask after saving, even if the form still holds its values', async () => {
      await renderForm();
      typeTitle('Meta grupal');
      const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockImplementation(() => {
        expect(fixture.componentInstance.canLeave('/courses/C1/market/goals')).toBe(true);
        return Promise.resolve(true);
      });

      fixture.componentInstance.onSubmit({
        request: {
          title: 'Meta grupal',
          benefitType: 'EXTERNAL',
          externalBenefit: { title: 'Puntos extra' },
          targetAmount: 500,
          contributionMode: 'FREE',
          closesAt: '2026-11-20T12:00:00Z',
        },
        asDraft: true,
      });
      http.expectOne('/api/market/courses/C1/goals').flush({ goalId: 101 });
      await settle();

      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
    });
  });

  it('submits a goal as draft and navigates back to goals list', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
      .flush(catalogPage([]));
    http.expectOne('/api/market/templates').flush([]);
    await settle();

    const toast = TestBed.inject(ToastService);
    const successSpy = vi.spyOn(toast, 'success');
    const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    fixture.componentInstance.onSubmit({
      request: {
        title: 'Meta grupal',
        benefitType: 'EXTERNAL',
        externalBenefit: { title: 'Puntos extra' },
        targetAmount: 500,
        contributionMode: 'FREE',
        closesAt: '2026-11-20T12:00:00Z',
      },
      asDraft: true,
    });
    fixture.detectChanges();

    const postReq = http.expectOne('/api/market/courses/C1/goals');
    expect(postReq.request.method).toBe('POST');
    expect(postReq.request.body).toEqual({
      title: 'Meta grupal',
      benefitType: 'EXTERNAL',
      externalBenefit: { title: 'Puntos extra' },
      targetAmount: 500,
      contributionMode: 'FREE',
      closesAt: '2026-11-20T12:00:00Z',
      publish: false,
    });
    postReq.flush({ goalId: 101 });
    await settle();

    expect(successSpy).toHaveBeenCalledWith('Borrador guardado.');
    expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
  });

  it('submits a goal directly published and navigates back', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
      .flush(catalogPage([]));
    http.expectOne('/api/market/templates').flush([]);
    await settle();

    const toast = TestBed.inject(ToastService);
    const successSpy = vi.spyOn(toast, 'success');
    const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    fixture.componentInstance.onSubmit({
      request: {
        title: 'Meta grupal publicada',
        benefitType: 'EXTERNAL',
        externalBenefit: { title: 'Puntos extra' },
        targetAmount: 500,
        contributionMode: 'FREE',
        closesAt: '2026-11-20T12:00:00Z',
      },
      asDraft: false,
    });
    fixture.detectChanges();

    const postReq = http.expectOne('/api/market/courses/C1/goals');
    expect(postReq.request.method).toBe('POST');
    expect((postReq.request.body as GoalCreateRequest).publish).toBe(true);
    postReq.flush({ goalId: 102 });
    await settle();

    expect(successSpy).toHaveBeenCalledWith('Meta publicada.');
    expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
  });

  it('explains in the closing time field why tpi-market rejected it', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
      .flush(catalogPage([]));
    http.expectOne('/api/market/templates').flush([]);
    await settle();

    fixture.componentInstance.onSubmit({
      request: {
        title: 'Meta grupal',
        benefitType: 'EXTERNAL',
        externalBenefit: { title: 'Puntos extra' },
        targetAmount: 500,
        contributionMode: 'FREE',
        closesAt: '2026-10-19T18:03:00',
      },
      asDraft: false,
    });
    fixture.detectChanges();

    http.expectOne('/api/market/courses/C1/goals').flush(
      {
        type: 'https://tpi.utn.frc/errors/validation-error',
        status: 400,
        detail: 'La solicitud contiene campos inválidos.',
        errors: [
          {
            field: 'closesAt',
            message: 'debe ser una fecha futura',
            code: 'VALIDATION_INVALID_VALUE',
          },
        ],
      },
      { status: 400, statusText: 'Bad Request' },
    );
    await settle();

    expect(fixture.componentInstance.fieldErrors()['closesAt']).toBe(
      'La fecha de cierre debe ser posterior a la fecha actual.',
    );
  });

  describe('load failures', () => {
    function clickRetry(): void {
      Array.from(elementOf(fixture).querySelectorAll('button'))
        .find(button => button.textContent?.trim() === 'Reintentar')
        ?.click();
      // The resource reload request is issued from an effect.
      TestBed.tick();
    }

    it('says the course could not be loaded instead of spinning forever, and retries it', async () => {
      contextResolved.set(false);
      contextFailed.set(true);
      await renderAs('PROFESSOR');
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(catalogPage([]));
      http.expectOne('/api/market/templates').flush([]);
      await settle();

      expect(textOf(fixture)).toContain('No pudimos cargar el curso');
      expect(elementOf(fixture).querySelector('generic-skeleton')).toBeNull();
      expect(elementOf(fixture).querySelector('app-goal-form')).toBeNull();

      clickRetry();
      expect(contextRetries).toBe(1);
    });

    it('keeps the form when the reward offers fail, and the form asks for them again', async () => {
      await renderAs('PROFESSOR');
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(null, { status: 503, statusText: 'Service Unavailable' });
      http.expectOne('/api/market/templates').flush([]);
      await settle();

      // The failure is the select's own: the rest of the goal can still be filled in.
      expect(elementOf(fixture).querySelector('app-goal-form')).not.toBeNull();
      expect(textOf(fixture)).toContain('No pudimos cargar las ofertas de la vitrina');

      clickRetry();
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(catalogPage([]));
      await settle();

      expect(textOf(fixture)).not.toContain('No pudimos cargar las ofertas de la vitrina');
    });

    it('shows why the templates failed to load, without the form, and reloads them', async () => {
      await renderAs('PROFESSOR');
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(catalogPage([]));
      http
        .expectOne('/api/market/templates')
        .flush(null, { status: 504, statusText: 'Gateway Timeout' });
      await settle();

      expect(textOf(fixture)).toContain('No pudimos cargar las plantillas');
      expect(elementOf(fixture).querySelector('app-goal-form')).toBeNull();

      clickRetry();
      http.expectOne('/api/market/templates').flush([]);
      await settle();

      expect(elementOf(fixture).querySelector('app-goal-form')).not.toBeNull();
    });

    it('renders the forbidden state when the templates answer 403', async () => {
      await renderAs('PROFESSOR');
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(catalogPage([]));
      http.expectOne('/api/market/templates').flush(null, { status: 403, statusText: 'Forbidden' });
      await settle();

      expect(textOf(fixture)).toContain('No tenés permisos para gestionar esta vitrina');
    });
  });

  it('navigates back to the custom returnTo section on save or back', async () => {
    await renderAs('PROFESSOR');
    fixture.componentRef.setInput('returnTo', '');
    fixture.detectChanges();
    http
      .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
      .flush(catalogPage([]));
    http.expectOne('/api/market/templates').flush([]);
    await settle();

    const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    fixture.componentInstance.goBack();
    expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market']);

    fixture.componentInstance.onSubmit({
      request: {
        title: 'Meta grupal',
        benefitType: 'EXTERNAL',
        externalBenefit: { title: 'Puntos extra' },
        targetAmount: 500,
        contributionMode: 'FREE',
        closesAt: '2026-11-20T12:00:00Z',
      },
      asDraft: true,
    });
    http.expectOne('/api/market/courses/C1/goals').flush({ goalId: 103 });
    await settle();

    expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market']);
  });
});
