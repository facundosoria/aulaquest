/**
 * Two-backend gateway scenario (M05-M07) against a real Docker daemon: one hardened preview gateway
 * per declared backend, each with its own container, bridge network and loopback port. The driver
 * creates only resources labelled `tpi.session=<sessionId>` (a session of its own, never the IDE
 * session of the caller) and the session cleanup it is given removes them. It decides nothing about
 * Electron; the window side lives in check-integrated-editor-window.ts.
 */
import type { EditorGatewayHandle, EditorGatewayRequest } from '@tpi/core';
import type { AcceptanceStatus } from './harness';
import {
  assessGatewayInstances,
  assessIndependentDispose,
  assessNoLabelledResources,
  judge,
  parseGatewayRows,
  type GatewayDocker,
} from './multi-backend';

export { MULTI_BACKEND_IDS } from './multi-backend';

export interface GatewayLeg {
  id: 'M05' | 'M06' | 'M07';
  name: string;
  status: AcceptanceStatus;
  evidence: string;
}

export interface TwoBackendGatewayDeps {
  /** A session id of its own: its cleanup must not touch any other session. */
  sessionId: string;
  /** Lowercased component aliases; at least two. The last one is disposed alone (M06). */
  aliases: readonly string[];
  /** Source of `backend-server.cjs`, run with `node -e` inside each upstream container. */
  serverSource: string;
  /** A local image with Node; never pulled by the scenario. */
  upstreamImage: string;
  docker: GatewayDocker;
  gateway: { start(request: EditorGatewayRequest): Promise<EditorGatewayHandle> };
  get(url: string): Promise<string>;
  /** The session cleanup (by label) of the real runtime. */
  cleanup(): Promise<void>;
  pause?: (ms: number) => Promise<void>;
}

const UPSTREAM_PORT = 8080;
const GATEWAY_FORMAT =
  '{{.Names}}|{{.Label "tpi.role"}}|{{.Label "tpi.gateway-instance"}}|{{.Ports}}';
const NAMES = '{{.Names}}';
const NETWORK_INSTANCES = '{{.Label "tpi.gateway-instance"}}';
const lines = (text: string | undefined): string[] =>
  (text ?? '').split('\n').filter((line) => line.trim() !== '');

