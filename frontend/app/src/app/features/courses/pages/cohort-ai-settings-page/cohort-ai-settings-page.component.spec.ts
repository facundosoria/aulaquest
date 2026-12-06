import { HttpErrorResponse } from '@angular/common/http';
import { Component, input, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { ActivatedRoute, provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';

import { AuthService } from '../../../../core/auth/auth.service';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ToastService } from '../../../../core/services/toast.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import {
  FakeHttpResource,
  fakeHttpResource,
} from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { LlmProvidersService } from '../../../admin/slices/09-llm-providers/data-access/llm-providers.service';
import { LlmProvidersPanelComponent } from '../../../admin/slices/09-llm-providers/pages/llm-providers-panel/llm-providers-panel.component';
import { PersonalKeyActivation } from '../../../admin/slices/10-llm-models/data-access/function-models.models';
import { FunctionModelsService } from '../../../admin/slices/10-llm-models/data-access/function-models.service';
import { EvaluatorChangeNoticeHostComponent } from '../../../course-calibration/pages/evaluator-change-notice-host/evaluator-change-notice-host.component';
import { CohortContextFacade } from '../../data-access/cohort-context.facade';
import { AiConsumptionService } from '../../../admin/slices/17-ai-consumption/data-access/ai-consumption.service';
import { CourseAiHeaderComponent } from '../../ui/course-ai-header/course-ai-header.component';
import { CohortAiSettingsPageComponent } from './cohort-ai-settings-page.component';

@Component({ selector: 'app-course-ai-header', template: '' })
class HeaderStub {
  readonly withSwitches = input(true);
}

@Component({ selector: 'app-evaluator-change-notice-host', template: '' })
class EvaluatorNoticeStub {
  readonly courseId = input.required<string>();
}

