import { createHash } from 'node:crypto';
import { zipSync } from 'fflate';
import { describe, expect, it, vi } from 'vitest';
import { createCancellationToken, type ArchiveEntry, type ArchiveReaderPort } from '@tpi/core';
import { REVIEW_LIMITS } from '@tpi/contracts';
import { createFflateArchiveReader } from './adapters/fflate-archive';
import { createFakeWorkspaceEngine } from './adapters/testing/fake-workspace-engine';
import {
  EXECUTABLE_FILE_MODE,
  REGULAR_FILE_MODE,
  REVIEW_EXTRACTION_ROLE,
  REVIEW_WORKSPACE_INIT_ROLE,
  REVIEW_WORKSPACE_ROLE,
  createReviewWorkspace,
  downloadReviewArchive,
  isExecutableByConvention,
  readReviewArchive,
  reviewWorkspaceVolume,
  verifyReviewArchive,
  type ReviewHttpFetch,
} from './review-workspace';

const SESSION = 'review-4d6f2b4e-0000-4000-8000-000000000001';
const ATTEMPT = SESSION;
const IMAGE = `maven@sha256:${'a'.repeat(64)}`;
/** The app's IDE image source: the test only needs the pinned reference it resolves. */
const INIT_IMAGE_SOURCE = {
  resolve: () =>
    Promise.resolve({
      reference: IMAGE,
      digest: `sha256:${'a'.repeat(64)}` as const,
      origin: 'local-build' as const,
    }),
};

function zipOf(files: Record<string, string>): Uint8Array {
  return zipSync(
    Object.fromEntries(
      Object.entries(files).map(([path, content]) => [path, new TextEncoder().encode(content)]),
    ),
  );
}

const sha256 = (bytes: Uint8Array): string => createHash('sha256').update(bytes).digest('hex');

/** A reader that answers the listing the test declares, so validation is tested on its own. */
function stubReader(
  entries: readonly ArchiveEntry[],
  read: (path: string) => Uint8Array | undefined = () => new TextEncoder().encode('x'),
): ArchiveReaderPort {
  return { list: () => ({ ok: true, value: entries }), read: (_bytes, path) => read(path) };
}

const entry = (path: string, extra: Partial<ArchiveEntry> = {}): ArchiveEntry => ({
  path,
  size: 1,
  isDirectory: false,
  isSymlink: false,
  encrypted: false,
  ...extra,
});

describe('review archive validation', () => {
  it('reads the files of a real zip into tar entries', () => {
    const bytes = zipOf({ 'README.md': '# Review', 'api/pom.xml': '<project/>' });
    const read = readReviewArchive(createFflateArchiveReader(), bytes);
    expect(read.ok).toBe(true);
    if (!read.ok) return;
    expect(read.value.map((file) => file.path).sort()).toEqual(['README.md', 'api/pom.xml']);
    expect(new TextDecoder().decode(read.value[0]?.data)).toContain('# Review');
  });

  it('refuses something that is not a zip', () => {
    const read = readReviewArchive(createFflateArchiveReader(), new TextEncoder().encode('nope'));
    expect(read.ok).toBe(false);
    if (read.ok) return;
    expect(read.error.reason).toBe('not-a-zip');
  });

  it.each([
    ['a symbolic link', stubReader([entry('link', { isSymlink: true })]), 'symlink'],
    ['an encrypted entry', stubReader([entry('secret', { encrypted: true })]), 'encrypted'],
    ['a path outside the workspace', stubReader([entry('../escape.txt')]), 'unsafe-path'],
    ['an absolute path', stubReader([entry('/etc/passwd')]), 'unsafe-path'],
    ['a Windows device name', stubReader([entry('api/CON.txt')]), 'unsafe-path'],
    ['the same path twice', stubReader([entry('a.txt'), entry('a.txt')]), 'duplicate-path'],
    ['no file at all', stubReader([entry('dir/', { isDirectory: true })]), 'empty-archive'],
    [
      'a file larger than the limit',
      stubReader([entry('big.bin', { size: REVIEW_LIMITS.maxFileBytes + 1 })]),
      'archive-too-large',
    ],
  ])('refuses %s', (_label, reader, reason) => {
    const read = readReviewArchive(reader, new Uint8Array(0));
    expect(read.ok).toBe(false);
    if (read.ok) return;
    expect(read.error.reason).toBe(reason);
  });

  it('refuses an archive that declares more than the limits allow', () => {
    const many = Array.from({ length: REVIEW_LIMITS.maxFiles + 1 }, (_, index) =>
      entry(`file-${String(index)}.txt`),
    );
    const read = readReviewArchive(stubReader(many), new Uint8Array(0));
    expect(read.ok).toBe(false);
    if (read.ok) return;
    expect(read.error.reason).toBe('archive-too-large');
  });

  it('refuses an entry whose bytes do not match its declared size', () => {
    const read = readReviewArchive(
      stubReader([entry('a.txt', { size: 10 })], () => new Uint8Array(3)),
      new Uint8Array(0),
    );
    expect(read.ok).toBe(false);
    if (read.ok) return;
    expect(read.error.reason).toBe('extract');
  });

  it('marks the files a build executes by convention, and only those', () => {
    const paths = [
      'mvnw',
      'components/api/mvnw',
      'gradlew',
      'scripts/start.sh',
      'bin/tool',
      'components/api/bin/tool',
      'src/main/java/App.java',
      'README.md',
      'bin',
      'mvnw.cmd',
    ];
    const read = readReviewArchive(
      stubReader(
        paths.map((path) => entry(path, { size: 1 })),
        () => new Uint8Array(1),
      ),
      new Uint8Array(0),
    );
    expect(read.ok).toBe(true);
    if (!read.ok) return;
    const modes = new Map(read.value.map((file) => [file.path, file.mode]));
    for (const path of [
      'mvnw',
      'components/api/mvnw',
      'gradlew',
      'scripts/start.sh',
      'bin/tool',
      'components/api/bin/tool',
    ]) {
      expect(modes.get(path), path).toBe(EXECUTABLE_FILE_MODE);
      expect(isExecutableByConvention(path), path).toBe(true);
    }
    for (const path of ['src/main/java/App.java', 'README.md', 'bin', 'mvnw.cmd']) {
      expect(modes.get(path), path).toBe(REGULAR_FILE_MODE);
      expect(isExecutableByConvention(path), path).toBe(false);
    }
  });
});

