import {
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
  publicEnvironmentSchema,
  type PublicEnvironment,
} from '@tpi/contracts';
import type { ToolchainFamily } from '../../shared/tutorial';

export type { ToolchainFamily } from '../../shared/tutorial';

/**
 * Which toolchain images the tutorial may download, as the backend declares them on the public
 * environment route. The backend is the only source: there is no baked replacement. When the route
 * cannot be read the catalog fails with a `ToolchainCatalogError`, and a family the backend does
 * not declare `ready` is `not-configured`, which the tutorial reports and never downloads.
 */

export const TOOLCHAIN_FAMILIES: readonly ToolchainFamily[] = ['java', 'node', 'csharp'];

export type ToolchainEntry =
  | { readonly family: ToolchainFamily; readonly status: 'ready'; readonly imageRef: string }
  | {
      readonly family: ToolchainFamily;
      readonly status: 'not-configured';
      /** A short property name the backend reported; never shown to the student. */
      readonly missingProperty?: string;
    };

export type ToolchainCatalog = Readonly<Record<ToolchainFamily, ToolchainEntry>>;

export interface ToolchainCatalogResult {
  /** Always the backend: a catalog that did not come from it does not exist. */
  readonly source: 'backend';
  readonly entries: ToolchainCatalog;
}

export type ToolchainCatalogFailure =
  'network' | 'timeout' | 'status' | 'too-large' | 'invalid-body';

/** The catalog could not be read; `code` says why, for the developer log. */
export class ToolchainCatalogError extends Error {
  constructor(
    readonly code: ToolchainCatalogFailure,
    message: string,
  ) {
    super(message);
    this.name = 'ToolchainCatalogError';
  }
}

function entryOf(
  family: ToolchainFamily,
  declared: PublicEnvironment['toolchains'][ToolchainFamily],
): ToolchainEntry {
  if (declared.status === 'ready') return { family, status: 'ready', imageRef: declared.image_ref };
  return declared.missing_property === undefined
    ? { family, status: 'not-configured' }
    : { family, status: 'not-configured', missingProperty: declared.missing_property };
}

/**
 * Reads the body of `GET /public/assessment/environment` against the strict contract. A body that
 * does not match it (unknown key, tag instead of digest, ...) throws: it is never half-trusted.
 */
export function parseToolchainCatalog(body: unknown): ToolchainCatalog {
  const parsed = publicEnvironmentSchema.safeParse(body);
  if (!parsed.success) {
    throw new ToolchainCatalogError(
      'invalid-body',
      'the public environment does not match the contract',
    );
  }
  const { toolchains } = parsed.data;
  return {
    java: entryOf('java', toolchains.java),
    node: entryOf('node', toolchains.node),
    csharp: entryOf('csharp', toolchains.csharp),
  };
}

export interface FetchToolchainCatalogDeps {
  /** API Gateway base URL without a trailing slash (typed config). */
  readonly gatewayUrl: string;
  readonly fetch?: typeof fetch;
  readonly timeoutMs?: number;
  readonly maxBodyBytes?: number;
}

export const TOOLCHAIN_CATALOG_PATH = '/api/practical-challenge/public/assessment/environment';
export const TOOLCHAIN_CATALOG_TIMEOUT_MS = 10_000;
/** The real answer is a few hundred bytes; anything near this is not the environment. */
export const TOOLCHAIN_CATALOG_MAX_BYTES = 64 * 1024;

const tooLarge = (): ToolchainCatalogError =>
  new ToolchainCatalogError('too-large', 'the public environment is too large');

/** Reads the body in chunks and stops as soon as it is over the limit, before any JSON parsing. */
async function readBoundedText(response: Response, maxBytes: number): Promise<string> {
  const declared = Number(response.headers.get('content-length'));
  if (Number.isFinite(declared) && declared > maxBytes) {
    await response.body?.cancel().catch(() => undefined);
    throw tooLarge();
  }
  const reader = response.body?.getReader();
  if (reader === undefined) return '';
  const chunks: Uint8Array[] = [];
  let total = 0;
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    total += value.byteLength;
    if (total > maxBytes) {
      await reader.cancel().catch(() => undefined);
      throw tooLarge();
    }
    chunks.push(value);
  }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return new TextDecoder().decode(bytes);
}

/**
 * Asks the backend which toolchains to download. The request is public: no token, no session header,
 * no redirect followed, 10 s at most, and the body is read with a 64 KiB ceiling. Any failure throws a
 * `ToolchainCatalogError`; nothing is substituted.
 */
export async function fetchToolchainCatalog(
  deps: FetchToolchainCatalogDeps,
): Promise<ToolchainCatalogResult> {
  const doFetch = deps.fetch ?? fetch;
  const timeoutMs = deps.timeoutMs ?? TOOLCHAIN_CATALOG_TIMEOUT_MS;
  const maxBytes = deps.maxBodyBytes ?? TOOLCHAIN_CATALOG_MAX_BYTES;

  const controller = new AbortController();
  let timer: ReturnType<typeof setTimeout> | undefined;
  // The race keeps the timeout real even when a fetch implementation ignores its abort signal.
  const timeout = new Promise<never>((_resolve, reject) => {
    timer = setTimeout(() => {
      controller.abort();
      reject(new ToolchainCatalogError('timeout', 'the toolchain catalog request timed out'));
    }, timeoutMs);
  });
  const request = async (): Promise<ToolchainCatalogResult> => {
    const response = await doFetch(`${deps.gatewayUrl}${TOOLCHAIN_CATALOG_PATH}`, {
      method: 'GET',
      headers: {
        Accept: 'application/json',
        [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
      },
      // A redirect could send the request somewhere else; the public route never redirects.
      redirect: 'error',
      signal: controller.signal,
    });
    if (response.status !== 200) {
      await response.body?.cancel().catch(() => undefined);
      throw new ToolchainCatalogError('status', 'the public environment did not answer 200');
    }
    const text = await readBoundedText(response, maxBytes);
    let body: unknown;
    try {
      body = JSON.parse(text);
    } catch {
      throw new ToolchainCatalogError('invalid-body', 'the public environment is not JSON');
    }
    return { source: 'backend', entries: parseToolchainCatalog(body) };
  };
  try {
    return await Promise.race([request(), timeout]);
  } catch (error) {
    controller.abort();
    if (error instanceof ToolchainCatalogError) throw error;
    throw new ToolchainCatalogError('network', 'the public environment could not be reached');
  } finally {
    clearTimeout(timer);
  }
}
