import { createHash } from 'node:crypto';
import { err, isSafeRelativePath, ok, REVIEW_LIMITS, type Result } from '@tpi/contracts';
import {
  ROLE_LABEL_KEY,
  STUDENT_USER,
  attemptLabels,
  type ArchiveEntry,
  type ArchiveReaderPort,
  type CancellationToken,
  type ContainerEnginePort,
  type ImageSourcePort,
} from '@tpi/core';
import { buildTar, type TarEntry } from './adapters/fixture-tar';

/**
 * The workspace of a reviewer session: the package archive is downloaded with the review token,
 * verified against the SHA-256 and the size the backend declared, validated entry by entry, and
 * written into a NAMED volume by a bounded one-shot container.
 *
 * A fresh named volume is root-owned. Before extracting, one short init container from the app's
 * IDE image mounts it at `/workspace`: Docker copies that image's `1000:1000` workspace ownership
 * into the volume, so the extraction and the composition run as the unprivileged workspace user.
 *
 * What it never does: mount a host path, mount the Docker socket, or hand the review token to a
 * container. The token stays in this process; the container only receives the decoded bytes on its
 * stdin (`base64 -d | tar -x`), the same mechanism the fixture provisioner uses.
 */

/** Role of the review workspace volume: not `workspace`, so session cleanup removes it (DSK-012). */
export const REVIEW_WORKSPACE_ROLE = 'review-workspace';

/** Role of the one-shot container that extracts the archive. */
export const REVIEW_EXTRACTION_ROLE = 'review-extraction';

/**
 * The extraction script, as an argument vector plus this one `sh -c` script. Arguments are
 * positional, never interpolated, and there is no shell expansion of any package value.
 */
export const REVIEW_EXTRACT_SCRIPT = 'base64 -d | tar -x --no-same-owner -C "$1"';

/** Role of the short init container that gives the fresh volume its unprivileged ownership. */
export const REVIEW_WORKSPACE_INIT_ROLE = 'review-workspace-init';

/** How many base64 characters travel per write: a multiple of 4, so every chunk decodes on its own. */
const BASE64_CHUNK = 57_344;

/** Upper bound of the extraction container: it untars and exits. */
const EXTRACTION_LIMITS = { cpus: 1, memoryMb: 512, pids: 64 } as const;
const EXTRACTION_TMPFS_MB = 64;
/** `docker exec` of a stuck tar is bounded by the caller's cancellation, not by an arbitrary sleep. */
const EXTRACTION_KEEPALIVE_SEC = 300;

export type ReviewWorkspaceFailureReason =
  | 'download'
  | 'archive-too-large'
  | 'integrity'
  | 'not-a-zip'
  | 'unsupported-archive'
  | 'encrypted'
  | 'symlink'
  | 'unsafe-path'
  | 'duplicate-path'
  | 'empty-archive'
  | 'extract'
  | 'engine';

export interface ReviewWorkspaceFailure {
  readonly reason: ReviewWorkspaceFailureReason;
  /** English, for the log and the screen; never a token, a URL query or an archive path. */
  readonly message: string;
}

export interface ReviewWorkspaceFile {
  readonly path: string;
  readonly data: Uint8Array;
}

export interface ReviewWorkspaceHandle {
  readonly sessionId: string;
  readonly attemptKey: string;
  /** `tpi-ws-<attemptKey>`, the volume the Runner's toolchains mount. */
  readonly volume: string;
  readonly files: number;
  readonly bytes: number;
  /** The verified archive entries, kept for the read-only code window. */
  readonly entries: readonly ReviewWorkspaceFile[];
}

export interface ReviewWorkspacePrepareRequest {
  readonly sessionId: string;
  readonly attemptKey: string;
  readonly archive: { readonly url: string; readonly sha256: string; readonly bytes: number };
  /** The review token. In memory only: never logged, never placed in a container. */
  readonly token: string;
  /** Pinned image of a component of the package stack: has `tar` and `base64`. */
  readonly image: string;
  readonly signal?: CancellationToken;
}

