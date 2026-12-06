import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../core/i18n/i18n-testing';
import { ApiError } from '../../../core/models/problem-details.model';
import { ToastService } from '../../../core/services/toast.service';
import type { StudentKeyAvailableModel } from './student-key-policy.models';
import {
  StudentKeyCatalog,
  StudentKeyPolicy,
  StudentKeyPolicyRequest,
} from './student-key-policy.models';
import { StudentKeyPolicyFacade } from './student-key-policy.facade';
import { StudentKeyPolicyService } from './student-key-policy.service';

function available(
  deploymentId: string,
  provider = 'openai',
  overrides: Partial<StudentKeyAvailableModel> = {},
): StudentKeyAvailableModel {
  return {
    provider,
    function: 'code_agent',
    deploymentId,
    modelId: deploymentId,
    displayName: deploymentId,
    providerLabel: provider === 'openai' ? 'OpenAI' : 'Gemini',
    retentionClass: 'FORCED_NO_STORE',
    acceptedForAssistedLevels: true,
    assistedAllowed: true,
    ...overrides,
  };
}

function courseModel(
  deploymentId: string,
  provider = 'openai',
): {
  provider: string;
  function: 'code_agent';
  deploymentId: string;
  modelId: string;
} {
  return {
    provider,
    function: 'code_agent' as const,
    deploymentId,
    modelId: deploymentId,
  };
}

function catalogOf(overrides: Partial<StudentKeyCatalog> = {}): StudentKeyCatalog {
  return {
    teachersCanAdd: true,
    known: [{ knownId: 'groq', label: 'Groq', baseUrl: 'https://api.groq.com/openai/v1' }],
    providers: [
      {
        id: 'p1',
        provider: 'groq',
        label: 'Groq',
        baseUrl: 'https://api.groq.com/openai/v1',
        knownId: 'groq',
        scope: 'COURSE',
        removable: true,
      },
    ],
    models: [],
    ...overrides,
  };
}

function catalogMocks(): Pick<
  StudentKeyPolicyServiceMock,
  | 'catalog'
  | 'addCatalogProvider'
  | 'removeCatalogProvider'
  | 'addCatalogModel'
  | 'removeCatalogModel'
> {
  return {
    catalog: vi.fn(() => of(catalogOf())),
    addCatalogProvider: vi.fn(() => of({})),
    removeCatalogProvider: vi.fn(() => of(undefined)),
    addCatalogModel: vi.fn(() => of({})),
    removeCatalogModel: vi.fn(() => of(undefined)),
  };
}

function policy(overrides: Partial<StudentKeyPolicy> = {}): StudentKeyPolicy {
  return {
    courseId: 'c1',
    configured: true,
    practiceMode: 'STUDENT_THEN_SYSTEM',
    assessmentMode: 'SYSTEM_ONLY',
    models: [],
    availableModels: [],
    admittedProviders: ['openai'],
    updatedAt: null,
    updatedBy: null,
    organizationEnabled: true,
    organizationLockedReason: null,
    effective: [],
    ...overrides,
  };
}

interface StudentKeyPolicyServiceMock {
  policy: ReturnType<typeof vi.fn>;
  save: ReturnType<typeof vi.fn>;
  providerImpact: ReturnType<typeof vi.fn>;
  catalog: ReturnType<typeof vi.fn>;
  addCatalogProvider: ReturnType<typeof vi.fn>;
  removeCatalogProvider: ReturnType<typeof vi.fn>;
  addCatalogModel: ReturnType<typeof vi.fn>;
  removeCatalogModel: ReturnType<typeof vi.fn>;
}

