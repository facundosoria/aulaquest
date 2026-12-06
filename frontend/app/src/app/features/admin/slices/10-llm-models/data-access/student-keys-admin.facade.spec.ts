import { TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../../core/i18n/i18n-testing';
import { ApiError } from '../../../../../core/models/problem-details.model';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  StudentKeysAdminModel,
  StudentKeysProviderEntry,
  StudentKeysSettings,
} from './student-keys-admin.models';
import { StudentKeysAdminService } from './student-keys-admin.service';
import { StudentKeysAdminFacade } from './student-keys-admin.facade';

const settings: StudentKeysSettings = {
  enabled: true,
  locked: false,
  lockedReason: null,
  disabledReason: null,
  updatedAt: '2026-11-19T10:00:00Z',
  updatedBy: 'Ana Admin',
  teachersCanAdd: false,
};

function provider(
  id: string,
  enabled: boolean,
  modelsTotal = 2,
  modelsEnabled = 1,
): StudentKeysProviderEntry {
  return {
    provider: id,
    providerLabel: id === 'chatgpt-codex' ? 'ChatGPT Codex' : id,
    enabled,
    modelsTotal,
    modelsEnabled,
  };
}

function model(overrides: Partial<StudentKeysAdminModel> = {}): StudentKeysAdminModel {
  return {
    deploymentId: 'dep-1',
    provider: 'openai',
    modelId: 'gpt-x',
    displayName: 'GPT X',
    tutorEnabled: false,
    codeAgentEnabled: true,
    providerLabel: 'OpenAI',
    host: 'api.openai.com',
    retentionClass: 'FORCED_NO_STORE',
    acceptedForAssistedLevels: true,
    acceptedBy: null,
    acceptedAt: null,
    probeMode: 'MODELS',
    ...overrides,
  };
}

function apiError(status: number, code: string, message: string): ApiError {
  return new ApiError(
    {
      type: 'about:blank',
      title: 'Error',
      status,
      detail: 'server text',
      instance: '',
      requestId: 'req-1',
      code,
    },
    null,
    message,
  );
}

const byok = {
  known: [{ knownId: 'groq', label: 'Groq', baseUrl: 'https://api.groq.com/openai/v1' }],
  providers: [
    {
      id: 'p-1',
      provider: 'acme-1',
      label: 'Acme',
      baseUrl: 'https://llm.acme.test/v1',
      knownId: null,
      models: 0,
    },
  ],
};