describe('review archive integrity', () => {
  const bytes = new TextEncoder().encode('package');
  const expected = { sha256: sha256(bytes), bytes: bytes.byteLength };

  it('accepts exactly the declared bytes', () => {
    expect(verifyReviewArchive(bytes, expected).ok).toBe(true);
  });

  it('refuses a different size or a different digest', () => {
    expect(verifyReviewArchive(new Uint8Array(2), expected).ok).toBe(false);
    expect(verifyReviewArchive(bytes, { ...expected, sha256: 'c'.repeat(64) }).ok).toBe(false);
  });
});

describe('review archive download', () => {
  const token = 'review-token-value';
  const url = 'https://backend.example/archive.zip';

  function response(init: {
    status?: number;
    headers?: Record<string, string>;
    body?: readonly Uint8Array[];
  }): Awaited<ReturnType<ReviewHttpFetch>> {
    const chunks = init.body ?? [];
    return {
      status: init.status ?? 200,
      headers: { get: (name) => init.headers?.[name.toLowerCase()] ?? null },
      body: new ReadableStream<Uint8Array>({
        start(controller) {
          for (const chunk of chunks) controller.enqueue(chunk);
          controller.close();
        },
      }),
      arrayBuffer: () => Promise.resolve(new ArrayBuffer(0)),
    };
  }

  it('sends the review token only in the Authorization header, and never follows a redirect', async () => {
    const fetchArchive = vi.fn<ReviewHttpFetch>(() =>
      Promise.resolve(response({ body: [new TextEncoder().encode('zip')] })),
    );
    const downloaded = await downloadReviewArchive(fetchArchive, {
      url,
      token,
      expectedBytes: 3,
    });
    expect(downloaded.ok).toBe(true);
    const init = fetchArchive.mock.calls[0]?.[1];
    expect(init?.headers['Authorization']).toBe(`Bearer ${token}`);
    expect(init?.redirect).toBe('error');
    expect(fetchArchive.mock.calls[0]?.[0]).toBe(url);
  });

  it('cuts the body as soon as it passes the limit declared by the server', async () => {
    const downloaded = await downloadReviewArchive(
      () =>
        Promise.resolve(
          response({ body: [new Uint8Array(4), new Uint8Array(4), new Uint8Array(4)] }),
        ),
      { url, token, expectedBytes: 4, maxBytes: 8 },
    );
    expect(downloaded.ok).toBe(false);
    if (downloaded.ok) return;
    expect(downloaded.error.reason).toBe('archive-too-large');
  });

  it('refuses a declared size above the limit before downloading', async () => {
    const fetchArchive = vi.fn<ReviewHttpFetch>();
    const downloaded = await downloadReviewArchive(fetchArchive, {
      url,
      token,
      expectedBytes: REVIEW_LIMITS.maxArchiveBytes + 1,
    });
    expect(downloaded.ok).toBe(false);
    expect(fetchArchive).not.toHaveBeenCalled();
  });

  it('reports a refused or unreachable download without echoing anything', async () => {
    const refused = await downloadReviewArchive(() => Promise.resolve(response({ status: 403 })), {
      url,
      token,
      expectedBytes: 1,
    });
    expect(refused.ok).toBe(false);
    if (refused.ok) return;
    expect(refused.error.reason).toBe('download');
    expect(refused.error.message).not.toContain(token);

    const unreachable = await downloadReviewArchive(
      () => Promise.reject(new Error('ECONNREFUSED')),
      { url, token, expectedBytes: 1 },
    );
    expect(unreachable.ok).toBe(false);
    if (unreachable.ok) return;
    expect(unreachable.error.message).not.toContain(token);
  });
});