describe('StudentKeyPolicyFacade', () => {
  let facade: StudentKeyPolicyFacade;
  let service: {
    policy: ReturnType<typeof vi.fn>;
    save: ReturnType<typeof vi.fn>;
    providerImpact: ReturnType<typeof vi.fn>;
    catalog: ReturnType<typeof vi.fn>;
    addCatalogProvider: ReturnType<typeof vi.fn>;
    removeCatalogProvider: ReturnType<typeof vi.fn>;
    addCatalogModel: ReturnType<typeof vi.fn>;
    removeCatalogModel: ReturnType<typeof vi.fn>;
  };
  let toast: { success: ReturnType<typeof vi.fn> };

  function setup(initial: StudentKeyPolicy): void {
    service = {
      ...catalogMocks(),
      policy: vi.fn(() => of(initial)),
      providerImpact: vi.fn(() =>
        of({ courseId: 'c1', provider: 'openai', primaryCount: 0, backupCount: 0 }),
      ),
      save: vi.fn((_courseId: string, request: StudentKeyPolicyRequest) =>
        of(
          policy({
            practiceMode: request.practiceMode,
            models: request.models.map(model => ({
              provider: model.provider,
              function: 'code_agent',
              deploymentId: model.deploymentId,
              modelId: model.deploymentId,
            })),
          }),
        ),
      ),
    };
    toast = { success: vi.fn() };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        StudentKeyPolicyFacade,
        { provide: StudentKeyPolicyService, useValue: service },
        { provide: ToastService, useValue: toast },
      ],
    });
    facade = TestBed.inject(StudentKeyPolicyFacade);
    facade.load('c1');
  }

  function setupWithPendingSave(initial: StudentKeyPolicy): Subject<StudentKeyPolicy> {
    const pending = new Subject<StudentKeyPolicy>();
    service = {
      ...catalogMocks(),
      policy: vi.fn(() => of(initial)),
      providerImpact: vi.fn(),
      save: vi.fn(() => pending),
    };
    toast = { success: vi.fn() };
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        StudentKeyPolicyFacade,
        { provide: StudentKeyPolicyService, useValue: service },
        { provide: ToastService, useValue: toast },
      ],
    });
    facade = TestBed.inject(StudentKeyPolicyFacade);
    facade.load('c1');
    return pending;
  }

  function savedRequest(call = 0): StudentKeyPolicyRequest {
    return service.save.mock.calls[call][1] as StudentKeyPolicyRequest;
  }

  beforeEach((): void => {
    vi.clearAllMocks();
  });

  it('T1: builds the view with the course models first, then the rest of the provider', () => {
    setup(
      policy({
        models: [courseModel('d1')],
        availableModels: [available('d1'), available('d2'), available('g1', 'gemini')],
      }),
    );

    const view = facade.view();
    expect(view.role).toBe('teacher');
    expect(view.main).toBe('on');
    expect(view.notice).toBeNull();
    expect(view.fallback).toBe('STUDENT_THEN_SYSTEM');
    expect(view.providers).toEqual([
      {
        id: 'openai',
        label: 'OpenAI',
        auth: 'apiKey',
        enabled: true,
        modelsTotal: 2,
        modelsEnabled: 1,
      },
      {
        id: 'gemini',
        label: 'Gemini',
        auth: 'apiKey',
        enabled: false,
        modelsTotal: 1,
        modelsEnabled: 0,
      },
      // The course catalog provider has no model yet, but it lists so its first one can be added.
      {
        id: 'groq',
        label: 'Groq',
        auth: 'apiKey',
        enabled: false,
        modelsTotal: 0,
        modelsEnabled: 0,
      },
    ]);
    expect(view.selectedProvider).toBe('openai');
    expect(view.models.map(model => [model.deploymentId, model.enabled, model.position])).toEqual([
      ['d1', true, 1],
      ['d2', false, null],
    ]);
  });

  it('T1b: a teacher with the course off adds the first model of a catalog provider with none', () => {
    setup(policy({ practiceMode: 'SYSTEM_ONLY', models: [], availableModels: [] }));

    expect(facade.view().main).toBe('off');
    expect(facade.view().providers.map(provider => provider.id)).toEqual(['groq']);
    expect(facade.view().selectedProvider).toBe('groq');
    expect(facade.view().models).toEqual([]);

    facade.catalogModelAdded({ provider: 'groq', modelId: 'llama-3', acceptRetention: true });

    expect(service.addCatalogModel).toHaveBeenCalledWith('c1', {
      provider: 'groq',
      modelId: 'llama-3',
      acceptRetention: true,
    });
  });

  it('T1c: turning on a provider with no model, or none at all, saves nothing and says why', () => {
    setup(policy({ practiceMode: 'SYSTEM_ONLY', models: [], availableModels: [] }));

    facade.providerToggled({ provider: 'groq', enabled: true });
    expect(service.save).not.toHaveBeenCalled();
    expect(toast.success).not.toHaveBeenCalled();
    expect(facade.view().error).toBe('Agregá un modelo a este proveedor para habilitarlo.');

    facade.providerToggled({ provider: '', enabled: true });
    expect(service.save).not.toHaveBeenCalled();
  });

  it('T2: locked by the code agent or by the organization', () => {
    setup(
      policy({
        organizationEnabled: false,
        organizationLockedReason: 'CODE_AGENT_OFF',
      }),
    );
    expect(facade.view().main).toBe('lockedByAgent');
    expect(facade.view().notice).toBe('agentOff');

    setup(policy({ organizationEnabled: false }));
    expect(facade.view().main).toBe('lockedByOrg');
    expect(facade.view().notice).toBe('orgOff');
  });

  it('T3: turning the course on without models sends every available model', () => {
    setup(
      policy({
        models: [],
        availableModels: [
          available('d1'),
          available('g1', 'gemini'),
          available('d3', 'openai', { assistedAllowed: false }),
        ],
      }),
    );

    facade.mainToggled(true);

    expect(savedRequest().practiceMode).toBe('STUDENT_THEN_SYSTEM');
    expect(savedRequest().models.map(model => model.deploymentId)).toEqual(['d1', 'g1']);
  });

  it('T4: turning the course off keeps the same models and sends SYSTEM_ONLY', () => {
    setup(
      policy({
        models: [courseModel('d1'), courseModel('g1', 'gemini')],
        availableModels: [available('d1'), available('g1', 'gemini')],
      }),
    );

    facade.mainToggled(false);

    expect(savedRequest().practiceMode).toBe('SYSTEM_ONLY');
    expect(savedRequest().models.map(model => model.deploymentId)).toEqual(['d1', 'g1']);
    expect(toast.success).toHaveBeenCalled();
  });

  it('T5: the fallback only changes the practice mode', () => {
    setup(policy({ models: [courseModel('d1')], availableModels: [available('d1')] }));

    facade.fallbackChanged('STUDENT_ONLY');

    expect(savedRequest().practiceMode).toBe('STUDENT_ONLY');
    expect(savedRequest().models.map(model => model.deploymentId)).toEqual(['d1']);
  });

  it('T6: turning a provider off removes all its models', () => {
    setup(
      policy({
        models: [courseModel('d1'), courseModel('g1', 'gemini')],
        availableModels: [available('d1'), available('g1', 'gemini')],
      }),
    );

    facade.providerToggled({ provider: 'openai', enabled: false });

    expect(savedRequest().models).toEqual([
      { provider: 'gemini', function: 'code_agent', deploymentId: 'g1' },
    ]);
  });

  it('T7: turning a provider on appends every available model of it', () => {
    setup(
      policy({
        models: [courseModel('g1', 'gemini')],
        availableModels: [available('d1'), available('d2'), available('g1', 'gemini')],
      }),
    );

    facade.providerToggled({ provider: 'openai', enabled: true });

    expect(savedRequest().models.map(model => model.deploymentId)).toEqual(['g1', 'd1', 'd2']);
  });

  it('T8: a model toggles on after its provider and off from the list', () => {
    setup(
      policy({
        models: [courseModel('d1')],
        availableModels: [available('d1'), available('d2'), available('g1', 'gemini')],
      }),
    );

    facade.modelToggled({ deploymentId: 'g1', enabled: true });
    expect(savedRequest().models.map(model => model.deploymentId)).toEqual(['d1', 'g1']);

    setup(
      policy({
        models: [courseModel('d1'), courseModel('d2')],
        availableModels: [available('d1'), available('d2')],
      }),
    );
    facade.modelToggled({ deploymentId: 'd1', enabled: false });
    expect(savedRequest().models.map(model => model.deploymentId)).toEqual(['d2']);
  });

  it('T9: moving a model swaps it with the enabled neighbour of its provider', () => {
    setup(
      policy({
        models: [courseModel('d1'), courseModel('d2'), courseModel('g1', 'gemini')],
        availableModels: [available('d1'), available('d2'), available('g1', 'gemini')],
      }),
    );

    facade.modelMoved({ deploymentId: 'd2', direction: -1 });

    expect(savedRequest().models.map(model => model.deploymentId)).toEqual(['d2', 'd1', 'g1']);
  });

  it('T10: the only model of the course is marked as the last one while the course is on', () => {
    setup(policy({ models: [courseModel('d1')], availableModels: [available('d1')] }));
    expect(facade.view().models[0].lastEnabled).toBe(true);

    setup(
      policy({
        models: [courseModel('d1'), courseModel('d2')],
        availableModels: [available('d1'), available('d2')],
      }),
    );
    expect(facade.view().models.every(model => !model.lastEnabled)).toBe(true);
  });

  it('T11: while a save is pending the view is busy and later actions are dropped', () => {
    const initial = policy({ models: [courseModel('d1')], availableModels: [available('d1')] });
    const pending = setupWithPendingSave(initial);

    facade.mainToggled(false);

    expect(facade.busy()).toBe(true);
    expect(facade.view().busy).toBe(true);

    facade.fallbackChanged('STUDENT_ONLY');
    facade.modelToggled({ deploymentId: 'd1', enabled: false });
    expect(service.save).toHaveBeenCalledTimes(1);

    pending.next(
      policy({
        practiceMode: 'SYSTEM_ONLY',
        models: [courseModel('d1')],
        availableModels: [available('d1')],
      }),
    );
    pending.complete();

    expect(facade.busy()).toBe(false);
    expect(facade.view().busy).toBe(false);
  });

  it('always sends function code_agent', () => {
    setup(policy({ models: [courseModel('d1')], availableModels: [available('d1')] }));

    facade.mainToggled(false);
    facade.providerToggled({ provider: 'openai', enabled: false });
    facade.modelToggled({ deploymentId: 'd1', enabled: true });
    facade.fallbackChanged('STUDENT_ONLY');

    for (const call of service.save.mock.calls) {
      const request = call[1] as StudentKeyPolicyRequest;
      expect(request.models.every(model => model.function === 'code_agent')).toBe(true);
    }
  });

  it('keeps the function of every model it resends', () => {
    const other = {
      ...courseModel('d1'),
      function: 'tutor',
    } as unknown as StudentKeyPolicy['models'][number];
    setup(
      policy({
        models: [other, courseModel('d2')],
        availableModels: [available('d1'), available('d2'), available('d3')],
      }),
    );

    facade.modelToggled({ deploymentId: 'd3', enabled: true });

    expect(savedRequest().models.map(model => model.function)).toEqual([
      'tutor',
      'code_agent',
      'code_agent',
    ]);
  });

  it('asks before removing a provider that students use, and removes it on confirm', () => {
    setup(
      policy({
        models: [courseModel('d1'), courseModel('g1', 'gemini')],
        availableModels: [available('d1'), available('g1', 'gemini')],
      }),
    );
    service.providerImpact.mockReturnValue(
      of({ courseId: 'c1', provider: 'openai', primaryCount: 3, backupCount: 1 }),
    );

    facade.providerToggled({ provider: 'openai', enabled: false });

    expect(service.save).not.toHaveBeenCalled();
    expect(facade.view().providerOffConfirm).toMatchObject({
      provider: 'openai',
      primary: 3,
      backup: 1,
    });

    facade.confirmProviderOff();

    expect(savedRequest().models.map(model => model.deploymentId)).toEqual(['g1']);
    expect(facade.view().providerOffConfirm).toBeNull();
  });

  it('cancelling the provider removal sends nothing', () => {
    setup(policy({ models: [courseModel('d1')], availableModels: [available('d1')] }));
    service.providerImpact.mockReturnValue(
      of({ courseId: 'c1', provider: 'openai', primaryCount: 1, backupCount: 0 }),
    );

    facade.providerToggled({ provider: 'openai', enabled: false });
    facade.cancelProviderOff();

    expect(service.save).not.toHaveBeenCalled();
    expect(facade.view().providerOffConfirm).toBeNull();
  });

  it('says why nothing happened when the last model would go away', () => {
    setup(
      policy({
        models: [courseModel('d1')],
        availableModels: [available('d1'), available('d2')],
      }),
    );

    facade.modelToggled({ deploymentId: 'd1', enabled: false });

    expect(service.save).not.toHaveBeenCalled();
    expect(facade.view().error).toContain('al menos un modelo');
  });

  it('does not turn the course on when there is no model to offer', () => {
    setup(policy({ practiceMode: 'SYSTEM_ONLY', models: [], availableModels: [] }));

    facade.mainToggled(true);

    expect(service.save).not.toHaveBeenCalled();
    expect(facade.view().error).toContain('no tiene modelos');
  });

  it('reads a missing organizationEnabled as on', () => {
    setup(
      policy({
        organizationEnabled: undefined as unknown as boolean,
        models: [courseModel('d1')],
        availableModels: [available('d1')],
      }),
    );

    expect(facade.view().main).toBe('on');
  });

  describe('stale models', () => {
    const stale = { ...courseModel('old', 'groq'), valid: false };
    const withStale = (): StudentKeyPolicy =>
      policy({
        models: [courseModel('d1'), courseModel('d2'), stale],
        availableModels: [available('d1'), available('d2'), available('d3')],
      });

    it('lists the pinned models that lost the organization mark, with the provider label', () => {
      setup(withStale());

      expect(facade.view().staleModels).toEqual([
        { deploymentId: 'old', modelId: 'old', provider: 'groq', providerLabel: 'groq' },
      ]);
    });

    it('uses the label of the provider when an available model knows it', () => {
      setup(
        policy({
          models: [courseModel('d1'), { ...courseModel('old'), valid: false }],
          availableModels: [available('d1')],
        }),
      );

      expect(facade.view().staleModels?.[0].providerLabel).toBe('OpenAI');
    });

    it('has no stale models when every pinned one is valid', () => {
      setup(policy({ models: [courseModel('d1')], availableModels: [available('d1')] }));

      expect(facade.view().staleModels).toEqual([]);
    });

    it('removing one saves the course without it and keeps the others', () => {
      setup(withStale());

      facade.staleModelRemoved('old');

      expect(savedRequest().models.map(model => model.deploymentId)).toEqual(['d1', 'd2']);
      expect(savedRequest().practiceMode).toBe('STUDENT_THEN_SYSTEM');
    });

    it('removing the only model of a student mode says one is needed and does not save', () => {
      setup(policy({ models: [stale], availableModels: [available('d1')] }));

      facade.staleModelRemoved('old');

      expect(service.save).not.toHaveBeenCalled();
      expect(facade.view().error).toContain('al menos un modelo');
    });

    it('removing the last model is allowed in SYSTEM_ONLY', () => {
      setup(
        policy({
          practiceMode: 'SYSTEM_ONLY',
          models: [stale],
          availableModels: [available('d1')],
        }),
      );

      facade.staleModelRemoved('old');

      expect(savedRequest().models).toEqual([]);
    });

    it('every other save keeps resending the stale pinned model', () => {
      const saves = [
        (): void => facade.providerToggled({ provider: 'openai', enabled: true }),
        (): void => facade.modelToggled({ deploymentId: 'd3', enabled: true }),
        (): void => facade.modelMoved({ deploymentId: 'd1', direction: 1 }),
        (): void => facade.fallbackChanged('STUDENT_ONLY'),
        (): void => facade.mainToggled(false),
      ];
      for (const save of saves) {
        setup(withStale());
        save();
        expect(savedRequest().models.map(model => model.deploymentId)).toContain('old');
      }
    });

    it('turning the provider of the stale model off removes it, as before', () => {
      setup(withStale());

      facade.providerToggled({ provider: 'groq', enabled: false });

      expect(savedRequest().models.map(model => model.deploymentId)).toEqual(['d1', 'd2']);
    });
  });
  describe('catalog', () => {
    it('loads the catalog with the policy and offers adding only when teachers can', () => {
      setup(policy());

      expect(service.catalog).toHaveBeenCalledWith('c1');
      expect(facade.view().catalog?.canAdd).toBe(true);
      expect(facade.view().catalog?.providers[0].id).toBe('p1');

      service.catalog = vi.fn(() => of(catalogOf({ teachersCanAdd: false })));
      facade.load('c1');
      expect(facade.view().catalog?.canAdd).toBe(false);
    });

    it('a catalog that fails hides the section but keeps the policy', () => {
      setup(policy());
      service.catalog.mockReturnValue(throwError(() => new Error('down')));

      facade.load('c1');

      expect(facade.status()).toBe('ready');
      expect(facade.view().catalog).toBeUndefined();
    });

    it('adding a provider posts the draft and reloads policy and catalog', () => {
      setup(policy());

      facade.catalogProviderAdded({ knownId: 'groq' });

      expect(service.addCatalogProvider).toHaveBeenCalledWith('c1', { knownId: 'groq' });
      expect(service.policy).toHaveBeenCalledTimes(2);
      expect(service.catalog).toHaveBeenCalledTimes(2);
      expect(facade.busy()).toBe(false);
      expect(toast.success).toHaveBeenCalled();
    });

    it('removing a provider and adding or removing a model call their endpoints', () => {
      setup(policy());

      facade.catalogProviderRemoved('p1');
      facade.catalogModelAdded({ provider: 'groq', modelId: 'm1', acceptRetention: true });
      facade.catalogModelRemoved('d1');

      expect(service.removeCatalogProvider).toHaveBeenCalledWith('c1', 'p1');
      expect(service.addCatalogModel).toHaveBeenCalledWith('c1', {
        provider: 'groq',
        modelId: 'm1',
        acceptRetention: true,
      });
      expect(service.removeCatalogModel).toHaveBeenCalledWith('c1', 'd1');
      expect(service.policy).toHaveBeenCalledTimes(4);
    });

    it('403 BYOK_CATALOG_TEACHERS_OFF shows the teachers-off text and does not reload', () => {
      setup(policy());
      service.addCatalogProvider.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 403,
              error: { status: 403, code: 'BYOK_CATALOG_TEACHERS_OFF' },
            }),
        ),
      );

      facade.catalogProviderAdded({ knownId: 'groq' });

      expect(facade.view().addError).toBe(
        'La organización no permite que los profesores agreguen proveedores ni modelos.',
      );
      expect(facade.busy()).toBe(false);
      expect(service.policy).toHaveBeenCalledTimes(1);
    });

    it('another failure is told once in addError and the next attempt clears it', () => {
      setup(policy());
      service.addCatalogModel.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 422, error: { status: 422 } })),
      );

      facade.catalogModelAdded({ provider: 'groq', modelId: 'x', acceptRetention: false });
      expect(facade.view().addError).not.toBeNull();

      facade.catalogModelAdded({ provider: 'groq', modelId: 'x', acceptRetention: true });
      expect(facade.view().addError).toBeNull();
    });

    it('M3: a new course with no models still offers the catalog, and cannot be turned on empty', () => {
      setup(policy({ practiceMode: 'SYSTEM_ONLY', availableModels: [] }));

      expect(facade.view().main).toBe('off');
      expect(facade.view().catalog?.canAdd).toBe(true);

      facade.mainToggled(true);

      expect(service.save).not.toHaveBeenCalled();
      expect(facade.view().error).not.toBeNull();
    });

    it('M4: marks as removable only the models listed in catalog.models', () => {
      setup(
        policy({
          models: [courseModel('own', 'groq')],
          availableModels: [available('own', 'groq'), available('org', 'groq')],
        }),
      );
      service.catalog.mockReturnValue(
        of(catalogOf({ models: [{ deploymentId: 'own', provider: 'groq', modelId: 'own' }] })),
      );
      facade.load('c1');

      const byId = Object.fromEntries(
        facade.view().models.map(item => [item.deploymentId, item.removable]),
      );
      expect(byId).toEqual({ own: true, org: false });
    });

    it('m1: a failed removal of a provider or a model sets error, once, and not addError', () => {
      setup(policy());
      service.removeCatalogProvider.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 500, error: { status: 500 } })),
      );
      facade.catalogProviderRemoved('p1');
      expect(facade.view().error).not.toBeNull();
      expect(facade.view().addError).toBeNull();
      expect(facade.busy()).toBe(false);
      expect(toast.success).not.toHaveBeenCalled();

      service.removeCatalogModel.mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 404, error: { status: 404 } })),
      );
      facade.catalogModelRemoved('d1');
      expect(facade.view().error).not.toBeNull();
      expect(facade.view().addError).toBeNull();
    });

    it('drops catalog actions while another save is pending', () => {
      const pending = setupWithPendingSave(policy({ models: [courseModel('d1')] }));
      facade.mainToggled(false);

      facade.catalogProviderAdded({ knownId: 'groq' });

      expect(service.addCatalogProvider).not.toHaveBeenCalled();
      pending.complete();
    });
  });

  describe('E2E findings', () => {
    function problem(status: number, code: string, field: string): ApiError {
      return new ApiError(
        {
          type: 'about:blank',
          title: 't',
          status,
          detail: 'd',
          instance: '',
          requestId: 'r',
          code,
          errors: field ? [{ field, code: 'X', params: {} }] : [],
        },
        null,
      );
    }

    it('F2: a 422 on base_url and a 409 give a specific text, not the generic one', () => {
      setup(policy());
      service.addCatalogProvider.mockReturnValueOnce(
        throwError(() => problem(422, 'VALIDATION_ERROR', 'base_url')),
      );
      facade.catalogProviderAdded({ label: 'A', baseUrl: 'http://x' });
      expect(facade.view().addError).toContain('https pública');

      service.addCatalogProvider.mockReturnValueOnce(
        throwError(() => problem(409, 'CONFLICT', '')),
      );
      facade.catalogProviderAdded({ label: 'A', baseUrl: 'https://x.test' });
      expect(facade.view().addError).toContain('otra URL');

      service.addCatalogModel.mockReturnValueOnce(throwError(() => problem(409, 'CONFLICT', '')));
      facade.catalogModelAdded({ provider: 'groq', modelId: 'm', acceptRetention: true });
      expect(facade.view().addError).toContain('ya está en el catálogo');
    });

    it('F5: each catalog provider counts the catalog models of its provider', () => {
      setup(policy());
      service.catalog.mockReturnValue(
        of(
          catalogOf({
            models: [
              { deploymentId: 'a', provider: 'groq', modelId: 'a' },
              { deploymentId: 'b', provider: 'groq', modelId: 'b' },
              { deploymentId: 'c', provider: 'other', modelId: 'c' },
            ],
          }),
        ),
      );
      facade.load('c1');

      expect(facade.view().catalog?.providers[0]).toMatchObject({ provider: 'groq', models: 2 });
    });

    it('F9: a pinned model marked invalid is not a row, not "enabled" and not counted', () => {
      setup(
        policy({
          models: [courseModel('d1'), { ...courseModel('gone'), valid: false }],
          availableModels: [available('d1')],
        }),
      );

      const view = facade.view();
      expect(view.models.map(m => m.deploymentId)).toEqual(['d1']);
      expect(view.providers[0]).toMatchObject({ modelsTotal: 1, modelsEnabled: 1 });
      expect(view.models[0].lastEnabled).toBe(true);
    });

    it('F9: N of M never has N above M, even with several invalid pins', () => {
      setup(
        policy({
          models: [
            courseModel('d1'),
            { ...courseModel('g1'), valid: false },
            { ...courseModel('g2'), valid: false },
          ],
          availableModels: [available('d1')],
        }),
      );

      const [only] = facade.view().providers;
      expect(only.modelsEnabled).toBeLessThanOrEqual(only.modelsTotal);
    });
  });
});
