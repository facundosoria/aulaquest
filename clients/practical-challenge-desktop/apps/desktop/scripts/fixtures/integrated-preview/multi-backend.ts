/**
 * Pure judgement helpers of the multi-backend acceptance scenarios (frontend preview plus two or
 * more backend previews). No Electron, no Docker: the probes observe, these decide, and the unit
 * tests pin the decisions. A verdict is `passed` only when every check held.
 */

/** The multi-backend scenarios, recorded next to A01-A20 of the same report. */
export const MULTI_BACKEND_IDS = ['M01', 'M02', 'M03', 'M04', 'M05', 'M06', 'M07'] as const;

export interface Verdict {
  status: 'passed' | 'failed';
  evidence: string;
}

/** `passed` only when every check holds; the evidence names every failed check. */
export function judge(checks: readonly (readonly [string, boolean])[], observed: string): Verdict {
  const failed = checks.filter(([, held]) => !held).map(([name]) => name);
  return failed.length === 0
    ? { status: 'passed', evidence: observed }
    : { status: 'failed', evidence: `${failed.join('; ')}. Observed: ${observed}` };
}

// ---------- editor window ----------

/**
 * The selectors of the nth (0-based) preview tab of the shell and of its close control. The shell
 * renders one `<span>` per preview inside `#preview-tabs`, in snapshot order, so a probe drives the
 * trusted COMMAND path by clicking these instead of calling the window's methods.
 */
export function previewTabSelectors(position: number): { tab: string; close: string } {
  if (!Number.isInteger(position) || position < 0)
    throw new Error(`Invalid tab position ${String(position)}`);
  const item = `#preview-tabs > span:nth-child(${String(position + 1)})`;
  return { tab: `${item} > [role="tab"]`, close: `${item} > .tab-close` };
}

export function assessPreviewContents(input: {
  contentIds: readonly number[];
  sessionCount: number;
  expected?: number;
}): Verdict {
  const expected = input.expected ?? 3;
  return judge(
    [
      [`expected ${String(expected)} previews`, input.contentIds.length === expected],
      ['WebContents are not distinct', new Set(input.contentIds).size === input.contentIds.length],
      ['sessions are not distinct', input.sessionCount === expected],
    ],
    `contents=${JSON.stringify(input.contentIds)}; distinctSessions=${String(input.sessionCount)}`,
  );
}

export function assessToolsPerPreview(input: {
  pageIds: readonly number[];
  toolsIds: readonly (number | undefined)[];
}): Verdict {
  const tools = input.toolsIds.filter((id): id is number => id !== undefined);
  return judge(
    [
      ['a preview has no tools contents', tools.length === input.pageIds.length],
      ['tools contents are shared', new Set(tools).size === tools.length],
      ['a tools contents is a page', tools.every((id) => !input.pageIds.includes(id))],
    ],
    `pages=${JSON.stringify(input.pageIds)}; tools=${JSON.stringify(input.toolsIds)}`,
  );
}

export function assessNoExtraContents(leftIds: readonly number[]): Verdict {
  return judge(
    [['contents left after removeAllPreviews', leftIds.length === 0]],
    `contentsLeft=${JSON.stringify(leftIds)}`,
  );
}

// ---------- gateway containers (real Docker) ----------

export interface GatewayRow {
  name: string;
  role: string;
  instance: string;
  /** Host ports published by the container. */
  ports: number[];
  /** Every published port is bound to 127.0.0.1. */
  loopbackOnly: boolean;
}

/** `docker ps --format '{{.Names}}|{{.Label "tpi.role"}}|{{.Label "tpi.gateway-instance"}}|{{.Ports}}'`. */
export function parseGatewayRows(output: string): GatewayRow[] {
  return output
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => line !== '')
    .map((line) => {
      const [name = '', role = '', instance = '', ...rest] = line.split('|');
      const published = rest
        .join('|')
        .split(',')
        .map((item) => /^\s*(\S+):(\d+)->/.exec(item))
        .filter((match): match is RegExpExecArray => match !== null);
      return {
        name,
        role,
        instance,
        ports: published.map((match) => Number(match[2])),
        loopbackOnly: published.every((match) => match[1] === '127.0.0.1'),
      };
    });
}

export function assessGatewayInstances(
  rows: readonly GatewayRow[],
  aliases: readonly string[],
): Verdict {
  const ports = rows.flatMap((row) => row.ports);
  return judge(
    [
      [`expected ${String(aliases.length)} gateway containers`, rows.length === aliases.length],
      [
        'a container lacks the preview-gateway role label',
        rows.every((r) => r.role === 'preview-gateway'),
      ],
      [
        'instance labels are not exactly the aliases, once each',
        [...rows.map((r) => r.instance)].sort().join(',') === [...aliases].sort().join(','),
      ],
      ['a container does not publish exactly one port', rows.every((r) => r.ports.length === 1)],
      ['a published port is not loopback only', rows.every((r) => r.loopbackOnly)],
      ['ports are not distinct', new Set(ports).size === ports.length],
    ],
    JSON.stringify(rows),
  );
}

export function assessIndependentDispose(input: {
  disposed: string;
  /** Instance labels of the gateway containers that remain after the dispose. */
  remaining: readonly string[];
  /** The remaining gateway still answered with its own component. */
  remainingServes: boolean;
  /** Instance labels of the gateway networks that remain. */
  networksLeft: readonly string[];
}): Verdict {
  return judge(
    [
      [`${input.disposed} container still exists`, !input.remaining.includes(input.disposed)],
      [`${input.disposed} network still exists`, !input.networksLeft.includes(input.disposed)],
      ['the other gateway container was removed', input.remaining.length > 0],
      [
        'the other gateway network was removed',
        input.remaining.every((alias) => input.networksLeft.includes(alias)),
      ],
      ['the other gateway stopped serving', input.remainingServes],
    ],
    `disposed=${input.disposed}; containersLeft=${JSON.stringify(input.remaining)}; networksLeft=${JSON.stringify(input.networksLeft)}; remainingServes=${String(input.remainingServes)}`,
  );
}

export function assessNoLabelledResources(input: {
  containers: readonly string[];
  networks: readonly string[];
  volumes: readonly string[];
}): Verdict {
  // The workspace volume outlives the session cleanup on purpose (the cleaner never removes it).
  const volumes = input.volumes.filter((name) => !name.includes('workspace'));
  return judge(
    [
      ['containers carry the session label', input.containers.length === 0],
      ['networks carry the session label', input.networks.length === 0],
      ['volumes carry the session label', volumes.length === 0],
    ],
    `containers=${JSON.stringify(input.containers)}; networks=${JSON.stringify(input.networks)}; volumes=${JSON.stringify(input.volumes)}`,
  );
}

/** Docker access of the gateway scenario: the output text, or `undefined` when the command failed. */
export type GatewayDocker = (...args: string[]) => string | undefined;
