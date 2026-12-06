import { spawn } from 'node:child_process';
import { mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import net from 'node:net';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { createProxyLogParser, proxyPolicyFile } from '@tpi/core';

/**
 * The egress proxy is a standalone Node script inside the image: these tests exercise the pure
 * policy helpers it shares with the app and start the real `proxy.mjs` against local sockets, so
 * the decisions that matter are covered by `npm run verify` (no Docker, no internet).
 */
const IMAGES = fileURLToPath(new URL('../../../../../images/egress-proxy/', import.meta.url));
const PROXY = join(IMAGES, 'proxy.mjs');
const FIXTURES = join(IMAGES, 'fixtures');

const policyModule = (await import(
  /* @vite-ignore */ pathToFileURL(join(IMAGES, 'policy.mjs')).href
)) as {
  parsePolicy: (raw: unknown) => {
    destinations: Map<string, { ports: Set<number>; allowPrivate: boolean }>;
    listenPort: number;
    maxConnectionsPerSource: number;
    idleTimeoutMs: number;
  };
  decideDestination: (
    policy: ReturnType<typeof policyModule.parsePolicy>,
    host: string,
    port: number,
  ) => { allowed: true; allowPrivate: boolean } | { allowed: false; reason: string };
  parseAuthority: (authority: string) => { host: string; port: number } | undefined;
  forbiddenAddress: (address: string, allowPrivate?: boolean) => boolean;
  normalizeHost: (host: string) => string;
  createDenialAggregator: () => {
    record(key: string, record: Record<string, unknown>): boolean;
    drain(): Record<string, unknown>[];
  };
  createSourceLimiter: (max: number) => {
    acquire(source: string): (() => void) | undefined;
    held(source: string): number;
  };
  DEFAULT_MAX_CONNECTIONS_PER_SOURCE: number;
  DEFAULT_IDLE_TIMEOUT_MS: number;
};

const {
  parsePolicy,
  decideDestination,
  parseAuthority,
  forbiddenAddress,
  normalizeHost,
  createDenialAggregator,
  createSourceLimiter,
  DEFAULT_MAX_CONNECTIONS_PER_SOURCE,
  DEFAULT_IDLE_TIMEOUT_MS,
} = policyModule;

describe('proxy policy helpers (images/egress-proxy/policy.mjs)', () => {
  it('parses CONNECT authorities, normalizing case and a trailing dot', () => {
    expect(parseAuthority('Example.COM.:443')).toEqual({ host: 'example.com', port: 443 });
    expect(parseAuthority('[::1]:443')).toEqual({ host: '::1', port: 443 });
  });

  it('rejects malformed or out-of-range authorities', () => {
    for (const authority of ['example.com', 'example.com:0', 'example.com:70000', 'a:b:443', '']) {
      expect(parseAuthority(authority), authority).toBeUndefined();
    }
  });

  it('refuses loopback, RFC1918, CGNAT, link-local, unspecified and multicast addresses', () => {
    for (const address of [
      '0.0.0.0',
      '10.1.2.3',
      '100.64.0.1',
      '192.0.2.10',
      '127.0.0.1',
      '169.254.1.1',
      '172.16.0.1',
      '172.31.255.254',
      '192.168.1.1',
      '224.0.0.1',
      '255.255.255.255',
    ]) {
      expect(forbiddenAddress(address), address).toBe(true);
    }
    for (const address of ['8.8.8.8', '1.1.1.1', '100.63.255.255', '100.128.0.1', '172.32.0.1']) {
      expect(forbiddenAddress(address), address).toBe(false);
    }
  });

  it('refuses the special-purpose and documentation ranges, edges included', () => {
    const refused = [
      // IETF protocol assignments 192.0.0.0/24
      '192.0.0.0',
      '192.0.0.8',
      '192.0.0.255',
      // Documentation: TEST-NET-1/2/3
      '192.0.2.0',
      '192.0.2.255',
      '198.51.100.0',
      '198.51.100.255',
      '203.0.113.0',
      '203.0.113.255',
      // Benchmarking 198.18.0.0/15
      '198.18.0.0',
      '198.19.255.255',
    ];
    for (const address of refused) {
      expect(forbiddenAddress(address), address).toBe(true);
      // Reserved, not private: the development exception never lifts them.
      expect(forbiddenAddress(address, true), address).toBe(true);
    }
    // Just outside each range stays reachable (they are ordinary public addresses).
    for (const address of [
      '192.0.1.1',
      '192.0.3.1',
      '198.17.255.255',
      '198.20.0.0',
      '198.51.99.255',
      '198.51.101.0',
      '203.0.112.255',
      '203.0.114.0',
    ]) {
      expect(forbiddenAddress(address), address).toBe(false);
    }
  });

  it('keeps refusing unspecified, multicast and reserved addresses under the private exception', () => {
    for (const address of ['0.0.0.0', '224.0.0.1', '255.255.255.255']) {
      expect(forbiddenAddress(address, true), address).toBe(true);
    }
    for (const address of ['127.0.0.1', '10.0.0.1', '172.20.0.5', '192.168.65.254']) {
      expect(forbiddenAddress(address), address).toBe(true);
      expect(forbiddenAddress(address, true), address).toBe(false);
    }
  });

  it('accepts a valid policy and refuses wildcards, IP literals and bad ports', () => {
    const parsed = parsePolicy({
      version: 2,
      destinations: [{ host: 'Example.COM', ports: [443] }],
      listenPort: 3128,
    });
    expect(parsed).toEqual({
      destinations: new Map([['example.com', { ports: new Set([443]), allowPrivate: false }]]),
      listenPort: 3128,
      maxConnectionsPerSource: DEFAULT_MAX_CONNECTIONS_PER_SOURCE,
      idleTimeoutMs: DEFAULT_IDLE_TIMEOUT_MS,
    });
    for (const raw of [
      { version: 1, hosts: [], ports: [] },
      { version: 3, destinations: [] },
      { version: 2, destinations: [{ host: '*', ports: [443] }] },
      { version: 2, destinations: [{ host: '1.2.3.4', ports: [443] }] },
      { version: 2, destinations: [{ host: 'a.example', ports: [0] }] },
      { version: 2, destinations: [{ host: 'a.example', ports: [70000] }] },
      { version: 2, destinations: [{ host: 'a.example', ports: ['443'] }] },
      { version: 2, destinations: [{ host: 'a.example' }] },
    ]) {
      expect(() => parsePolicy(raw), JSON.stringify(raw)).toThrow();
    }
  });

  it('decides per host AND port: a host is not allowed on the ports of another', () => {
    const policy = parsePolicy({
      version: 2,
      destinations: [
        { host: 'a.example', ports: [443] },
        { host: 'b.example', ports: [3000, 8080] },
        { host: 'a.example', ports: [80] },
      ],
    });
    const allowed = { allowed: true, allowPrivate: false };
    const wrongPort = { allowed: false, reason: 'port-not-allowed' };
    expect(decideDestination(policy, 'a.example', 443)).toEqual(allowed);
    expect(decideDestination(policy, 'a.example', 80)).toEqual(allowed);
    expect(decideDestination(policy, 'a.example', 3000)).toEqual(wrongPort);
    expect(decideDestination(policy, 'b.example', 443)).toEqual(wrongPort);
    expect(decideDestination(policy, 'b.example', 3000)).toEqual(allowed);
    expect(decideDestination(policy, 'c.example', 443)).toEqual({
      allowed: false,
      reason: 'host-not-allowed',
    });
  });

  it('reads the connection limits of the policy and refuses absurd ones', () => {
    const parsed = parsePolicy({
      version: 2,
      destinations: [],
      maxConnectionsPerSource: 64,
      idleTimeoutMs: 60_000,
    });
    expect(parsed).toMatchObject({ maxConnectionsPerSource: 64, idleTimeoutMs: 60_000 });
    // The defaults never let one source hold every slot of the proxy (256).
    expect(DEFAULT_MAX_CONNECTIONS_PER_SOURCE).toBeLessThan(256);
    for (const bad of [
      { maxConnectionsPerSource: 0 },
      { maxConnectionsPerSource: 257 },
      { maxConnectionsPerSource: 1.5 },
      { maxConnectionsPerSource: '64' },
      { idleTimeoutMs: 999 },
      { idleTimeoutMs: 600_001 },
      { idleTimeoutMs: 'soon' },
    ]) {
      expect(
        () => parsePolicy({ version: 2, destinations: [], ...bad }),
        JSON.stringify(bad),
      ).toThrow(/limit/);
    }
  });

  it('caps the connections one source may hold and frees the slot on release', () => {
    const limiter = createSourceLimiter(2);
    const first = limiter.acquire('10.0.0.1');
    const second = limiter.acquire('10.0.0.1');
    expect(first).toBeTypeOf('function');
    expect(second).toBeTypeOf('function');
    expect(limiter.acquire('10.0.0.1')).toBeUndefined();
    // Another source is not affected.
    expect(limiter.acquire('10.0.0.2')).toBeTypeOf('function');
    first?.();
    // Releasing twice must not free a slot that is still held.
    first?.();
    expect(limiter.held('10.0.0.1')).toBe(1);
    expect(limiter.acquire('10.0.0.1')).toBeTypeOf('function');
    expect(limiter.acquire('10.0.0.1')).toBeUndefined();
  });

  it('forgets a source that holds nothing, so the table stays small', () => {
    const limiter = createSourceLimiter(1);
    limiter.acquire('10.0.0.1')?.();
    expect(limiter.held('10.0.0.1')).toBe(0);
  });

  it('honours the private exception for host.docker.internal only', () => {
    const policy = parsePolicy({
      version: 2,
      destinations: [{ host: 'host.docker.internal', ports: [3000], allowPrivate: true }],
    });
    expect(decideDestination(policy, 'host.docker.internal', 3000)).toEqual({
      allowed: true,
      allowPrivate: true,
    });
    expect(() =>
      parsePolicy({
        version: 2,
        destinations: [{ host: 'internal.corp.example', ports: [443], allowPrivate: true }],
      }),
    ).toThrow(/only host.docker.internal/);
  });

  it('normalizes hosts and accumulates repeated denials into one count', () => {
    expect(normalizeHost('Example.COM.')).toBe('example.com');
    const denials = createDenialAggregator();
    expect(denials.record('a', { host: 'a' })).toBe(true);
    expect(denials.record('a', { host: 'a' })).toBe(false);
    expect(denials.record('b', { host: 'b' })).toBe(false);
    expect(denials.drain()).toEqual([
      { host: 'a', count: 2 },
      { host: 'b', count: 1 },
    ]);
    // A drained window starts fresh.
    expect(denials.record('a', { host: 'a' })).toBe(true);
  });
});

/** One denial line as the proxy writes it. */
interface Denial {
  readonly ev: string;
  readonly host?: string;
  readonly reason?: string;
  readonly count?: number;
}

interface ProxyRun {
  readonly port: number;
  readonly denials: Denial[];
  stop(): Promise<void>;
}

const runs: ProxyRun[] = [];
afterEach(async () => {
  await Promise.all(runs.splice(0).map((run) => run.stop()));
});

/** Starts the real proxy with `policy`, against an ephemeral port (`listenPort: 0`). */
async function startProxy(policy: Record<string, unknown>): Promise<ProxyRun> {
  const dir = mkdtempSync(join(tmpdir(), 'tpi-egress-'));
  const file = join(dir, 'policy.json');
  writeFileSync(file, JSON.stringify(policy));
  const child = spawn(process.execPath, [PROXY, file], { stdio: ['ignore', 'pipe', 'pipe'] });
  const denials: Denial[] = [];
  let buffered = '';
  let port = 0;
  await new Promise<void>((resolve, reject) => {
    let settled = false;
    const fail = (error: Error): void => {
      if (settled) return;
      settled = true;
      reject(error);
    };
    child.once('error', fail);
    child.once('exit', (code) => {
      fail(new Error(`proxy exited early with ${String(code)}`));
    });
    child.stdout.on('data', (chunk: Buffer) => {
      buffered += chunk.toString('utf8');
      const lines = buffered.split('\n');
      buffered = lines.pop() ?? '';
      for (const line of lines) {
        let record: Denial;
        try {
          record = JSON.parse(line) as Denial;
        } catch {
          continue;
        }
        if (record.ev === 'EGRESS_BLOCKED') denials.push(record);
        if (record.ev === 'LISTENING') {
          const match = /"port":(\d+)/.exec(line);
          port = match?.[1] === undefined ? 0 : Number(match[1]);
          if (!settled) {
            settled = true;
            resolve();
          }
        }
      }
    });
  });
  const run: ProxyRun = {
    port,
    denials,
    stop: () =>
      new Promise<void>((resolve) => {
        child.once('exit', () => {
          resolve();
        });
        child.kill();
      }),
  };
  runs.push(run);
  return run;
}

/** Sends a raw CONNECT to the proxy and resolves with whatever it answers. */
function connect(port: number, authority: string): Promise<string> {
  return new Promise((resolve, reject) => {
    const socket = net.connect({ host: '127.0.0.1', port }, () => {
      socket.write(`CONNECT ${authority} HTTP/1.1\r\nHost: ${authority}\r\n\r\n`);
    });
    let data = '';
    socket.on('data', (chunk: Buffer) => {
      data += chunk.toString('utf8');
    });
    socket.on('close', () => {
      resolve(data);
    });
    socket.on('error', reject);
    socket.setTimeout(5_000, () => {
      socket.destroy();
      resolve(data);
    });
  });
}

const waitForDenial = async (run: ProxyRun, reason: string): Promise<Denial | undefined> => {
  for (let i = 0; i < 100; i += 1) {
    const found = run.denials.find((denial) => denial.reason === reason);
    if (found !== undefined) return found;
    await new Promise((done) => setTimeout(done, 20));
  }
  return undefined;
};

describe('proxy.mjs against a local socket (CI-safe)', () => {
  it('refuses an invalid policy file at startup', async () => {
    const dir = mkdtempSync(join(tmpdir(), 'tpi-egress-'));
    const file = join(dir, 'policy.json');
    writeFileSync(file, JSON.stringify({ version: 9 }));
    const child = spawn(process.execPath, [PROXY, file], { stdio: ['ignore', 'pipe', 'pipe'] });
    let stderr = '';
    child.stderr.on('data', (chunk: Buffer) => {
      stderr += chunk.toString('utf8');
    });
    const code = await new Promise<number | null>((resolve) => {
      child.once('exit', (exitCode) => {
        resolve(exitCode);
      });
    });
    expect(code).toBe(1);
    expect(stderr).toContain('invalid policy');
  });

  it('answers 400 to a malformed CONNECT authority', async () => {
    const run = await startProxy({ version: 2, destinations: [], listenPort: 0 });
    const answer = await connect(run.port, 'not-an-authority');
    expect(answer).toContain('400 Bad Request');
  });

  it('accumulates repeated denials into one line with the total count (CON-110)', async () => {
    const run = await startProxy({ version: 2, destinations: [], listenPort: 0 });
    await Promise.all([
      connect(run.port, 'blocked.example:443'),
      connect(run.port, 'blocked.example:443'),
      connect(run.port, 'blocked.example:443'),
    ]);
    const denial = await waitForDenial(run, 'host-not-allowed');
    expect(denial).toMatchObject({ host: 'blocked.example', count: 3 });
  });

  it('answers 502 when an allowed host does not resolve', async () => {
    const run = await startProxy({
      version: 2,
      destinations: [{ host: 'no-such-host.invalid', ports: [443] }],
      listenPort: 0,
    });
    const answer = await connect(run.port, 'no-such-host.invalid:443');
    expect(answer).toContain('502 Bad Gateway');
  });

  it('blocks an allowed name that resolves to a private address (address-not-allowed)', async () => {
    const run = await startProxy({
      version: 2,
      destinations: [{ host: 'localhost', ports: [443] }],
      listenPort: 0,
    });
    const answer = await connect(run.port, 'localhost:443');
    expect(answer).toContain('403 Forbidden');
    const denial = await waitForDenial(run, 'address-not-allowed');
    expect(denial).toMatchObject({ host: 'localhost', reason: 'address-not-allowed' });
  });

  it('denies an allowed host on a port that is not listed for it (port-not-allowed)', async () => {
    const run = await startProxy({
      version: 2,
      destinations: [{ host: 'allowed.example', ports: [3000] }],
      listenPort: 0,
    });
    expect(await connect(run.port, 'allowed.example:443')).toContain('403 Forbidden');
    const denial = await waitForDenial(run, 'port-not-allowed');
    expect(denial).toMatchObject({ host: 'allowed.example', port: 443 });
    // The listed port gets past the policy (502: the name does not resolve, which is not a denial).
    expect(await connect(run.port, 'allowed.example:3000')).toContain('502 Bad Gateway');
  });

  it('keeps one source from holding every connection slot (per-source cap)', async () => {
    const run = await startProxy({
      version: 2,
      destinations: [],
      listenPort: 0,
      maxConnectionsPerSource: 2,
    });
    const open = (): Promise<{ socket: net.Socket; closed: () => boolean }> =>
      new Promise((resolve, reject) => {
        const socket = net.connect({ host: '127.0.0.1', port: run.port });
        let isClosed = false;
        socket.on('close', () => {
          isClosed = true;
        });
        socket.on('error', () => undefined);
        socket.once('connect', () => {
          resolve({ socket, closed: () => isClosed });
        });
        socket.once('error', reject);
      });
    const settle = (): Promise<void> => new Promise((done) => setTimeout(done, 250));
    const a = await open();
    const b = await open();
    const c = await open();
    await settle();
    // The third is dropped at once; the first two are still held.
    expect([a.closed(), b.closed(), c.closed()]).toEqual([false, false, true]);
    // A slot freed by closing one is usable again, and the proxy still answers.
    a.socket.destroy();
    await settle();
    const d = await open();
    await settle();
    expect(d.closed()).toBe(false);
    d.socket.destroy();
    b.socket.destroy();
    await vi.waitFor(() => {
      expect([d.closed(), b.closed()]).toEqual([true, true]);
    });
    await vi.waitFor(
      async () => {
        expect(await connect(run.port, 'not-an-authority')).toContain('400 Bad Request');
      },
      { timeout: 5_000 },
    );
  });

  it('normalizes case and a trailing dot before matching the allowlist', async () => {
    const run = await startProxy({
      version: 2,
      destinations: [{ host: 'allowed.example', ports: [443] }],
      listenPort: 0,
    });
    // A 502 (unresolvable) proves the allowlist matched; a 403 would mean it did not.
    const answer = await connect(run.port, 'ALLOWED.EXAMPLE.:443');
    expect(answer).toContain('502 Bad Gateway');
    expect(run.denials).toEqual([]);
  });
});

describe('the image carries what the scripts import', () => {
  it('copies every local module of proxy.mjs and write-config.mjs into the image', () => {
    const dockerfile = readFileSync(join(IMAGES, 'Dockerfile'), 'utf8');
    const copied = (/^COPY\s+(?:--\S+\s+)*(.+?)\s+\S+\/\s*$/m.exec(dockerfile)?.[1] ?? '').split(
      /\s+/,
    );
    for (const script of ['proxy.mjs', 'write-config.mjs']) {
      const source = readFileSync(join(IMAGES, script), 'utf8');
      const imports = [...source.matchAll(/from '\.\/([\w.-]+\.mjs)'/g)].map((m) => m[1]);
      expect(copied, script).toContain(script);
      for (const local of imports)
        expect(copied, `${script} imports ${String(local)}`).toContain(local);
    }
  });
});

describe('golden fixtures (proxy <-> app field parity)', () => {
  it('the policy file the proxy reads is the one the app writes', () => {
    const fixture = JSON.parse(readFileSync(join(FIXTURES, 'policy.json'), 'utf8')) as unknown;
    const written = JSON.parse(
      proxyPolicyFile({
        mode: 'ALLOWLIST',
        destinations: [{ host: 'repo.maven.apache.org', ports: [80, 443] }],
      }),
    ) as unknown;
    expect(written).toEqual(fixture);
    // And the proxy's own parser accepts it.
    expect(parsePolicy(fixture).destinations.get('repo.maven.apache.org')?.ports).toEqual(
      new Set([80, 443]),
    );
  });

  it('the app parses the deny line the proxy writes, count included', () => {
    const line = readFileSync(join(FIXTURES, 'deny.jsonl'), 'utf8');
    const found: { host: string; port: number; protocol: string; peer?: string; count?: number }[] =
      [];
    const parser = createProxyLogParser((denial) => found.push(denial));
    parser.push(line);
    expect(found).toEqual([
      { host: 'example.com', port: 443, protocol: 'tcp', peer: 'tpi-run-s1-r1', count: 3 },
    ]);
  });
});