export interface ReviewWorkspace {
  prepare(
    request: ReviewWorkspacePrepareRequest,
  ): Promise<Result<ReviewWorkspaceHandle, ReviewWorkspaceFailure>>;
  /** Removes every container, network and volume labelled with `sessionId`, whatever state it is in. */
  cleanup(sessionId: string): Promise<void>;
}

/** The part of `Response` the download uses; kept small so tests need no HTTP stack. */
export interface ReviewHttpResponse {
  readonly status: number;
  readonly headers: { get(name: string): string | null };
  readonly body?: ReadableStream<Uint8Array> | null;
  arrayBuffer(): Promise<ArrayBuffer>;
}

export type ReviewHttpFetch = (
  url: string,
  init: {
    readonly headers: Readonly<Record<string, string>>;
    readonly redirect: 'error';
    readonly signal?: AbortSignal;
  },
) => Promise<ReviewHttpResponse>;

export interface ReviewWorkspaceDeps {
  readonly engine: ContainerEnginePort;
  readonly reader: ArchiveReaderPort;
  /** The app's IDE image: its `/workspace` is owned by `1000:1000` and initializes the volume. */
  readonly initImageSource: ImageSourcePort;
  /** `fetch` with `redirect: 'error'`; the token travels only in the Authorization header. */
  readonly fetch: ReviewHttpFetch;
  readonly newNonce: () => string;
}

const messageOf = (error: unknown): string =>
  error instanceof Error ? error.message : 'unknown error';

export function reviewWorkspaceVolume(attemptKey: string): string {
  return `tpi-ws-${attemptKey}`;
}

/**
 * Downloads the package with the review token. The token goes in the `Authorization` header, the
 * download never follows a redirect (it would hand the token to another origin) and the body is cut
 * as soon as it passes the declared size or `REVIEW_LIMITS.maxArchiveBytes`.
 */
export async function downloadReviewArchive(
  fetchArchive: ReviewHttpFetch,
  request: {
    readonly url: string;
    readonly token: string;
    readonly expectedBytes: number;
    readonly maxBytes?: number;
  },
  signal?: CancellationToken,
): Promise<Result<Uint8Array, ReviewWorkspaceFailure>> {
  const maxBytes = Math.min(
    request.maxBytes ?? REVIEW_LIMITS.maxArchiveBytes,
    REVIEW_LIMITS.maxArchiveBytes,
  );
  if (request.expectedBytes > maxBytes) {
    return err({
      reason: 'archive-too-large',
      message: `The submission archive declares ${String(request.expectedBytes)} bytes; this app accepts ${String(maxBytes)}.`,
    });
  }
  let response: ReviewHttpResponse;
  try {
    response = await fetchArchive(request.url, {
      headers: {
        Accept: 'application/zip, application/octet-stream',
        Authorization: `Bearer ${request.token}`,
      },
      redirect: 'error',
      ...(signal === undefined ? {} : { signal: toAbortSignal(signal) }),
    });
  } catch {
    return err({ reason: 'download', message: 'The submission archive could not be downloaded.' });
  }
  if (response.status < 200 || response.status >= 300) {
    return err({
      reason: 'download',
      message: `The submission archive could not be downloaded (HTTP ${String(response.status)}).`,
    });
  }
  const declared = Number(response.headers.get('content-length') ?? Number.NaN);
  if (Number.isFinite(declared) && declared > maxBytes) {
    return err({
      reason: 'archive-too-large',
      message: `The submission archive is larger than the ${String(maxBytes)} bytes this app accepts.`,
    });
  }
  const read = await readCapped(response, maxBytes);
  if (!read.ok) return read;
  return ok(read.value);
}

async function readCapped(
  response: ReviewHttpResponse,
  maxBytes: number,
): Promise<Result<Uint8Array, ReviewWorkspaceFailure>> {
  const tooLarge = (): Result<never, ReviewWorkspaceFailure> =>
    err({
      reason: 'archive-too-large',
      message: `The submission archive is larger than the ${String(maxBytes)} bytes this app accepts.`,
    });
  const body = response.body;
  if (body === undefined || body === null) {
    const whole = new Uint8Array(await response.arrayBuffer());
    return whole.byteLength > maxBytes ? tooLarge() : ok(whole);
  }
  const reader = body.getReader();
  const parts: Uint8Array[] = [];
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > maxBytes) {
      await reader.cancel().catch(() => undefined);
      return tooLarge();
    }
    parts.push(value);
  }
  const out = new Uint8Array(total);
  let offset = 0;
  for (const part of parts) {
    out.set(part, offset);
    offset += part.byteLength;
  }
  return ok(out);
}

