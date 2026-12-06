import { describe, expect, it } from 'vitest';
import {
  ATTEMPT_LABEL_KEY,
  ROLE_LABEL_KEY,
  SESSION_LABEL_KEY,
  WORKSPACE_ROLE,
  type LocalDataEntry,
  type LocalDataPort,
} from '@tpi/core';
// The fake engine lives next to the core tests; the desktop tests reuse it through a relative path.
import {
  containerOf,
  createRemovalEngine,
  refOf,
} from '../../../../packages/core/src/testing/removal-engine';
import { createCleanupCommand, parseRemovalRequest } from './cleanup-command';

const session = (id: string) => ({ [SESSION_LABEL_KEY]: id });
const workspace = (id: string, attempt: string) => ({
  ...session(id),
  [ROLE_LABEL_KEY]: WORKSPACE_ROLE,
  [ATTEMPT_LABEL_KEY]: attempt,
});

function setup(
  options: { sessionActive?: boolean; failFile?: string; withEvidence?: number } = {},
) {
  const engine = createRemovalEngine({
    containers: [containerOf('ide-s1', session('s1'))],
    networks: [refOf('net-s1', session('s1'))],
    volumes: [
      refOf('ws-one', workspace('s1', 'attempt-AAAA1111')),
      refOf('ws-two', workspace('s1', 'attempt-BBBB2222')),
    ],
  });
  const files: LocalDataEntry[] = [
    { id: 'install-id.json', label: 'Installation id', kind: 'identity' },
    { id: 'logs', label: 'Log files', kind: 'log' },
    ...Array.from({ length: options.withEvidence ?? 0 }, (_, index) => ({
      id: `assessment-telemetry-s${String(index)}.bin`,
      label: 'Assessment evidence waiting to be sent',
      kind: 'secret' as const,
    })),
  ];
  const removedFiles: string[] = [];
  const localData: LocalDataPort = {
    list: () => Promise.resolve(files),
    remove: (id) => {
      if (id === options.failFile) return Promise.reject(new Error('file is locked'));
      removedFiles.push(id);
      return Promise.resolve();
    },
  };
  const lines: string[] = [];
  let quits = 0;
  const command = createCleanupCommand({
    engine,
    localData,
    imageRefs: ['present/ide@sha256:1'],
    sessionActive: () => options.sessionActive === true,
    log: {
      info: (line) => lines.push(line),
      warn: (line) => lines.push(line),
    },
    quit: () => {
      quits += 1;
    },
  });
  return { engine, removedFiles, command, lines, quits: () => quits };
}

describe('parseRemovalRequest', () => {
  it('accepts the exact shape', () => {
    expect(
      parseRemovalRequest({ workspaceVolumes: [{ name: 'ws-one', confirmation: '1111' }] }),
    ).toEqual({ workspaceVolumes: [{ name: 'ws-one', confirmation: '1111' }] });
    expect(parseRemovalRequest({ workspaceVolumes: [] })).toEqual({ workspaceVolumes: [] });
  });

  it.each([
    undefined,
    null,
    'x',
    [],
    {},
    { workspaceVolumes: 'ws' },
    { workspaceVolumes: [], extra: true },
    { workspaceVolumes: [{ name: 'a' }] },
    { workspaceVolumes: [{ name: 'a', confirmation: 1 }] },
    { workspaceVolumes: [{ name: 'a', confirmation: 'b', path: '/etc' }] },
    { workspaceVolumes: [{ name: '', confirmation: 'b' }] },
    { workspaceVolumes: [{ name: 'a'.repeat(300), confirmation: 'b' }] },
    { workspaceVolumes: Array.from({ length: 101 }, () => ({ name: 'a', confirmation: 'b' })) },
  ])('refuses %j', (value) => {
    expect(() => parseRemovalRequest(value)).toThrow('Invalid data removal request');
  });
});

describe('createCleanupCommand', () => {
  it('shows the inventory as a dry run and changes nothing', async () => {
    const { command, engine, removedFiles } = setup();
    const view = await command.inventory();
    expect(view).toMatchObject({
      sessionActive: false,
      dockerAvailable: true,
      appData: ['Installation id', 'Log files'],
      containers: 1,
      networks: 1,
      scratchVolumes: 0,
      workspaces: [
        { name: 'ws-one', keySuffix: '1111' },
        { name: 'ws-two', keySuffix: '2222' },
      ],
      images: [{ ref: 'present/ide@sha256:1', present: true }],
    });
    // Only the last 4 characters leave the main process, never the whole key.
    expect(JSON.stringify(view)).not.toContain('attempt-AAAA');
    expect(view.warning).not.toBeNull();
    expect(engine.removals).toEqual([]);
    expect(removedFiles).toEqual([]);
  });

  it('counts the evidence that still waits to be sent, so the screen can warn about it (review F18)', async () => {
    expect((await setup().command.inventory()).pendingEvidence).toBe(0);
    expect((await setup({ withEvidence: 2 }).command.inventory()).pendingEvidence).toBe(2);
  });

  it('removes app data and session resources and keeps every workspace when none is chosen', async () => {
    const { command, engine, removedFiles } = setup();
    const result = await command.run({ workspaceVolumes: [] });
    expect(result).toMatchObject({
      kind: 'done',
      failures: [],
      keptWorkspaces: ['ws-one', 'ws-two'],
    });
    expect(engine.removals).toEqual(['container:ide-s1', 'network:net-s1']);
    expect(engine.state.volumes.map((v) => v.name)).toEqual(['ws-one', 'ws-two']);
    expect(removedFiles).toEqual(['install-id.json', 'logs']);
  });

  it('removes only the workspace that was chosen and confirmed', async () => {
    const { command, engine } = setup();
    const result = await command.run({
      workspaceVolumes: [
        { name: 'ws-one', confirmation: '1111' },
        { name: 'ws-two', confirmation: '0000' },
      ],
    });
    expect(engine.state.volumes.map((v) => v.name)).toEqual(['ws-two']);
    expect(result).toMatchObject({
      kind: 'done',
      keptWorkspaces: ['ws-two'],
      rejected: [{ name: 'ws-two', reason: 'confirmation-mismatch' }],
    });
  });

  it('is refused while a session is active and touches nothing', async () => {
    const { command, engine, removedFiles } = setup({ sessionActive: true });
    expect((await command.inventory()).sessionActive).toBe(true);
    const result = await command.run({
      workspaceVolumes: [{ name: 'ws-one', confirmation: '1111' }],
    });
    expect(result.kind).toBe('refused');
    expect(engine.removals).toEqual([]);
    expect(removedFiles).toEqual([]);
  });

  it('reports a failure per item and keeps going', async () => {
    const { command, removedFiles } = setup({ failFile: 'install-id.json' });
    const result = await command.run({ workspaceVolumes: [] });
    expect(result).toMatchObject({
      kind: 'done',
      failures: [{ name: 'Installation id', message: 'file is locked' }],
    });
    expect(removedFiles).toEqual(['logs']);
  });

  it('logs counts only, never a volume name or a key', async () => {
    const { command, lines } = setup();
    await command.run({ workspaceVolumes: [{ name: 'ws-one', confirmation: '1111' }] });
    const text = lines.join('\n');
    expect(text).toMatch(/removed/);
    expect(text).not.toMatch(/ws-one|AAAA1111|attempt-/);
  });

  it('quits only when the student finishes', async () => {
    const { command, quits } = setup();
    await command.run({ workspaceVolumes: [] });
    expect(quits()).toBe(0);
    await command.finish();
    expect(quits()).toBe(1);
  });
});
