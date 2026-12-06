import { describe, expect, it } from 'vitest';
import {
  IdeStartupError,
  PortError,
  createCancellationToken,
  describeError,
  type PortErrorCode,
  type SetupContext,
  type SetupDetail,
} from '@tpi/core';
import { loadExampleStack } from './example-stack';
import type { IdeLaunchResult } from './ide-controller';
import { classifyIdeFailure, createEditorStep } from './setup-steps';

const context = (): SetupContext => {
  const stack = loadExampleStack();
  return {
    sessionId: 'paired-session',
    attempt: { key: 's-paired-session', source: 'session-fallback', workspaceVolume: 'tpi-ws-x' },
    repo: { url: 'http://localhost/repo.git', branch: 'main' },
    stack,
    deliveredStack: stack,
    stackWire: {},
    stackHash: 'a'.repeat(64),
  };
};

describe('classifyIdeFailure', () => {
  it.each<[PortErrorCode, string, string]>([
    ['unavailable', 'daemon-unavailable', 'START_DOCKER'],
    ['permission', 'docker-permission', 'DOCKER_PERMISSION'],
    ['timeout', 'ide-timeout', 'RETRY_LATER'],
    ['not-found', 'environment-missing', 'ENVIRONMENT_BROKEN'],
    ['integrity', 'digest-mismatch', 'ENVIRONMENT_BROKEN'],
    ['denied', 'ide-failed', 'ENVIRONMENT_BROKEN'],
    ['unknown', 'ide-failed', 'ENVIRONMENT_BROKEN'],
  ])('maps a %s error to %s (%s)', (code, reason, failureClass) => {
    expect(classifyIdeFailure(new PortError(code, 'raw text with a path C:\\x'))).toEqual({
      reason,
      failureClass,
      retry: 'no',
    });
  });

  it.each([
    ['runner-bridge', 'RETRY_LATER'],
    ['ide-exited', 'ENVIRONMENT_BROKEN'],
  ] as const)('maps typed %s without exposing raw text', (reason, failureClass) => {
    expect(classifyIdeFailure(new IdeStartupError(reason, 'secret'))).toEqual({
      reason,
      failureClass,
      retry: 'no',
    });
  });

  it('keeps nothing of an unexpected error', () => {
    const failure = classifyIdeFailure(new Error('secret=abc'));
    expect(failure).toEqual({
      reason: 'internal',
      failureClass: 'ENVIRONMENT_BROKEN',
      retry: 'no',
    });
    expect(JSON.stringify(failure)).not.toContain('abc');
  });
});

