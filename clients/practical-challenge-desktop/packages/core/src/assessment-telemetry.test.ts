import { createHash, generateKeyPairSync, verify } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

import type { ClientEventInput } from '@tpi/contracts';
import {
  createAssessmentEvent,
  createSignedAssessmentBatch,
  createWorkspaceTreeHash,
} from './assessment-telemetry';

interface EventFixture {
  readonly input: ClientEventInput;
  readonly expected: {
    readonly payloadHash: string;
    readonly prevHash: string;
    readonly eventHash: string;
  };
}

interface BatchFixture {
  readonly batch: {
    readonly sessionId: string;
    readonly batchId: string;
    readonly eventHashes: readonly string[];
    readonly prevReceiptHash: string;
  };
  readonly expected: {
    readonly batchHash: string;
    readonly publicKeySpkiBase64: string;
    readonly signatureBase64: string;
  };
}

interface WorkspaceTreeFixture {
  readonly files: readonly {
    readonly path: string;
    readonly redactedContentBase64: string;
  }[];
  readonly expected: {
    readonly canonicalManifest: string;
    readonly treeHash: string;
  };
}

const repositoryRoot = resolve(dirname(fileURLToPath(import.meta.url)), '..', '..', '..');
const eventFixture = JSON.parse(
  readFileSync(
    resolve(repositoryRoot, 'contracts/assessment/fixtures/client-event-v1.json'),
    'utf8',
  ),
) as EventFixture;
const batchFixture = JSON.parse(
  readFileSync(
    resolve(repositoryRoot, 'contracts/assessment/fixtures/assessment-batch-v1.json'),
    'utf8',
  ),
) as BatchFixture;
const workspaceTreeFixture = JSON.parse(
  readFileSync(
    resolve(repositoryRoot, 'contracts/assessment/fixtures/workspace-tree-v1.json'),
    'utf8',
  ),
) as WorkspaceTreeFixture;

describe('assessment telemetry crypto', () => {
  it('creates the event hash shared with the Java contract test', () => {
    const event = createAssessmentEvent(eventFixture.input, 1, eventFixture.expected.prevHash);

    expect(event.payloadHash).toBe(eventFixture.expected.payloadHash);
    expect(event.hash).toBe(eventFixture.expected.eventHash);
  });

  it('creates and signs a CON-202 batch with the same hash Java verifies', () => {
    const event = createAssessmentEvent(eventFixture.input, 1, eventFixture.expected.prevHash);
    const { publicKey, privateKey } = generateKeyPairSync('ed25519');
    const batch = createSignedAssessmentBatch({
      batchId: batchFixture.batch.batchId,
      sessionId: batchFixture.batch.sessionId,
      events: [event],
      prevReceiptHash: batchFixture.batch.prevReceiptHash,
      clientSentAt: '2026-10-03T12:31:00.000Z',
      key: {
        keyId: 'fixture-key',
        privateKeyPkcs8Base64: privateKey
          .export({ format: 'der', type: 'pkcs8' })
          .toString('base64'),
      },
    });
    expect(batch.batchHash).toBe(batchFixture.expected.batchHash);
    expect(batch.signature).toMatch(/^[A-Za-z0-9+/]+={0,2}$/);
    expect(
      verify(
        null,
        Buffer.from(batch.batchHash, 'hex'),
        publicKey,
        Buffer.from(batch.signature, 'base64'),
      ),
    ).toBe(true);
  });

  it('rejects sequence numbers beyond the exact JCS JavaScript integer range', () => {
    expect(() =>
      createAssessmentEvent(
        eventFixture.input,
        Number.MAX_SAFE_INTEGER + 1,
        eventFixture.expected.prevHash,
      ),
    ).toThrow(/safe integer/);
  });

  it('computes the CON-202 workspace tree hash from redacted file digests', () => {
    const entries = [...workspaceTreeFixture.files].reverse().map((file) => ({
      path: file.path,
      kind: 'file' as const,
      redactedContentHash: createHash('sha256')
        .update(Buffer.from(file.redactedContentBase64, 'base64'))
        .digest('hex'),
    }));

    expect(createWorkspaceTreeHash(entries)).toBe(workspaceTreeFixture.expected.treeHash);
  });

  it('ignores .git metadata, rejects symlinks, and rejects normalized path collisions', () => {
    const hash = '0'.repeat(64);
    const file = { path: 'README.md', kind: 'file' as const, redactedContentHash: hash };
    expect(
      createWorkspaceTreeHash([
        file,
        { path: '.git/config', kind: 'file', redactedContentHash: '1'.repeat(64) },
      ]),
    ).toBe(createWorkspaceTreeHash([file]));
    expect(() => createWorkspaceTreeHash([{ path: 'linked/file', kind: 'symlink' }])).toThrow(
      /symlinks/,
    );
    expect(() =>
      createWorkspaceTreeHash([{ path: 'folder', kind: 'directory', redactedContentHash: hash }]),
    ).toThrow(/unsupported workspace entry kind/);
    expect(() =>
      createWorkspaceTreeHash([
        { path: 'src/\u00e1.java', kind: 'file', redactedContentHash: hash },
        { path: 'src/a\u0301.java', kind: 'file', redactedContentHash: hash },
      ]),
    ).toThrow(/duplicate normalized/);
  });
});