export async function runTwoBackendGateways(deps: TwoBackendGatewayDeps): Promise<GatewayLeg[]> {
  const { sessionId, aliases, docker } = deps;
  const wait = deps.pause ?? ((ms: number) => new Promise<void>((done) => setTimeout(done, ms)));
  const session = `label=tpi.session=${sessionId}`;
  const network = `tpi-mbprobe-${sessionId}`;
  const labels = ['--label', `tpi.session=${sessionId}`];
  const legs = new Map<GatewayLeg['id'], GatewayLeg>();
  const set = (id: GatewayLeg['id'], name: string, status: AcceptanceStatus, evidence: string) =>
    legs.set(id, { id, name, status, evidence });
  const gatewayRows = () =>
    parseGatewayRows(
      docker(
        'ps',
        '-a',
        '--filter',
        session,
        '--filter',
        'label=tpi.role=preview-gateway',
        '--format',
        GATEWAY_FORMAT,
      ) ?? '',
    );
  const networkInstances = () =>
    lines(
      docker(
        'network',
        'ls',
        '--filter',
        session,
        '--filter',
        'label=tpi.role=preview-gateway-network',
        '--format',
        NETWORK_INSTANCES,
      ),
    );
  const serves = async (port: number, alias: string, attempts = 20): Promise<boolean> => {
    for (let attempt = 0; attempt < attempts; attempt++) {
      const text = await deps.get(`http://127.0.0.1:${String(port)}/`).catch(() => '');
      if (text.includes(alias)) return true;
      await wait(250);
    }
    return false;
  };
  const block = (reason: string) => {
    set('M05', 'two gateway containers, labels and loopback ports', 'blocked', reason);
    set('M06', 'independent dispose of one gateway', 'blocked', reason);
  };
  try {
    if (aliases.length < 2) throw new Error('The scenario needs at least two backends');
    if (docker('network', 'create', '--internal', ...labels, network) === undefined)
      block('The probe network could not be created.');
    else {
      const unavailable = aliases.find(
        (alias) =>
          docker(
            'run',
            '-d',
            '--pull=never',
            '--name',
            `${network}-${alias}`,
            '--network',
            network,
            '--network-alias',
            alias,
            ...labels,
            '--label',
            'tpi.role=probe-upstream',
            '-e',
            `COMPONENT=${alias}`,
            '-e',
            `PORT=${String(UPSTREAM_PORT)}`,
            deps.upstreamImage,
            'node',
            '-e',
            deps.serverSource,
          ) === undefined,
      );
      if (unavailable !== undefined)
        block(
          `The upstream container of ${unavailable} could not start from the local image ${deps.upstreamImage} (it is never pulled).`,
        );
      else {
        const handles: EditorGatewayHandle[] = [];
        for (const alias of aliases)
          handles.push(
            await deps.gateway.start({
              sessionId,
              upstream: { host: alias, port: UPSTREAM_PORT },
              internalNetwork: network,
              preferredPort: 0,
              instance: alias,
            }),
          );
        const rows = gatewayRows();
        const containers = assessGatewayInstances(rows, aliases);
        const answers = await Promise.all(
          handles.map((handle, index) => serves(handle.port, aliases[index] ?? '')),
        );
        const published = rows.flatMap((row) => row.ports).sort();
        const networks = networkInstances();
        const verdict = judge(
          [
            ['container assessment failed', containers.status === 'passed'],
            [
              'a gateway does not answer with its own component',
              answers.every((answered) => answered),
            ],
            [
              'handle ports differ from the published ports',
              handles
                .map((handle) => handle.port)
                .sort()
                .join(',') === published.join(','),
            ],
            [
              'gateway networks are not one per alias',
              [...networks].sort().join(',') === [...aliases].sort().join(','),
            ],
          ],
          `${containers.evidence}; networks=${JSON.stringify(networks)}; answers=${JSON.stringify(answers)}`,
        );
        set(
          'M05',
          'two gateway containers, labels and loopback ports',
          verdict.status,
          verdict.evidence,
        );

        const last = handles.length - 1;
        const disposed = aliases[last] ?? '';
        const target = handles[last];
        if (target?.dispose === undefined)
          set('M06', 'independent dispose of one gateway', 'failed', 'The handle has no dispose.');
        else {
          await target.dispose();
          const remaining = gatewayRows();
          const first = handles[0];
          const independent = assessIndependentDispose({
            disposed,
            remaining: remaining.map((row) => row.instance),
            remainingServes: first !== undefined && (await serves(first.port, aliases[0] ?? '', 4)),
            networksLeft: networkInstances(),
          });
          set(
            'M06',
            'independent dispose of one gateway',
            independent.status,
            independent.evidence,
          );
        }
      }
    }
  } catch (error) {
    const evidence = `Exception: ${String(error).slice(0, 1500)}`;
    for (const id of ['M05', 'M06'] as const)
      if (!legs.has(id)) set(id, 'two-backend gateway scenario', 'failed', evidence);
  } finally {
    try {
      await deps.cleanup();
    } catch (error) {
      set('M07', 'session cleanup', 'failed', `Cleanup threw: ${String(error).slice(0, 500)}`);
    }
    if (!legs.has('M07')) {
      const left = assessNoLabelledResources({
        containers: lines(docker('ps', '-a', '--filter', session, '--format', NAMES)),
        networks: lines(docker('network', 'ls', '--filter', session, '--format', '{{.Name}}')),
        volumes: lines(docker('volume', 'ls', '--filter', session, '--format', '{{.Name}}')),
      });
      set(
        'M07',
        'zero tpi.session resources after the session cleanup',
        left.status,
        left.evidence,
      );
    }
  }
  return (['M05', 'M06', 'M07'] as const).flatMap((id) => legs.get(id) ?? []);
}