describe('createEditorStep', () => {
  const running: IdeLaunchResult = {
    status: { state: 'running', url: 'http://127.0.0.1:1/', port: 1 },
  };

  it('launches the paired session with the delivered stack and reports the provider steps', async () => {
    const seen: unknown[] = [];
    const details: SetupDetail[] = [];
    const step = createEditorStep({
      launch: (request) => {
        seen.push(
          request.sessionId,
          request.attemptKey,
          request.stack.toolchains[0]?.alias,
          request.reportedStack,
        );
        request.onStep?.('container');
        return Promise.resolve(running);
      },
    });
    const outcome = await step.run(context(), {
      signal: createCancellationToken(),
      onDetail: (d) => details.push(d),
    });
    expect(outcome).toEqual({ kind: 'done' });
    expect(seen).toEqual(['paired-session', 's-paired-session', 'maven', context().stackWire]);
    // The image and the workspace were prepared by the step before: this one starts at the container.
    expect(details).toEqual([
      { kind: 'editor', phase: 'container' },
      { kind: 'editor', phase: 'container' },
    ]);
  });

  it('fails with the classification of what the launch threw', async () => {
    const step = createEditorStep({
      launch: () =>
        Promise.resolve({
          status: { state: 'error', message: 'x' },
          error: new PortError('timeout', 'slow'),
        }),
    });
    const outcome = await step.run(context(), {
      signal: createCancellationToken(),
      onDetail: () => undefined,
    });
    expect(outcome).toEqual({
      kind: 'failed',
      failure: { reason: 'ide-timeout', failureClass: 'RETRY_LATER', retry: 'no' },
    });
  });

  it('logs why the IDE start failed, without changing the failure the student gets', async () => {
    const warnings: { message: string; fields?: Readonly<Record<string, unknown>> }[] = [];
    const step = createEditorStep(
      {
        launch: () =>
          Promise.resolve({
            status: { state: 'error', message: 'x' },
            error: new PortError('timeout', 'slow'),
          }),
      },
      {
        warn: (message, fields) => {
          warnings.push({ message, ...(fields === undefined ? {} : { fields }) });
        },
      },
    );
    const outcome = await step.run(context(), {
      signal: createCancellationToken(),
      onDetail: () => undefined,
    });
    expect(outcome).toEqual({
      kind: 'failed',
      failure: { reason: 'ide-timeout', failureClass: 'RETRY_LATER', retry: 'no' },
    });
    expect(warnings).toHaveLength(1);
    expect(warnings[0]?.fields).toMatchObject({
      reason: 'ide-timeout',
      ...describeError(new PortError('timeout', 'slow')),
    });
    expect(JSON.stringify(warnings)).not.toContain('stack');
  });

  it('does not log when the IDE starts', async () => {
    const warnings: string[] = [];
    const step = createEditorStep(
      { launch: () => Promise.resolve(running) },
      {
        warn: (message) => {
          warnings.push(message);
        },
      },
    );
    await step.run(context(), { signal: createCancellationToken(), onDetail: () => undefined });
    expect(warnings).toEqual([]);
  });

  describe('by exercise kind', () => {
    const run = async (
      paired: { exerciseKind?: 'WORKSPACE' | 'SQL'; answerPath?: string } | undefined,
    ) => {
      const launches: { openEditor?: boolean }[] = [];
      const lines: { message: string; fields?: Readonly<Record<string, unknown>> }[] = [];
      const step = createEditorStep(
        {
          launch: (request) => {
            // El flag del viejo bloqueo "sin editor en SQL" ya no existe: no debe volver.
            const flags = request as { openEditor?: boolean };
            launches.push(flags.openEditor === undefined ? {} : { openEditor: flags.openEditor });
            return Promise.resolve(running);
          },
        },
        undefined,
        {
          read: () =>
            Promise.resolve(
              paired === undefined
                ? undefined
                : { sessionId: 'paired-session', attemptId: 'a1', ...paired },
            ),
          log: {
            info: (message, fields) => {
              lines.push({ message, ...(fields === undefined ? {} : { fields }) });
            },
          },
        },
      );
      const outcome = await step.run(context(), {
        signal: createCancellationToken(),
        onDetail: () => undefined,
      });
      return { outcome, launches, lines };
    };

    it('starts the IDE and opens the editor window in SQL mode, and logs the decision', async () => {
      const { outcome, launches, lines } = await run({
        exerciseKind: 'SQL',
        answerPath: 'starter.sql',
      });
      expect(outcome).toEqual({ kind: 'done' });
      expect(launches).toEqual([{}]);
      expect(lines).toHaveLength(1);
      expect(lines[0]?.fields).toMatchObject({
        attemptId: 'a1',
        exerciseKind: 'SQL',
        answerPath: 'starter.sql',
        target: 'sql',
        launchesIde: true,
        opensEditorWindow: true,
        editorWindowMode: 'sql',
      });
      expect(JSON.stringify(lines)).not.toMatch(/token/i);
    });

    it('opens the editor of a workspace session, as before', async () => {
      const { launches, lines } = await run({ exerciseKind: 'WORKSPACE' });
      expect(launches).toEqual([{}]);
      expect(lines[0]?.fields).toMatchObject({
        target: 'workspace',
        opensEditorWindow: true,
        editorWindowMode: 'code-server',
      });
    });

    it('opens the editor when the session says nothing about its kind', async () => {
      const { launches, lines } = await run({});
      expect(launches).toEqual([{}]);
      expect(lines[0]?.fields).toMatchObject({ editorWindowMode: 'code-server' });
    });

    it('an incomplete SQL session keeps code-server in the editor window, never an empty one', async () => {
      const { launches, lines } = await run({ exerciseKind: 'SQL' });
      expect(launches).toEqual([{}]);
      expect(lines[0]?.fields).toMatchObject({
        target: 'unavailable',
        opensEditorWindow: true,
        editorWindowMode: 'code-server',
      });
    });
  });

  it('returns at once on a cancel, without waiting for the provider', async () => {
    const step = createEditorStep({ launch: () => new Promise<IdeLaunchResult>(() => undefined) });
    const signal = createCancellationToken();
    const running$ = step.run(context(), { signal, onDetail: () => undefined });
    signal.abort();
    expect(await running$).toMatchObject({ kind: 'failed', failure: { reason: 'cancelled' } });
  });
});