describe('configured batch limits (pairing)', () => {
  const keyPair = generateKeyPairSync('ed25519');
  const key = {
    keyId: 'fixture-key',
    privateKeyPkcs8Base64: keyPair.privateKey
      .export({ format: 'der', type: 'pkcs8' })
      .toString('base64'),
  };
  const event = createAssessmentEvent(eventFixture.input, 1, eventFixture.expected.prevHash);
  const secondEvent = createAssessmentEvent(
    {
      ...eventFixture.input,
      eventId: '0204e27b-27bc-4d8d-8b5a-fd0183c12d52',
      payload: { at: '2026-10-03T12:30:46.123Z' },
    },
    2,
    event.hash,
  );

  it('refuses a batch that exceeds the configured event count', () => {
    expect(() =>
      createSignedAssessmentBatch({
        sessionId: batchFixture.batch.sessionId,
        events: [event, secondEvent],
        prevReceiptHash: batchFixture.batch.prevReceiptHash,
        clientSentAt: '2026-10-03T12:31:00.000Z',
        key,
        limits: { maxBatchBytes: 1024 * 1024, maxEventsPerBatch: 1, maxPayloadBytes: 256 * 1024 },
      }),
    ).toThrow(/1\.\.1 items/);
  });

  it('refuses an event payload above the configured payload limit', () => {
    expect(() =>
      createAssessmentEvent(eventFixture.input, 1, eventFixture.expected.prevHash, {
        maxBatchBytes: 1024 * 1024,
        maxEventsPerBatch: 500,
        maxPayloadBytes: 8,
      }),
    ).toThrow(/configured 8 byte limit/);
  });

  it('refuses a batch above the configured byte limit', () => {
    expect(() =>
      createSignedAssessmentBatch({
        sessionId: batchFixture.batch.sessionId,
        events: [event],
        prevReceiptHash: batchFixture.batch.prevReceiptHash,
        clientSentAt: '2026-10-03T12:31:00.000Z',
        key,
        limits: { maxBatchBytes: 8, maxEventsPerBatch: 500, maxPayloadBytes: 256 * 1024 },
      }),
    ).toThrow(/batch byte limit/);
  });

  it('rejects limits that are not positive safe integers', () => {
    expect(() =>
      createSignedAssessmentBatch({
        sessionId: batchFixture.batch.sessionId,
        events: [event],
        prevReceiptHash: batchFixture.batch.prevReceiptHash,
        clientSentAt: '2026-10-03T12:31:00.000Z',
        key,
        limits: { maxBatchBytes: 1024, maxEventsPerBatch: 0, maxPayloadBytes: 1024 },
      }),
    ).toThrow(/maxEventsPerBatch must be a positive safe integer/);
  });
});

