import { expect } from 'vitest';

import {
  AiResponseEventDetail,
  COMMAND_OUTPUT_LIMIT,
  commandOutputCandidates,
  commandOutputOf,
  EVENT_NOT_FOUND,
  EvidenceDetailStateInput,
  isErasedPayloadMarker,
  resolveEvidenceDetailState,
  toEventDetail,
} from './evidence-event-detail.state';
import { EVIDENCE_EVENT_CATALOG } from './evidence-catalog';
import { TimelineItem } from './evidence-panel.models';

/**
 * Builds a valid detail input, overridable per test.
 * @param overrides input fields to override
 * @returns the detail input
 */
const validInput = (
  overrides: Partial<EvidenceDetailStateInput> = {},
): EvidenceDetailStateInput => ({
  hasValue: false,
  isErasedMarker: false,
  errorSlug: undefined,
  errorStatus: undefined,
  ...overrides,
});

describe('Evidence detail state', () => {
  it('is loading while the read is in flight (no value, no readable error)', () => {
    expect(resolveEvidenceDetailState(validInput())).toBe('loading');
  });

  it('is ready when the payload has a value', () => {
    expect(resolveEvidenceDetailState(validInput({ hasValue: true }))).toBe('ready');
  });

  it('prioritizes the erasure marker over the value', () => {
    expect(resolveEvidenceDetailState(validInput({ hasValue: true, isErasedMarker: true }))).toBe(
      'erased',
    );
  });

  it('is denied on a 403 or access-denied', () => {
    expect(resolveEvidenceDetailState(validInput({ errorStatus: 403 }))).toBe('denied');
    expect(resolveEvidenceDetailState(validInput({ errorSlug: 'access-denied' }))).toBe('denied');
  });

  it('is notFound on a 404, event-not-found or attempt-not-found', () => {
    expect(resolveEvidenceDetailState(validInput({ errorStatus: 404 }))).toBe('notFound');
    expect(resolveEvidenceDetailState(validInput({ errorSlug: EVENT_NOT_FOUND }))).toBe('notFound');
    expect(resolveEvidenceDetailState(validInput({ errorSlug: 'attempt-not-found' }))).toBe(
      'notFound',
    );
  });

  it('is disabled on a 503 or assessment-disabled', () => {
    expect(resolveEvidenceDetailState(validInput({ errorStatus: 503 }))).toBe('disabled');
    expect(resolveEvidenceDetailState(validInput({ errorSlug: 'assessment-disabled' }))).toBe(
      'disabled',
    );
  });

  it('is error on any other readable failure', () => {
    expect(resolveEvidenceDetailState(validInput({ errorStatus: 500 }))).toBe('error');
    expect(resolveEvidenceDetailState(validInput({ errorStatus: 0 }))).toBe('error');
    expect(resolveEvidenceDetailState(validInput({ errorSlug: 'service-unavailable' }))).toBe(
      'error',
    );
  });
});

describe('Erased payload marker guard', () => {
  it('accepts a marker with erased === true', () => {
    expect(isErasedPayloadMarker({ erased: true, erasureEventId: 'erase-1' })).toBe(true);
  });

  it('accepts a marker whose erasureEventId cannot be read, the state is still erased', () => {
    expect(isErasedPayloadMarker({ erased: true })).toBe(true);
  });

  it('rejects ordinary payloads, erased false and non-boolean erased values', () => {
    expect(isErasedPayloadMarker({ path: 'Main.java' })).toBe(false);
    expect(isErasedPayloadMarker({ erased: false })).toBe(false);
    expect(isErasedPayloadMarker({ erased: 'true' })).toBe(false);
  });

  it('rejects null, arrays and scalars', () => {
    expect(isErasedPayloadMarker(null)).toBe(false);
    expect(isErasedPayloadMarker(undefined)).toBe(false);
    expect(isErasedPayloadMarker([{ erased: true }])).toBe(false);
    expect(isErasedPayloadMarker('erased')).toBe(false);
    expect(isErasedPayloadMarker(7)).toBe(false);
  });
});

