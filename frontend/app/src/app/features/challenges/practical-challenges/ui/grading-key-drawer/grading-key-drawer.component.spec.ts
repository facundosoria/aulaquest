import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { vi } from 'vitest';

import { provideSystemSettingsTesting } from '../../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  FakeHttpResource,
  fakeHttpResource,
  FakeResource,
  fakeResource,
} from '../../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { GROQ_CARD } from '../../../../admin/slices/09-llm-providers/data-access/llm-provider.fixture';
import { ProviderCard } from '../../../../admin/slices/09-llm-providers/data-access/llm-provider.models';
import { LlmProvidersService } from '../../../../admin/slices/09-llm-providers/data-access/llm-providers.service';
import { FunctionModelsService } from '../../../../admin/slices/10-llm-models/data-access/function-models.service';
import { PracticalGraderModelsAnswer } from '../../../../admin/slices/10-llm-models/data-access/practical-grader-models.models';
import { PracticalGraderModelsService } from '../../../../admin/slices/10-llm-models/data-access/practical-grader-models.service';
import { GradingKeyDrawerComponent } from './grading-key-drawer.component';

const MY_KEY: ProviderCard = {
  ...GROQ_CARD,
  id: 'k1',
  displayName: 'Mi Groq',
  models: [{ id: 'd1', modelId: 'llama-3.3-70b-versatile', kind: 'chat' }],
};

const NEW_KEY: ProviderCard = {
  ...GROQ_CARD,
  id: 'k2',
  displayName: 'OpenCode Go',
  models: [],
};

const problem = (code: string): ApiError =>
  new ApiError(
    {
      type: 'about:blank',
      title: 'x',
      status: 409,
      detail: 'x',
      instance: '/x',
      requestId: 'r1',
      code,
    },
    null,
  );