describe('the workspace manifest of IDE-005', () => {
  const hash = '0'.repeat(64);
  const file = (path: string): { path: string; kind: 'file'; redactedContentHash: string } => ({
    path,
    kind: 'file',
    redactedContentHash: hash,
  });

  it.each([
    ['an absolute path', '/etc/passwd', /non-empty relative POSIX paths/],
    ['a backslash', 'src\\main.java', /non-empty relative POSIX paths/],
    ['an empty path', '', /non-empty relative POSIX paths/],
    ['a drive prefix', 'C:/Windows/system32', /drive prefixes or NUL bytes/],
    ['a NUL byte', 'src/main.java\u0000.txt', /drive prefixes or NUL bytes/],
    ['a current component', './src/main.java', /empty, dot, or parent components/],
    ['an empty component', 'src//main.java', /empty, dot, or parent components/],
    ['a parent component', 'src/../main.java', /empty, dot, or parent components/],
  ])('refuses a workspace path with %s', (_name, path, message) => {
    expect(() => createWorkspaceTreeHash([file(path)])).toThrow(message);
  });

  it.each([
    ['no hash', undefined],
    ['an uppercase hash', 'A'.repeat(64)],
    ['a short hash', 'abc'],
    ['a base64 hash', Buffer.from('x').toString('base64')],
  ])('refuses a workspace file with %s', (_name, redactedContentHash) => {
    const entry = {
      path: 'a.txt',
      kind: 'file' as const,
      ...(redactedContentHash === undefined ? {} : { redactedContentHash }),
    };
    expect(() => createWorkspaceTreeHash([entry])).toThrow(
      /redactedContentHash must be lowercase SHA-256 hex/,
    );
  });
});

describe('the shape of a client event', () => {
  it.each([
    ['a non-UUID event id', { eventId: 'not-a-uuid' }, /must be UUIDs/],
    ['a non-UUID session id', { sessionId: 'not-a-uuid' }, /must be UUIDs/],
    ['a blank type', { type: '  ' }, /type and positive typeVersion/],
    ['a type version of zero', { typeVersion: 0 }, /type and positive typeVersion/],
    [
      'a timestamp without milliseconds',
      { clientTs: '2026-10-03T12:30:45Z' },
      /clientTs must be UTC ISO-8601/,
    ],
    [
      'a timestamp with an offset',
      { clientTs: '2026-10-03T12:30:45.123+02:00' },
      /clientTs must be UTC ISO-8601/,
    ],
  ] as const)('refuses an event with %s', (_name, override, message) => {
    expect(() =>
      createAssessmentEvent(
        { ...eventFixture.input, ...override },
        1,
        eventFixture.expected.prevHash,
      ),
    ).toThrow(message);
  });

  it('refuses a sequence that is not a positive integer', () => {
    expect(() =>
      createAssessmentEvent(eventFixture.input, 0, eventFixture.expected.prevHash),
    ).toThrow(/positive JavaScript safe integer/);
  });

  it('refuses a prev hash that is not lowercase SHA-256 hex', () => {
    expect(() => createAssessmentEvent(eventFixture.input, 1, 'A'.repeat(64))).toThrow(
      /prevHash must be lowercase SHA-256 hex/,
    );
  });
});