describe('Event detail view model', () => {
  it('maps FILE_CHANGED with its diff', () => {
    expect(
      toEventDetail('FILE_CHANGED', {
        path: 'src/Main.java',
        op: 'MODIFY',
        linesAdded: 4,
        linesRemoved: 2,
        diff: '@@ -1 +1 @@',
      }),
    ).toEqual({
      kind: 'file-change',
      path: 'src/Main.java',
      op: 'MODIFY',
      linesAdded: 4,
      linesRemoved: 2,
      diff: '@@ -1 +1 @@',
    });
  });

  it('maps FILE_SNAPSHOT and keeps an absent content undefined', () => {
    expect(toEventDetail('FILE_SNAPSHOT', { path: 'pom.xml', contentHash: 'sha256:abc' })).toEqual({
      kind: 'file-snapshot',
      path: 'pom.xml',
      contentHash: 'sha256:abc',
      content: undefined,
    });
  });

  it('maps PTY_COMMAND', () => {
    expect(
      toEventDetail('PTY_COMMAND', {
        command: './mvnw test',
        cwd: '/workspace',
        startedAt: '2026-01-01T00:00:00Z',
      }),
    ).toEqual({
      kind: 'terminal-command',
      command: './mvnw test',
      cwd: '/workspace',
      startedAt: '2026-01-01T00:00:00Z',
    });
  });

  it('maps PTY_OUTPUT including the truncated flag', () => {
    expect(toEventDetail('PTY_OUTPUT', { chunk: 'BUILD OK', truncated: true })).toEqual({
      kind: 'terminal-output',
      chunk: 'BUILD OK',
      truncated: true,
    });
  });

  it('maps RUN_STARTED', () => {
    expect(
      toEventDetail('RUN_STARTED', {
        runId: 'run-1',
        kind: 'BUILD',
        toolchainAlias: 'java-21',
        imageDigest: 'sha256:abc',
        command: './mvnw package',
      }),
    ).toEqual({
      kind: 'run-started',
      runId: 'run-1',
      runKind: 'BUILD',
      toolchainAlias: 'java-21',
      imageDigest: 'sha256:abc',
      command: './mvnw package',
    });
  });

  it('maps RUN_FINISHED with its test summary', () => {
    expect(
      toEventDetail('RUN_FINISHED', {
        runId: 'run-1',
        kind: 'TEST',
        toolchainAlias: 'java-21',
        imageDigest: 'sha256:abc',
        command: './mvnw test',
        exitCode: 1,
        durationMs: 4200,
        terminatedBy: 'TIMEOUT',
        testSummary: { passed: 3, failed: 1, skipped: 2 },
      }),
    ).toEqual({
      kind: 'run-finished',
      runId: 'run-1',
      runKind: 'TEST',
      toolchainAlias: 'java-21',
      imageDigest: 'sha256:abc',
      command: './mvnw test',
      exitCode: 1,
      durationMs: 4200,
      terminatedBy: 'TIMEOUT',
      testSummary: { passed: 3, failed: 1, skipped: 2 },
    });
  });

  it('drops a wrongly-typed test summary instead of inventing counts', () => {
    const withWrongMember = toEventDetail('RUN_FINISHED', { testSummary: { passed: 'many' } });
    const withScalar = toEventDetail('RUN_FINISHED', { testSummary: 'ok' });

    expect(withWrongMember.kind === 'run-finished' && withWrongMember.testSummary).toBe(undefined);
    expect(withScalar.kind === 'run-finished' && withScalar.testSummary).toBe(undefined);
  });

  it('maps the AI_REQUEST v2 fields of contract 08', () => {
    expect(
      toEventDetail('AI_REQUEST', {
        interactionKey: 'key-1',
        aiPolicy: 'ASSISTED',
        attemptMode: 'PRACTICE',
        hintStep: 2,
        intentLabel: 'asks_how_to',
        client: 'assistant',
        initiator: 'STUDENT',
        message: 'hola',
        contextFiles: [{ path: 'src/Main.java', sha256: 'abc' }, 'README.md', 7],
      }),
    ).toEqual({
      kind: 'ai-request',
      interactionKey: 'key-1',
      message: 'hola',
      aiPolicy: 'ASSISTED',
      attemptMode: 'PRACTICE',
      hintStep: 2,
      intentLabel: 'asks_how_to',
      client: 'assistant',
      initiator: 'STUDENT',
      contextFiles: ['src/Main.java', 'README.md'],
    });
  });

  it('maps the turn of an AI_REQUEST and tells a continuation from the question', () => {
    const step = toEventDetail('AI_REQUEST', { turnId: 't-1', continuation: true, message: '' });
    expect(step.kind === 'ai-request' && step.turnId).toBe('t-1');
    expect(step.kind === 'ai-request' && step.continuation).toBe(true);
    const question = toEventDetail('AI_REQUEST', {
      turnId: 't-1',
      continuation: false,
      message: 'hola',
    });
    expect(question.kind === 'ai-request' && question.continuation).toBe(false);
    const old = toEventDetail('AI_REQUEST', { message: 'hola' });
    expect(old.kind === 'ai-request' && old.continuation).toBeUndefined();
  });

  it('maps an AI_TOOL_CALL with its diff and its command', () => {
    expect(
      toEventDetail('AI_TOOL_CALL', {
        toolName: 'apply_patch',
        path: 'src/Main.java',
        linesAdded: 3,
        linesRemoved: 1,
        patch: '@@ -1 +1 @@\n-a\n+b',
        patchTruncated: true,
        turnId: 't-1',
      }),
    ).toMatchObject({
      kind: 'ai-tool-call',
      toolName: 'apply_patch',
      path: 'src/Main.java',
      linesAdded: 3,
      linesRemoved: 1,
      patch: '@@ -1 +1 @@\n-a\n+b',
      patchTruncated: true,
      turnId: 't-1',
    });
    const terminal = toEventDetail('AI_TOOL_CALL', {
      toolName: 'run_in_terminal',
      command: 'tpi-run test',
    });
    expect(terminal.kind === 'ai-tool-call' && terminal.command).toBe('tpi-run test');
  });

  it('maps who launched a run', () => {
    expect(
      toEventDetail('RUN_STARTED', { runId: 'r1', kind: 'TEST', launchedBy: 'AGENT' }),
    ).toEqual({
      kind: 'run-started',
      runId: 'r1',
      runKind: 'TEST',
      launchedBy: 'AGENT',
    });
  });
  it('maps AI_REQUEST', () => {
    expect(
      toEventDetail('AI_REQUEST', {
        clientRequestId: 'req-1',
        interactionKey: 'key-1',
        aiPolicy: 'TUTOR',
        message: '¿Cómo resuelvo esto?',
        contextDigest: 'digest-1',
      }),
    ).toEqual({
      kind: 'ai-request',
      clientRequestId: 'req-1',
      interactionKey: 'key-1',
      aiPolicy: 'TUTOR',
      message: '¿Cómo resuelvo esto?',
      contextDigest: 'digest-1',
    });
  });

  it('maps AI_RESPONSE keeping the raw state code', () => {
    expect(
      toEventDetail('AI_RESPONSE', {
        interactionKey: 'key-1',
        state: 'blocked',
        message: 'No puedo ayudarte con eso.',
        conversationId: 'conv-1',
        latencyMs: 800,
        llmInteractionId: 'llm-1',
        model: 'tutor-mini',
        tokens: 120,
        guardAction: 'REDACT',
      }),
    ).toEqual({
      kind: 'ai-response',
      interactionKey: 'key-1',
      aiState: 'blocked',
      message: 'No puedo ayudarte con eso.',
      conversationId: 'conv-1',
      latencyMs: 800,
      llmInteractionId: 'llm-1',
      model: 'tutor-mini',
      tokens: 120,
      guardAction: 'REDACT',
    });
  });

  it('maps the provider and the credential scope of an AI_RESPONSE when present', () => {
    const full = toEventDetail('AI_RESPONSE', {
      provider: 'openai',
      model: 'gpt-x',
      credentialScope: 'STUDENT',
    }) as AiResponseEventDetail;
    expect([full.provider, full.model, full.credentialScope]).toEqual([
      'openai',
      'gpt-x',
      'STUDENT',
    ]);
    const bare = toEventDetail('AI_RESPONSE', { model: 'gpt-x' }) as AiResponseEventDetail;
    expect([bare.provider, bare.credentialScope]).toEqual([undefined, undefined]);
  });

  it('reads the credential scope from credential_scope and falls back to the historical field', () => {
    const snake = toEventDetail('AI_RESPONSE', {
      credential_scope: 'COURSE',
      credentialScope: 'STUDENT',
    }) as AiResponseEventDetail;
    const historical = toEventDetail('AI_RESPONSE', {
      credentialScope: 'STUDENT',
    }) as AiResponseEventDetail;
    expect([snake.credentialScope, historical.credentialScope]).toEqual(['COURSE', 'STUDENT']);
  });

  it('keeps only provider and reason of the skipped keys, in either casing', () => {
    const fromRead = toEventDetail('AI_RESPONSE', {
      skipped_keys: [{ provider: 'gemini', reason: 'provider_not_admitted', mask: 'sk-****1234' }],
      classifier_status: 'UNREADABLE',
    }) as AiResponseEventDetail;
    const fromStore = toEventDetail('AI_RESPONSE', {
      skippedKeys: [{ provider: 'openai', reason: 'failing', key: 'sk-secret' }, { provider: 1 }],
    }) as AiResponseEventDetail;
    const none = toEventDetail('AI_RESPONSE', { skipped_keys: [] }) as AiResponseEventDetail;

    expect(fromRead.skippedKeys).toEqual([{ provider: 'gemini', reason: 'provider_not_admitted' }]);
    expect(fromRead.classifierStatus).toBe('UNREADABLE');
    expect(fromStore.skippedKeys).toEqual([{ provider: 'openai', reason: 'failing' }]);
    expect(JSON.stringify([fromRead, fromStore])).not.toContain('sk-');
    expect(none.skippedKeys).toBeUndefined();
  });

  it('maps an AI_POLICY_DENIED token cap block with used, cap and level', () => {
    expect(
      toEventDetail('AI_POLICY_DENIED', {
        aiPolicy: 'AGENT',
        reason: 'TOKEN_CAP',
        client: 'copilot',
        toolName: null,
        assistance: 'AGENT',
        usedTokens: 5200,
        capTokens: 5000,
      }),
    ).toEqual({
      kind: 'ai-policy-denied',
      aiPolicy: 'AGENT',
      reason: 'TOKEN_CAP',
      client: 'copilot',
      assistance: 'AGENT',
      tokenCap: { usedTokens: 5200, capTokens: 5000, assistance: 'AGENT' },
    });
    const snake = toEventDetail('AI_POLICY_DENIED', {
      reason: 'TOKEN_CAP',
      assistance: 'ASSISTED',
      used_tokens: 10,
      cap_tokens: 5,
    }) as { tokenCap?: unknown };
    expect(snake.tokenCap).toEqual({ usedTokens: 10, capTokens: 5, assistance: 'ASSISTED' });
  });

  it('maps the classifier block and leaves other denials without a token cap', () => {
    expect(
      toEventDetail('AI_POLICY_DENIED', {
        reason: 'ASSISTANT_CLASSIFIER_UNAVAILABLE',
        assistance: 'SOCRATIC_TUTOR',
        classifierStatus: 'UNAVAILABLE',
      }),
    ).toEqual({
      kind: 'ai-policy-denied',
      reason: 'ASSISTANT_CLASSIFIER_UNAVAILABLE',
      assistance: 'SOCRATIC_TUTOR',
      classifierStatus: 'UNAVAILABLE',
    });
    expect(
      (toEventDetail('AI_POLICY_DENIED', { reason: 'TURN_CAP' }) as { tokenCap?: unknown })
        .tokenCap,
    ).toBeUndefined();
  });

  it('maps GIT_PUSH_ACCEPTED and keeps the full shas in the model', () => {
    expect(
      toEventDetail('GIT_PUSH_ACCEPTED', {
        ref: 'refs/heads/main',
        oldSha: '1111111aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
        newSha: '2222222bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb',
        commitCount: 2,
        packBytes: 4096,
        changedFiles: ['A.java', 'B.java'],
        addedLines: 10,
        removedLines: 4,
        clientTrigger: 'SUBMIT',
      }),
    ).toEqual({
      kind: 'push-accepted',
      ref: 'refs/heads/main',
      oldSha: '1111111aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',
      newSha: '2222222bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb',
      commitCount: 2,
      packBytes: 4096,
      changedFiles: ['A.java', 'B.java'],
      addedLines: 10,
      removedLines: 4,
      clientTrigger: 'SUBMIT',
    });
  });

  it('drops non-string members of the changed files list', () => {
    const detail = toEventDetail('GIT_PUSH_ACCEPTED', { changedFiles: ['A.java', 7, null] });

    expect(detail.kind === 'push-accepted' && detail.changedFiles).toEqual(['A.java']);
  });

  it('maps GIT_PUSH_REJECTED', () => {
    expect(
      toEventDetail('GIT_PUSH_REJECTED', {
        ref: 'refs/heads/main',
        reasonCode: 'FORCE_PUSH',
        claimedOldSha: 'aaa',
        claimedNewSha: 'bbb',
      }),
    ).toEqual({
      kind: 'push-rejected',
      ref: 'refs/heads/main',
      pushReason: 'FORCE_PUSH',
      claimedOldSha: 'aaa',
      claimedNewSha: 'bbb',
    });
  });

  it('maps EDITOR_COPY keeping the recorded counts and never a copied excerpt', () => {
    expect(
      toEventDetail('EDITOR_COPY', {
        file: 'src/Main.java',
        range: '1:1-1:20',
        lines: 3,
        characters: 84,
        truncated: false,
        textHash: 'sha256:abc',
      }),
    ).toEqual({
      kind: 'editor-copy',
      file: 'src/Main.java',
      range: '1:1-1:20',
      lines: 3,
      characters: 84,
      textHash: 'sha256:abc',
    });
  });

  it('maps EDITOR_PASTE with the stored text and its size', () => {
    expect(
      toEventDetail('EDITOR_PASTE', {
        file: 'src/Main.java',
        range: '4:1',
        applied: true,
        originalBytes: 1024,
        recordedBytes: 512,
        truncated: true,
        textHash: 'sha256:def',
        content: 'int x = 1;',
        origin: 'external',
      }),
    ).toEqual({
      kind: 'editor-paste',
      file: 'src/Main.java',
      range: '4:1',
      content: 'int x = 1;',
      applied: true,
      originalBytes: 1024,
      recordedBytes: 512,
      truncated: true,
      textHash: 'sha256:def',
    });
  });

  it('renders a missing or wrongly-typed field as absent, never as a throw', () => {
    expect(toEventDetail('PTY_OUTPUT', { chunk: 42, truncated: 'yes' })).toEqual({
      kind: 'terminal-output',
      chunk: undefined,
      truncated: undefined,
    });
    expect(toEventDetail('FILE_CHANGED', null)).toEqual({
      kind: 'file-change',
      path: undefined,
      op: undefined,
      linesAdded: undefined,
      linesRemoved: undefined,
      diff: undefined,
    });
    expect(toEventDetail('GIT_PUSH_ACCEPTED', { commitCount: Number.NaN }).kind).toBe(
      'push-accepted',
    );
  });

  it('falls back to the generic field list for a type the catalog does not know', () => {
    expect(toEventDetail('FUTURE_UNKNOWN_TYPE', { reasonCode: 'LIMIT' })).toEqual({
      kind: 'fields',
      fields: [{ key: 'reasonCode', value: 'LIMIT', json: false }],
    });
    expect(toEventDetail('FUTURE_OTHER_TYPE', { state: 'ACTIVE' })).toEqual({
      kind: 'fields',
      fields: [{ key: 'state', value: 'ACTIVE', json: false }],
    });
  });

  it('renders every generic primitive as text and every nested value as compact JSON', () => {
    expect(
      toEventDetail('FUTURE_UNKNOWN_TYPE', {
        note: 'alive',
        count: 3,
        ok: true,
        nested: { a: 1 },
        list: [1, 2],
      }),
    ).toEqual({
      kind: 'fields',
      fields: [
        { key: 'note', value: 'alive', json: false },
        { key: 'count', value: '3', json: false },
        { key: 'ok', value: 'true', json: false },
        { key: 'nested', value: '{"a":1}', json: true },
        { key: 'list', value: '[1,2]', json: true },
      ],
    });
  });

  it('never throws for null, arrays, scalars or unknown types', () => {
    expect(() => toEventDetail('FUTURE_UNKNOWN_TYPE', null)).not.toThrow();
    expect(() => toEventDetail('FUTURE_UNKNOWN_TYPE', [1, 2])).not.toThrow();
    expect(() => toEventDetail('FUTURE_UNKNOWN_TYPE', 'text')).not.toThrow();
    expect(() => toEventDetail('FUTURE_UNKNOWN_TYPE', { any: 'thing' })).not.toThrow();
  });

  it('keeps a non-object payload in a single payload field, never dropping it', () => {
    expect(toEventDetail('FUTURE_UNKNOWN_TYPE', 'text')).toEqual({
      kind: 'fields',
      fields: [{ key: 'payload', value: 'text', json: false }],
    });
    expect(toEventDetail('FUTURE_UNKNOWN_TYPE', [1, 2])).toEqual({
      kind: 'fields',
      fields: [{ key: 'payload', value: '[1,2]', json: true }],
    });
    expect(toEventDetail('FUTURE_UNKNOWN_TYPE', null)).toEqual({ kind: 'fields', fields: [] });
  });

  it('reads the events of the preview with their own views', () => {
    expect(
      toEventDetail('EGRESS_BLOCKED', {
        origin: 'PREVIEW',
        destinationHost: 'example.com',
        destinationPort: 443,
        protocol: 'https',
        count: 3,
      }),
    ).toEqual({
      kind: 'egress-blocked',
      origin: 'PREVIEW',
      destinationHost: 'example.com',
      destinationPort: 443,
      protocol: 'https',
      count: 3,
    });
    expect(toEventDetail('DEVTOOLS_OPENED', {}).kind).toBe('devtools');
    expect(toEventDetail('DEVTOOLS_CLOSED', { durationMs: 4000 })).toEqual({
      kind: 'devtools',
      opened: false,
      openedAt: undefined,
      durationMs: 4000,
    });
    expect(
      toEventDetail('BROWSER_CONSOLE_SUMMARY', {
        errorCount: 2,
        warningCount: 1,
        errors: [{ message: 'boom', sourcePath: '/main.js', count: 2 }, 'junk'],
      }),
    ).toEqual({
      kind: 'console-summary',
      errorCount: 2,
      warningCount: 1,
      errors: [
        { message: 'boom', sourcePath: '/main.js', count: 2 },
        { message: undefined, sourcePath: undefined, count: undefined },
      ],
    });
  });

  it('reads the preview window events with the port and how long it stayed open', () => {
    expect(toEventDetail('PREVIEW_WINDOW_OPENED', { port: 4200 })).toEqual({
      kind: 'preview-window',
      opened: true,
      port: 4200,
      openedAt: undefined,
      durationMs: undefined,
    });
    const closed = toEventDetail('PREVIEW_WINDOW_CLOSED', { durationMs: 9000 });
    expect(closed.kind === 'preview-window' && closed.opened).toBe(false);
    expect(closed.kind === 'preview-window' && closed.durationMs).toBe(9000);
  });

  it('reads the console log batch, tolerating a wrong entry and an absent dropped counter', () => {
    const detail = toEventDetail('BROWSER_CONSOLE_LOG', {
      entries: [
        { level: 'error', message: 'boom', count: 3, sourcePath: '/main.js', line: 42 },
        'junk',
      ],
    });
    expect(detail).toEqual({
      kind: 'console-log',
      entries: [
        { level: 'error', message: 'boom', count: 3, sourcePath: '/main.js', line: 42 },
        {
          level: undefined,
          message: undefined,
          count: undefined,
          sourcePath: undefined,
          line: undefined,
        },
      ],
      dropped: 0,
    });
    expect(toEventDetail('BROWSER_CONSOLE_LOG', { entries: [], dropped: 4 })).toEqual({
      kind: 'console-log',
      entries: [],
      dropped: 4,
    });
    expect(toEventDetail('BROWSER_CONSOLE_LOG', null)).toEqual({
      kind: 'console-log',
      entries: [],
      dropped: 0,
    });
  });

  it('reads the expression typed in the DevTools console and what it returned', () => {
    expect(
      toEventDetail('DEVTOOLS_CONSOLE_COMMAND', {
        expression: 'window.answer * 2',
        truncated: true,
        resultType: 'number',
        resultPreview: '42',
        droppedBefore: 3,
      }),
    ).toEqual({
      kind: 'devtools-command',
      expression: 'window.answer * 2',
      truncated: true,
      resultType: 'number',
      resultPreview: '42',
      exception: false,
      droppedBefore: 3,
    });
  });

  it('every catalog type has a dedicated view', () => {
    /** Minimal payloads taken from the real attempt dump or the event contract, per type. */
    const payloads: Readonly<Record<string, unknown>> = {
      AI_TOOL_CALL: { toolName: 'read_file', path: 'src/A.cs', allowed: true },
      AI_TURN_FINISHED: { steps: 4, toolCalls: 7, durationMs: 68086, reason: 'end' },
      AGENT_EDIT_PROPOSED: { path: 'src/A.cs', linesAdded: 12, linesRemoved: 3 },
      AGENT_EDIT_RESOLVED: { path: 'src/A.cs', resolution: 'ACCEPTED', hunksAccepted: 1 },
      AGENT_EDIT_APPLIED: { path: 'src/A.cs', turnId: 't1', toolCallId: 'c1', patchSha256: 'abc' },
      AGENT_EDIT_REVERTED: {
        path: 'src/A.cs',
        fingerprint: 'sha256:1',
        linesRemoved: 1,
        via: 'undo',
      },
      IDE_AI_SETTINGS_CHANGED: { scope: 'user', settingKey: 'a.json', newValueHash: 'sha256:1' },
      TUTOR_INTERACTION: { modality: 'HINT', outcome: 'ANSWERED', riskLevel: 'LOW' },
      AI_REJECTED: { reasonCode: 'UPSTREAM_ERROR' },
      SESSION_STARTED: { os: 'Linux', appVersion: '0.0.0', deviceKeyId: 'b10a158e5643' },
      SESSION_ENDED: { reason: 'SUBMIT' },
      SESSION_REVOKED: { reason: 'ADMIN', actorId: 'prof-1' },
      SESSION_SUPERSEDED: { reason: 'NEW_PAIRING', deviceChanged: true },
      SESSION_STATE_CHANGED: { from: 'ONLINE', to: 'OFFLINE' },
      CLIENT_LOGOUT: {},
      APP_QUIT: { quitAt: '2026-11-13T22:41:07.931Z', during: 'attempt' },
      HEARTBEAT: { intervalSec: 20, bufferedEvents: 0 },
      ATTEMPT_FROZEN: {
        mode: 'MANUAL',
        submittedSha: '0123456789abcdef',
        frozenAt: '2026-11-13T22:41:07Z',
      },
      GIT_FETCH: {},
      PUSH_ACCEPTED: { ref: 'refs/heads/main', commitCount: 1 },
      RUN_OBSERVED: { command: 'dotnet run' },
      SESSION_CONSENT_RECORDED: { consentVersion: '6', acceptedAt: '2026-11-13T22:38:24Z' },
      CAPTURE_INTERRUPTED: { component: 'watcher', reason: 'error' },
      CAPTURE_RESUMED: { component: 'watcher' },
      BUFFER_RESUMED: { bufferedCount: 3, outageStart: 'a', outageEnd: 'b', cause: 'DISK_FULL' },
      REDACTION_APPLIED: { patternIds: ['aws-key'], count: 1, inEventId: 'e1' },
      ANCHOR_PUBLISHED: { day: '2026-11-13' },
      CHAIN_VERDICT: { status: 'OK' },
      GAP_VERDICT: { kind: 'SEQ_GAP', from: 4, to: 7, status: 'UNEXPLAINED' },
      BATCH_REJECTED: { reasonCode: 'CHAIN_BREAK', firstSeq: 8, lastSeq: 9 },
      INGESTION_REJECTED: { reasonCode: 'malformed' },
      PAYLOAD_ERASED: { targetEventIds: ['e1'], actorId: 'prof-1', reason: 'CREDENTIAL_EXPOSURE' },
      APP_FOCUS_LOST: { observedAt: '2026-11-13T22:41:07.931Z' },
      APP_FOCUS_GAINED: { lostAt: '2026-11-13T22:41:07.931Z', durationMs: 100267 },
      ENV_REPORTED: { os: 'Linux', dockerVersion: '29.7.2', stackHash: 'abc' },
      DEVTOOLS_CONSOLE_COMMAND: { expression: 'window.answer * 2', resultType: 'number' },
      EDITOR_INSERTION: { file: 'src/A.cs', lines: 2, characters: 40 },
    };
    const types = Object.keys(EVIDENCE_EVENT_CATALOG);
    expect(types.length).toBeGreaterThan(50);
    const unviewed = types.filter(
      type => toEventDetail(type, payloads[type] ?? {}).kind === 'fields',
    );
    expect(unviewed).toEqual([]);
    for (const type of types) {
      expect(() => toEventDetail(type, null)).not.toThrow();
      expect(toEventDetail(type, null).kind).not.toBe('fields');
    }
  });

  it('reads the tool call, the turn summary and the edits of the agent', () => {
    expect(
      toEventDetail('AI_TOOL_CALL', {
        kind: 'COMMAND',
        toolName: 'run_in_terminal',
        command: 'tpi-run dotnet run',
        turnId: 't1',
        toolCallId: 'c1',
        patchSha256: 'abc',
      }),
    ).toEqual({
      kind: 'ai-tool-call',
      toolName: 'run_in_terminal',
      toolKind: 'COMMAND',
      path: undefined,
      command: 'tpi-run dotnet run',
      linesAdded: undefined,
      linesRemoved: undefined,
      allowed: undefined,
      turnId: 't1',
      toolCallId: 'c1',
      technical: [{ key: 'patchSha256', value: 'abc' }],
    });
    expect(toEventDetail('AGENT_EDIT_REVERTED', { path: 'a.cs', via: 'undo' })).toMatchObject({
      kind: 'agent-edit',
      stage: 'reverted',
      revertedVia: 'undo',
    });
  });

  it('sends hashes and digests to the technical detail, never to the rows', () => {
    const env = toEventDetail('ENV_REPORTED', {
      os: 'Linux',
      stackHash: 'c24e',
      ideImageDigest: 'sha256:f4f1',
      toolchainImageDigests: ['sha256:e8f8'],
    });
    expect(env).toMatchObject({
      kind: 'environment',
      os: 'Linux',
      technical: [
        { key: 'stackHash', value: 'c24e' },
        { key: 'ideImageDigest', value: 'sha256:f4f1' },
        { key: 'toolchainImageDigests', value: 'sha256:e8f8' },
      ],
    });
    const verdict = toEventDetail('CHAIN_VERDICT', {
      status: 'OK',
      checkedEvents: 12,
      headHash: 'abcd',
    });
    expect(verdict).toMatchObject({
      kind: 'integrity-verdict',
      verdict: 'OK',
      counts: [{ key: 'checkedEvents', value: 12 }],
      technical: [{ key: 'headHash', value: 'abcd' }],
    });
  });

  it('tells who ran a terminal command and which agent turn it belongs to', () => {
    expect(
      toEventDetail('PTY_COMMAND', {
        command: 'tpi-run dotnet run',
        launchedBy: 'AGENT',
        turnId: 't1',
        toolCallId: 'c1',
      }),
    ).toMatchObject({
      kind: 'terminal-command',
      launchedBy: 'AGENT',
      turnId: 't1',
      toolCallId: 'c1',
    });
    expect(toEventDetail('PTY_COMMAND', { command: 'ls' })).toMatchObject({
      launchedBy: undefined,
      turnId: undefined,
    });
  });

  it('reuses the push and run views for PUSH_ACCEPTED and RUN_OBSERVED', () => {
    expect(toEventDetail('PUSH_ACCEPTED', { ref: 'refs/heads/main' }).kind).toBe('push-accepted');
    expect(toEventDetail('RUN_OBSERVED', { command: 'dotnet test' })).toMatchObject({
      kind: 'run-started',
      command: 'dotnet test',
    });
  });

  it('keeps the command a PTY_OUTPUT chunk belongs to', () => {
    expect(toEventDetail('PTY_OUTPUT', { commandEventId: 'cmd-1', chunk: 'ok' })).toMatchObject({
      kind: 'terminal-output',
      commandEventId: 'cmd-1',
    });
  });
});

