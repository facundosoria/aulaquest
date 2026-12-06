import { describe, expect, it } from 'vitest';
import {
  fetchToolchainCatalog,
  parseToolchainCatalog,
  ToolchainCatalogError,
  TOOLCHAIN_CATALOG_MAX_BYTES,
  TOOLCHAIN_CATALOG_PATH,
} from './toolchain-catalog';

const D1 = 'a'.repeat(64);
const D2 = 'b'.repeat(64);
const JAVA_REF = `ghcr.io/org/tpi-java@sha256:${D1}`;
const NODE_REF = `ghcr.io/org/tpi-node@sha256:${D2}`;

const environment = (toolchains: Record<string, unknown>): Record<string, unknown> => ({
  image_ref: `ghcr.io/org/tpi-desktop@sha256:${D1}`,
  requirements: {
    minimum: { ram_gb: 8, disk_gb: 20, cpu_cores: 4 },
    recommended: { ram_gb: 16, disk_gb: 40, cpu_cores: 8 },
    docker_version: '24.0',
    windows_build: 19045,
  },
  install_commands: null,
  open_commands: null,
  toolchains,
});

const fullBody = environment({
  java: { status: 'ready', image_ref: JAVA_REF },
  node: { status: 'ready', image_ref: NODE_REF },
  csharp: { status: 'not-configured', missing_property: 'csharp.image' },
});

const jsonResponse = (status: number, body: unknown): Response =>
  new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });

const rejection = async (promise: Promise<unknown>): Promise<ToolchainCatalogError> => {
  try {
    await promise;
  } catch (error) {
    expect(error).toBeInstanceOf(ToolchainCatalogError);
    return error as ToolchainCatalogError;
  }
  throw new Error('the catalog was expected to fail');
};

const fetchWith = (
  respond: (url: string, init: RequestInit | undefined) => Promise<Response>,
  extra: { timeoutMs?: number } = {},
): Promise<unknown> =>
  fetchToolchainCatalog({
    gatewayUrl: 'https://gw.invalid',
    fetch: (url, init) => respond(typeof url === 'string' ? url : (url as Request).url, init),
    ...extra,
  });

describe('parseToolchainCatalog', () => {
  it('reads a complete ready response', () => {
    expect(parseToolchainCatalog(fullBody)).toEqual({
      java: { family: 'java', status: 'ready', imageRef: JAVA_REF },
      node: { family: 'node', status: 'ready', imageRef: NODE_REF },
      csharp: { family: 'csharp', status: 'not-configured', missingProperty: 'csharp.image' },
    });
  });

  it('keeps a family not-configured without a missing property when none is reported', () => {
    const entries = parseToolchainCatalog(
      environment({
        java: { status: 'not-configured' },
        node: { status: 'not-configured' },
        csharp: { status: 'not-configured' },
      }),
    );
    expect(entries.java).toEqual({ family: 'java', status: 'not-configured' });
  });

  const withJava = (java: unknown): Record<string, unknown> =>
    environment({
      java,
      node: { status: 'not-configured' },
      csharp: { status: 'not-configured' },
    });

  it.each([
    ['a tag without a digest', 'maven:3.9-eclipse-temurin-21'],
    ['a bare sha256', `sha256:${D1}`],
    ['a repository with a leading dash', `-x@sha256:${D1}`],
    ['a digest that is too short', `maven@sha256:${'a'.repeat(63)}`],
  ])('rejects an image that is %s', (_name, imageRef) => {
    expect(() => parseToolchainCatalog(withJava({ status: 'ready', image_ref: imageRef }))).toThrow(
      ToolchainCatalogError,
    );
  });

  it('rejects an unknown key instead of ignoring it', () => {
    expect(() => parseToolchainCatalog({ ...fullBody, extra: 1 })).toThrow(ToolchainCatalogError);
  });

  it('rejects a body that is not an object', () => {
    expect(() => parseToolchainCatalog(null)).toThrow(ToolchainCatalogError);
    expect(() => parseToolchainCatalog([])).toThrow(ToolchainCatalogError);
  });
});