describe('StudentKeysAdminFacade', () => {
  let facade: StudentKeysAdminFacade;
  let service: {
    settings: ReturnType<typeof vi.fn>;
    saveSettings: ReturnType<typeof vi.fn>;
    providers: ReturnType<typeof vi.fn>;
    saveProvider: ReturnType<typeof vi.fn>;
    models: ReturnType<typeof vi.fn>;
    saveModels: ReturnType<typeof vi.fn>;
    addCatalogModel: ReturnType<typeof vi.fn>;
    removeCatalogModel: ReturnType<typeof vi.fn>;
    byokProviders: ReturnType<typeof vi.fn>;
    addByokProvider: ReturnType<typeof vi.fn>;
    removeByokProvider: ReturnType<typeof vi.fn>;
    addProviderModel: ReturnType<typeof vi.fn>;
  };
  let toast: { success: ReturnType<typeof vi.fn>; error: ReturnType<typeof vi.fn> };

  const knownProviders = [provider('openai', false), provider('groq', true)];
  const knownModels = [
    model(),
    model({ deploymentId: 'dep-2', provider: 'groq', modelId: 'llama', retentionClass: 'UNKNOWN' }),
  ];

  function load(overrides: Partial<StudentKeysSettings> = {}): void {
    service.settings.mockReturnValue(of({ ...settings, ...overrides }));
    service.providers.mockReturnValue(of(knownProviders));
    service.models.mockReturnValue(of(knownModels));
    facade.load();
  }

  beforeEach(() => {
    service = {
      settings: vi.fn(),
      saveSettings: vi.fn(),
      providers: vi.fn(),
      saveProvider: vi.fn(),
      models: vi.fn(),
      saveModels: vi.fn(),
      addCatalogModel: vi.fn(),
      removeCatalogModel: vi.fn(),
      byokProviders: vi.fn().mockReturnValue(of(byok)),
      addByokProvider: vi.fn(),
      removeByokProvider: vi.fn(),
      addProviderModel: vi.fn(),
    };
    toast = { success: vi.fn(), error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        StudentKeysAdminFacade,
        { provide: StudentKeysAdminService, useValue: service },
        { provide: ToastService, useValue: toast },
        provideFakeI18n(),
      ],
    });
    facade = TestBed.inject(StudentKeysAdminFacade);
  });

  it('A1 builds the view with the first enabled provider selected', () => {
    load();

    const view = facade.view();
    expect(view?.role).toBe('admin');
    expect(view?.main).toBe('on');
    expect(view?.notice).toBeNull();
    expect(view?.fallback).toBeNull();
    expect(view?.selectedProvider).toBe('groq');
    expect(view?.providers).toEqual([
      {
        id: 'openai',
        label: 'openai',
        auth: 'apiKey',
        enabled: false,
        modelsTotal: 2,
        modelsEnabled: 1,
      },
      {
        id: 'groq',
        label: 'groq',
        auth: 'apiKey',
        enabled: true,
        modelsTotal: 2,
        modelsEnabled: 1,
      },
    ]);
    expect(view?.models).toEqual([
      {
        deploymentId: 'dep-2',
        modelId: 'llama',
        enabled: true,
        retentionClass: 'UNKNOWN',
        accepted: true,
        needsAcceptance: false,
        probeMode: 'MODELS',
        position: null,
        lastEnabled: false,
      },
    ]);
    expect(facade.loading()).toBe(false);
  });

  it('A2 a locked organization turns the switch into lockedByAgent and warns', () => {
    load({ locked: true });

    expect(facade.view()?.main).toBe('lockedByAgent');
    expect(facade.view()?.notice).toBe('agentOff');
  });

  it('A3 a disabled organization turns the view off', () => {
    load({ enabled: false });

    expect(facade.view()?.main).toBe('off');
    expect(facade.view()?.notice).toBe('off');
  });

  it('A4 toggles the main switch with a PUT and a toast', () => {
    load();
    service.saveSettings.mockReturnValue(of({ ...settings, enabled: false }));

    facade.mainToggled(false);

    expect(service.saveSettings).toHaveBeenCalledWith(false);
    expect(facade.view()?.main).toBe('off');
    expect(toast.success).toHaveBeenCalledWith('studentKeys.toast.mainOff');
    expect(facade.busy()).toBe(false);
  });

  it('A5 a locked 409 shows the error and reads the settings again', () => {
    load();
    const locked = apiError(409, 'STUDENT_KEYS_LOCKED_BY_CODE_AGENT', 'Turn the code agent on');
    service.saveSettings.mockReturnValue(throwError(() => locked));
    service.settings.mockReturnValue(of({ ...settings, locked: true }));

    facade.mainToggled(true);

    expect(facade.error()).toBe('Turn the code agent on');
    expect(service.settings).toHaveBeenCalledTimes(2);
    expect(facade.view()?.main).toBe('lockedByAgent');
    expect(facade.busy()).toBe(false);
  });

  it('A6 toggles one provider and keeps its returned state', () => {
    load();
    const updated = provider('openai', true, 2, 2);
    service.saveProvider.mockReturnValue(of(updated));
    service.models.mockReturnValue(of([]));
    service.providers.mockReturnValue(of([updated]));

    facade.providerToggled({ provider: 'openai', enabled: true });

    expect(service.saveProvider).toHaveBeenCalledWith('openai', true);
    expect(facade.view()?.providers[0]).toMatchObject({ id: 'openai', enabled: true });
    expect(toast.success).toHaveBeenCalledWith('studentKeys.toast.saved');
  });

  it('A6b turns off and back on a provider the courses use but with no organization model', () => {
    // The backend counts only organization models for the admin, so a course-only provider is 0 of 0.
    const courseOnly = (enabled: boolean): StudentKeysProviderEntry =>
      provider('course-llm', enabled, 0, 0);
    service.settings.mockReturnValue(of(settings));
    service.providers.mockReturnValue(of([courseOnly(true)]));
    service.models.mockReturnValue(of([]));
    facade.load();

    service.saveProvider.mockReturnValueOnce(of(courseOnly(false)));
    service.providers.mockReturnValue(of([courseOnly(false)]));
    facade.providerToggled({ provider: 'course-llm', enabled: false });
    expect(facade.view()?.providers[0]).toMatchObject({ id: 'course-llm', enabled: false });

    service.saveProvider.mockReturnValueOnce(of(courseOnly(true)));
    service.providers.mockReturnValue(of([courseOnly(true)]));
    facade.providerToggled({ provider: 'course-llm', enabled: true });

    expect(service.saveProvider.mock.calls).toEqual([
      ['course-llm', false],
      ['course-llm', true],
    ]);
    expect(facade.view()?.providers[0]).toMatchObject({ id: 'course-llm', enabled: true });
    expect(facade.error()).toBeNull();
  });

  it('A7 sends every enabled mark of every provider, without the toggled-off one, and the tutor off', () => {
    load();
    service.saveModels.mockReturnValue(of([]));
    service.models.mockReturnValue(of([]));
    service.providers.mockReturnValue(of(knownProviders));

    facade.modelToggled({ deploymentId: 'dep-2', enabled: false });

    expect(service.saveModels).toHaveBeenCalledWith([
      {
        deploymentId: 'dep-1',
        tutorEnabled: false,
        codeAgentEnabled: true,
        acceptedForAssistedLevels: true,
        probeMode: 'MODELS',
      },
    ]);
    expect(service.models).toHaveBeenCalledTimes(2);
  });

  it('A7b sends only the models with the code agent on', () => {
    load();
    service.saveModels.mockReturnValue(of([]));
    service.models.mockReturnValue(of([]));
    service.providers.mockReturnValue(of(knownProviders));

    facade.modelToggled({ deploymentId: 'dep-1', enabled: false });

    const sent = service.saveModels.mock.calls[0][0] as { deploymentId: string }[];
    expect(sent.map(mark => mark.deploymentId)).toEqual(['dep-2']);
  });

  it('A7c reloads the models and the counters after the main toggle', () => {
    load();
    service.saveSettings.mockReturnValue(of({ ...settings, enabled: false }));
    service.models.mockReturnValue(of([]));
    service.providers.mockReturnValue(of(knownProviders));
    const before = service.models.mock.calls.length;

    facade.mainToggled(false);

    expect(service.models.mock.calls.length).toBe(before + 1);
  });

  describe('a failed save puts the switch back, because it already flipped on the click', () => {
    it('the main switch shows the request, then the saved value again', () => {
      load({ enabled: false });
      const save = new Subject<StudentKeysSettings>();
      service.saveSettings.mockReturnValue(save);

      facade.mainToggled(true);
      expect(facade.view()?.main).toBe('on');

      save.error(apiError(500, 'X', 'Down'));
      expect(facade.view()?.main).toBe('off');
      expect(facade.error()).toBe('Down');
      expect(facade.busy()).toBe(false);
    });

    it('a provider switch', () => {
      load();
      const save = new Subject<StudentKeysProviderEntry>();
      service.saveProvider.mockReturnValue(save);

      facade.providerToggled({ provider: 'openai', enabled: true });
      expect(facade.view()?.providers[0]).toMatchObject({ id: 'openai', enabled: true });

      save.error(apiError(500, 'X', 'Down'));
      expect(facade.view()?.providers[0]).toMatchObject({ id: 'openai', enabled: false });
    });

    it('a model switch and its acceptance', () => {
      load();
      const save = new Subject<unknown>();
      service.saveModels.mockReturnValue(save);

      facade.modelToggled({ deploymentId: 'dep-2', enabled: false });
      expect(facade.view()?.models[0]).toMatchObject({ deploymentId: 'dep-2', enabled: false });
      save.error(apiError(500, 'X', 'Down'));
      expect(facade.view()?.models[0]).toMatchObject({ deploymentId: 'dep-2', enabled: true });

      const accept = new Subject<unknown>();
      service.saveModels.mockReturnValue(accept);
      facade.acceptanceChanged({ deploymentId: 'dep-2', accepted: false });
      expect(facade.view()?.models[0]).toMatchObject({ accepted: false, enabled: false });
      accept.error(apiError(500, 'X', 'Down'));
      expect(facade.view()?.models[0]).toMatchObject({ accepted: true, enabled: true });
    });

    it('the teachers switch', () => {
      load();
      const save = new Subject<StudentKeysSettings>();
      service.saveSettings.mockReturnValue(save);

      facade.teachersCanAddChanged(true);
      expect(facade.view()?.teachersCanAdd).toBe(true);

      save.error(apiError(500, 'X', 'Down'));
      expect(facade.view()?.teachersCanAdd).toBe(false);
    });

    it('a saved change whose refresh fails keeps the value the server took', () => {
      load();
      service.saveModels.mockReturnValue(of([]));
      service.models.mockReturnValue(throwError(() => apiError(500, 'X', 'Down')));

      facade.modelToggled({ deploymentId: 'dep-2', enabled: false });

      expect(facade.view()?.models[0]).toMatchObject({ deploymentId: 'dep-2', enabled: false });
      expect(facade.error()).toBe('Down');
    });
  });

  it('A8 unchecking the acceptance disables the model and drops it from the PUT', () => {
    load();
    service.saveModels.mockReturnValue(of([]));
    service.models.mockReturnValue(of([]));
    service.providers.mockReturnValue(of(knownProviders));

    facade.acceptanceChanged({ deploymentId: 'dep-1', accepted: false });

    expect(service.saveModels).toHaveBeenCalledWith([
      {
        deploymentId: 'dep-2',
        tutorEnabled: false,
        codeAgentEnabled: true,
        acceptedForAssistedLevels: true,
        probeMode: 'MODELS',
      },
    ]);
  });

  it('A9 sends the probe mode of the chosen model', () => {
    load();
    service.saveModels.mockReturnValue(of([]));
    service.models.mockReturnValue(of([]));
    service.providers.mockReturnValue(of(knownProviders));

    facade.probeChanged({ deploymentId: 'dep-1', probeMode: 'CHAT_1_TOKEN' });

    expect(service.saveModels.mock.calls[0][0]).toContainEqual({
      deploymentId: 'dep-1',
      tutorEnabled: false,
      codeAgentEnabled: true,
      acceptedForAssistedLevels: true,
      probeMode: 'CHAT_1_TOKEN',
    });
  });

  function loadWithOffModel(): void {
    const off = model({
      deploymentId: 'dep-new',
      provider: 'groq',
      modelId: 'llama-new',
      retentionClass: 'UNKNOWN',
      acceptedForAssistedLevels: false,
      codeAgentEnabled: false,
    });
    service.settings.mockReturnValue(of(settings));
    service.providers.mockReturnValue(of(knownProviders));
    service.models.mockReturnValue(of([model(), off]));
    facade.load();
    service.saveModels.mockReturnValue(of([]));
  }

  it('A13 accepting a model that is off accepts and enables it in the same PUT', () => {
    loadWithOffModel();

    facade.acceptanceChanged({ deploymentId: 'dep-new', accepted: true });

    expect(service.saveModels).toHaveBeenCalledWith([
      {
        deploymentId: 'dep-1',
        tutorEnabled: false,
        codeAgentEnabled: true,
        acceptedForAssistedLevels: true,
        probeMode: 'MODELS',
      },
      {
        deploymentId: 'dep-new',
        tutorEnabled: false,
        codeAgentEnabled: true,
        acceptedForAssistedLevels: true,
        probeMode: 'MODELS',
      },
    ]);
  });

  it('A14 a probe change on a model that is off sends nothing', () => {
    loadWithOffModel();

    facade.probeChanged({ deploymentId: 'dep-new', probeMode: 'CHAT_1_TOKEN' });

    expect(service.saveModels).not.toHaveBeenCalled();
    expect(facade.busy()).toBe(false);
  });

  it('A10 a successful catalog add reloads the catalog and tells it', () => {
    load();
    const added = model({
      deploymentId: 'dep-codex',
      provider: 'chatgpt-codex',
      modelId: 'gpt-5.6-luna',
    });
    service.addCatalogModel.mockReturnValue(of(added));
    service.models.mockReturnValue(of([...knownModels, added]));
    service.providers.mockReturnValue(of(knownProviders));

    facade.catalogAdd('gpt-5.6-luna');

    expect(service.addCatalogModel).toHaveBeenCalledWith('gpt-5.6-luna');
    expect(service.models).toHaveBeenCalledTimes(2);
    expect(toast.success).toHaveBeenCalledWith('studentKeys.toast.added');
    expect(facade.addError()).toBeNull();
  });

  it('A11 a locked catalog add reports the add error and reads the settings again', () => {
    load();
    service.addCatalogModel.mockReturnValue(
      throwError(() =>
        apiError(409, 'STUDENT_KEYS_LOCKED_BY_CODE_AGENT', 'Turn the code agent on'),
      ),
    );
    service.settings.mockReturnValue(of({ ...settings, locked: true }));

    facade.catalogAdd('gpt-5.6-luna');

    expect(facade.addError()).toBe('Turn the code agent on');
    expect(facade.error()).toBeNull();
    expect(service.settings).toHaveBeenCalledTimes(2);
  });

  it('A12 a catalog remove deletes the deployment and reloads the catalog', () => {
    load();
    service.removeCatalogModel.mockReturnValue(of(undefined));
    service.models.mockReturnValue(of(knownModels.slice(1)));
    service.providers.mockReturnValue(of(knownProviders));

    facade.catalogRemove('dep-1');

    expect(service.removeCatalogModel).toHaveBeenCalledWith('dep-1');
    expect(service.models).toHaveBeenCalledTimes(2);
    expect(toast.success).toHaveBeenCalledWith('studentKeys.toast.removed');
  });

  it('B1 the view carries the catalog (all removable) and the teachers switch', () => {
    load();

    expect(facade.view()?.catalog).toEqual({
      canAdd: true,
      known: byok.known,
      providers: [
        {
          id: 'p-1',
          provider: 'acme-1',
          label: 'Acme',
          baseUrl: 'https://llm.acme.test/v1',
          knownId: null,
          models: 0,
          scope: 'ORGANIZATION',
          removable: true,
        },
      ],
    });
    expect(facade.view()?.teachersCanAdd).toBe(false);
  });

  it('B2 adds a provider, reloads the catalog and toasts once', () => {
    load();
    service.addByokProvider.mockReturnValue(of(byok.providers[0]));

    facade.providerAdded({ knownId: 'groq' });

    expect(service.addByokProvider).toHaveBeenCalledWith({ knownId: 'groq' });
    expect(service.byokProviders).toHaveBeenCalledTimes(2);
    expect(toast.success).toHaveBeenCalledWith('studentKeys.toast.providerAdded');
    expect(facade.busy()).toBe(false);
  });

  it('B3 a provider add failure goes to the add error, with no toast', () => {
    load();
    service.addByokProvider.mockReturnValue(
      throwError(() => apiError(409, 'BYOK_PROVIDER_URL_CONFLICT', 'Host in use')),
    );

    facade.providerAdded({ label: 'Acme', baseUrl: 'https://llm.acme.test/v1' });

    expect(facade.addError()).toBe('Host in use');
    expect(facade.error()).toBeNull();
    expect(toast.success).not.toHaveBeenCalled();
  });

  it('B4 removes a provider by id and reloads', () => {
    load();
    service.removeByokProvider.mockReturnValue(of(undefined));

    facade.providerRemoved('p-1');

    expect(service.removeByokProvider).toHaveBeenCalledWith('p-1');
    expect(service.models).toHaveBeenCalledTimes(2);
    expect(service.byokProviders).toHaveBeenCalledTimes(2);
    expect(toast.success).toHaveBeenCalledWith('studentKeys.toast.providerRemoved');
  });

  it('B5 a provider removal failure shows the screen error', () => {
    load();
    service.removeByokProvider.mockReturnValue(
      throwError(() => apiError(404, 'NOT_FOUND', 'Gone')),
    );

    facade.providerRemoved('p-1');

    expect(facade.error()).toBe('Gone');
  });

  it('B6 adds a model of a catalog provider with its retention flag', () => {
    load();
    service.addProviderModel.mockReturnValue(of(model()));
    const draft = { provider: 'acme-1', modelId: 'm-1', acceptRetention: true };

    facade.modelAdded(draft);

    expect(service.addProviderModel).toHaveBeenCalledWith(draft);
    expect(toast.success).toHaveBeenCalledWith('studentKeys.toast.modelAdded');
  });

  it('B7 the teachers switch saves it with the current main switch', () => {
    load();
    service.saveSettings.mockReturnValue(of({ ...settings, teachersCanAdd: true }));

    facade.teachersCanAddChanged(true);

    expect(service.saveSettings).toHaveBeenCalledWith(true, true);
    expect(facade.view()?.teachersCanAdd).toBe(true);
  });

  it('B8 ignores catalog actions while busy', () => {
    load();
    facade.busy.set(true);

    facade.providerAdded({ knownId: 'groq' });
    facade.providerRemoved('p-1');
    facade.teachersCanAddChanged(true);

    expect(service.addByokProvider).not.toHaveBeenCalled();
    expect(service.removeByokProvider).not.toHaveBeenCalled();
    expect(service.saveSettings).not.toHaveBeenCalled();
  });

  describe('E2E findings', () => {
    function problem(status: number, code: string, field: string, params = {}): ApiError {
      return new ApiError(
        {
          type: 'about:blank',
          title: 'Error',
          status,
          detail: 'server text',
          instance: '',
          requestId: 'req-1',
          code,
          params,
          errors: field ? [{ field, code: 'X', params: {} }] : [],
        },
        null,
        'generic',
      );
    }

    it('F2: a provider 422 on base_url, a 409 and the limit get their own text', () => {
      load();
      service.addByokProvider.mockReturnValueOnce(
        throwError(() => problem(422, 'VALIDATION_ERROR', 'base_url')),
      );
      facade.providerAdded({ label: 'A', baseUrl: 'https://x.test' });
      expect(facade.addError()).toBe('studentKeys.catalog.error.providerUrl');

      service.addByokProvider.mockReturnValueOnce(throwError(() => problem(409, 'CONFLICT', '')));
      facade.providerAdded({ label: 'A', baseUrl: 'https://x.test' });
      expect(facade.addError()).toBe('studentKeys.catalog.error.providerHost');

      service.addByokProvider.mockReturnValueOnce(
        throwError(() => problem(422, 'VALIDATION_ERROR', '', { max: 50 })),
      );
      facade.providerAdded({ knownId: 'groq' });
      expect(facade.addError()).toBe('studentKeys.catalog.error.limit');
    });

    it('F2: a model 409 is a duplicate and a 422 on retention or provider says which', () => {
      load();
      service.addProviderModel.mockReturnValueOnce(throwError(() => problem(409, 'CONFLICT', '')));
      facade.modelAdded({ provider: 'acme-1', modelId: 'm', acceptRetention: true });
      expect(facade.addError()).toBe('studentKeys.catalog.error.modelDuplicate');

      service.addProviderModel.mockReturnValueOnce(
        throwError(() => problem(422, 'VALIDATION_ERROR', 'accept_retention')),
      );
      facade.modelAdded({ provider: 'acme-1', modelId: 'm', acceptRetention: false });
      expect(facade.addError()).toBe('studentKeys.catalog.error.modelRetention');

      service.addProviderModel.mockReturnValueOnce(
        throwError(() => problem(422, 'VALIDATION_ERROR', 'provider')),
      );
      facade.modelAdded({ provider: 'nope', modelId: 'm', acceptRetention: true });
      expect(facade.addError()).toBe('studentKeys.catalog.error.modelProvider');
    });

    it('D5: a repeated model 409 says where it is loaded from params.scope (tpi-llm 4.133.0)', () => {
      load();
      service.addProviderModel.mockReturnValueOnce(
        throwError(() => problem(409, 'CONFLICT', '', { scope: 'ORGANIZATION' })),
      );
      facade.modelAdded({ provider: 'acme-1', modelId: 'm', acceptRetention: true });
      expect(facade.addError()).toBe('studentKeys.catalog.error.modelDuplicateOrganization');

      service.addProviderModel.mockReturnValueOnce(
        throwError(() => problem(409, 'CONFLICT', '', { scope: 'COURSE' })),
      );
      facade.modelAdded({ provider: 'acme-1', modelId: 'm', acceptRetention: true });
      expect(facade.addError()).toBe('studentKeys.catalog.error.modelDuplicateCourse');

      service.addProviderModel.mockReturnValueOnce(
        throwError(() => problem(409, 'CONFLICT', '', { scope: 'ELSEWHERE' })),
      );
      facade.modelAdded({ provider: 'acme-1', modelId: 'm', acceptRetention: true });
      expect(facade.addError()).toBe('studentKeys.catalog.error.modelDuplicate');
    });

    it('D5: saving the marks with a deployment outside the catalog (422) shows the error on screen', () => {
      load();
      service.saveModels.mockReturnValueOnce(
        throwError(() => problem(422, 'VALIDATION_ERROR', 'models')),
      );

      facade.modelToggled({ deploymentId: 'dep-2', enabled: false });

      expect(facade.error()).toBe('generic');
      expect(facade.addError()).toBeNull();
    });

    it('F5/F6: the catalog providers carry their model count and known id', () => {
      service.byokProviders.mockReturnValue(
        of({ ...byok, providers: [{ ...byok.providers[0], knownId: 'groq', models: 3 }] }),
      );
      load();

      expect(facade.view()?.catalog?.providers[0]).toMatchObject({ models: 3, knownId: 'groq' });
    });
  });
});