/** A minimal timeline item of a terminal event. */
const termItem = (eventId: string, type: string, second: number): TimelineItem => ({
  eventId,
  sessionId: 's-1',
  type,
  serverTs: `2026-01-01T00:00:${String(second).padStart(2, '0')}Z`,
  clientTs: null,
  confidence: 'ATTESTED',
  confidenceExplanation: '',
  confidenceReferences: [],
  source: 'CLIENT',
  summary: '',
  payloadAvailable: true,
  payloadErased: false,
  flagCodes: [],
});

describe('the output of a terminal command', () => {
  const timeline = [
    termItem('cmd-1', 'PTY_COMMAND', 1),
    termItem('out-1a', 'PTY_OUTPUT', 2),
    termItem('other', 'FILE_CHANGED', 3),
    termItem('out-1b', 'PTY_OUTPUT', 4),
    termItem('cmd-2', 'PTY_COMMAND', 5),
    termItem('out-2a', 'PTY_OUTPUT', 6),
  ];

  it('takes the chunks after the command and before the next command, oldest first', () => {
    expect(commandOutputCandidates([...timeline].reverse(), 'cmd-1')).toEqual(['out-1a', 'out-1b']);
    expect(commandOutputCandidates(timeline, 'cmd-2')).toEqual(['out-2a']);
  });

  it('has no candidates for a command that is not in the loaded page', () => {
    expect(commandOutputCandidates(timeline, 'missing')).toEqual([]);
  });

  it('caps the candidates', () => {
    const many = [
      termItem('cmd', 'PTY_COMMAND', 0),
      ...Array.from({ length: COMMAND_OUTPUT_LIMIT + 5 }, (_, i) =>
        termItem(`o${i}`, 'PTY_OUTPUT', i + 1),
      ),
    ];
    expect(commandOutputCandidates(many, 'cmd')).toHaveLength(COMMAND_OUTPUT_LIMIT);
  });

  it('shows only the two chunks of the command, in order, not the one of another command', () => {
    const output = commandOutputOf('cmd-1', [
      { commandEventId: 'cmd-1', chunk: 'first ', truncated: false },
      { commandEventId: 'cmd-2', chunk: 'someone else', truncated: true },
      { commandEventId: 'cmd-1', chunk: 'second', truncated: false },
      undefined,
      { chunk: 'no link' },
    ]);
    expect(output).toEqual({ chunks: ['first ', 'second'], truncated: false });
  });

  it('states the truncation when one of its chunks was cut', () => {
    expect(
      commandOutputOf('cmd-1', [
        { commandEventId: 'cmd-1', chunk: 'a' },
        { commandEventId: 'cmd-1', chunk: 'b', truncated: true },
      ]).truncated,
    ).toBe(true);
  });
});

