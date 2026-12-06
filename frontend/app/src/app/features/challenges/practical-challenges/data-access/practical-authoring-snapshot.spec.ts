import { describe, expect, it } from 'vitest';

import { sha256Hex } from './sha256-hex';

import {
  PracticalAuthoringSnapshot,
  snapshotAsDraftFiles,
  verifyAuthoringSnapshot,
} from './practical-authoring-snapshot';

const SNAPSHOT_SHA = 'e653b2e6d1ee58783afa5e4a6a497832fc3d570edcf101289105634e35d1b03d';

interface SnapshotFileInput {
  readonly path: string;
  readonly content: string;
}

async function serverFiles(
  files: readonly SnapshotFileInput[],
): Promise<PracticalAuthoringSnapshot['files']> {
  return Promise.all(
    files.map(async file => ({
      path: file.path,
      content: file.content,
      sha256: await sha256Hex(file.content),
    })),
  );
}

async function snapshot(
  files: readonly SnapshotFileInput[],
  overrides: Partial<PracticalAuthoringSnapshot> = {},
): Promise<PracticalAuthoringSnapshot> {
  return {
    operationId: 'operation-1',
    challengeId: 'challenge-1',
    baseRevision: 'rev-1',
    snapshotSha256: SNAPSHOT_SHA,
    files: await serverFiles(files),
    ...overrides,
  };
}

const expectation = (
  overrides: Partial<Parameters<typeof verifyAuthoringSnapshot>[1]> = {},
): Parameters<typeof verifyAuthoringSnapshot>[1] => ({
  challengeId: 'challenge-1',
  operationId: 'operation-1',
  baseRevision: 'rev-1',
  snapshotSha256: SNAPSHOT_SHA,
  ...overrides,
});

describe('verifyAuthoringSnapshot', () => {
  it('returns the exact generating files for a fully bound snapshot', async () => {
    const files = [
      { path: 'README.md', content: 'Draft only\n' },
      {
        path: 'src/main/java/ar/edu/utn/Main.java',
        content: 'class Main {\r\n  String label = "á";\r\n}\r\n',
      },
      {
        path: 'tests/src/test/java/ar/edu/utn/hidden/MainHiddenTest.java',
        content: '',
      },
    ];
    const server = await snapshot(files);
    const frozen = files.map(file => ({ ...file }));

    const result = await verifyAuthoringSnapshot(server, expectation({ frozenFiles: frozen }));

    expect(result).toEqual({ ok: true, files });
  });

  it('fails closed when the operation, challenge, revision or snapshot hash does not match', async () => {
    const server = await snapshot([{ path: 'Main.java', content: 'class Main {}' }]);

    await expect(
      verifyAuthoringSnapshot(server, expectation({ operationId: 'operation-2' })),
    ).resolves.toEqual({
      ok: false,
      failures: [{ code: 'operation-mismatch' }],
    });
    await expect(
      verifyAuthoringSnapshot(server, expectation({ challengeId: 'challenge-2' })),
    ).resolves.toEqual({
      ok: false,
      failures: [{ code: 'challenge-mismatch' }],
    });
    await expect(
      verifyAuthoringSnapshot(server, expectation({ baseRevision: 'rev-2' })),
    ).resolves.toEqual({
      ok: false,
      failures: [{ code: 'revision-mismatch' }],
    });
    await expect(
      verifyAuthoringSnapshot(server, expectation({ snapshotSha256: 'f'.repeat(64) })),
    ).resolves.toEqual({
      ok: false,
      failures: [{ code: 'snapshot-mismatch' }],
    });
  });

  it('rejects a file whose server sha does not hash its exact content', async () => {
    const server = await snapshot([{ path: 'Main.java', content: 'class Main {}' }]);
    const tampered: PracticalAuthoringSnapshot = {
      ...server,
      files: [{ ...server.files[0], content: 'class Main { /* changed */ }' }],
    };

    const result = await verifyAuthoringSnapshot(tampered, expectation());

    expect(result).toEqual({
      ok: false,
      failures: [{ code: 'file-hash-mismatch', path: 'Main.java' }],
    });
  });

  it('compares the complete frozen draft exactly, including empty and non-ASCII content', async () => {
    const frozen = [
      { path: 'Main.java', content: 'class Main {\r\n  // árbol\r\n}\r\n' },
      { path: 'empty.txt', content: '' },
    ];
    const server = await snapshot([...frozen].reverse());

    await expect(
      verifyAuthoringSnapshot(server, expectation({ frozenFiles: frozen })),
    ).resolves.toEqual({ ok: true, files: frozen });

    for (const changed of [
      [{ path: 'Main.java', content: 'class Main {\r\n  // arbol\r\n}\r\n' }, frozen[1]],
      [frozen[0]],
      [...frozen, { path: 'extra.txt', content: '' }],
    ]) {
      const result = await verifyAuthoringSnapshot(server, expectation({ frozenFiles: changed }));
      expect(result.ok).toBe(false);
      if (!result.ok) {
        expect(result.failures).toContainEqual({ code: 'file-set-mismatch' });
      }
    }
  });

  it('rejects duplicate, unsafe and empty snapshots as unusable proof', async () => {
    const duplicate = await snapshot([
      { path: 'Main.java', content: '' },
      { path: 'Main.java', content: 'class Main {}' },
    ]);
    await expect(verifyAuthoringSnapshot(duplicate, expectation())).resolves.toEqual({
      ok: false,
      failures: [{ code: 'duplicate-path', path: 'Main.java' }],
    });

    const unsafe = await snapshot([{ path: '../Main.java', content: '' }]);
    await expect(verifyAuthoringSnapshot(unsafe, expectation())).resolves.toEqual({
      ok: false,
      failures: [{ code: 'unsafe-path', path: '../Main.java' }],
    });
  });
});

describe('snapshotAsDraftFiles', () => {
  it('keeps the path and exact content and drops the server hash', async () => {
    const files = [{ path: 'Main.java', content: 'class Main {}\r\n' }];
    const server = await snapshot(files);

    expect(snapshotAsDraftFiles(server)).toEqual(files);
  });
});
