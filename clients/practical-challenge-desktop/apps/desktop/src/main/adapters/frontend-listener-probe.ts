import { isIP } from 'node:net';
import { PortError, type ContainerEnginePort, type ContainerInfo } from '@tpi/core';

const MAX_BYTES = 65_536;
const MAX_ROWS = 512;
// Docker Desktop can spend several seconds on each attach and identity revalidation. Keep the
// whole inspection bounded while leaving enough room for both operations under normal load.
const TIMEOUT_MS = 10_000;
const denied = () =>
  new PortError('denied', 'Frontend listener evidence is invalid, ambiguous or stale.');

/** Fixed kernel table grammar; never accepts log URLs or host discovery. */
export function parseFrontendListeners(output: string): readonly number[] {
  if (Buffer.byteLength(output) > MAX_BYTES) throw denied();
  const rows = output.trim().split(/\r?\n/);
  if (rows.length > MAX_ROWS || rows.length === 0) throw denied();
  const ports = new Set<number>();
  let headers = 0;
  for (const line of rows) {
    if (/^\s*sl\s+local_address\s+rem(?:ote)?_address\s+st\b/.test(line)) {
      headers++;
      continue;
    }
    const fields = line.trim().split(/\s+/);
    if (
      !/^\d+:$/.test(fields[0] ?? '') ||
      fields.length < 10 ||
      !/^[0-9A-F]{2}$/i.test(fields[3] ?? '')
    )
      throw denied();
    const local = /^([0-9A-F]{8}|[0-9A-F]{32}):([0-9A-F]{4})$/i.exec(fields[1] ?? '');
    if (!local) throw denied();
    if (fields[3] !== '0A') continue;
    const address = (local[1] ?? '').toUpperCase();
    const port = Number.parseInt(local[2] ?? '', 16);
    // Linux stores IPv4 and each IPv6 word in host byte order. Include IPv4-mapped loopback.
    if (address.length === 8 && address.endsWith('7F')) continue;
    if (address === '00000000000000000000000001000000') continue;
    if (address.startsWith('0000000000000000FFFF0000') && address.endsWith('7F')) continue;
    if (port < 1 || port > 65535) throw denied();
    ports.add(port);
  }
  if (!headers || ports.size !== 1) {
    throw new PortError(
      'denied',
      `Frontend listener evidence is invalid, ambiguous or stale (${String(ports.size)} candidate listener(s)).`,
    );
  }
  return [...ports];
}

interface OwnedBinding {
  readonly containerId: string;
  readonly sessionId: string;
  readonly attemptKey: string;
  readonly runId: string;
  readonly network: string;
}

/** Internal adapter API: the executor captures this binding, never an IPC caller. */
export async function probeFrontendListener(
  engine: ContainerEnginePort,
  binding: OwnedBinding,
  active: () => boolean,
) {
  const validate = (info: ContainerInfo): string => {
    const host = info.addresses?.[binding.network];
    if (
      !active() ||
      info.id !== binding.containerId ||
      info.state !== 'running' ||
      info.labels['tpi.session'] !== binding.sessionId ||
      info.labels['tpi.attempt'] !== binding.attemptKey ||
      info.labels['tpi.run'] !== binding.runId ||
      info.labels['tpi.role'] !== 'toolchain' ||
      host === undefined ||
      isIP(host) !== 4 ||
      host.startsWith('127.') ||
      host === '0.0.0.0'
    )
      throw denied();
    return host;
  };
  const host = validate(await engine.inspectContainer(binding.containerId));
  let output = '';
  const state = { invalid: false, expired: false };
  let attached: Awaited<ReturnType<ContainerEnginePort['attachProcess']>> | undefined;
  let timer: ReturnType<typeof setTimeout> | undefined;
  const work = (async () => {
    const process = await engine.attachProcess({
      containerId: binding.containerId,
      sessionId: binding.sessionId,
      command: ['/bin/cat', '/proc/net/tcp', '/proc/net/tcp6'],
      onStdout: (chunk) => {
        if (Buffer.byteLength(output) + Buffer.byteLength(chunk) > MAX_BYTES) state.invalid = true;
        else output += chunk;
      },
      onStderr: () => {
        state.invalid = true;
      },
    });
    attached = process;
    if (state.expired) {
      process.stop();
      throw denied();
    }
    try {
      const result = await process.done;
      if (result.exitCode !== 0 || state.invalid) throw denied();
      const [port] = parseFrontendListeners(output);
      if (port === undefined) throw denied();
      const after = validate(await engine.inspectContainer(binding.containerId));
      if (after !== host) throw denied();
      return {
        host,
        port,
        internalNetwork: binding.network,
        sessionId: binding.sessionId,
        runId: binding.runId,
        containerId: binding.containerId,
      };
    } finally {
      process.stop();
    }
  })();
  try {
    return await Promise.race([
      work,
      new Promise<never>((_, reject) => {
        timer = setTimeout(() => {
          state.expired = true;
          attached?.stop();
          reject(new PortError('timeout', 'Frontend listener inspection timed out.'));
        }, TIMEOUT_MS);
      }),
    ]);
  } finally {
    clearTimeout(timer);
  }
}