describe('the integrity of a signed batch', () => {
  const keyPair = generateKeyPairSync('ed25519');
  const key = {
    keyId: 'fixture-key',
    privateKeyPkcs8Base64: keyPair.privateKey
      .export({ format: 'der', type: 'pkcs8' })
      .toString('base64'),
  };
  const event = createAssessmentEvent(eventFixture.input, 1, eventFixture.expected.prevHash);
  const base = {
    sessionId: batchFixture.batch.sessionId,
    events: [event],
    prevReceiptHash: batchFixture.batch.prevReceiptHash,
    clientSentAt: '2026-10-03T12:31:00.000Z',
    key,
  };

  it('refuses a batch whose event payload was changed after it was hashed', () => {
    const tampered = { ...event, payload: { ...event.payload, op: 'DELETE' } };

    expect(() => createSignedAssessmentBatch({ ...base, events: [tampered] })).toThrow(
      /event payload hash is invalid/,
    );
  });

  it('refuses a batch whose event chain hash was forged', () => {
    const forged = { ...event, hash: 'f'.repeat(64) };

    expect(() => createSignedAssessmentBatch({ ...base, events: [forged] })).toThrow(
      /event chain hash is invalid/,
    );
  });

  it('refuses a batch whose events are not a contiguous chain', () => {
    const third = createAssessmentEvent(
      { ...eventFixture.input, eventId: '0204e27b-27bc-4d8d-8b5a-fd0183c12d52' },
      3,
      'a'.repeat(64),
    );

    expect(() => createSignedAssessmentBatch({ ...base, events: [event, third] })).toThrow(
      /contiguous sequence and hash chain/,
    );
  });

  it('refuses a batch that mixes the events of two sessions', () => {
    const foreign = createAssessmentEvent(
      { ...eventFixture.input, sessionId: 'd9428888-122b-4a3b-8b5a-55b1e3f6a199' },
      1,
      eventFixture.expected.prevHash,
    );

    expect(() => createSignedAssessmentBatch({ ...base, events: [foreign] })).toThrow(
      /all events must belong to the batch session/,
    );
  });

  it('binds the workspace tree hash to the signed batch', () => {
    const treeHash = 'b'.repeat(64);
    const withTree = createSignedAssessmentBatch({ ...base, treeHash });
    const withoutTree = createSignedAssessmentBatch(base);

    expect(withTree.treeHash).toBe(treeHash);
    expect(withTree.batchHash).not.toBe(withoutTree.batchHash);
    expect(
      verify(
        null,
        Buffer.from(withTree.batchHash, 'hex'),
        keyPair.publicKey,
        Buffer.from(withTree.signature, 'base64'),
      ),
    ).toBe(true);
  });

  it('refuses a canonical batch over the 1 MiB CON-204 limit', () => {
    const limits = {
      maxBatchBytes: 4_000_000,
      maxEventsPerBatch: 500,
      maxPayloadBytes: 2_000_000,
    };
    const big = createAssessmentEvent(
      { ...eventFixture.input, payload: { blob: 'x'.repeat(1_100_000) } },
      1,
      eventFixture.expected.prevHash,
      limits,
    );

    expect(() => createSignedAssessmentBatch({ ...base, events: [big], limits })).toThrow(
      /canonical batch exceeds the 1 MiB CON-204 limit/,
    );
  });

  it.each([
    ['a session id that is not a UUID', { sessionId: 'not-a-uuid' }, /sessionId must be a UUID/],
    ['a batch id that is not a UUID', { batchId: 'not-a-uuid' }, /batchId must be a UUID/],
    [
      'a prev receipt hash that is not hex',
      { prevReceiptHash: 'not-a-hash' },
      /prevReceiptHash must be lowercase SHA-256 hex/,
    ],
    [
      'a tree hash that is not hex',
      { treeHash: 'not-a-hash' },
      /treeHash must be lowercase SHA-256 hex/,
    ],
    [
      'a sent timestamp without milliseconds',
      { clientSentAt: '2026-10-03T12:31:00Z' },
      /clientSentAt must be UTC ISO-8601/,
    ],
    [
      'a sent timestamp with an offset',
      { clientSentAt: '2026-10-03T12:31:00.000+02:00' },
      /clientSentAt must be UTC ISO-8601/,
    ],
    ['a blank key id', { key: { keyId: ' ', privateKeyPkcs8Base64: 'k' } }, /registered key id/],
    [
      'a blank private key',
      { key: { keyId: 'fixture-key', privateKeyPkcs8Base64: ' ' } },
      /registered key id/,
    ],
  ] as const)('refuses a batch with %s', (_name, override, message) => {
    expect(() => createSignedAssessmentBatch({ ...base, ...override })).toThrow(message);
  });

  it('refuses a batch with no events at all', () => {
    expect(() => createSignedAssessmentBatch({ ...base, events: [] })).toThrow(
      /events must contain 1\.\.500 items/,
    );
  });
});
