import type { Wsl2Report } from '@tpi/core';
import { decodeOutput, summarize, type CommandRunner } from './exec';

export interface WslDistro {
  readonly name: string;
  readonly version: number;
}

/**
 * Parses the table printed by `wsl.exe -l -v`. Headers and state names are localized, so rows
 * are recognised structurally: an optional `*`, a name, a state and a trailing version number.
 */
export function parseWslList(text: string): WslDistro[] {
  const distros: WslDistro[] = [];
  for (const line of text.split(/\r?\n/)) {
    const match = /^\s*\*?\s*(\S+)\s+.+?\s+([12])\s*$/.exec(line);
    const name = match?.[1];
    const version = match?.[2];
    if (name !== undefined && version !== undefined) {
      distros.push({ name, version: Number(version) });
    }
  }
  return distros;
}

const DOCKER_DISTROS = new Set(['docker-desktop', 'docker-desktop-data']);

/** Prefers a user distro for the start probe so Docker's own distro is not poked needlessly. */
function pickProbeDistro(distros: readonly WslDistro[]): WslDistro | undefined {
  const v2 = distros.filter((d) => d.version === 2);
  return v2.find((d) => !DOCKER_DISTROS.has(d.name)) ?? v2[0];
}

/**
 * Checks WSL2 on Windows (DSK-002). Listing distros is not enough: on some machines the WSL
 * virtual machine cannot start at all (for example HCS `ERROR_NO_SYSTEM_RESOURCES`), so a
 * trivial command is run inside a WSL2 distro to prove the VM boots.
 */
export async function checkWsl2(run: CommandRunner): Promise<Wsl2Report> {
  const list = await run('wsl.exe', ['-l', '-v'], { timeoutMs: 15_000 });
  if (list.failure === 'not-found') {
    return { status: 'missing', detail: 'wsl.exe was not found.' };
  }
  if (list.failure === 'timeout') {
    return { status: 'broken', detail: 'wsl.exe -l -v did not answer in time.' };
  }

  const distros = parseWslList(decodeOutput(list.stdout));
  const probeDistro = pickProbeDistro(distros);
  if (probeDistro === undefined) {
    const output = summarize(`${decodeOutput(list.stdout)} ${decodeOutput(list.stderr)}`);
    return { status: 'missing', ...(output === '' ? {} : { detail: output }) };
  }

  const probe = await run('wsl.exe', ['-d', probeDistro.name, '--exec', 'true'], {
    timeoutMs: 45_000,
  });
  if (probe.exitCode === 0) {
    return { status: 'ok' };
  }
  const output = summarize(`${decodeOutput(probe.stdout)} ${decodeOutput(probe.stderr)}`);
  const fallback =
    probe.failure === 'timeout'
      ? 'The WSL virtual machine did not start within 45 seconds.'
      : `wsl.exe exited with code ${probe.exitCode ?? 'unknown'}.`;
  return { status: 'broken', detail: output === '' ? fallback : output };
}