describe('the real payload fields of session, freeze, agent edit and capture events', () => {
  it('reads SESSION_STARTED and SESSION_REVOKED with the keys the back writes', () => {
    expect(
      toEventDetail('SESSION_STARTED', {
        os: 'Linux',
        attemptId: 'a1',
        installId: 'i1',
        studentId: 's1',
        appVersion: '0.9.0',
        deviceKeyId: 'k1',
        deviceChanged: false,
      }),
    ).toMatchObject({ kind: 'session', os: 'Linux', appVersion: '0.9.0', deviceKeyId: 'k1' });
    expect(toEventDetail('SESSION_REVOKED', { reason: 'ADMIN', actorId: 'prof-1' })).toMatchObject({
      reason: 'ADMIN',
      actor: 'prof-1',
    });
    expect(toEventDetail('SESSION_STATE_CHANGED', { from: 'ONLINE', to: 'OFFLINE' })).toMatchObject(
      {
        previousState: 'ONLINE',
        newState: 'OFFLINE',
      },
    );
    expect(
      toEventDetail('APP_QUIT', { quitAt: '2026-11-13T22:41:07.931Z', during: 'setup' }),
    ).toMatchObject({ during: 'setup', quitAt: '2026-11-13T22:41:07.931Z' });
  });

  it('does not read a key the back never writes', () => {
    expect(toEventDetail('SESSION_REVOKED', { by: 'x', reasonCode: 'y' })).toMatchObject({
      reason: undefined,
      actor: undefined,
    });
    expect(toEventDetail('ATTEMPT_FROZEN', { commitSha: 'abc', observedAt: 't' })).toMatchObject({
      submittedSha: undefined,
      frozenAt: undefined,
    });
    expect(toEventDetail('GIT_FETCH', { ref: 'refs/heads/main' })).toEqual({ kind: 'git-fetch' });
  });

  it('reads ATTEMPT_FROZEN as mode, frozenAt and submittedSha', () => {
    expect(
      toEventDetail('ATTEMPT_FROZEN', {
        mode: 'MANUAL',
        submittedSha: '0123456789abcdef',
        frozenAt: '2026-11-13T22:41:07Z',
      }),
    ).toEqual({
      kind: 'attempt-frozen',
      mode: 'MANUAL',
      submittedSha: '0123456789abcdef',
      frozenAt: '2026-11-13T22:41:07Z',
    });
  });

  it('reads an AGENT_EDIT_REVERTED as path, lines removed and the way it was reverted', () => {
    expect(
      toEventDetail('AGENT_EDIT_REVERTED', {
        path: 'src/Main.java',
        fingerprint: 'sha256:abc',
        linesRemoved: 2,
        via: 'manual',
      }),
    ).toMatchObject({
      stage: 'reverted',
      path: 'src/Main.java',
      linesRemovedAgain: 2,
      linesRemoved: undefined,
      revertedVia: 'manual',
      technical: [{ key: 'fingerprint', value: 'sha256:abc' }],
    });
  });

  it('reads an AGENT_EDIT_APPLIED as turn, tool call, path and patch hash', () => {
    expect(
      toEventDetail('AGENT_EDIT_APPLIED', {
        turnId: 't1',
        toolCallId: 'c1',
        path: 'a.cs',
        patchSha256: 'abc',
        matchedInsertionSeq: null,
      }),
    ).toMatchObject({
      stage: 'applied',
      turnId: 't1',
      path: 'a.cs',
      technical: [{ key: 'patchSha256', value: 'abc' }],
    });
  });

  it('reads the tutor risk from risk_level or riskLevel', () => {
    expect(toEventDetail('TUTOR_INTERACTION', { riskLevel: 'HIGH' })).toMatchObject({
      risk: 'HIGH',
    });
    expect(toEventDetail('TUTOR_INTERACTION', { risk_level: 'LOW' })).toMatchObject({
      risk: 'LOW',
    });
    expect(toEventDetail('TUTOR_INTERACTION', { risk: 'HIGH' })).toMatchObject({ risk: undefined });
  });

  it('reads the capture events with their own keys', () => {
    expect(
      toEventDetail('CAPTURE_INTERRUPTED', { component: 'watcher', reason: 'eacces' }),
    ).toMatchObject({
      component: 'watcher',
      reason: 'eacces',
    });
    expect(
      toEventDetail('BUFFER_RESUMED', {
        bufferedCount: 12,
        outageStart: '2026-11-13T22:00:00Z',
        outageEnd: '2026-11-13T22:05:00Z',
        cause: 'DISK_FULL',
      }),
    ).toMatchObject({
      count: 12,
      outageStart: '2026-11-13T22:00:00Z',
      outageEnd: '2026-11-13T22:05:00Z',
      cause: 'DISK_FULL',
    });
    expect(
      toEventDetail('REDACTION_APPLIED', { patternIds: ['aws-key'], count: 2, inEventId: 'e1' }),
    ).toMatchObject({ count: 2, patternIds: ['aws-key'] });
  });

  it('reads GAP_VERDICT, BATCH_REJECTED and PAYLOAD_ERASED with the keys the back writes', () => {
    expect(
      toEventDetail('GAP_VERDICT', { kind: 'SEQ_GAP', from: 4, to: 7, status: 'RECONCILED' }),
    ).toMatchObject({
      event: 'gapVerdict',
      gapKind: 'SEQ_GAP',
      firstSeq: 4,
      lastSeq: 7,
      verdict: 'RECONCILED',
      counts: [],
    });
    expect(
      toEventDetail('BATCH_REJECTED', { reasonCode: 'CHAIN_BREAK', firstSeq: 8, lastSeq: 9 }),
    ).toMatchObject({ reason: 'CHAIN_BREAK', firstSeq: 8, lastSeq: 9, counts: [] });
    expect(
      toEventDetail('PAYLOAD_ERASED', {
        targetEventIds: ['e1', 'e2'],
        actorId: 'prof-1',
        reason: 'CREDENTIAL_EXPOSURE',
        erasedAt: '2026-11-13T22:00:00.000Z',
      }),
    ).toMatchObject({
      reason: 'CREDENTIAL_EXPOSURE',
      actorId: 'prof-1',
      erasedCount: 2,
      erasedAt: '2026-11-13T22:00:00.000Z',
    });
  });
});
