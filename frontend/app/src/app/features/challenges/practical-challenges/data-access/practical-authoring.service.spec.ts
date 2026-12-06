import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApplicationRef } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { firstValueFrom } from 'rxjs';

import { vi } from 'vitest';

import {
  SKIP_ERROR_TOAST,
  SKIP_SERVICE_UNAVAILABLE_RETRY,
} from '../../../../core/interceptors/auth.interceptor';
import { caseConverterInterceptor } from '../../../../core/interceptors/case-converter.interceptor';
import { I18nPort } from '../../../../core/i18n';
import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';

import {
  PRACTICAL_AUTHORING_IDEMPOTENCY_HEADER,
  PRACTICAL_AUTHORING_INSTRUCTION_MAX_CHARS,
  PRACTICAL_AUTHORING_USER_INSTRUCTION_MAX_CHARS,
  PracticalAuthoringError,
  PracticalAuthoringService,
  newPracticalAuthoringIdempotencyKey,
  practicalAuthoringDecisionEndpoint,
  practicalAuthoringOperationEndpoint,
  practicalAuthoringOperationsEndpoint,
  practicalAuthoringPendingProposalEndpoint,
  practicalAuthoringProposalEndpoint,
  practicalAuthoringSnapshotEndpoint,
  toPracticalAuthoringError,
  withPracticalAuthoringLayoutRules,
} from './practical-authoring.service';
import {
  isPracticalAuthoringOperationActive,
  isPracticalAuthoringOperationTerminal,
} from './practical-authoring.models';

/** Lets the resource take the flushed answer: httpResource settles asynchronously. */
const settled = (): Promise<void> => TestBed.inject(ApplicationRef).whenStable();

const operationWire = (overrides: Record<string, unknown> = {}): Record<string, unknown> => ({
  operation_id: 'operation-1',
  challenge_id: 'challenge-1',
  status: 'PENDING_DISPATCH',
  base_revision: 'abc123',
  snapshot_sha256: 'snapshot-1',
  proposal_id: null,
  created_at: '2026-10-23T10:00:00Z',
  updated_at: '2026-10-23T10:00:00Z',
  expires_at: '2026-10-23T10:10:00Z',
  error_code: null,
  ...overrides,
});

const proposalWire = (overrides: Record<string, unknown> = {}): Record<string, unknown> => ({
  proposal_id: 'proposal-1',
  operation_id: 'operation-1',
  challenge_id: 'challenge-1',
  status: 'PENDING_REVIEW',
  base_revision: 'abc123',
  snapshot_sha256: 'snapshot-1',
  summary: 'Agrega validaciones.',
  operations: [
    {
      operation: 'MODIFY',
      path: 'src/main/a_B.java',
      before_sha256: 'before-1',
      after_content: 'línea con acentos\r\nsegunda línea',
    },
  ],
  created_at: '2026-10-23T10:00:00Z',
  updated_at: '2026-10-23T10:00:00Z',
  expires_at: '2026-10-30T10:00:00Z',
  decided_at: null,
  ...overrides,
});

