import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';

import { OrganizationScopedStorageService } from '../../../core/organization/organization-scoped-storage.service';
import { of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import {
  clearPendingJob,
  pendingJobStorage,
  readPendingJob,
  savePendingJob,
  StorageLike,
} from './pending-job';
import { PlatformAiRequest } from './platform-ai-request';
import { RubricAuthoringService } from './rubric-authoring-api';
import { RubricAssistInput, RubricAssistJob, RubricAuthoringLock } from './rubric-authoring.models';

const criteria = [{ name: 'Claridad', weight: 100, description: 'Explica con sus palabras.' }];
const input = { courseId: 'c1', rubricName: 'TP2', criteria, caseCount: 3, templateId: '' };
const running = {
  kind: 'proposal' as const,
  id: 'p9',
  rubricName: 'TP2',
  caseCount: 3,
  userPrompt: 'Armá',
  criteria,
  templateId: '',
  startedAt: 1,
};
const job = <R>(status: RubricAssistJob['status'], result?: R): RubricAssistJob<R> => ({
  id: 'j1',
  status,
  attempts: 0,
  ...(result ? { result } : {}),
});

describe('PlatformAiRequest', () => {
  let request: PlatformAiRequest;
  let api: Record<string, ReturnType<typeof vi.fn>>;
  let lock: RubricAuthoringLock;
  let storage: StorageLike;

  beforeEach(() => {
    vi.useFakeTimers();
    localStorage.clear();
    lock = { blocked: false, attempts_used: 0 };
    api = {
      previewPrompt: vi.fn(() =>
        of({ user_prompt: 'Armá una rúbrica', template_version: 'v1', case_count: 3 }),
      ),
      lock: vi.fn(() => of(lock)),
      requestPreflight: vi.fn(() => of(job('QUEUED'))),
      preflight: vi.fn(() => of(job('COMPLETED', { sufficient: true }))),
      requestProposal: vi.fn(() => of({ ...job('QUEUED'), id: 'p1' })),
      proposal: vi.fn(() =>
        of(job('COMPLETED', { schema_version: 1, dimensions: [], golden_cases: [] })),
      ),
    };
    const values = new Map<string, string>();
    storage = pendingJobStorage({
      getItem: (feature, key) => values.get(`${feature}:${key}`) ?? null,
      setItem: (feature, key, value) => void values.set(`${feature}:${key}`, value),
      removeItem: (feature, key) => void values.delete(`${feature}:${key}`),
    });
    TestBed.configureTestingModule({
      providers: [
        PlatformAiRequest,
        { provide: RubricAuthoringService, useValue: api },
        {
          provide: OrganizationScopedStorageService,
          useValue: {
            getItem: (feature: string, key: string) => values.get(`${feature}:${key}`) ?? null,
            setItem: (feature: string, key: string, value: string) =>
              void values.set(`${feature}:${key}`, value),
            removeItem: (feature: string, key: string) => void values.delete(`${feature}:${key}`),
          },
        },
      ],
    });
    request = TestBed.inject(PlatformAiRequest);
  });

  afterEach(() => vi.useRealTimers());

  it('opens with the suggested prompt and the attempts already used', () => {
    lock = { blocked: false, attempts_used: 2 };
    request.open(input);
    expect(request.phase()).toBe('edit');
    expect(request.prompt()).toBe('Armá una rúbrica');
    expect(request.attemptsUsed()).toBe(2);
  });

  it('opens straight on the block while it lasts', () => {
    lock = {
      blocked: true,
      attempts_used: 3,
      blocked_until: new Date(Date.now() + 60_000).toISOString(),
    };
    request.open(input);
    expect(request.phase()).toBe('blocked');
    expect(request.closable()).toBe(true);
  });

  it('checks the prompt, asks for the proposal and keeps it, leaving nothing to resume', async () => {
    request.open(input);
    request.setPrompt('  Armá una rúbrica de listas  ');
    request.send();
    await vi.runAllTimersAsync();
    expect(api['requestPreflight'].mock.calls[0][0]).toEqual({
      user_prompt: 'Armá una rúbrica de listas',
      dimensions: [{ key: 'claridad', ...criteria[0] }],
      case_count: 3,
    });
    expect((api['requestProposal'].mock.calls[0] as [RubricAssistInput])[0].preflight_id).toBe(
      'j1',
    );
    expect(request.phase()).toBe('ready');
    expect(request.proposal()?.schema_version).toBe(1);
  });

  it('holds a ready proposal until the teacher takes it, through a click outside or a reload', async () => {
    request.open(input);
    request.send();
    await vi.runAllTimersAsync();
    expect(request.phase()).toBe('ready');
    expect(request.closable()).toBe(false);
    request.close();
    expect(request.phase()).toBe('ready');
    expect(readPendingJob('c1', storage)).toMatchObject({ kind: 'proposal', id: 'p1' });
    expect(request.canResumeLater()).toBe(true);

    request.finish();
    expect(request.phase()).toBe('closed');
    expect(readPendingJob('c1', storage)).toBeNull();
    expect(request.canResumeLater()).toBe(false);
  });

  it('keeps a running job when the connection is lost, and follows it again on request', async () => {
    savePendingJob('c1', running, storage);
    api['proposal'].mockImplementation(() =>
      throwError(() => new HttpErrorResponse({ status: 503 })),
    );
    request.resume('c1');
    await vi.runAllTimersAsync();
    expect(request.phase()).toBe('failed');
    expect(request.failure()).toBe('CONNECTION');
    expect(readPendingJob('c1', storage)).toMatchObject({ id: 'p9' });

    api['proposal'].mockImplementation(() => of(job('RUNNING')));
    request.keepWaiting();
    expect(request.phase()).toBe('proposing');
    expect(request.failure()).toBeNull();
  });

  it('goes back to the prompt when the job to keep waiting for is not on record', async () => {
    api['preflight'].mockImplementation(() =>
      throwError(() => new HttpErrorResponse({ status: 503 })),
    );
    request.open(input);
    request.send();
    await vi.runAllTimersAsync();
    expect(request.failure()).toBe('CONNECTION');
    clearPendingJob('c1', storage);
    request.keepWaiting();
    expect(request.phase()).toBe('edit');
  });

  it('survives one failed check of the job without saying anything', async () => {
    savePendingJob('c1', running, storage);
    api['proposal'].mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 503 })));
    request.resume('c1');
    expect(request.phase()).toBe('proposing');
    await vi.runAllTimersAsync();
    expect(request.phase()).toBe('ready');
  });

  it('forgets a job only when the server says it is gone', async () => {
    savePendingJob('c1', running, storage);
    api['proposal'].mockReturnValueOnce(throwError(() => new HttpErrorResponse({ status: 404 })));
    request.resume('c1');
    await vi.runAllTimersAsync();
    expect(request.failure()).toBe('NOT_ENABLED');
    expect(readPendingJob('c1', storage)).toBeNull();
  });

  it('replays a preflight whose acceptance was lost after resuming', async () => {
    api['requestPreflight'].mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 503 })),
    );
    request.open(input);
    request.send();
    const firstKey = api['requestPreflight'].mock.calls[0][1] as string;
    expect(readPendingJob('c1', storage)).toMatchObject({
      kind: 'preflight',
      idempotencyKey: firstKey,
    });
    request.resume('c1');
    await vi.runAllTimersAsync();
    expect(api['requestPreflight'].mock.calls[1][1]).toBe(firstKey);
    expect(request.phase()).toBe('ready');
  });

  it('replays a proposal whose acceptance was lost after resuming', async () => {
    api['requestProposal'].mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 503 })),
    );
    request.open(input);
    request.send();
    await vi.runAllTimersAsync();
    const firstKey = api['requestProposal'].mock.calls[0][1] as string;
    expect(readPendingJob('c1', storage)).toMatchObject({
      kind: 'proposal',
      idempotencyKey: firstKey,
      preflightId: 'j1',
    });
    request.resume('c1');
    await vi.runAllTimersAsync();
    expect(api['requestProposal'].mock.calls[1][1]).toBe(firstKey);
    expect(request.phase()).toBe('ready');
  });

  it('forgets the checked job when asking for its proposal is refused', async () => {
    api['requestProposal'].mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({ status: 409, error: { code: 'AUTHORING_PREFLIGHT_REQUIRED' } }),
      ),
    );
    request.open(input);
    request.send();
    await vi.runAllTimersAsync();
    expect(request.failure()).toBe('PREFLIGHT_REQUIRED');
    expect(readPendingJob('c1', storage)).toBeNull();
  });

  it('cannot be closed while the AI works and keeps the job to resume it', () => {
    api['preflight'].mockReturnValue(of(job('RUNNING')));
    request.open(input);
    request.send();
    expect(request.phase()).toBe('checking');
    expect(request.closable()).toBe(false);
    request.close();
    expect(request.phase()).toBe('checking');
    expect(readPendingJob('c1', storage)).toMatchObject({
      kind: 'preflight',
      id: 'j1',
      rubricName: 'TP2',
    });
  });

  it('says what is missing, and blocks after the third insufficient try', async () => {
    api['preflight'].mockReturnValue(
      of(
        job('COMPLETED', {
          sufficient: false,
          missing: [{ dimension_key: 'claridad', reason: 'Falta' }],
        }),
      ),
    );
    lock = { blocked: false, attempts_used: 1 };
    request.open(input);
    request.send();
    await vi.runAllTimersAsync();
    expect(request.phase()).toBe('missing');
    expect(request.missing()).toEqual([{ key: 'claridad', reason: 'Falta' }]);

    lock = {
      blocked: true,
      attempts_used: 3,
      blocked_until: new Date(Date.now() + 600_000).toISOString(),
    };
    request.backToEdit();
    request.send();
    await vi.runAllTimersAsync();
    expect(request.phase()).toBe('blocked');
    expect(request.blockedUntil()).toBeGreaterThan(Date.now());
  });

  it('turns a 429, a busy person and a failed job into words', async () => {
    api['requestPreflight'].mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 429,
            error: { code: 'EVALUATION_AUTHORING_BLOCKED', retry_after: 30 },
          }),
      ),
    );
    request.open(input);
    request.send();
    expect(request.phase()).toBe('blocked');

    api['requestPreflight'].mockReturnValueOnce(
      throwError(
        () => new HttpErrorResponse({ status: 409, error: { code: 'AUTHORING_JOB_ACTIVE' } }),
      ),
    );
    request.backToEdit();
    request.send();
    expect(request.failure()).toBe('JOB_ACTIVE');

    api['proposal'].mockReturnValue(of({ ...job('FAILED'), failure_code: 'BUDGET_EXHAUSTED' }));
    request.backToEdit();
    request.send();
    await vi.runAllTimersAsync();
    expect(request.phase()).toBe('failed');
    expect(request.failure()).toBe('BUDGET_EXHAUSTED');
  });

  it('resumes a request left running in this browser', async () => {
    savePendingJob(
      'c1',
      {
        kind: 'proposal',
        id: 'p9',
        rubricName: 'TP2',
        caseCount: 3,
        userPrompt: 'Armá',
        criteria,
        templateId: '',
        startedAt: 1,
      },
      storage,
    );
    api['proposal'].mockReturnValueOnce(of(job('RUNNING')));
    const pending = request.resume('c1');
    expect(pending?.rubricName).toBe('TP2');
    expect(request.phase()).toBe('proposing');
    await vi.runAllTimersAsync();
    expect(api['proposal']).toHaveBeenCalledWith('p9');
    expect(request.phase()).toBe('ready');
    request.finish();
    expect(request.resume('c1')).toBeNull();
  });

  describe('weights of the prompt', () => {
    interface Item {
      name: string;
      weight: number;
    }
    const two = (first: number, second: number) => [
      { name: 'Claridad', weight: first, description: 'Explica.' },
      { name: 'Uso de ejemplos', weight: second, description: 'Da ejemplos.' },
    ];
    const keys = ['claridad', 'uso_de_ejemplos'];
    /** The text the server suggests: the template around one line per criterion. */
    const suggested = (items: Item[]): string =>
      [
        'Quiero evaluar según estas dimensiones:',
        ...items.map((item, i) => `- ${item.name} (clave ${keys[i]}, peso ${item.weight} %)`),
        'Para cada dimensión, bajala a tres niveles.',
      ].join('\n');
    const serve = (): void => {
      api['previewPrompt'].mockImplementation((_course: string, dimensions: Item[]) =>
        of({ user_prompt: suggested(dimensions), template_version: 'v1', case_count: 3 }),
      );
    };

    it('keeps the whole text in one editable prompt and sends it as it is', async () => {
      serve();
      request.open({ ...input, criteria: two(60, 40) });
      request.setPrompt(`Mi intro.\n${suggested(two(60, 40))}\nSé breve.`);
      request.send();
      await vi.runAllTimersAsync();
      const body = api['requestPreflight'].mock.calls[0][0] as RubricAssistInput;
      expect(body.user_prompt).toBe(`Mi intro.\n${suggested(two(60, 40))}\nSé breve.`);
      expect(body.dimensions.map(item => item.weight)).toEqual([60, 40]);
    });

    it('warns before sending other weights, and sends them anyway only when asked', async () => {
      serve();
      request.open({ ...input, criteria: two(30, 70) });
      request.setPrompt(suggested(two(60, 40)));
      request.send();
      expect(request.weightsWarning()).toBe('send');
      expect(request.phase()).toBe('edit');
      expect(api['requestPreflight']).not.toHaveBeenCalled();

      request.send(true);
      await vi.runAllTimersAsync();
      expect(request.weightsWarning()).toBeNull();
      const body = api['requestPreflight'].mock.calls[0][0] as RubricAssistInput;
      expect(body.user_prompt).toContain('peso 60 %');
      expect(body.dimensions.map(item => item.weight)).toEqual([30, 70]);
    });

    it('regenerates the text from the criteria only when the teacher asks', () => {
      serve();
      request.open({ ...input, criteria: two(30, 70) });
      request.setPrompt(suggested(two(60, 40)));
      request.send();
      expect(request.prompt()).toContain('peso 60 %');
      request.regenerate();
      expect(request.prompt()).toBe(suggested(two(30, 70)));
      expect(request.weightsWarning()).toBeNull();
    });

    it('drops a late suggestion when the dialog is closed or opened again meanwhile', () => {
      serve();
      request.open({ ...input, criteria: two(30, 70) });
      request.setPrompt(suggested(two(60, 40)));
      request.send();
      const late = new Subject<{
        user_prompt: string;
        template_version: string;
        case_count: number;
      }>();
      api['previewPrompt'].mockReturnValueOnce(late);
      request.regenerate();
      expect(request.regenerating()).toBe(true);
      request.backToEdit();
      request.close();
      expect(request.regenerating()).toBe(false);
      late.next({ user_prompt: 'tarde', template_version: 'v1', case_count: 3 });
      expect(request.prompt()).not.toBe('tarde');

      const second = new Subject<{
        user_prompt: string;
        template_version: string;
        case_count: number;
      }>();
      api['previewPrompt'].mockReturnValueOnce(second);
      request.open({ ...input, criteria: two(30, 70) }, suggested(two(60, 40)));
      request.regenerate();
      request.open({ ...input, criteria: two(30, 70) }, 'texto nuevo');
      second.next({ user_prompt: 'tarde 2', template_version: 'v1', case_count: 3 });
      expect(request.prompt()).toBe('texto nuevo');
      expect(request.regenerating()).toBe(false);
    });

    it('does not regenerate while the AI works on the text', () => {
      serve();
      request.open({ ...input, criteria: two(30, 70) });
      request.send(true);
      expect(request.phase()).not.toBe('edit');
      api['previewPrompt'].mockClear();
      request.regenerate();
      expect(api['previewPrompt']).not.toHaveBeenCalled();
      expect(request.regenerating()).toBe(false);
    });

    it('keeps the text and says so when it cannot be regenerated', () => {
      serve();
      request.open({ ...input, criteria: two(30, 70) });
      request.setPrompt(suggested(two(60, 40)));
      request.send();
      api['previewPrompt'].mockReturnValueOnce(
        throwError(() => new HttpErrorResponse({ status: 503 })),
      );
      request.regenerate();
      expect(request.prompt()).toContain('peso 60 %');
      expect(request.regenerateFailed()).toBe(true);
      expect(request.weightsWarning()).toBe('send');
    });

    it('opens a saved prompt without asking for a new one, warning when its weights changed', () => {
      serve();
      request.open({ ...input, criteria: two(30, 70) }, suggested(two(60, 40)), true);
      expect(api['previewPrompt']).not.toHaveBeenCalled();
      expect(request.prompt()).toBe(suggested(two(60, 40)));
      expect(request.preloaded()).toBe(true);
      expect(request.weightsWarning()).toBe('loaded');
      request.keepText();
      expect(request.weightsWarning()).toBeNull();
      expect(request.prompt()).toBe(suggested(two(60, 40)));

      request.open({ ...input, criteria: two(60, 40) }, suggested(two(60, 40)), true);
      expect(request.weightsWarning()).toBeNull();
    });

    it('resumes a request not sent yet with its own text, even with other weights', () => {
      serve();
      savePendingJob(
        'c1',
        {
          kind: 'preflight',
          idempotencyKey: 'k1',
          rubricName: 'TP2',
          caseCount: 3,
          userPrompt: suggested(two(10, 90)),
          criteria: two(60, 40),
          templateId: '',
          startedAt: 1,
        },
        storage,
      );
      request.resume('c1');
      expect(request.prompt()).toContain('peso 10 %');
      expect(api['previewPrompt']).not.toHaveBeenCalled();
      expect(api['requestPreflight']).toHaveBeenCalledTimes(1);
    });
  });

  it('reads 403 and 404 as no permission and not enabled', () => {
    api['previewPrompt'].mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 404, error: {} })),
    );
    request.open(input);
    expect(request.failure()).toBe('NOT_ENABLED');
    api['previewPrompt'].mockReturnValueOnce(
      throwError(() => new HttpErrorResponse({ status: 403, error: {} })),
    );
    request.open(input);
    expect(request.failure()).toBe('FORBIDDEN');
  });
});