describe('review workspace preparation', () => {
  function setup(bytes: Uint8Array) {
    const engine = createFakeWorkspaceEngine();
    const workspace = createReviewWorkspace({
      engine,
      reader: createFflateArchiveReader(),
      initImageSource: INIT_IMAGE_SOURCE,
      fetch: () =>
        Promise.resolve({
          status: 200,
          headers: { get: () => null },
          body: new ReadableStream<Uint8Array>({
            start(controller) {
              controller.enqueue(bytes);
              controller.close();
            },
          }),
          arrayBuffer: () => Promise.resolve(new ArrayBuffer(0)),
        }),
      newNonce: () => 'nonce',
    });
    return { engine, workspace };
  }

  const archiveFiles = {
    'components/api/pom.xml': '<project/>',
    'components/api/src/App.java': 'class App {}',
    'components/web/package.json': '{}',
  };

  it('extracts the package into a labelled named volume, with a bounded one-shot container', async () => {
    const bytes = zipOf(archiveFiles);
    const { engine, workspace } = setup(bytes);
    const prepared = await workspace.prepare({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
      archive: { url: 'https://backend.example/a.zip', sha256: sha256(bytes), bytes: bytes.length },
      token: 'review-token-value',
      image: IMAGE,
    });
    expect(prepared.ok).toBe(true);
    if (!prepared.ok) return;
    expect(prepared.value.volume).toBe(reviewWorkspaceVolume(ATTEMPT));
    expect(prepared.value.files).toBe(3);

    const volume = await engine.inspectVolume(prepared.value.volume);
    expect(volume.labels['tpi.session']).toBe(SESSION);
    expect(volume.labels['tpi.role']).toBe(REVIEW_WORKSPACE_ROLE);
    expect([...engine.files(prepared.value.volume).keys()].sort()).toEqual([
      '/workspace/components/api/pom.xml',
      '/workspace/components/api/src/App.java',
      '/workspace/components/web/package.json',
    ]);

    // The extraction container is gone: nothing is left running after the preparation.
    expect(engine.containerNames()).toEqual([]);
    // The token never reached a container or a command.
    const commands = engine.execLog.flat().join(' ');
    expect(commands).not.toContain('review-token-value');
    expect(JSON.stringify(engine.files(prepared.value.volume))).not.toContain('review-token-value');
  });

  it('refuses an archive that is not the one the server declared', async () => {
    const bytes = zipOf(archiveFiles);
    const { engine, workspace } = setup(bytes);
    const prepared = await workspace.prepare({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
      archive: {
        url: 'https://backend.example/a.zip',
        sha256: 'd'.repeat(64),
        bytes: bytes.length,
      },
      token: 'review-token-value',
      image: IMAGE,
    });
    expect(prepared.ok).toBe(false);
    if (prepared.ok) return;
    expect(prepared.error.reason).toBe('integrity');
    // Nothing was created for a package that failed verification.
    expect(engine.containerNames()).toEqual([]);
    await expect(engine.inspectVolume(reviewWorkspaceVolume(ATTEMPT))).rejects.toThrow();
  });

  it('removes the volume, every container and every network labelled with the review session', async () => {
    const bytes = zipOf(archiveFiles);
    const { engine, workspace } = setup(bytes);
    const prepared = await workspace.prepare({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
      archive: { url: 'https://backend.example/a.zip', sha256: sha256(bytes), bytes: bytes.length },
      token: 'review-token-value',
      image: IMAGE,
    });
    expect(prepared.ok).toBe(true);
    await engine.createNetwork({
      name: `tpi-egi-${SESSION}`,
      internal: true,
      labels: { 'tpi.session': SESSION, 'tpi.role': 'egress-network' },
    });
    await workspace.cleanup(SESSION);
    await expect(engine.inspectVolume(reviewWorkspaceVolume(ATTEMPT))).rejects.toThrow();
    expect(await engine.listVolumes({ labels: { 'tpi.session': SESSION } })).toEqual([]);
    expect(await engine.listNetworks({ labels: { 'tpi.session': SESSION } })).toEqual([]);
  });

  it('tags the extraction container with the review role', async () => {
    const bytes = zipOf(archiveFiles);
    const engine = createFakeWorkspaceEngine();
    const created: { labels: Record<string, string>; network?: string }[] = [];
    const workspace = createReviewWorkspace({
      engine: {
        ...engine,
        createContainer: (spec) => {
          created.push({
            labels: spec.labels,
            ...(spec.network === undefined ? {} : { network: spec.network }),
          });
          return engine.createContainer(spec);
        },
      },
      reader: createFflateArchiveReader(),
      initImageSource: INIT_IMAGE_SOURCE,
      fetch: () =>
        Promise.resolve({
          status: 200,
          headers: { get: () => null },
          arrayBuffer: () => Promise.resolve(bytes.buffer.slice(0) as ArrayBuffer),
        }),
      newNonce: () => 'nonce',
    });
    const prepared = await workspace.prepare({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
      archive: { url: 'https://backend.example/a.zip', sha256: sha256(bytes), bytes: bytes.length },
      token: 'review-token-value',
      image: IMAGE,
    });
    expect(prepared.ok).toBe(true);
    expect(created).toHaveLength(2);
    const init = created.find((item) => item.labels['tpi.role'] === REVIEW_WORKSPACE_INIT_ROLE);
    const extraction = created.find((item) => item.labels['tpi.role'] === REVIEW_EXTRACTION_ROLE);
    expect(init?.labels['tpi.session']).toBe(SESSION);
    expect(init?.network).toBe('none');
    expect(extraction?.labels['tpi.session']).toBe(SESSION);
    // The extraction container has no network at all.
    expect(extraction?.network).toBe('none');
  });

  it('cancels the download when the review is stopped before the package arrives', async () => {
    const bytes = zipOf(archiveFiles);
    const signal = createCancellationToken();
    const seen: (AbortSignal | undefined)[] = [];
    const engine = createFakeWorkspaceEngine();
    const workspace = createReviewWorkspace({
      engine,
      reader: createFflateArchiveReader(),
      initImageSource: INIT_IMAGE_SOURCE,
      fetch: (_url, init) => {
        seen.push(init.signal);
        return Promise.reject(new Error('aborted'));
      },
      newNonce: () => 'nonce',
    });
    signal.abort();
    const prepared = await workspace.prepare({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
      archive: { url: 'https://backend.example/a.zip', sha256: sha256(bytes), bytes: bytes.length },
      token: 'review-token-value',
      image: IMAGE,
      signal,
    });
    expect(prepared.ok).toBe(false);
    if (prepared.ok) return;
    expect(prepared.error.reason).toBe('download');
    // The download carries an abort signal that is already aborted.
    expect(seen[0]?.aborted).toBe(true);
    // Nothing was created for a cancelled download.
    expect(engine.containerNames()).toEqual([]);
    await expect(engine.inspectVolume(reviewWorkspaceVolume(ATTEMPT))).rejects.toThrow();
  });

  it('leaves no volume behind when the extraction fails', async () => {
    const bytes = zipOf(archiveFiles);
    const engine = createFakeWorkspaceEngine();
    const workspace = createReviewWorkspace({
      engine: {
        ...engine,
        attachProcess: () =>
          Promise.resolve({
            write: () => undefined,
            endInput: () => undefined,
            stop: () => undefined,
            done: Promise.resolve({ exitCode: 1 }),
          }),
      },
      reader: createFflateArchiveReader(),
      initImageSource: INIT_IMAGE_SOURCE,
      fetch: () =>
        Promise.resolve({
          status: 200,
          headers: { get: () => null },
          arrayBuffer: () => Promise.resolve(bytes.buffer.slice(0) as ArrayBuffer),
        }),
      newNonce: () => 'nonce',
    });
    const prepared = await workspace.prepare({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
      archive: { url: 'https://backend.example/a.zip', sha256: sha256(bytes), bytes: bytes.length },
      token: 'review-token-value',
      image: IMAGE,
    });
    expect(prepared.ok).toBe(false);
    if (prepared.ok) return;
    expect(prepared.error.reason).toBe('extract');
    expect(await engine.listVolumes({ labels: { 'tpi.session': SESSION } })).toEqual([]);
  });

  it('stops the extraction when the review is cancelled while it runs', async () => {
    const bytes = zipOf(archiveFiles);
    const engine = createFakeWorkspaceEngine();
    const signal = createCancellationToken();
    let stopped = false;
    const workspace = createReviewWorkspace({
      engine: {
        ...engine,
        attachProcess: (request) =>
          Promise.resolve({
            write: () => undefined,
            endInput: () => undefined,
            stop: () => {
              stopped = true;
            },
            done: new Promise((resolve) => {
              // The process ends only when the review is cancelled.
              signal.onAbort(() => {
                request.onStderr('cancelled');
                resolve({ exitCode: null });
              });
            }),
          }),
      },
      reader: createFflateArchiveReader(),
      initImageSource: INIT_IMAGE_SOURCE,
      fetch: () =>
        Promise.resolve({
          status: 200,
          headers: { get: () => null },
          arrayBuffer: () => Promise.resolve(bytes.buffer.slice(0) as ArrayBuffer),
        }),
      newNonce: () => 'nonce',
    });
    const preparing = workspace.prepare({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
      archive: { url: 'https://backend.example/a.zip', sha256: sha256(bytes), bytes: bytes.length },
      token: 'review-token-value',
      image: IMAGE,
      signal,
    });
    // Let the extraction start, then cancel it: the attached process is stopped.
    for (let index = 0; index < 12; index += 1) await Promise.resolve();
    signal.abort();
    const prepared = await preparing;
    expect(prepared.ok).toBe(false);
    if (prepared.ok) return;
    expect(prepared.error.reason).toBe('extract');
    expect(stopped).toBe(true);
  });

  it('keeps going when the engine refuses to remove what it created', async () => {
    const bytes = zipOf(archiveFiles);
    const engine = createFakeWorkspaceEngine();
    const workspace = createReviewWorkspace({
      engine: {
        ...engine,
        removeContainer: () => Promise.reject(new Error('busy')),
        removeVolume: () => Promise.reject(new Error('busy')),
      },
      reader: createFflateArchiveReader(),
      initImageSource: INIT_IMAGE_SOURCE,
      fetch: () =>
        Promise.resolve({
          status: 200,
          headers: { get: () => null },
          arrayBuffer: () => Promise.resolve(bytes.buffer.slice(0) as ArrayBuffer),
        }),
      newNonce: () => 'nonce',
    });
    // The extraction container cannot be removed: the preparation still succeeds, and cleanup tries
    // again by label without throwing.
    const prepared = await workspace.prepare({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
      archive: { url: 'https://backend.example/a.zip', sha256: sha256(bytes), bytes: bytes.length },
      token: 'review-token-value',
      image: IMAGE,
    });
    expect(prepared.ok).toBe(true);
    await expect(workspace.cleanup(SESSION)).resolves.toBeUndefined();
  });

  it('reports an engine failure that is not an Error', async () => {
    const bytes = zipOf(archiveFiles);
    const engine = createFakeWorkspaceEngine();
    const workspace = createReviewWorkspace({
      engine: {
        ...engine,
        // The engine rejects with something that is not an Error: the failure is still worded.
        // eslint-disable-next-line @typescript-eslint/prefer-promise-reject-errors
        createVolume: () => Promise.reject('engine down'),
      },
      reader: createFflateArchiveReader(),
      initImageSource: INIT_IMAGE_SOURCE,
      fetch: () =>
        Promise.resolve({
          status: 200,
          headers: { get: () => null },
          arrayBuffer: () => Promise.resolve(bytes.buffer.slice(0) as ArrayBuffer),
        }),
      newNonce: () => 'nonce',
    });
    const prepared = await workspace.prepare({
      sessionId: SESSION,
      attemptKey: ATTEMPT,
      archive: { url: 'https://backend.example/a.zip', sha256: sha256(bytes), bytes: bytes.length },
      token: 'review-token-value',
      image: IMAGE,
    });
    expect(prepared.ok).toBe(false);
    if (prepared.ok) return;
    expect(prepared.error.reason).toBe('engine');
    expect(prepared.error.message).toContain('unknown error');
  });
});
