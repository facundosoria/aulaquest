import { describe, expect, it } from 'vitest';
import { createCancellationToken } from '../cancellation';
import { PortError } from '../errors';
import { NetworkIsolationError } from '../network-isolation';
import type { PreparedWorkspace } from '../ports/ide-provider';
import { exchangeResponse, flushPromises, storedSession } from '../testing/fakes';
import { parseStack, stackFromWire } from '@tpi/contracts';
import { classifyWorkspaceFailure, createWorkspaceStep } from './workspace-step';
import type { SetupContext, SetupDetail } from './types';

const WORKSPACE: PreparedWorkspace = {
  sessionId: 's1',
  attemptKey: 'a-77',
  volume: 'tpi-ws-a-77',
  ideImage: `tpi-ide@sha256:${'a'.repeat(64)}`,
  ideEgress: { network: 'tpi-egd-s1', proxyUrl: 'http://tpi-egide-s1:3128' },
};

function context(): SetupContext {
  const stored = storedSession();
  const stack = parseStack(stackFromWire(JSON.parse(JSON.stringify(exchangeResponse().stackWire))));
  if (!stack.ok) throw new Error('fixture');
  return {
    sessionId: 's1',
    attempt: { key: 'a-77', source: 'exchange', workspaceVolume: 'tpi-ws-a-77' },
    repo: { url: stored.repo.url, branch: stored.repo.branch },
    stack: stack.value,
    deliveredStack: stack.value,
    stackWire: exchangeResponse().stackWire,
    stackHash: 'f'.repeat(64),
  };
}

describe('the workspace step (DSK-005, DSK-017)', () => {
  it('prepares the workspace of the attempt for the paired session and hands it on', async () => {
    const seen: unknown[] = [];
    const step = createWorkspaceStep({
      prepare: (request) => {
        seen.push({
          sessionId: request.sessionId,
          attemptKey: request.attemptKey,
          alias: request.stack.toolchains[0]?.alias,
          reportedStack: request.reportedStack,
        });
        request.onStep?.('workspace');
        return Promise.resolve({ workspace: WORKSPACE });
      },
    });
    const details: SetupDetail[] = [];
    const outcome = await step.run(context(), {
      signal: createCancellationToken(),
      onDetail: (detail) => details.push(detail),
    });
    expect(outcome).toEqual({ kind: 'done', workspace: WORKSPACE });
    expect(seen).toEqual([
      { sessionId: 's1', attemptKey: 'a-77', alias: 'maven', reportedStack: context().stackWire },
    ]);
    expect(details).toEqual([
      { kind: 'editor', phase: 'image' },
      { kind: 'editor', phase: 'workspace' },
    ]);
  });

  it.each([
    ['unavailable', 'daemon-unavailable', 'START_DOCKER'],
    ['permission', 'docker-permission', 'DOCKER_PERMISSION'],
    ['timeout', 'daemon-timeout', 'RETRY_LATER'],
    ['disk-full', 'disk-full', 'FREE_DISK'],
    ['conflict', 'workspace-busy', 'RETRY_LATER'],
    ['not-found', 'environment-missing', 'ENVIRONMENT_BROKEN'],
    ['integrity', 'digest-mismatch', 'ENVIRONMENT_BROKEN'],
    ['denied', 'workspace-failed', 'ENVIRONMENT_BROKEN'],
    ['unknown', 'workspace-failed', 'ENVIRONMENT_BROKEN'],
  ] as const)(
    'classifies a %s failure as %s (%s), never retried by itself',
    (code, reason, cls) => {
      expect(classifyWorkspaceFailure(new PortError(code, 'engine text'))).toEqual({
        reason,
        failureClass: cls,
        retry: 'no',
      });
    },
  );

  it('classifies a network that lost its isolation apart from other refusals', () => {
    expect(classifyWorkspaceFailure(new NetworkIsolationError('no --internal'))).toEqual({
      reason: 'network-isolation',
      failureClass: 'ENVIRONMENT_BROKEN',
      retry: 'no',
    });
  });

  it('classifies anything that is not a port error as internal', () => {
    expect(classifyWorkspaceFailure(new Error('boom'))).toMatchObject({ reason: 'internal' });
    expect(classifyWorkspaceFailure(undefined)).toMatchObject({ reason: 'internal' });
  });

  it('fails with the classification and logs only the name of the error', async () => {
    const warnings: string[] = [];
    const step = createWorkspaceStep({
      prepare: () =>
        Promise.resolve({ error: new PortError('unavailable', 'Cannot connect at C:\\secret') }),
      onWarning: (message) => warnings.push(message),
    });
    const outcome = await step.run(context(), {
      signal: createCancellationToken(),
      onDetail: () => undefined,
    });
    expect(outcome).toMatchObject({ kind: 'failed', failure: { reason: 'daemon-unavailable' } });
    expect(warnings.join('\n')).toContain('PortError');
    expect(warnings.join('\n')).not.toContain('secret');
  });

  it('turns a create that ran out of disk into FREE_DISK, not ENVIRONMENT_BROKEN', async () => {
    const step = createWorkspaceStep({
      prepare: () =>
        Promise.resolve({
          error: new PortError(
            'disk-full',
            'Docker failed to create volume tpi-ws-a-77: no space left on device',
          ),
        }),
    });
    const outcome = await step.run(context(), {
      signal: createCancellationToken(),
      onDetail: () => undefined,
    });
    expect(outcome).toEqual({
      kind: 'failed',
      failure: { reason: 'disk-full', failureClass: 'FREE_DISK', retry: 'no' },
    });
  });

  it('returns at once on a cancel and leaves the cleanup to the sequence', async () => {
    let finish!: (value: { workspace: PreparedWorkspace }) => void;
    const step = createWorkspaceStep({
      prepare: () =>
        new Promise((resolve) => {
          finish = resolve;
        }),
    });
    const signal = createCancellationToken();
    const running = step.run(context(), { signal, onDetail: () => undefined });
    await flushPromises();
    signal.abort();
    expect(await running).toMatchObject({ kind: 'failed', failure: { reason: 'cancelled' } });
    // The abandoned preparation may settle later, even with an error: nothing surfaces.
    finish({ workspace: WORKSPACE });
    await flushPromises();
  });
});