describe('fetchToolchainCatalog', () => {
  it('returns the backend catalog when the request succeeds', async () => {
    const result = await fetchToolchainCatalog({
      gatewayUrl: 'https://gw.invalid',
      fetch: () => Promise.resolve(jsonResponse(200, fullBody)),
    });
    expect(result.source).toBe('backend');
    expect(result.entries.java).toEqual({ family: 'java', status: 'ready', imageRef: JAVA_REF });
    expect(result.entries.csharp.status).toBe('not-configured');
  });

  it('keeps Java not-configured when the backend says so: nothing replaces it', async () => {
    const result = await fetchToolchainCatalog({
      gatewayUrl: 'https://gw.invalid',
      fetch: () =>
        Promise.resolve(
          jsonResponse(
            200,
            environment({
              java: { status: 'not-configured', missing_property: 'java.image' },
              node: { status: 'ready', image_ref: NODE_REF },
              csharp: { status: 'not-configured' },
            }),
          ),
        ),
    });
    expect(result.entries.java).toEqual({
      family: 'java',
      status: 'not-configured',
      missingProperty: 'java.image',
    });
    expect(result.entries.node.status).toBe('ready');
  });

  it('calls the public environment route with no credentials and no redirects', async () => {
    const calls: { url: string; init: RequestInit | undefined }[] = [];
    await fetchWith((url, init) => {
      calls.push({ url, init });
      return Promise.resolve(jsonResponse(200, fullBody));
    });
    expect(calls).toHaveLength(1);
    expect(calls[0]?.url).toBe(`https://gw.invalid${TOOLCHAIN_CATALOG_PATH}`);
    const headers = new Headers(calls[0]?.init?.headers);
    expect(headers.has('Authorization')).toBe(false);
    expect(headers.has('Cookie')).toBe(false);
    expect(calls[0]?.init?.redirect).toBe('error');
    expect(calls[0]?.init?.method).toBe('GET');
  });

  it('fails with a timeout, and aborts the request, when the answer never comes', async () => {
    let signal: AbortSignal | null | undefined;
    const error = await rejection(
      fetchWith(
        (_url, init) => {
          signal = init?.signal;
          // Ignores the abort signal on purpose: the timeout must hold anyway.
          return new Promise<Response>(() => undefined);
        },
        { timeoutMs: 10 },
      ),
    );
    expect(error.code).toBe('timeout');
    expect(signal?.aborted).toBe(true);
  });

  it('fails on a 5xx instead of substituting a catalog', async () => {
    const error = await rejection(fetchWith(() => Promise.resolve(jsonResponse(503, fullBody))));
    expect(error.code).toBe('status');
  });

  it('fails on a non-200 success status', async () => {
    const error = await rejection(
      fetchWith(() => Promise.resolve(new Response(null, { status: 204 }))),
    );
    expect(error.code).toBe('status');
  });

  it('fails when the network is down', async () => {
    const error = await rejection(fetchWith(() => Promise.reject(new TypeError('fetch failed'))));
    expect(error.code).toBe('network');
  });

  it('fails on a redirect: it asks fetch not to follow it and rejects a 3xx answer', async () => {
    let redirect: RequestRedirect | undefined;
    const error = await rejection(
      fetchWith((_url, init) => {
        redirect = init?.redirect;
        return Promise.resolve(
          new Response(null, {
            status: 302,
            headers: { Location: 'https://elsewhere.invalid/catalog' },
          }),
        );
      }),
    );
    expect(redirect).toBe('error');
    expect(error.code).toBe('status');
  });

  it('fails when fetch itself refuses the redirect', async () => {
    const error = await rejection(
      fetchWith(() => Promise.reject(new TypeError('redirect mode is set to error'))),
    );
    expect(error.code).toBe('network');
  });

  it('fails when the body is not JSON', async () => {
    const error = await rejection(
      fetchWith(() => Promise.resolve(new Response('<html>proxy error</html>', { status: 200 }))),
    );
    expect(error.code).toBe('invalid-body');
  });

  it('fails when the body has a key the contract does not declare', async () => {
    const error = await rejection(
      fetchWith(() => Promise.resolve(jsonResponse(200, { ...fullBody, secret: 'x' }))),
    );
    expect(error.code).toBe('invalid-body');
  });

  it('fails on a body over 64 KiB while reading it, before parsing', async () => {
    let pulled = 0;
    const chunk = new Uint8Array(16 * 1024).fill(0x20);
    const body = new ReadableStream<Uint8Array>({
      pull(controller) {
        pulled += 1;
        controller.enqueue(chunk);
        // Never closes: only the limit can end this body.
      },
    });
    const error = await rejection(
      fetchWith(() => Promise.resolve(new Response(body, { status: 200 }))),
    );
    expect(error.code).toBe('too-large');
    expect(TOOLCHAIN_CATALOG_MAX_BYTES).toBe(64 * 1024);
    // 64 KiB is four chunks; the fifth crosses the limit and the reader stops there.
    expect(pulled).toBeLessThanOrEqual(6);
  });

  it('fails at once when content-length already announces more than 64 KiB', async () => {
    const error = await rejection(
      fetchWith(() =>
        Promise.resolve(
          new Response('{}', {
            status: 200,
            headers: { 'Content-Length': String(TOOLCHAIN_CATALOG_MAX_BYTES + 1) },
          }),
        ),
      ),
    );
    expect(error.code).toBe('too-large');
  });
});
