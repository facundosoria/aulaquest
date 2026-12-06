import { randomBytes } from 'node:crypto';
import { afterAll, describe, expect, it } from 'vitest';
import { createDockerEngine } from './docker-engine';
import { createDockerProbe } from './docker-probe';
import { runCommand } from './exec';
import { docker } from '../../../scripts/support/docker-cli';
import { probeFrontendListener } from './frontend-listener-probe';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const imageReady =
  reachable && (await runCommand('docker', ['image', 'inspect', 'node:22-alpine'])).exitCode === 0;
const sessionId = `probe-${randomBytes(5).toString('hex')}`;
const network = `tpi-egi-${sessionId}`;
let containerId: string | undefined;
let createdNetwork = false;

afterAll(async () => {
  if (containerId !== undefined) await docker('rm', '--force', containerId);
  if (createdNetwork) await docker('network', 'rm', network);
});

describe.skipIf(!imageReady)('owned frontend listener on real Docker', () => {
  it('finds 4201 alongside Docker DNS without publishing an undeclared port', async () => {
    await docker('network', 'create', '--internal', '--label', `tpi.session=${sessionId}`, network);
    createdNetwork = true;
    containerId = await docker(
      'run',
      '-d',
      '--network',
      network,
      '--read-only',
      '--cap-drop=ALL',
      '--security-opt=no-new-privileges',
      '--user',
      '1000:1000',
      '--pids-limit',
      '32',
      '--memory',
      '64m',
      '--label',
      `tpi.session=${sessionId}`,
      '--label',
      'tpi.attempt=a1',
      '--label',
      'tpi.run=r1',
      '--label',
      'tpi.role=toolchain',
      'node:22-alpine',
      'node',
      '-e',
      "require('http').createServer((q,s)=>s.end('ready')).listen(4201,'0.0.0.0')",
    );
    const engine = createDockerEngine(deps);
    const binding = { containerId, sessionId, attemptKey: 'a1', runId: 'r1', network };
    await expect
      .poll(async () => (await probeFrontendListener(engine, binding, () => true)).port, {
        timeout: 10000,
      })
      .toBe(4201);
    expect(await docker('port', containerId)).toBe('');
    await expect(
      probeFrontendListener(engine, { ...binding, sessionId: 'foreign' }, () => true),
    ).rejects.toThrow();
  });
});