describe('CohortAiSettingsPageComponent', () => {
  const list = (): FakeHttpResource<readonly never[]> => fakeHttpResource<readonly never[]>([]);
  const single = (): FakeHttpResource<undefined> => fakeHttpResource(undefined);
  let cohort: ReturnType<typeof signal<{ id: string } | null>>;
  let cardsResource: ReturnType<typeof vi.fn>;
  let activations: FakeHttpResource<readonly PersonalKeyActivation[]>;
  let personalKeysResource: ReturnType<typeof vi.fn>;
  let myKeys: FakeHttpResource<unknown>;
  let fixture: ComponentFixture<CohortAiSettingsPageComponent>;

  function render(role = 'PROFESSOR', section: 'providers' | 'models' = 'models'): HTMLElement {
    cohort = signal<{ id: string } | null>(null);
    cardsResource = vi.fn(() => list());
    activations = fakeHttpResource<readonly PersonalKeyActivation[]>([]);
    personalKeysResource = vi.fn(() => activations);
    myKeys = fakeHttpResource<unknown>({ items: [] });
    TestBed.configureTestingModule({
      imports: [CohortAiSettingsPageComponent],
      providers: [
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { data: of({ section }), snapshot: { data: { section } } },
        },
        { provide: CohortContextFacade, useValue: { cohort } },
        {
          provide: LlmProvidersService,
          useValue: {
            cardsResource,
            protocolsResource: list,
            statusResource: single,
            testExisting: vi.fn(),
            registerModel: vi.fn(),
          },
        },
        {
          provide: FunctionModelsService,
          useValue: {
            tutorResource: single,
            chainResource: single,
            singleResource: single,
            chatModerationChainResource: single,
            activeEvaluatorResource: single,
            evaluatorCandidateResource: single,
            evaluatorPlacesResource: list,
            overridesResource: list,
            courseAssignmentsResource: list,
            courseDeploymentsResource: list,
            personalKeysResource,
            courseAiFunctionsResource: list,
            policiesResource: list,
            personalKeyTermsResource: single,
            embeddingReindexEstimateResource: single,
            coursePoliciesResource: list,
            courseAgentResource: vi.fn(() => fakeHttpResource({ enabled: false })),
            setCourseAgent: vi.fn(),
          },
        },
        { provide: ToastService, useValue: {} },
        {
          provide: AiConsumptionService,
          useValue: { myCredentialsResource: (): FakeHttpResource<unknown> => myKeys },
        },
        { provide: AuthService, useValue: { currentUser: signal({ id: 'me', role }) } },
        {
          provide: TokenStoreService,
          useValue: {
            roles: signal([role]),
            organizationId: signal(null),
            hasAnyRole: (allowed: string[]): boolean => allowed.includes(role),
          },
        },
      ],
    });
    TestBed.overrideComponent(CohortAiSettingsPageComponent, {
      remove: { imports: [CourseAiHeaderComponent, EvaluatorChangeNoticeHostComponent] },
      add: { imports: [HeaderStub, EvaluatorNoticeStub] },
    });
    fixture = TestBed.createComponent(CohortAiSettingsPageComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('aTeacherSeesTheCourseModelsReadOnlyWithTheirKeyInTheTutorAndTheGeneratorCards', () => {
    const host = render();
    expect(host.querySelector('app-course-ai-panel')).toBeNull();

    cohort.set({ id: 'c1' });
    TestBed.tick();

    expect(host.textContent).toContain('Modelos del curso');
    expect(host.querySelector('app-course-ai-panel')).not.toBeNull();
    // The models are the same cards as the platform screen, read only, and the keys are managed
    // with the same providers panel as in the account.
    expect(host.querySelector('app-course-ai-models')).not.toBeNull();
    expect(host.querySelector('app-llm-function-card')).not.toBeNull();
    expect(host.querySelector('app-llm-providers-panel')).toBeNull();
    expect(host.querySelector('a.keys-link')).toBeNull();
    // The course agent switch is hidden from the teacher's page.
    expect(host.querySelector('app-course-agent-panel')).toBeNull();
    // The functions are not editable by a teacher (decision of 2026-10-21).
    expect(host.querySelector('app-llm-functions-panel')).toBeNull();
    // Every key resource on the page is one of mine: a teacher never picks a course key here.
    const scopes = cardsResource.mock.calls.map(call => (call[0] as () => unknown)());
    expect(scopes.every(scope => JSON.stringify(scope) === '{"kind":"mine"}')).toBe(true);
  });

  it('shows the providers without models for a teacher, with the spending inside the cards', () => {
    const host = render('PROFESSOR', 'providers');
    cohort.set({ id: 'c1' });
    TestBed.tick();
    expect(host.querySelector('generic-tabs')).toBeNull();
    expect(host.querySelector('app-llm-providers-panel')).not.toBeNull();
    // The spending is no longer a section under the list: each card carries it.
    expect(host.querySelector('app-my-keys-consumption')).toBeNull();
    expect(host.querySelector('app-course-ai-panel')).toBeNull();
    expect(host.querySelector('app-llm-functions-panel')).toBeNull();
    const scopes = cardsResource.mock.calls.map(call => (call[0] as () => unknown)());
    expect(scopes.every(scope => JSON.stringify(scope) === '{"kind":"mine"}')).toBe(true);
  });

  it('shows the course AI navigation on the providers page', () => {
    const host = render('PROFESSOR', 'providers');
    cohort.set({ id: 'c1' });
    TestBed.tick();
    expect(host.querySelector('app-course-ai-section-nav')).not.toBeNull();
  });

  it('shows the same personal providers for an admin', () => {
    const host = render('ADMIN', 'providers');
    cohort.set({ id: 'c1' });
    TestBed.tick();
    expect(host.querySelector('app-llm-providers-panel')).not.toBeNull();
    expect(host.querySelector('app-llm-functions-panel')).toBeNull();
  });

  it('hands the month spending of each own key to the providers', () => {
    render('PROFESSOR', 'providers');
    cohort.set({ id: 'c1' });
    myKeys.value.set({ items: [{ credentialId: 'k1', periodSpentUsd: '1.2500' }] });
    TestBed.tick();

    expect(fixture.componentInstance.spentByKey()['k1']).toContain('1,25');
  });

  it('asks for the spending again when a key is added, edited, rotated or removed', () => {
    render('PROFESSOR', 'providers');
    cohort.set({ id: 'c1' });
    TestBed.tick();
    const panel = fixture.debugElement.query(By.directive(LlmProvidersPanelComponent));

    (panel.componentInstance as LlmProvidersPanelComponent).changed.emit();

    expect(myKeys.reload).toHaveBeenCalledTimes(1);
  });

  it('opens the Funciones section when the removal of a key in use asks for it', () => {
    render('PROFESSOR', 'providers');
    cohort.set({ id: 'c1' });
    TestBed.tick();
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const panel = fixture.debugElement.query(By.directive(LlmProvidersPanelComponent));

    (panel.componentInstance as LlmProvidersPanelComponent).goToModels.emit();

    expect(navigate).toHaveBeenCalledWith(['/courses', 'c1', 'ai-consumption', 'models']);
  });

  it('a teacher without keys (404) gets no spending and no error', () => {
    const host = render('PROFESSOR', 'providers');
    cohort.set({ id: 'c1' });
    myKeys.error.set(new HttpErrorResponse({ status: 404 }));
    TestBed.tick();

    expect(fixture.componentInstance.spentByKey()).toEqual({});
    expect(host.querySelector('generic-callout')).toBeNull();
  });

  it('warns, with a retry, when the spending cannot be read', () => {
    const host = render('PROFESSOR', 'providers');
    cohort.set({ id: 'c1' });
    myKeys.error.set(new HttpErrorResponse({ status: 500 }));
    TestBed.tick();
    fixture.detectChanges();

    expect(host.querySelector('generic-callout')?.textContent).toContain('No pudimos cargar');
    expect(fixture.componentInstance.spentByKey()).toEqual({});
  });

  it('anAdminSeesTheEditableFunctionsOfTheCourseAndNoPersonalKey', () => {
    const host = render('ADMIN');
    cohort.set({ id: 'c1' });
    TestBed.tick();

    expect(host.querySelector('app-llm-functions-panel')).not.toBeNull();
    expect(host.querySelector('app-course-ai-panel')).toBeNull();
    expect(host.querySelector('app-course-agent-panel')).toBeNull();
    expect(host.querySelector('app-course-ai-models')).toBeNull();
    expect(host.querySelector('generic-tabs')).toBeNull();
  });

  it('loads personal keys when the models page is opened', () => {
    const host = render();
    cohort.set({ id: 'c1' });
    TestBed.tick();
    expect(host.querySelector('app-course-ai-panel')).not.toBeNull();
    expect(personalKeysResource).toHaveBeenCalled();
    expect(activations.isLoading()).toBe(false);
    expect(host.querySelector('app-llm-providers-panel')).toBeNull();
  });

  it('showsSkeletonsWhileLoading_andHasNoBackLink', () => {
    const host = render();
    expect(host.querySelectorAll('generic-skeleton').length).toBe(2);

    cohort.set({ id: 'c1' });
    TestBed.tick();

    // The breadcrumb (Configuración) is the way up.
    expect(host.querySelector('generic-back-link')).toBeNull();
  });

  it('preserves the scope reference when the cohort object updates with the same id', () => {
    render();
    cohort.set({ id: 'c1' });
    fixture.detectChanges();
    const firstScope = fixture.componentInstance.scope();
    expect(firstScope).toEqual({ kind: 'course', courseId: 'c1' });

    cohort.set({ id: 'c1' });
    fixture.detectChanges();
    const secondScope = fixture.componentInstance.scope();
    expect(secondScope).toBe(firstScope);
  });

  for (const role of ['PROFESSOR', 'ADMIN']) {
    it(`shows the evaluator change notice of the course on the models tab to a ${role}`, () => {
      render(role);
      cohort.set({ id: 'c1' });
      TestBed.tick();
      fixture.detectChanges();
      const notice = fixture.debugElement.query(By.directive(EvaluatorNoticeStub));
      expect((notice.componentInstance as EvaluatorNoticeStub).courseId()).toBe('c1');
    });
  }

  it('leaves the evaluator change notice out of the providers tab', () => {
    render('PROFESSOR', 'providers');
    cohort.set({ id: 'c1' });
    TestBed.tick();
    expect(fixture.debugElement.query(By.directive(EvaluatorNoticeStub))).toBeNull();
  });
});
