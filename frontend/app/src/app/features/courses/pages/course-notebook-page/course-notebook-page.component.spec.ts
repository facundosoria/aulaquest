import { HttpErrorResponse } from '@angular/common/http';
import { Observable, concat, defer, last, of, throwError } from 'rxjs';
import { describe, expect, it } from 'vitest';

import { ApiError, ProblemDetails } from '../../../../core/models/problem-details.model';
import { NotebookProfile } from '../../data-access/notebook.models';
import {
  NotebookSettingsEffects,
  NotebookSettingsTarget,
  addPayload,
  blockedInstant,
  keyRejection,
  modelRejection,
  notebookKeyProviders,
  notebookSettingsSteps,
  pdfFileName,
  pdfKeyFor,
} from './course-notebook-page.component';

const extras = { name: '', labelIds: [] };

describe('addPayload', () => {
  it('tells apart two files and a link, so each add gets its own key', () => {
    const a = new File(['a'], 'a.pdf', { lastModified: 1 });
    const b = new File(['bb'], 'b.pdf', { lastModified: 1 });

    expect(addPayload({ ...extras, file: a })).toBe(addPayload({ ...extras, file: a }));
    expect(addPayload({ ...extras, file: a })).not.toBe(addPayload({ ...extras, file: b }));
    expect(addPayload({ ...extras, url: ' https://youtu.be/x ' })).toBe(
      addPayload({ ...extras, url: 'https://youtu.be/x' }),
    );
    expect(addPayload({ ...extras, url: 'https://youtu.be/x' })).not.toBe(
      addPayload({ ...extras, file: a }),
    );
  });
});

