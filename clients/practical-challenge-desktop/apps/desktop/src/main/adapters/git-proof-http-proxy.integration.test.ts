/**
 * Documents that internal networking cannot reach the loopback-bound host relay: the relay listens on
 * the host's loopback only, so a container on an internal Docker network fails to connect even through
 * `host.docker.internal`. It drives the REAL Docker CLI (`docker network create --internal`,
 * `docker run curlimages/curl:8.12.1`, `docker network rm`).
 *
 * It skips cleanly when no daemon answers.
 */
import { createServer } from 'node:http';
import { randomBytes } from 'node:crypto';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { describe, expect, it } from 'vitest';
import { createCancellationToken, type DeviceProofBridge } from '@tpi/core';
import { createDockerProbe } from './docker-probe';
import { runCommand } from './exec';
import { startGitProofHttpProxy } from './git-proof-http-proxy';

const sessionId = '5b7c2e0a-1f3d-4a6b-8c9d-0e1f2a3b4c5d';
const secret = 'a'.repeat(43);
const runFile = promisify(execFile);
const dependencies = { platform: process.platform, run: runCommand };
const available = await createDockerProbe(dependencies).ping();

function proofBridge() {
  let calls = 0;
  const proof: DeviceProofBridge = {
    signerReady: () => Promise.resolve(true),
    proofHeaders: () => {
      calls += 1;
      return Promise.resolve({
        ok: true,
        headers: {
          'X-Assessment-Challenge-Id': `challenge-${String(calls)}`,
          'X-Assessment-Install-Id': 'install-1',
          'X-Assessment-Device-Proof': `signature-${String(calls)}`,
        },
      });
    },
  };
  return { proof, calls: () => calls };
}

describe.skipIf(!available)('Git proof HTTP relay (live Docker)', () => {
  it('documents that internal networking cannot reach the loopback-bound host relay', async () => {
    const upstream = createServer((_req, res) => res.end('live relay ok'));
    await new Promise<void>((resolve) => upstream.listen(0, '127.0.0.1', resolve));
    const backendPort = (upstream.address() as { port: number }).port;
    const relay = await startGitProofHttpProxy({
      origin: `http://127.0.0.1:${String(backendPort)}`,
      sessionId,
      bridgeSecret: secret,
      credentials: { token: () => Promise.resolve('bearer-secret') },
      listenPort: 0,
      proof: proofBridge().proof,
      signal: createCancellationToken(),
    });
    const network = `tpi-relay-test-${randomBytes(4).toString('hex')}`;
    try {
      await runFile('docker', ['network', 'create', '--internal', network]);
      const answer = await runFile('docker', [
        'run',
        '--rm',
        '--network',
        network,
        '--add-host',
        'host.docker.internal:host-gateway',
        'curlimages/curl:8.12.1',
        '--fail',
        '--silent',
        '--show-error',
        '--header',
        `X-TPI-Git-Relay: ${secret}`,
        `http://host.docker.internal:${String(relay.port)}/api/practical-challenge/assessment/git/${sessionId}/repo.git/info/refs?service=git-upload-pack`,
      ]).then(
        (result) => result,
        (error: unknown) => {
          const failure = error as { readonly code?: number; readonly stderr?: string };
          expect(failure.code).toBe(7);
          expect(failure.stderr).toContain('Failed to connect to host.docker.internal');
          return { stdout: '' };
        },
      );
      expect(answer.stdout).not.toBe('live relay ok');
      const denied = await runFile('docker', [
        'run',
        '--rm',
        '--network',
        network,
        '--add-host',
        'host.docker.internal:host-gateway',
        'curlimages/curl:8.12.1',
        '--connect-timeout',
        '2',
        '--max-time',
        '3',
        '--silent',
        '--output',
        '/dev/null',
        'http://host.docker.internal:1/',
      ]).then(
        () => false,
        () => true,
      );
      expect(denied).toBe(true);
    } finally {
      await runFile('docker', ['network', 'rm', network]).catch(() => undefined);
      await relay.close();
      await new Promise<void>((resolve) =>
        upstream.close(() => {
          resolve();
        }),
      );
    }
  }, 60_000);
});
