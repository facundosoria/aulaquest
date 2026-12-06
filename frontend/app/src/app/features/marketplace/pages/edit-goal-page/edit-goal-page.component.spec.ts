import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';

import { expect, type MockInstance, vi } from 'vitest';

import { SystemSettingsService } from '../../../../core/config/system-settings';
import { createSystemSettingsStub } from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { Role } from '../../../../core/models/auth.model';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { ToastService } from '../../../../core/services/toast.service';
import { CohortParticipantsService } from '../../../courses/data-access/cohort-participants.service';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import { elementOf, textOf } from '../../../../testing/dom.testing';
import { courseMarketContextDouble } from '../../../../testing/course-market-context.testing';
import { GoalProfessorView } from '../../data-access/course-goals-manage.models';
import { GoalFormComponent } from '../../ui/goal-form/goal-form.component';
import { catalogPage } from '../../data-access/catalog-page.testing';
import { EditGoalPageComponent } from './edit-goal-page.component';

describe('EditGoalPageComponent', () => {
  let fixture: ComponentFixture<EditGoalPageComponent>;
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
      imports: [EditGoalPageComponent],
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

    fixture = TestBed.createComponent(EditGoalPageComponent);
    fixture.componentRef.setInput('courseId', 'C1');
    fixture.componentRef.setInput('goalId', '10');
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

  const sampleGoal: GoalProfessorView = {
    goalId: 10,
    title: 'Meta editable',
    description: 'Descripción previa',
    benefitType: 'EXTERNAL',
    externalBenefit: { title: 'Puntos extra' },
    status: 'OPEN',
    targetAmount: 500,
    confirmedAmount: 100,
    committedAmount: 50,
    progressPercent: 20,
    remainingSeconds: 3600,
    contributorsCount: 2,
    contributionMode: 'FREE',
    minContribution: 10,
    maxPerStudent: 100,
    onFailure: 'REFUND',
    // Relative to now: the form refuses a closing time in the past, so a fixed date expires.
    closesAt: new Date(Date.now() + 30 * 24 * 60 * 60 * 1000).toISOString(),
    hasContributions: true,
  };

  it('renders forbidden state for a STUDENT and makes no request', async () => {
    await renderAs('STUDENT');
    expect(textOf(fixture)).toContain('No tenés permisos para gestionar esta vitrina');
    http.expectNone(() => true);
  });

  it('loads goal detail for a PROFESSOR and populates the form', async () => {
    await renderAs('PROFESSOR');

    http.expectOne('/api/market/courses/C1/goals/10').flush(sampleGoal);
    http
      .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
      .flush(catalogPage([]));
    http.expectOne('/api/market/templates').flush([]);
    await settle();

    expect(textOf(fixture)).toContain('Editar meta colectiva');
    const titleInput = elementOf(fixture).querySelector<HTMLInputElement>('input');
    expect(titleInput?.value).toBe('Meta editable');
  });

  it('submits update and navigates back to goals list', async () => {
    await renderAs('PROFESSOR');

    http.expectOne('/api/market/courses/C1/goals/10').flush(sampleGoal);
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
        title: 'Meta editable modificada',
        targetAmount: 400,
      },
      asDraft: false,
    });
    fixture.detectChanges();

    const patchReq = http.expectOne('/api/market/courses/C1/goals/10');
    expect(patchReq.request.method).toBe('PATCH');
    expect(patchReq.request.body).toEqual({
      title: 'Meta editable modificada',
      targetAmount: 400,
    });
    patchReq.flush({ ...sampleGoal, title: 'Meta editable modificada', targetAmount: 400 });
    await settle();

    expect(successSpy).toHaveBeenCalledWith('Cambios guardados.');
    expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
  });

  describe('embedded in the side panel', () => {
    async function renderEmbedded(): Promise<void> {
      await renderAs('PROFESSOR');
      fixture.componentRef.setInput('embedded', true);
      fixture.componentRef.setInput('returnTo', 'goals');
      fixture.detectChanges();
      http.expectOne('/api/market/courses/C1/goals/10').flush(sampleGoal);
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(catalogPage([]));
      http.expectOne('/api/market/templates').flush([]);
      await settle();
    }

    it('draws no page header or back link and edits in the single layout', async () => {
      await renderEmbedded();

      const host = elementOf(fixture);
      expect(host.querySelector('h1')).toBeNull();
      expect(host.querySelector('app-back-link')).toBeNull();
      expect(host.querySelector('.goal-form.is-single')).not.toBeNull();
    });

    it('goes back to the section list on cancel and after saving', async () => {
      await renderEmbedded();
      const navigateSpy = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      fixture.componentInstance.goBack();
      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
      navigateSpy.mockClear();

      fixture.componentInstance.onSubmit({ request: { title: 'Otra' }, asDraft: false });
      http.expectOne('/api/market/courses/C1/goals/10').flush({ ...sampleGoal, title: 'Otra' });
      await settle();

      expect(navigateSpy).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
    });
  });

  describe('save and publish a draft goal (Task-11816)', () => {
    const draftGoal: GoalProfessorView = {
      ...sampleGoal,
      status: 'DRAFT',
      confirmedAmount: 0,
      committedAmount: 0,
      contributorsCount: 0,
      hasContributions: false,
      // Relative to now: a fixed date turns into a past closing and blocks publishing.
      closesAt: new Date(Date.now() + 7 * 24 * 60 * 60 * 1000).toISOString(),
    };
    const goalUrl = '/api/market/courses/C1/goals/10';
    const changes = { title: 'Meta lista', targetAmount: 400 };

    async function renderDraft(goal: GoalProfessorView = draftGoal): Promise<void> {
      await renderAs('PROFESSOR');
      http.expectOne(goalUrl).flush(goal);
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(catalogPage([]));
      http.expectOne('/api/market/templates').flush([]);
      await settle();
    }

    function spies(): {
      success: MockInstance<ToastService['success']>;
      error: MockInstance<ToastService['error']>;
      navigate: MockInstance<Router['navigate']>;
    } {
      const toast = TestBed.inject(ToastService);
      return {
        success: vi.spyOn(toast, 'success'),
        error: vi.spyOn(toast, 'error'),
        navigate: vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true),
      };
    }

    it('saves and publishes the goal in one PATCH', async () => {
      await renderDraft();
      const { success, navigate } = spies();

      fixture.componentInstance.onSaveAndPublish({ request: changes });
      fixture.detectChanges();

      const patch = http.expectOne(goalUrl);
      expect(patch.request.method).toBe('PATCH');
      expect(patch.request.body).toEqual({ ...changes, publish: true });
      http.expectNone(`${goalUrl}/publish`);
      expect(navigate).not.toHaveBeenCalled();
      patch.flush({ ...draftGoal, ...changes, status: 'OPEN' });
      await settle();

      http.expectNone(`${goalUrl}/publish`);
      expect(success).toHaveBeenCalledWith('Meta publicada.');
      expect(navigate).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
    });

    it('does not publish when saving fails', async () => {
      await renderDraft();
      const { success, navigate } = spies();

      fixture.componentInstance.onSaveAndPublish({ request: changes });
      http.expectOne(goalUrl).flush(null, { status: 500, statusText: 'Server Error' });
      await settle();

      http.expectNone(`${goalUrl}/publish`);
      expect(fixture.componentInstance.errorDetail()).toBeDefined();
      expect(fixture.componentInstance.isSubmitting()).toBe(false);
      expect(success).not.toHaveBeenCalled();
      expect(navigate).not.toHaveBeenCalled();
    });

    it('retries the atomic save and publish when it fails', async () => {
      await renderDraft();
      const { success, navigate } = spies();

      fixture.componentInstance.onSaveAndPublish({ request: changes });
      http.expectOne(goalUrl).flush(null, { status: 500, statusText: 'Server Error' });
      await settle();

      expect(fixture.componentInstance.errorDetail()).toBeDefined();
      expect(fixture.componentInstance.isSubmitting()).toBe(false);
      expect(success).not.toHaveBeenCalledWith('Meta publicada.');
      expect(navigate).not.toHaveBeenCalled();

      fixture.componentInstance.retry();
      const retry = http.expectOne(goalUrl);
      expect(retry.request.method).toBe('PATCH');
      expect(retry.request.body).toEqual({ ...changes, publish: true });
      retry.flush({ ...draftGoal, ...changes, status: 'OPEN' });
      await settle();

      http.expectNone(`${goalUrl}/publish`);
      expect(success).toHaveBeenCalledWith('Meta publicada.');
      expect(navigate).toHaveBeenCalledWith(['/courses', 'C1', 'market', 'goals']);
    });

    it('sends nothing twice while a save and publish is in flight', async () => {
      await renderDraft();
      spies();

      fixture.componentInstance.onSaveAndPublish({ request: changes });
      fixture.componentInstance.onSaveAndPublish({ request: changes });
      fixture.componentInstance.onSubmit({ request: changes });

      const patch = http.expectOne(goalUrl);
      expect(patch.request.body).toEqual({ ...changes, publish: true });
      patch.flush({ ...draftGoal, ...changes, status: 'OPEN' });
      await settle();
      http.expectNone(`${goalUrl}/publish`);
    });

    it('is wired to the form: its saveAndPublish output starts the save', async () => {
      await renderDraft();
      spies();

      const form = fixture.debugElement.query(By.directive(GoalFormComponent))
        .componentInstance as GoalFormComponent;
      form.saveAndPublish.emit(changes);

      const patch = http.expectOne(goalUrl);
      expect(patch.request.method).toBe('PATCH');
      expect(patch.request.body).toEqual({ ...changes, publish: true });
      http.expectNone(`${goalUrl}/publish`);
      patch.flush(null, { status: 500, statusText: 'Server Error' });
    });

    it('does not publish another goal when route inputs change during the PATCH', async () => {
      await renderDraft();
      const { success, navigate } = spies();

      fixture.componentInstance.onSaveAndPublish({ request: changes });
      const patch = http.expectOne(goalUrl);
      expect(patch.request.body).toEqual({ ...changes, publish: true });
      expect(fixture.componentInstance.canLeave('/courses/C1/market/goals/11/edit')).toBe(true);

      fixture.componentRef.setInput('goalId', '11');
      fixture.detectChanges();
      http.expectOne('/api/market/courses/C1/goals/11').flush({ ...draftGoal, goalId: 11 });
      await settle();

      patch.flush({ ...draftGoal, ...changes, status: 'OPEN' });
      await settle();

      http.expectNone(request => request.method !== 'GET');
      expect(fixture.componentInstance.goal()?.goalId).toBe(11);
      expect(fixture.componentInstance.goal()?.status).toBe('DRAFT');
      expect(success).not.toHaveBeenCalled();
      expect(navigate).not.toHaveBeenCalled();
    });

    it('does not retry a previous goal publication after the route changes', async () => {
      await renderDraft();
      spies();

      fixture.componentInstance.onSaveAndPublish({ request: changes });
      const patch = http.expectOne(goalUrl);
      fixture.componentRef.setInput('goalId', '11');
      fixture.detectChanges();
      http.expectOne('/api/market/courses/C1/goals/11').flush({ ...draftGoal, goalId: 11 });
      await settle();

      patch.flush(null, { status: 500, statusText: 'Server Error' });
      await settle();
      fixture.componentInstance.retry();

      http.expectNone(request => request.method !== 'GET');
      expect(fixture.componentInstance.errorDetail()).toBeUndefined();
      expect(fixture.componentInstance.isSubmitting()).toBe(false);
    });

    it('keeps the original reward baseline when a publication fails and the reward is restored', async () => {
      const reward = {
        templateId: 'tpl-shield',
        itemType: 'SHIELD' as const,
        customName: 'Original shield',
        customDescription: 'Original description',
        configuration: { charges: 1 },
      };
      const goal: GoalProfessorView = {
        ...draftGoal,
        benefitType: 'ITEM',
        externalBenefit: undefined,
        rewardItem: reward,
      };
      await renderAs('PROFESSOR');
      http.expectOne(goalUrl).flush(goal);
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(catalogPage([]));
      http.expectOne('/api/market/templates').flush([
        {
          templateId: 'tpl-shield',
          name: 'Shield',
          itemType: 'SHIELD',
          defaultCoinPrice: 100,
          parameters: [],
          defaultConfiguration: {},
        },
      ]);
      await settle();
      const { success } = spies();
      const form = fixture.debugElement.query(By.directive(GoalFormComponent))
        .componentInstance as GoalFormComponent;

      form.rewardCustomName.set('Changed shield');
      form.submitSaveAndPublish();
      const failed = http.expectOne(goalUrl);
      expect(failed.request.body).toMatchObject({
        publish: true,
        rewardItem: { customName: 'Changed shield' },
      });
      failed.flush(null, { status: 422, statusText: 'Unprocessable Entity' });
      await settle();

      expect(form.initialGoal()?.rewardItem).toEqual(reward);
      expect(form.rewardCustomName()).toBe('Changed shield');
      expect(success).not.toHaveBeenCalled();
      form.rewardCustomName.set('Original shield');
      form.submitSaveAndPublish();
      const restored = http.expectOne(goalUrl);
      expect(restored.request.body).toMatchObject({ publish: true });
      expect(restored.request.body).not.toHaveProperty('rewardItem');
      restored.flush({ ...goal, status: 'OPEN' });
      await settle();

      http.expectNone(`${goalUrl}/publish`);
      expect(success).toHaveBeenCalledWith('Meta publicada.');
    });
  });

  it('explains in the closing time field why tpi-market rejected it', async () => {
    await renderAs('PROFESSOR');
    http
      .expectOne('/api/market/courses/C1/goals/10')
      .flush({ ...sampleGoal, hasContributions: false });
    http
      .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
      .flush(catalogPage([]));
    http.expectOne('/api/market/templates').flush([]);
    await settle();

    fixture.componentInstance.onSubmit({
      request: { closesAt: '2026-10-19T18:03:00' },
      asDraft: false,
    });
    fixture.detectChanges();

    http.expectOne('/api/market/courses/C1/goals/10').flush(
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
      http.expectOne('/api/market/courses/C1/goals/10').flush(sampleGoal);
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

    it('says the goal does not exist without printing the id the URL carried', async () => {
      await renderAs('PROFESSOR');
      http.expectOne('/api/market/courses/C1/goals/10').flush(null);
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(catalogPage([]));
      http.expectOne('/api/market/templates').flush([]);
      await settle();

      expect(textOf(fixture)).toContain('Meta no encontrada');
      expect(textOf(fixture)).toContain('La meta solicitada no existe');
      expect(textOf(fixture)).not.toContain('#10');
    });

    it('shows why the goal failed to load and reloads it', async () => {
      await renderAs('PROFESSOR');
      http
        .expectOne('/api/market/courses/C1/goals/10')
        .flush(null, { status: 500, statusText: 'Server Error' });
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(catalogPage([]));
      http.expectOne('/api/market/templates').flush([]);
      await settle();

      expect(textOf(fixture)).toContain('No pudimos cargar la meta');
      expect(elementOf(fixture).querySelector('app-goal-form')).toBeNull();

      clickRetry();
      http.expectOne('/api/market/courses/C1/goals/10').flush(sampleGoal);
      await settle();

      expect(elementOf(fixture).querySelector('app-goal-form')).not.toBeNull();
    });

    it('keeps the form when the reward offers fail, and the form asks for them again', async () => {
      await renderAs('PROFESSOR');
      http.expectOne('/api/market/courses/C1/goals/10').flush(sampleGoal);
      http
        .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
        .flush(null, { status: 503, statusText: 'Service Unavailable' });
      http.expectOne('/api/market/templates').flush([]);
      await settle();

      // An external benefit needs no offer: the failure does not hold the form back.
      expect(elementOf(fixture).querySelector('app-goal-form')).not.toBeNull();
      expect(textOf(fixture)).not.toContain('No pudimos cargar el catálogo');
    });

    describe('the stored reward offer, read by id', () => {
      const offerGoal: GoalProfessorView = {
        ...sampleGoal,
        benefitType: 'ITEM',
        externalBenefit: undefined,
        rewardItem: { sourceOfferId: 7, itemType: 'SHIELD', customName: 'Copia guardada' },
      };
      const storedRow = {
        id: 7,
        course_id: 'C1',
        template_id: 'tpl-shield',
        item_type: 'SHIELD',
        name: 'Escudo vivo',
        coin_price: 40,
        units_sold: 0,
        limited_stock: false,
        active: false,
        configuration: { charges: 1, applicable_challenges: 'ALL' },
      };

      async function openWithStoredOffer(
        answer: (request: ReturnType<typeof http.expectOne>) => void,
      ): Promise<void> {
        await renderAs('PROFESSOR');
        http.expectOne('/api/market/courses/C1/goals/10').flush(offerGoal);
        http
          .expectOne('/api/market/courses/C1/catalog/manage?purpose=GOAL_REWARD&page=0&size=20')
          .flush(catalogPage([]));
        http.expectOne('/api/market/templates').flush([]);
        // The offer is asked for once the goal says which one it is; no `whenStable` before:
        // the open request keeps the app unstable.
        let stored: ReturnType<typeof http.expectOne> | undefined;
        await vi.waitFor(() => {
          TestBed.tick();
          stored = http.expectOne('/api/market/courses/C1/catalog/manage/7');
        });
        answer(stored!);
        await settle();
      }

      it('names the stored reward by its live offer, even out of the answered page', async () => {
        await openWithStoredOffer(request => request.flush(storedRow));

        expect(elementOf(fixture).querySelector('app-goal-form')).not.toBeNull();
        expect(textOf(fixture)).toContain('Escudo vivo');
        expect(textOf(fixture)).toContain('pausada');
      });

      it('keeps the stored copy as a missing option when the offer answers 404', async () => {
        await openWithStoredOffer(request =>
          request.flush(
            { status: 404, detail: 'No existe.' },
            { status: 404, statusText: 'Not Found' },
          ),
        );

        expect(elementOf(fixture).querySelector('app-goal-form')).not.toBeNull();
        expect(textOf(fixture)).toContain('Copia guardada (ya no está en la vitrina)');
        expect(textOf(fixture)).not.toContain('No pudimos cargar el catálogo');
      });

      it('waits for a retry when the stored offer cannot be read', async () => {
        await openWithStoredOffer(request =>
          request.flush(null, { status: 503, statusText: 'Service Unavailable' }),
        );

        expect(elementOf(fixture).querySelector('app-goal-form')).toBeNull();
        expect(textOf(fixture)).toContain('No pudimos cargar el catálogo');

        clickRetry();
        http.expectOne('/api/market/courses/C1/catalog/manage/7').flush(storedRow);
        await settle();

        expect(elementOf(fixture).querySelector('app-goal-form')).not.toBeNull();
      });
    });

    it('shows why the templates failed to load, without the form, and reloads them', async () => {
      await renderAs('PROFESSOR');
      http.expectOne('/api/market/courses/C1/goals/10').flush(sampleGoal);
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
  });
});