describe('notebookSettingsSteps', () => {
  const profile = { tone: 'formal' } as unknown as NotebookProfile;
  const rejected = (status: number): Observable<never> =>
    throwError(() => new HttpErrorResponse({ status }));

  interface FakeApi {
    readonly calls: string[];
    readonly target: NotebookSettingsTarget;
    readonly effects: { keySaved: number; profiles: NotebookProfile[] };
    readonly on: NotebookSettingsEffects;
  }

  /** A fake API that logs each call when it is sent (subscribed); the key answers what `keyAnswer` says. */
  function api(
    keyAnswer: Observable<void> = of(undefined),
    profileAnswer: Observable<NotebookProfile> = of(profile),
  ): FakeApi {
    const calls: string[] = [];
    const target: NotebookSettingsTarget = {
      cohortId: 'c1',
      conversationId: 'k1',
      api: {
        setKeyChoice: (_, source) =>
          defer(() => {
            calls.push(`key ${source}`);
            return keyAnswer;
          }),
        saveProfile: (_, input, conversation) =>
          defer(() => {
            calls.push(`profile ${conversation} ${JSON.stringify(input)}`);
            return profileAnswer;
          }),
        resetProfile: (_, conversation) =>
          defer(() => {
            calls.push(`reset ${conversation ?? 'default'}`);
            return of(undefined);
          }),
      },
    };
    const effects = { keySaved: 0, profiles: [] as NotebookProfile[] };
    const on: NotebookSettingsEffects = {
      keySaved: (): void => {
        effects.keySaved++;
      },
      profileSaved: (saved: NotebookProfile): void => {
        effects.profiles.push(saved);
      },
    };
    return { calls, target, effects, on };
  }

  function run(steps: Observable<unknown>[]): unknown {
    let failure: unknown = null;
    concat(...steps)
      .pipe(last())
      .subscribe({ error: (error: unknown) => (failure = error) });
    return failure;
  }

  it('chooses the key first, reads the notebook again, then saves the profile', () => {
    const { calls, target, effects, on } = api();
    const steps = notebookSettingsSteps(target, { key: 'course', profile: { tone: 'formal' } }, on);
    expect(run(steps)).toBeNull();
    expect(calls).toEqual(['key course', 'profile k1 {"tone":"formal"}']);
    expect(effects.keySaved).toBe(1);
    expect(effects.profiles).toEqual([profile]);
  });

  it('saves nothing else when the key cannot be chosen (422)', () => {
    const { calls, target, effects, on } = api(rejected(422));
    const steps = notebookSettingsSteps(
      target,
      { key: 'student', profile: { tone: 'formal' } },
      on,
    );
    expect((run(steps) as HttpErrorResponse).status).toBe(422);
    expect(calls).toEqual(['key student']);
    expect(effects.keySaved).toBe(0);
  });

  it('keeps the key saved when the profile fails after it', () => {
    const { calls, target, effects, on } = api(of(undefined), rejected(500));
    const steps = notebookSettingsSteps(target, { key: 'course', profile: { tone: 'formal' } }, on);
    expect((run(steps) as HttpErrorResponse).status).toBe(500);
    expect(calls).toHaveLength(2);
    expect(effects.keySaved).toBe(1);
    expect(effects.profiles).toEqual([]);
  });

  it('drops the profiles asked after the key, and sends nothing when nothing changed', () => {
    const { calls, target, on } = api();
    const restore = { everywhere: true, ownProfile: true };
    run(notebookSettingsSteps(target, { key: 'student', restore }, on));
    expect(calls).toEqual(['key student', 'reset k1', 'reset default']);

    const inherited = { everywhere: false, ownProfile: false };
    expect(notebookSettingsSteps(target, { restore: inherited }, on)).toEqual([]);
    expect(notebookSettingsSteps(target, {}, on)).toEqual([]);
  });

  /** The fake API plus `setKeyModel`, which logs the model and reads the list again. */
  function withModel(): FakeApi & { readonly models: { saved: number } } {
    const fake = api();
    const models = { saved: 0 };
    const target: NotebookSettingsTarget = {
      ...fake.target,
      api: {
        ...fake.target.api,
        setKeyModel: (_, deploymentId) =>
          defer(() => {
            fake.calls.push(`model ${deploymentId}`);
            return of({ pinnedProviders: [], models: [], selectedDeploymentId: deploymentId });
          }),
      },
    };
    const on: NotebookSettingsEffects = {
      ...fake.on,
      modelSaved: (): void => {
        models.saved++;
      },
    };
    return { ...fake, target, on, models };
  }

  it('picks the model after the key and before the profile, and reads the models again', () => {
    const { calls, target, on, models } = withModel();
    const steps = notebookSettingsSteps(
      target,
      { key: 'student', model: { deploymentId: 'd1' }, profile: { tone: 'formal' } },
      on,
    );
    expect(run(steps)).toBeNull();
    expect(calls).toEqual(['key student', 'model d1', 'profile k1 {"tone":"formal"}']);
    expect(models.saved).toBe(1);

    run(notebookSettingsSteps(target, { model: { deploymentId: null } }, on));
    expect(calls.at(-1)).toBe('model null');
  });

  it('sends no model when none was picked, or when the API cannot pick it', () => {
    const { calls, target, on } = withModel();
    run(notebookSettingsSteps(target, { key: 'course' }, on));
    expect(calls).toEqual(['key course']);

    const old = api();
    expect(notebookSettingsSteps(old.target, { model: { deploymentId: 'd1' } }, old.on)).toEqual(
      [],
    );
  });
});

describe('keyRejection', () => {
  const problem = (errors: ProblemDetails['errors']): ApiError =>
    new ApiError(
      {
        type: 'about:blank',
        title: 'x',
        status: 422,
        detail: 'x',
        instance: '/key',
        requestId: 'r1',
        code: 'VALIDATION_ERROR',
        errors,
      },
      'validation',
    );

  it('reads why the own key was refused from the item of source', () => {
    const refused = problem([{ field: 'source', code: 'X', params: { reason: 'KEY_FAILING' } }]);
    expect(keyRejection(refused)).toBe('KEY_FAILING');
  });

  it('says nothing for another field, an unknown reason or another error', () => {
    expect(
      keyRejection(problem([{ field: 'tone', code: 'X', params: { reason: 'NO_KEY' } }])),
    ).toBeNull();
    expect(
      keyRejection(problem([{ field: 'source', code: 'X', params: { reason: 'NEW' } }])),
    ).toBeNull();
    expect(keyRejection(new HttpErrorResponse({ status: 422 }))).toBeNull();
  });
});