describe('GradingKeyDrawerComponent', () => {
  let fixture: ComponentFixture<GradingKeyDrawerComponent>;
  let drawer: GradingKeyDrawerComponent;
  let cards: FakeResource<readonly ProviderCard[]>;
  let admitted: FakeHttpResource<PracticalGraderModelsAnswer>;
  let graderModels: { courseResource: ReturnType<typeof vi.fn> };
  let providers: Record<string, ReturnType<typeof vi.fn>>;
  let models: Record<string, ReturnType<typeof vi.fn>>;
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };
  let activated: number;

  function render(
    keys: readonly ProviderCard[] = [MY_KEY],
    list: PracticalGraderModelsAnswer = [],
  ): void {
    cards = fakeResource<readonly ProviderCard[]>(keys);
    admitted = fakeHttpResource<PracticalGraderModelsAnswer>(list);
    graderModels = { courseResource: vi.fn(() => admitted) };
    providers = {
      cardsResource: vi.fn(() => cards),
      protocolsResource: vi.fn(() => fakeResource([])),
      testExisting: vi.fn(() =>
        of({
          latencyMs: 10,
          models: [{ modelId: 'qwen3.8-max', displayName: 'Qwen', kind: 'chat' }],
        }),
      ),
      testNew: vi.fn(() => of({ latencyMs: 12, models: [] })),
      create: vi.fn(() => {
        cards.value.set([MY_KEY, NEW_KEY]);
        return of(NEW_KEY);
      }),
      registerModel: vi.fn(() => of({ id: 'd9', modelId: 'qwen3.8-max', kind: 'chat' })),
    };
    models = {
      personalKeyTerms: vi.fn(() => of({ version: 'v1', text: 'Terms of use' })),
      activatePersonalKey: vi.fn(() => of({})),
    };
    toast = { success: vi.fn(), error: vi.fn() };
    activated = 0;
    TestBed.configureTestingModule({
      imports: [GradingKeyDrawerComponent],
      providers: [
        provideSpanishI18n(),
        provideSystemSettingsTesting(),
        { provide: LlmProvidersService, useValue: providers },
        { provide: FunctionModelsService, useValue: models },
        { provide: PracticalGraderModelsService, useValue: graderModels },
        { provide: ToastService, useValue: toast },
      ],
    });
    fixture = TestBed.createComponent(GradingKeyDrawerComponent);
    drawer = fixture.componentInstance;
    drawer.activated.subscribe(() => activated++);
    fixture.componentRef.setInput('courseId', 'c1');
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    TestBed.tick();
  }

  afterEach(() => fixture?.destroy());

  it('activates an existing key for the course without leaving the editor', () => {
    render();

    drawer.pickKey('k1');
    drawer.next();
    drawer.pickModel('k1|llama-3.3-70b-versatile');
    drawer.next();
    expect(drawer.step()).toBe(3);
    drawer.accepted.set(true);
    drawer.activate();

    expect(models['activatePersonalKey']).toHaveBeenCalledWith('c1', 'practical_grader', 'd1', {
      acceptTermsVersion: 'v1',
      replace: false,
    });
    expect(providers['registerModel']).not.toHaveBeenCalled();
    expect(activated).toBe(1);
    expect(drawer.open()).toBe(false);
    expect(toast.success).toHaveBeenCalled();
  });

  it('adds a key, tests it and activates it in one drawer', () => {
    render();

    drawer.openAdd();
    drawer.addKey({
      providerKey: 'openai-compatible',
      displayName: 'OpenCode Go',
      configuration: { baseUrl: 'https://opencode.ai/inference/go/openai/v1' },
      secrets: { apiKey: 'sk-test' },
    });

    expect(providers['testNew']).toHaveBeenCalled();
    expect(providers['create']).toHaveBeenCalled();
    expect(drawer.pickedKey()).toBe('k2');

    drawer.next();
    // The model the provider only offers is registered right before it is turned on.
    drawer.pickModel('k2|qwen3.8-max');
    drawer.next();
    drawer.accepted.set(true);
    drawer.activate();

    expect(providers['registerModel']).toHaveBeenCalledWith(
      { kind: 'mine' },
      'k2',
      'qwen3.8-max',
      'chat',
    );
    expect(models['activatePersonalKey']).toHaveBeenCalledWith('c1', 'practical_grader', 'd9', {
      acceptTermsVersion: 'v1',
      replace: false,
    });
  });

  it('offers only the models admitted for grading, read from the course', () => {
    render([MY_KEY], [{ providerKey: 'openai-compatible', modelId: 'qwen3.8-max' }]);

    drawer.pickKey('k1');
    drawer.next();

    const courseOf = graderModels.courseResource.mock.calls[0][0] as () => string | undefined;
    expect(courseOf()).toBe('c1');
    expect(drawer.modelOptions().map(option => option.label)).toEqual(['qwen3.8-max']);
  });

  it('admits any model when the course list cannot be read', () => {
    render([MY_KEY], [{ providerKey: 'openai-compatible', modelId: 'qwen3.8-max' }]);
    admitted.error.set(new Error('older backend'));

    drawer.pickKey('k1');
    drawer.next();

    expect(drawer.modelOptions().map(option => option.label)).toEqual([
      'llama-3.3-70b-versatile',
      'qwen3.8-max',
    ]);
  });

  it('offers every chat model when the admitted list is empty', () => {
    render();

    drawer.pickKey('k1');
    drawer.next();

    expect(drawer.modelOptions().map(option => option.label)).toEqual([
      'llama-3.3-70b-versatile',
      'qwen3.8-max',
    ]);
  });

  it('does not activate before the terms are accepted', () => {
    render();
    drawer.pickKey('k1');
    drawer.next();
    drawer.pickModel('k1|llama-3.3-70b-versatile');
    drawer.next();

    drawer.activate();

    expect(models['activatePersonalKey']).not.toHaveBeenCalled();
  });

  it('asks to confirm before replacing the key of another teacher', () => {
    render();
    models['activatePersonalKey']
      .mockReturnValueOnce(
        throwError(() => problem('LLM_PERSONAL_KEY_REPLACE_CONFIRMATION_REQUIRED')),
      )
      .mockReturnValue(of({}));
    drawer.pickKey('k1');
    drawer.next();
    drawer.pickModel('k1|llama-3.3-70b-versatile');
    drawer.next();
    drawer.accepted.set(true);
    drawer.activate();
    expect(drawer.open()).toBe(true);

    drawer.replace();

    expect(models['activatePersonalKey']).toHaveBeenCalledWith('c1', 'practical_grader', 'd1', {
      acceptTermsVersion: 'v1',
      replace: true,
    });
  });

  it('forgets what was picked when it closes', () => {
    render();
    drawer.pickKey('k1');
    drawer.next();

    drawer.setOpen(false);

    expect(drawer.step()).toBe(1);
    expect(drawer.pickedKey()).toBeNull();
  });
});