/** The archive must be exactly the bytes the backend declared, before anything is extracted. */
export function verifyReviewArchive(
  bytes: Uint8Array,
  expected: { readonly sha256: string; readonly bytes: number },
): Result<void, ReviewWorkspaceFailure> {
  if (bytes.byteLength !== expected.bytes) {
    return err({
      reason: 'integrity',
      message: `The submission archive is ${String(bytes.byteLength)} bytes; the server declared ${String(expected.bytes)}.`,
    });
  }
  const digest = createHash('sha256').update(bytes).digest('hex');
  if (digest !== expected.sha256) {
    return err({
      reason: 'integrity',
      message: 'The submission archive does not match the SHA-256 the server declared.',
    });
  }
  return ok(undefined);
}

/**
 * The mode of an extracted file. The archive's own external attributes are not trusted (the reader
 * does not even expose them): a submission must be runnable exactly where a build calls it, so the
 * files a project executes by convention are `0755` and everything else is `0644`.
 */
export const EXECUTABLE_FILE_MODE = 0o755;
export const REGULAR_FILE_MODE = 0o644;

/** `mvnw`, `gradlew`, anything ending in `.sh`, and any file inside a `bin/` folder. */
export function isExecutableByConvention(path: string): boolean {
  const segments = path.split('/');
  const name = segments[segments.length - 1] ?? '';
  if (name === 'mvnw' || name === 'gradlew' || name.endsWith('.sh')) return true;
  return segments.slice(0, -1).includes('bin');
}

/**
 * Validates the archive before extracting it: no symbolic link, no encrypted entry, no path outside
 * the workspace (`..`, an absolute path, a drive letter, a device name), no duplicate, and nothing
 * beyond the limits. Directories are implied by their files, which is what `tar -x` needs.
 */
export function readReviewArchive(
  reader: ArchiveReaderPort,
  bytes: Uint8Array,
  limits: {
    readonly maxFiles?: number;
    readonly maxUncompressedBytes?: number;
    readonly maxFileBytes?: number;
    readonly maxPathLength?: number;
  } = {},
): Result<readonly TarEntry[], ReviewWorkspaceFailure> {
  const maxFiles = limits.maxFiles ?? REVIEW_LIMITS.maxFiles;
  const maxTotal = limits.maxUncompressedBytes ?? REVIEW_LIMITS.maxUncompressedBytes;
  const maxFile = limits.maxFileBytes ?? REVIEW_LIMITS.maxFileBytes;
  const maxPath = limits.maxPathLength ?? REVIEW_LIMITS.maxPathLength;

  const listed = reader.list(bytes);
  if (!listed.ok) {
    return err({
      reason: listed.error === 'unsupported' ? 'unsupported-archive' : 'not-a-zip',
      message:
        listed.error === 'unsupported'
          ? 'The submission archive uses a zip format this app does not support.'
          : 'The submission archive is not a valid zip file.',
    });
  }
  const files: ArchiveEntry[] = [];
  let declared = 0;
  const seen = new Set<string>();
  for (const entry of listed.value) {
    if (entry.isDirectory) continue;
    if (entry.encrypted || entry.isSymlink || entry.path.includes('\0')) {
      return err({
        reason: entry.encrypted ? 'encrypted' : 'symlink',
        message: entry.encrypted
          ? 'The submission archive has encrypted files, which are not supported.'
          : 'The submission archive has symbolic links, so it was refused.',
      });
    }
    if (!isSafeRelativePath(entry.path, maxPath)) {
      return err({
        reason: 'unsafe-path',
        message: 'The submission archive has a path outside the workspace, so it was refused.',
      });
    }
    if (seen.has(entry.path)) {
      return err({
        reason: 'duplicate-path',
        message: 'The submission archive has the same path twice, so it was refused.',
      });
    }
    seen.add(entry.path);
    if (entry.size > maxFile) {
      return err({
        reason: 'archive-too-large',
        message: `A file of the submission is larger than the ${String(maxFile)} bytes this app accepts.`,
      });
    }
    declared += entry.size;
    if (declared > maxTotal || files.length + 1 > maxFiles) {
      return err({
        reason: 'archive-too-large',
        message: `The submission expands to more than the ${String(maxTotal)} bytes or ${String(maxFiles)} files this app accepts.`,
      });
    }
    files.push(entry);
  }
  if (files.length === 0) {
    return err({ reason: 'empty-archive', message: 'The submission archive has no file.' });
  }

  const entries: TarEntry[] = [];
  for (const entry of files) {
    const data = reader.read(bytes, entry.path);
    if (data === undefined || data.byteLength !== entry.size) {
      return err({
        reason: 'extract',
        message: 'A file of the submission archive could not be read.',
      });
    }
    entries.push({
      path: entry.path,
      data,
      mode: isExecutableByConvention(entry.path) ? EXECUTABLE_FILE_MODE : REGULAR_FILE_MODE,
    });
  }
  return ok(entries);
}