describe('modelRejection', () => {
  const problem = (errors: ProblemDetails['errors']): ApiError =>
    new ApiError(
      {
        type: 'about:blank',
        title: 'x',
        status: 422,
        detail: 'x',
        instance: '/key/model',
        requestId: 'r1',
        code: 'VALIDATION_ERROR',
        errors,
      },
      'validation',
    );

  it('tells a model that is no longer available from the item of deployment_id', () => {
    const refused = (field: string): ApiError =>
      problem([{ field, code: 'X', params: { reason: 'MODEL_NOT_AVAILABLE' } }]);
    expect(modelRejection(refused('deployment_id'))).toBe('MODEL_NOT_AVAILABLE');
    expect(modelRejection(refused('deploymentId'))).toBe('MODEL_NOT_AVAILABLE');
  });

  it('says nothing for another field, another reason or another error', () => {
    expect(
      modelRejection(
        problem([{ field: 'source', code: 'X', params: { reason: 'MODEL_NOT_AVAILABLE' } }]),
      ),
    ).toBeNull();
    expect(
      modelRejection(problem([{ field: 'deployment_id', code: 'X', params: { reason: 'NEW' } }])),
    ).toBeNull();
    expect(modelRejection(new HttpErrorResponse({ status: 422 }))).toBeNull();
  });
});

describe('notebookKeyProviders', () => {
  it('lists the course providers first, then the pinned ones, each once', () => {
    expect(notebookKeyProviders(['opencode'], ['groq', 'opencode', 'groq'])).toEqual([
      'opencode',
      'groq',
    ]);
    expect(notebookKeyProviders([], [])).toEqual([]);
  });
});

describe('blockedInstant', () => {
  const now = new Date('2026-11-19T15:00:00Z');
  const detail = { resetsAt: null, provider: null, reason: null };

  it('blocks until the reset the backend sends', () => {
    expect(
      blockedInstant({ ...detail, resetsAt: '2026-11-20T03:00:00Z', retryAfterSeconds: 60 }, now),
    ).toBe('2026-11-20T03:00:00Z');
  });

  it('falls back on Retry-After, counted from now', () => {
    expect(blockedInstant({ ...detail, retryAfterSeconds: 120 }, now)).toBe(
      '2026-11-19T15:02:00.000Z',
    );
  });

  it('blocks nothing when the backend says neither', () => {
    expect(blockedInstant(detail, now)).toBeNull();
    expect(blockedInstant({ ...detail, retryAfterSeconds: null }, now)).toBeNull();
  });
});

describe('pdfFileName', () => {
  it('names the download after its source, with .pdf once', () => {
    expect(pdfFileName('Microservicios')).toBe('Microservicios.pdf');
    expect(pdfFileName('Resumen.PDF')).toBe('Resumen.PDF');
    expect(pdfFileName('  ')).toBe('resumen.pdf');
  });
});

describe('pdfKeyFor', () => {
  const newKey = (): string => 'k-new';

  it('repeats the kept key only for the same request', () => {
    expect(pdfKeyFor('k-1', '{"a":1}', '{"a":1}', newKey)).toBe('k-1');
  });

  it('takes a new key when the request changed after a failed try', () => {
    expect(pdfKeyFor('k-1', '{"a":1}', '{"a":2}', newKey)).toBe('k-new');
  });

  it('takes a new key when none was kept', () => {
    expect(pdfKeyFor(null, '{"a":1}', '{"a":1}', newKey)).toBe('k-new');
  });
});