describe('PracticalAuthoringService', () => {
  let service: PracticalAuthoringService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([caseConverterInterceptor])),
        provideHttpClientTesting(),
        provideFakeI18n(),
      ],
    });
    service = TestBed.inject(PracticalAuthoringService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('builds the authoring endpoints without duplicating the API base', () => {
    expect(practicalAuthoringOperationsEndpoint('challenge-1')).toBe(
      '/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    expect(practicalAuthoringOperationEndpoint('challenge-1', 'operation 1')).toBe(
      '/practical-challenge/challenges/challenge-1/authoring/operations/operation%201',
    );
    expect(practicalAuthoringPendingProposalEndpoint('challenge-1')).toBe(
      '/practical-challenge/challenges/challenge-1/authoring/proposals/pending',
    );
    expect(practicalAuthoringProposalEndpoint('challenge-1', 'proposal-1')).toBe(
      '/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1',
    );
    expect(practicalAuthoringDecisionEndpoint('challenge-1', 'proposal-1')).toBe(
      '/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1/decision',
    );
    expect(practicalAuthoringSnapshotEndpoint('challenge-1', 'operation 1')).toBe(
      '/practical-challenge/challenges/challenge-1/authoring/operations/operation%201/snapshot',
    );
  });

  it('keys the recovery read as a resource without retrying or duplicating the base', async () => {
    service.selectOperation('challenge-1', 'operation 1');
    TestBed.tick();

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations/operation%201',
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.context.get(SKIP_SERVICE_UNAVAILABLE_RETRY)).toBe(true);
    request.flush(operationWire({ status: 'GENERATING' }));
    await settled();

    expect(service.operation.value()?.status).toBe('GENERATING');
  });

  it('keeps a missing tracked operation in the resource and never creates one', async () => {
    service.selectOperation('challenge-1', 'operation-1');
    TestBed.tick();

    http
      .expectOne('/api/practical-challenge/challenges/challenge-1/authoring/operations/operation-1')
      .flush(
        {
          status: 404,
          code: 'authoring_operation_not_found',
          detail: 'The operation does not exist',
        },
        { status: 404, statusText: 'Not Found' },
      );
    await settled();

    expect(service.operation.error()).toBeTruthy();
    http.expectNone('/api/practical-challenge/challenges/challenge-1/authoring/operations');
  });

  it('discovers the pending proposal without a local id and decodes its wire body', async () => {
    service.selectPendingProposal('challenge-1');
    TestBed.tick();

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/proposals/pending',
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.context.get(SKIP_SERVICE_UNAVAILABLE_RETRY)).toBe(true);
    request.flush(proposalWire());
    await settled();

    const discovered = service.pendingProposal.value();
    expect(discovered?.proposalId).toBe('proposal-1');
    expect(discovered?.operations[0]?.beforeSha256).toBe('before-1');
    expect(discovered?.operations[0]?.afterContent).toBe('línea con acentos\r\nsegunda línea');
  });

  it('keeps the 204 absence as a settled null instead of an error', async () => {
    service.selectPendingProposal('challenge-1');
    TestBed.tick();

    http
      .expectOne('/api/practical-challenge/challenges/challenge-1/authoring/proposals/pending')
      .flush(null, { status: 204, statusText: 'No Content' });
    await settled();

    expect(service.pendingProposal.error()).toBeFalsy();
    expect(service.pendingProposal.hasValue()).toBe(true);
    expect(service.pendingProposal.value()).toBeNull();
  });

  it('never reads the pending route as a proposal id and never creates on absence', async () => {
    service.selectPendingProposal('challenge-1');
    TestBed.tick();
    http
      .expectOne('/api/practical-challenge/challenges/challenge-1/authoring/proposals/pending')
      .flush(null, { status: 204, statusText: 'No Content' });
    await settled();

    http.expectNone(
      '/api/practical-challenge/challenges/challenge-1/authoring/proposals/pending/decision',
    );
    http.expectNone('/api/practical-challenge/challenges/challenge-1/authoring/operations');
    expect(service.pendingProposal.value()).toBeNull();
  });

  it('creates an operation with snake_case body and the Idempotency-Key header', async () => {
    const pending = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Agregá validación de rango.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-1',
      }),
    );

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.headers.get(PRACTICAL_AUTHORING_IDEMPOTENCY_HEADER)).toBe('intent-1');
    expect(request.request.body).toEqual({
      instruction: withPracticalAuthoringLayoutRules('Agregá validación de rango.', 'es'),
      base_revision: 'abc123',
    });
    const body = request.request.body as { instruction: string };
    expect(body.instruction).toBe(
      withPracticalAuthoringLayoutRules('Agregá validación de rango.', 'es'),
    );
    expect(body.instruction.endsWith('Agregá validación de rango.')).toBe(true);

    request.flush(operationWire(), { status: 202, statusText: 'Accepted' });

    expect(await pending).toEqual({
      operationId: 'operation-1',
      challengeId: 'challenge-1',
      status: 'PENDING_DISPATCH',
      baseRevision: 'abc123',
      snapshotSha256: 'snapshot-1',
      proposalId: null,
      createdAt: '2026-10-23T10:00:00Z',
      updatedAt: '2026-10-23T10:00:00Z',
      expiresAt: '2026-10-23T10:10:00Z',
      errorCode: null,
    });
  });

  it('sends the complete current draft as exact draft_files bytes', async () => {
    const draftFiles = [
      { path: 'README.md', content: 'Draft only\n' },
      {
        path: 'src/main/java/ar/edu/utn/Main.java',
        content: 'class Main {\r\n  String label = "á";\r\n}\r\n',
      },
      { path: 'tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java', content: '' },
    ];
    const start = {
      challengeId: 'challenge-1',
      instruction: 'Agregá validación de rango.',
      baseRevision: 'abc123',
      idempotencyKey: 'intent-draft',
      draftFiles,
    };
    const pending = firstValueFrom(service.createOperation(start));

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    expect(request.request.body).toEqual({
      instruction: withPracticalAuthoringLayoutRules('Agregá validación de rango.', 'es'),
      base_revision: 'abc123',
      draft_files: draftFiles,
    });
    request.flush(operationWire(), { status: 202, statusText: 'Accepted' });
    await pending;
  });

  it('keeps the legacy body when no draft is supplied and sends an explicit empty draft as []', async () => {
    const legacy = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Agregá validación de rango.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-legacy',
      }),
    );
    const legacyRequest = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    expect((legacyRequest.request.body as Record<string, unknown>)['draft_files']).toBeUndefined();
    legacyRequest.flush(operationWire(), { status: 202, statusText: 'Accepted' });
    await legacy;

    const empty = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Agregá validación de rango.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-empty',
        draftFiles: [],
      }),
    );
    const emptyRequest = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    expect((emptyRequest.request.body as Record<string, unknown>)['draft_files']).toEqual([]);
    emptyRequest.flush(operationWire(), { status: 202, statusText: 'Accepted' });
    await empty;
  });

  it('reads the frozen server snapshot with no store caching and no automatic retry', async () => {
    service.selectSnapshot('challenge-1', 'operation 1');
    TestBed.tick();

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations/operation%201/snapshot',
    );
    expect(request.request.method).toBe('GET');
    expect(request.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    expect(request.request.context.get(SKIP_SERVICE_UNAVAILABLE_RETRY)).toBe(true);
    request.flush({
      operation_id: 'operation-1',
      challenge_id: 'challenge-1',
      base_revision: 'abc123',
      snapshot_sha256: 'e653b2e6d1ee58783afa5e4a6a497832fc3d570edcf101289105634e35d1b03d',
      files: [
        {
          path: 'README.md',
          content: 'Draft only\n',
          sha256: '0d00af7d08ef8045144cd6a3b2abcddd25413b2c1c10c1307bada61afb11a2df',
        },
      ],
    });
    await settled();

    expect(service.snapshot.value()).toEqual({
      operationId: 'operation-1',
      challengeId: 'challenge-1',
      baseRevision: 'abc123',
      snapshotSha256: 'e653b2e6d1ee58783afa5e4a6a497832fc3d570edcf101289105634e35d1b03d',
      files: [
        {
          path: 'README.md',
          content: 'Draft only\n',
          sha256: '0d00af7d08ef8045144cd6a3b2abcddd25413b2c1c10c1307bada61afb11a2df',
        },
      ],
    });

    service.reloadSnapshot();
    TestBed.tick();
    http
      .expectOne(
        '/api/practical-challenge/challenges/challenge-1/authoring/operations/operation%201/snapshot',
      )
      .flush(
        { status: 404, code: 'authoring_operation_not_found' },
        { status: 404, statusText: 'Not Found' },
      );
    await settled();
    expect(service.snapshot.error()).toBeTruthy();
  });

  it('asks for the summary and explanations in Spanish when the interface is in Spanish', async () => {
    const pending = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Agregá validación de rango.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-es',
      }),
    );

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    const body = request.request.body as { instruction: string };
    expect(body.instruction).toContain('Spanish (es)');
    expect(body.instruction).not.toContain('English (en)');
    expect(body.instruction).toContain('never translate them');
    expect(body.instruction.endsWith('Agregá validación de rango.')).toBe(true);

    request.flush(operationWire(), { status: 202, statusText: 'Accepted' });
    await pending;
  });

  it('asks for the summary and explanations in English when the interface is in English', async () => {
    void TestBed.inject(I18nPort).setLang('en');

    const pending = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Add range validation.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-en',
      }),
    );

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    const body = request.request.body as { instruction: string };
    expect(body.instruction).toContain('English (en)');
    expect(body.instruction).not.toContain('Spanish (es)');
    expect(body.instruction.endsWith('Add range validation.')).toBe(true);

    request.flush(operationWire(), { status: 202, statusText: 'Accepted' });
    await pending;
  });

  it('keeps the same enriched body on retry even after the interface language changes', async () => {
    const start = {
      challengeId: 'challenge-1',
      instruction: 'Agregá validación de rango.',
      baseRevision: 'abc123',
      idempotencyKey: 'intent-1',
      language: 'es',
    } as const;
    const pending = firstValueFrom(service.createOperation(start));
    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    const firstBody = request.request.body as { instruction: string; base_revision: string };
    request.flush(operationWire(), { status: 202, statusText: 'Accepted' });
    await pending;

    void TestBed.inject(I18nPort).setLang('en');

    const retry = firstValueFrom(service.createOperation(start));
    const retryRequest = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    expect(retryRequest.request.headers.get(PRACTICAL_AUTHORING_IDEMPOTENCY_HEADER)).toBe(
      'intent-1',
    );
    const retryBody = retryRequest.request.body as { instruction: string; base_revision: string };
    expect(retryBody).toEqual(firstBody);
    expect(retryBody.instruction).toContain('Spanish (es)');

    retryRequest.flush(operationWire(), { status: 200, statusText: 'OK' });
    await retry;
  });

  it('uses the new language for a new intent after the interface language changes', async () => {
    const first = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Agregá validación de rango.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-es',
      }),
    );
    http
      .expectOne('/api/practical-challenge/challenges/challenge-1/authoring/operations')
      .flush(operationWire(), { status: 202, statusText: 'Accepted' });
    await first;

    void TestBed.inject(I18nPort).setLang('en');

    const second = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Agregá validación de rango.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-en',
      }),
    );
    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    const body = request.request.body as { instruction: string };
    expect(body.instruction).toContain('English (en)');
    expect(body.instruction).not.toContain('Spanish (es)');
    request.flush(operationWire(), { status: 202, statusText: 'Accepted' });
    await second;
  });

  it('builds the same guided instruction for the same input and keeps the professor text whole', () => {
    const instruction = '  Agregá un test privado para el caso vacío.  ';
    const first = withPracticalAuthoringLayoutRules(instruction);
    const second = withPracticalAuthoringLayoutRules(instruction, 'es');

    expect(first).toBe(second);
    expect(first).toContain('Spanish (es)');
    expect(first.endsWith(instruction)).toBe(true);
    expect(first).toContain('tests/src/test/java/ar/edu/utn/hidden/');
    expect(first).toContain('Never create a private or hidden test');
    expect(first).toContain('tests/grading.yml');
    expect(first).toContain('never create a root grading.yml or grading.yaml');
    expect(first).toContain('use MODIFY (or DELETE) for it, never CREATE');
    expect(first).toContain('src/main/');
    expect(first).toContain('src/test/java/ar/edu/utn/visible/');
    expect(first).toContain('never at src/test/java/ar/edu/utn/public/');
    expect(first).toContain('name each file by its basename only');
    expect(first).toContain('never translate them');
  });

  // The copilot wrote a hidden test of a stack challenge at tests/src/ because the rules told it to, and the
  // publication refused the template with HIDDEN_TEST_OUTSIDE_COMPONENT (2026-11-22).
  it('tells the copilot the component layout of a stack challenge, read from the frozen draft', async () => {
    const draftFiles = [
      { path: 'components/api/pom.xml', content: '<project/>' },
      {
        path: 'tests/components/api/src/test/java/ar/edu/utn/hidden/ApiStarterTest.java',
        content: '',
      },
    ];
    const guided = withPracticalAuthoringLayoutRules('Agregá un test privado.', 'es', draftFiles);

    expect(guided).toBe(
      withPracticalAuthoringLayoutRules('Agregá un test privado.', 'es', draftFiles),
    );
    expect(guided).toContain(
      'tests/components/api/src/test/java/ar/edu/utn/hidden/<Name>Test.java',
    );
    expect(guided).toContain('components/api/src/test/java/ar/edu/utn/visible/');
    expect(guided).not.toContain('go at tests/src/test/java/ar/edu/utn/hidden/');
    expect(guided).toContain('A hidden test found under tests/src/ is misplaced');
    expect(guided.endsWith('Agregá un test privado.')).toBe(true);
    expect(withPracticalAuthoringLayoutRules('Agregá un test privado.', 'es', [])).toContain(
      'go at tests/src/test/java/ar/edu/utn/hidden/',
    );

    const pending = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Agregá un test privado.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-stack',
        draftFiles,
      }),
    );
    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    expect((request.request.body as { instruction: string }).instruction).toBe(guided);
    request.flush(operationWire(), { status: 202, statusText: 'Accepted' });
    await pending;
  });

  it('rejects an instruction over the enriched LLM limit without sending it or truncating it', async () => {
    // The exported max fits every language; only the longest rule (pt) exceeds at max + 1.
    const instruction = 'x'.repeat(PRACTICAL_AUTHORING_USER_INSTRUCTION_MAX_CHARS + 1);

    const result = await firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction,
        baseRevision: 'abc123',
        idempotencyKey: 'intent-1',
        language: 'pt',
      }),
    ).catch((failure: unknown) => failure);

    expect(result).toBeInstanceOf(PracticalAuthoringError);
    expect((result as PracticalAuthoringError).status).toBe(400);
    expect((result as PracticalAuthoringError).code).toBe('invalid_authoring_request');
    http.expectNone('/api/practical-challenge/challenges/challenge-1/authoring/operations');
  });

  for (const lang of ['es', 'en', 'pt'] as const) {
    it(`keeps the whole enriched ${lang} request within the 4000-character contract at the boundary`, () => {
      const instruction = 'x'.repeat(PRACTICAL_AUTHORING_USER_INSTRUCTION_MAX_CHARS);
      const stackDraft = [{ path: 'components/api/pom.xml', content: '<project/>' }];

      const classic = withPracticalAuthoringLayoutRules(instruction, lang);
      const stack = withPracticalAuthoringLayoutRules(instruction, lang, stackDraft);

      // The reserve is made for the longest layout (the stack one), so the classic one always fits with room to spare.
      expect(classic.length).toBeLessThan(stack.length);
      expect(stack.length).toBeLessThanOrEqual(PRACTICAL_AUTHORING_INSTRUCTION_MAX_CHARS);
      // Portuguese has the longest language rule: with the stack layout it is the worst case at the exact boundary.
      if (lang === 'pt') {
        expect(stack.length).toBe(PRACTICAL_AUTHORING_INSTRUCTION_MAX_CHARS);
      }
      expect(classic.endsWith(instruction)).toBe(true);
      expect(stack.endsWith(instruction)).toBe(true);
    });
  }

  it('reads a replayed 200 answer as camelCase and keeps the same request key', async () => {
    const pending = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Agregá validación de rango.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-1',
      }),
    );

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    expect(request.request.headers.get(PRACTICAL_AUTHORING_IDEMPOTENCY_HEADER)).toBe('intent-1');
    request.flush(operationWire({ status: 'GENERATING' }), { status: 200, statusText: 'OK' });

    expect((await pending).status).toBe('GENERATING');
  });

  it('maps a reused idempotency key to the safe backend code without retrying', async () => {
    const pending = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Otra instrucción.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-1',
      }),
    );

    http.expectOne('/api/practical-challenge/challenges/challenge-1/authoring/operations').flush(
      {
        status: 422,
        code: 'idempotency_key_reused',
        detail: 'The idempotency key was already used with a different payload',
      },
      { status: 422, statusText: 'Unprocessable Entity' },
    );

    const error = await pending.catch((failure: unknown) => failure);
    expect(error).toBeInstanceOf(PracticalAuthoringError);
    expect((error as PracticalAuthoringError).status).toBe(422);
    expect((error as PracticalAuthoringError).code).toBe('idempotency_key_reused');
    http.expectNone('/api/practical-challenge/challenges/challenge-1/authoring/operations');
  });

  it('keeps Retry-After from a throttled read for the caller', async () => {
    const pending = firstValueFrom(
      service.decideProposal({
        challengeId: 'challenge-1',
        proposalId: 'proposal-1',
        decision: 'ACCEPT',
        acceptedPaths: ['src/main/a_B.java'],
      }),
    );

    http
      .expectOne(
        '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1/decision',
      )
      .flush(
        { status: 429, code: 'invalid_authoring_request' },
        { status: 429, statusText: 'Too Many Requests', headers: { 'Retry-After': '7' } },
      );

    const error = await pending.catch((failure: unknown) => failure);
    expect((error as PracticalAuthoringError).retryAfter).toBe('7');
  });

  it('opts the decision out of the automatic 503 retry and leaves creation retryable', async () => {
    const decisionPending = firstValueFrom(
      service.decideProposal({
        challengeId: 'challenge-1',
        proposalId: 'proposal-1',
        decision: 'REJECT',
        acceptedPaths: [],
      }),
    );
    const decision = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1/decision',
    );
    expect(decision.request.context.get(SKIP_SERVICE_UNAVAILABLE_RETRY)).toBe(true);
    expect(decision.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    decision.flush(proposalWire({ status: 'REJECTED', operations: [] }));
    await decisionPending;

    const createPending = firstValueFrom(
      service.createOperation({
        challengeId: 'challenge-1',
        instruction: 'Agregá una validación.',
        baseRevision: 'abc123',
        idempotencyKey: 'intent-1',
      }),
    );
    const create = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/operations',
    );
    expect(create.request.context.get(SKIP_SERVICE_UNAVAILABLE_RETRY)).toBe(false);
    expect(create.request.context.get(SKIP_ERROR_TOAST)).toBe(true);
    create.flush(operationWire());
    await createPending;
  });

  it('decides an ACCEPT with the explicit path subset and keeps path/content bytes intact', async () => {
    const pending = firstValueFrom(
      service.decideProposal({
        challengeId: 'challenge-1',
        proposalId: 'proposal-1',
        decision: 'ACCEPT',
        acceptedPaths: ['src/main/a_B.java'],
      }),
    );

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1/decision',
    );
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toEqual({
      decision: 'ACCEPT',
      accepted_paths: ['src/main/a_B.java'],
    });

    request.flush(proposalWire({ status: 'ACCEPTED', decided_at: '2026-10-23T10:05:00Z' }));

    const decided = await pending;
    expect(decided.status).toBe('ACCEPTED');
    expect(decided.decidedAt).toBe('2026-10-23T10:05:00Z');
    expect(decided.operations).toEqual([
      {
        operation: 'MODIFY',
        path: 'src/main/a_B.java',
        beforeSha256: 'before-1',
        afterContent: 'línea con acentos\r\nsegunda línea',
      },
    ]);
  });

  it('decides a REJECT with an empty selection and reads the empty operations list', async () => {
    const pending = firstValueFrom(
      service.decideProposal({
        challengeId: 'challenge-1',
        proposalId: 'proposal-1',
        decision: 'REJECT',
        acceptedPaths: [],
      }),
    );

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1/decision',
    );
    expect(request.request.body).toEqual({ decision: 'REJECT', accepted_paths: [] });
    request.flush(proposalWire({ status: 'REJECTED', operations: [] }));

    expect((await pending).operations).toEqual([]);
  });

  it('does not retry a decision whose response is lost', async () => {
    const pending = firstValueFrom(
      service.decideProposal({
        challengeId: 'challenge-1',
        proposalId: 'proposal-1',
        decision: 'ACCEPT',
        acceptedPaths: ['src/main/a_B.java'],
      }),
    );

    http
      .expectOne(
        '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1/decision',
      )
      .error(new ProgressEvent('error'));

    const error = await pending.catch((failure: unknown) => failure);
    expect(error).toBeInstanceOf(PracticalAuthoringError);
    http.expectNone(
      '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1/decision',
    );
  });

  it('keeps the proposal resource disabled until a challenge and proposal are selected', async () => {
    TestBed.tick();
    http.expectNone(() => true);

    service.selectProposal('challenge-1', 'proposal-1');
    TestBed.tick();

    const request = http.expectOne(
      '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1',
    );
    expect(request.request.method).toBe('GET');
    request.flush(proposalWire());
    await settled();

    expect(service.proposal.hasValue()).toBe(true);
    expect(service.proposal.value()?.proposalId).toBe('proposal-1');
    expect(service.proposal.value()?.operations[0].path).toBe('src/main/a_B.java');
    expect(service.proposal.value()?.operations[0].afterContent).toBe(
      'línea con acentos\r\nsegunda línea',
    );
  });

  it('keeps the cached proposal value while a reload is in flight', async () => {
    const url = '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1';
    service.selectProposal('challenge-1', 'proposal-1');
    TestBed.tick();
    http.expectOne(url).flush(proposalWire());
    await settled();
    const cached = service.proposal.value();
    expect(cached?.status).toBe('PENDING_REVIEW');

    service.reloadProposal();
    TestBed.tick();

    expect(service.proposal.isLoading()).toBe(true);
    expect(service.proposal.hasValue()).toBe(true);
    expect(service.proposal.value()).toBe(cached);

    http
      .expectOne(url)
      .flush(proposalWire({ status: 'ACCEPTED', decided_at: '2026-10-23T10:05:00Z' }));
    await settled();

    expect(service.proposal.isLoading()).toBe(false);
    expect(service.proposal.value()?.status).toBe('ACCEPTED');
  });

  it('keeps the cached proposal error while a reload is in flight', async () => {
    const url = '/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1';
    service.selectProposal('challenge-1', 'proposal-1');
    TestBed.tick();
    http
      .expectOne(url)
      .flush(
        { status: 503, code: 'course_authoring_policy_unavailable' },
        { status: 503, statusText: 'Service Unavailable' },
      );
    await settled();
    const cachedError = service.proposal.error();
    expect(cachedError).toBeTruthy();
    expect(service.proposal.hasValue()).toBe(false);

    service.reloadProposal();
    TestBed.tick();

    expect(service.proposal.isLoading()).toBe(true);
    expect(service.proposal.error()).toBe(cachedError);
    expect(service.proposal.hasValue()).toBe(false);

    http.expectOne(url).flush(proposalWire());
    await settled();

    expect(service.proposal.isLoading()).toBe(false);
    expect(service.proposal.error()).toBeUndefined();
    expect(service.proposal.value()?.status).toBe('PENDING_REVIEW');
  });

  it('maps a stale proposal GET to the safe code with the real interceptor', async () => {
    service.selectProposal('challenge-1', 'proposal-1');
    TestBed.tick();

    http
      .expectOne('/api/practical-challenge/challenges/challenge-1/authoring/proposals/proposal-1')
      .flush(
        { status: 409, code: 'stale_authoring_proposal' },
        { status: 409, statusText: 'Conflict' },
      );
    await settled();

    const error = toPracticalAuthoringError(service.proposal.error(), 'GET proposal');
    expect(error.status).toBe(409);
    expect(error.code).toBe('stale_authoring_proposal');
  });

  it('exposes active and terminal operation guards', () => {
    expect(isPracticalAuthoringOperationActive('PENDING_DISPATCH')).toBe(true);
    expect(isPracticalAuthoringOperationActive('ACCEPTED')).toBe(true);
    expect(isPracticalAuthoringOperationActive('GENERATING')).toBe(true);
    expect(isPracticalAuthoringOperationActive('READY')).toBe(false);
    expect(isPracticalAuthoringOperationTerminal('READY')).toBe(true);
    expect(isPracticalAuthoringOperationTerminal('FAILED')).toBe(true);
    expect(isPracticalAuthoringOperationTerminal('EXPIRED')).toBe(true);
    expect(isPracticalAuthoringOperationTerminal('CANCELLED')).toBe(true);
  });

  it('generates a UUID for a new intent', () => {
    expect(newPracticalAuthoringIdempotencyKey()).toMatch(
      /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/,
    );
  });

  it('generates a UUIDv4 from getRandomValues when randomUUID is unavailable', () => {
    vi.stubGlobal('crypto', {
      getRandomValues: (array: Uint8Array<ArrayBuffer>): Uint8Array<ArrayBuffer> =>
        array.fill(0x2a),
    });
    try {
      expect(newPracticalAuthoringIdempotencyKey()).toMatch(
        /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/,
      );
    } finally {
      vi.unstubAllGlobals();
    }
  });
});