function toAbortSignal(token: CancellationToken): AbortSignal {
  const controller = new AbortController();
  const abort = (): void => {
    controller.abort();
  };
  if (token.aborted) abort();
  token.onAbort(abort);
  return controller.signal;
}

export function createReviewWorkspace(deps: ReviewWorkspaceDeps): ReviewWorkspace {
  const { engine } = deps;

  async function removeQuietly(containerId: string): Promise<void> {
    await engine.removeContainer(containerId, { force: true }).catch(() => undefined);
  }

  /** Writes the ustar stream into the one-shot container's `tar -x`, in base64 chunks. */
  async function extractInto(
    containerId: string,
    sessionId: string,
    archive: Uint8Array,
    signal?: CancellationToken,
  ): Promise<Result<void, ReviewWorkspaceFailure>> {
    const base64 = Buffer.from(archive).toString('base64');
    const chunks: string[] = [];
    for (let index = 0; index < base64.length; index += BASE64_CHUNK) {
      chunks.push(`${base64.slice(index, index + BASE64_CHUNK)}\n`);
    }
    const stderr: string[] = [];
    try {
      const process = await engine.attachProcess({
        containerId,
        sessionId,
        user: STUDENT_USER,
        command: ['/bin/sh', '-c', REVIEW_EXTRACT_SCRIPT, 'sh', '/workspace'],
        onStdout: () => undefined,
        onStderr: (text) => stderr.push(text),
      });
      if (signal?.aborted === true) process.stop();
      signal?.onAbort(() => {
        process.stop();
      });
      for (const chunk of chunks) process.write(chunk);
      process.endInput();
      const { exitCode } = await process.done;
      if (exitCode !== 0) {
        return err({
          reason: 'extract',
          message: `The submission could not be extracted (exit ${exitCode === null ? 'unknown' : String(exitCode)}).`,
        });
      }
      return ok(undefined);
    } catch (error) {
      return err({
        reason: signal?.aborted === true ? 'extract' : 'engine',
        message: `The submission could not be extracted: ${messageOf(error)}`,
      });
    }
  }

  async function prepare(
    request: ReviewWorkspacePrepareRequest,
  ): Promise<Result<ReviewWorkspaceHandle, ReviewWorkspaceFailure>> {
    const { sessionId, attemptKey } = request;
    const volume = reviewWorkspaceVolume(attemptKey);
    const labels = attemptLabels(sessionId, attemptKey, {
      [ROLE_LABEL_KEY]: REVIEW_WORKSPACE_ROLE,
    });
    const nonce = deps.newNonce();
    let containerId: string | undefined;
    let initContainerId: string | undefined;
    let volumeCreated = false;
    let succeeded = false;

    try {
      const downloaded = await downloadReviewArchive(
        deps.fetch,
        {
          url: request.archive.url,
          token: request.token,
          expectedBytes: request.archive.bytes,
        },
        request.signal,
      );
      if (!downloaded.ok) return downloaded;
      const verified = verifyReviewArchive(downloaded.value, request.archive);
      if (!verified.ok) return verified;
      const entries = readReviewArchive(deps.reader, downloaded.value);
      if (!entries.ok) return entries;
      if (request.signal?.aborted === true) {
        return err({ reason: 'download', message: 'The review was cancelled.' });
      }

      await engine.createVolume({ name: volume, labels });
      volumeCreated = true;
      // A fresh volume is root-owned. Mount it once from the IDE image, whose /workspace is
      // 1000:1000: Docker copies that ownership into the volume and the unprivileged extraction
      // can create its first file. The container writes nothing and exits at once.
      const initImage = await deps.initImageSource.resolve();
      initContainerId = await engine.createContainer({
        name: `tpi-review-init-${nonce}`,
        image: initImage.reference,
        user: STUDENT_USER,
        entrypoint: '/bin/true',
        network: 'none',
        mounts: [{ volume, target: '/workspace' }],
        limits: { cpus: 1, memoryMb: 256, pids: 64 },
        labels: attemptLabels(sessionId, attemptKey, {
          [ROLE_LABEL_KEY]: REVIEW_WORKSPACE_INIT_ROLE,
        }),
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
      });
      await engine.startContainer(initContainerId);
      if ((await engine.waitContainer(initContainerId)) !== 0) {
        return err({
          reason: 'engine',
          message:
            'The review workspace could not be prepared: the workspace image could not initialize the volume.',
        });
      }
      await removeQuietly(initContainerId);
      initContainerId = undefined;

      containerId = await engine.createContainer({
        name: `tpi-review-extract-${nonce}`,
        image: request.image,
        user: STUDENT_USER,
        // Kept alive for `docker exec`; bounded, so a crashed app leaves no daemon behind for long.
        entrypoint: '/bin/sleep',
        command: [String(EXTRACTION_KEEPALIVE_SEC)],
        network: 'none',
        mounts: [{ volume, target: '/workspace', noCopy: true }],
        tmpfs: [{ target: '/tmp', sizeMb: EXTRACTION_TMPFS_MB, mode: '1777' }],
        limits: EXTRACTION_LIMITS,
        labels: attemptLabels(sessionId, attemptKey, {
          [ROLE_LABEL_KEY]: REVIEW_EXTRACTION_ROLE,
        }),
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
      });
      await engine.startContainer(containerId);
      const written = await extractInto(
        containerId,
        sessionId,
        buildTar(entries.value),
        request.signal,
      );
      if (!written.ok) return written;
      succeeded = true;
      return ok({
        sessionId,
        attemptKey,
        volume,
        files: entries.value.length,
        bytes: downloaded.value.byteLength,
        entries: entries.value.map((entry) => ({ path: entry.path, data: entry.data })),
      });
    } catch (error) {
      return err({
        reason: 'engine',
        message: `The review workspace could not be prepared: ${messageOf(error)}`,
      });
    } finally {
      if (initContainerId !== undefined) await removeQuietly(initContainerId);
      if (containerId !== undefined) await removeQuietly(containerId);
      // A failed preparation leaves no volume behind, whether or not its caller cleans up.
      if (volumeCreated && !succeeded) {
        await engine.removeVolume(volume).catch(() => undefined);
      }
    }
  }

  return {
    prepare,

    async cleanup(sessionId: string) {
      const filter = { labels: { 'tpi.session': sessionId } };
      // Containers first: a running container keeps its volume busy.
      await Promise.all(
        (await engine.listContainers(filter).catch(() => [])).map((container) =>
          removeQuietly(container.id),
        ),
      );
      // After the containers: the egress network and the preview gateway's own networks carry the
      // session label, and a network still attached to a container cannot be removed.
      await Promise.all(
        (await engine.listNetworks(filter).catch(() => [])).map((network) =>
          engine.removeNetwork(network.id).catch(() => undefined),
        ),
      );
      await Promise.all(
        (await engine.listVolumes(filter).catch(() => [])).map((volume) =>
          engine.removeVolume(volume.name).catch(() => undefined),
        ),
      );
    },
  };
}
