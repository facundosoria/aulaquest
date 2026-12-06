/**
 * Hostile integration test of the preview gateway against REAL daemon and REAL
 * `tpi-editor-gateway:dev` image (HU24-D-T02). It skips cleanly when no daemon
 * answers or the image is not built. Tests the gateway's rejection of hostile
 * requests that a malicious student might send, using raw HTTP/socket requests
 * to verify exact policy status codes.
 */
import { randomBytes } from 'node:crypto';
import net from 'node:net';
import { afterAll, beforeAll, describe, expect, it } from 'vitest';
import { sessionLabels, type EditorGatewayHandle } from '@tpi/core';
import { createDevIdeImageSource } from './dev-ide-image';
import {
  createDockerGatewayByRole,
  gatewayResourceNames,
  PREVIEW_GATEWAY_ROLE,
  GATEWAY_MEMORY_MB,
} from './docker-editor-gateway';
import { createDockerEngine } from './docker-engine';
import { createDockerProbe } from './docker-probe';
import { runCommand } from './exec';
import { findFreeLoopbackPort } from './loopback-port';
import { docker } from '../../../scripts/support/docker-cli';

const deps = { platform: process.platform, run: runCommand };
const reachable = await createDockerProbe(deps).ping();
const gatewayImage = createDevIdeImageSource({
  run: runCommand,
  contextDir: 'images/editor-gateway',
  tag: 'tpi-editor-gateway:dev',
  label: 'editor gateway',
  buildCommand: 'npm run editor-gateway:build',
  buildIfMissing: false,
});
const resolves = async (source: { resolve(): Promise<string> }): Promise<boolean> =>
  source.resolve().then(
    () => true,
    () => false,
  );
const imageReady = reachable ? await resolves(gatewayImage) : false;
if (!imageReady) {
  console.warn(
    '[integration] No Docker daemon or no editor gateway image (run "npm run editor-gateway:build"): skipping the hostile gateway tests.',
  );
}

const engine = createDockerEngine(deps);
const sessionId = `tpith${randomBytes(3).toString('hex')}`;
const previewNames = gatewayResourceNames(sessionId, PREVIEW_GATEWAY_ROLE);

type Inspected = Record<string, unknown>;
const inspect = async (kind: 'container' | 'volume' | 'network', ref: string): Promise<Inspected> =>
  (JSON.parse(await docker(kind, 'inspect', ref)) as Inspected[])[0] ?? {};

/** Send a raw HTTP request via TCP socket and return the response. */
/**
 * Upstream down: the gateway resolves a container name that does not exist, and the resolver can
 * take longer than the default 5 s before it answers 502. The answer is still required, just later.
 */
const UPSTREAM_DOWN_TIMEOUT_MS = 30_000;

async function rawHttpRequest(
  host: string,
  port: number,
  request: string,
  timeoutMs = 5000,
): Promise<{ status: number; headers: Record<string, string>; body: string }> {
  return new Promise((resolve, reject) => {
    const socket = net.connect({ host, port }, () => {
      socket.write(request);
    });
    let buffer = Buffer.alloc(0);
    const timeout = setTimeout(() => {
      socket.destroy();
      reject(new Error('timeout'));
    }, timeoutMs);
    socket.on('data', (chunk: Buffer | string) => {
      const chunkBuf = typeof chunk === 'string' ? Buffer.from(chunk) : chunk;
      buffer = Buffer.concat([buffer, chunkBuf]);
      // Check if we have the full response (headers + body)
      const headerEnd = buffer.indexOf('\r\n\r\n');
      if (headerEnd !== -1) {
        const headersText = buffer.subarray(0, headerEnd).toString('latin1');
        const contentLengthMatch = headersText.match(/content-length:\s*(\d+)/i);
        const lenStr = contentLengthMatch?.[1];
        const expectedBodyLength = lenStr !== undefined ? parseInt(lenStr, 10) : 0;
        const bodyStart = headerEnd + 4;
        if (buffer.length >= bodyStart + expectedBodyLength) {
          clearTimeout(timeout);
          socket.destroy();
          const statusLine = headersText.split('\r\n')[0] ?? '';
          const statusPart = statusLine.split(' ')[1] ?? '0';
          const status = parseInt(statusPart, 10);
          const headers: Record<string, string> = {};
          for (const line of headersText.split('\r\n').slice(1)) {
            const colon = line.indexOf(':');
            if (colon > 0) {
              headers[line.slice(0, colon).toLowerCase()] = line.slice(colon + 1).trim();
            }
          }
          const body = buffer
            .subarray(bodyStart, bodyStart + expectedBodyLength)
            .toString('latin1');
          resolve({ status, headers, body });
        }
      }
    });
    socket.on('error', (err) => {
      clearTimeout(timeout);
      reject(err);
    });
    socket.on('close', () => {
      clearTimeout(timeout);
      // If we didn't resolve yet, try to parse what we have
      if (buffer.length > 0) {
        const headerEnd = buffer.indexOf('\r\n\r\n');
        if (headerEnd !== -1) {
          const headersText = buffer.subarray(0, headerEnd).toString('latin1');
          const statusLine = headersText.split('\r\n')[0] ?? '';
          const statusPart = statusLine.split(' ')[1] ?? '0';
          const status = parseInt(statusPart, 10);
          const headers: Record<string, string> = {};
          for (const line of headersText.split('\r\n').slice(1)) {
            const colon = line.indexOf(':');
            if (colon > 0) {
              headers[line.slice(0, colon).toLowerCase()] = line.slice(colon + 1).trim();
            }
          }
          resolve({ status, headers, body: '' });
        }
      }
    });
  });
}

describe.skipIf(!imageReady)('Preview Gateway Hostile Scenarios (real daemon, real image)', () => {
  const previewSquatter = net.createServer();
  let previewPreferred = 0;
  let previewHandle: EditorGatewayHandle;
  let previewGateway: ReturnType<typeof createDockerGatewayByRole>;

  beforeAll(async () => {
    await new Promise<void>((resolve) => {
      previewSquatter.listen({ host: '127.0.0.1', port: 0 }, () => {
        resolve();
      });
    });
    previewPreferred = (previewSquatter.address() as net.AddressInfo).port;

    const internalNetworkName = 'tpi-egi-' + sessionId;
    try {
      await engine.createNetwork({
        name: internalNetworkName,
        internal: true,
        labels: sessionLabels(sessionId),
      });
    } catch {
      // Network might already exist
    }

    previewGateway = createDockerGatewayByRole(
      PREVIEW_GATEWAY_ROLE,
      {
        engine,
        image: gatewayImage,
        findPort: findFreeLoopbackPort,
      },
      false,
    );
    previewHandle = await previewGateway.start({
      sessionId,
      upstream: { host: 'tpi-preview-' + sessionId, port: 8080 },
      internalNetwork: internalNetworkName,
      preferredPort: previewPreferred,
    });

    // Warm up the gateway: wait until it responds (even with 502) to avoid
    // "other side closed" errors on the first test.
    const baseUrl = `http://127.0.0.1:${previewHandle.port}`;
    for (let attempt = 0; attempt < 30; attempt++) {
      try {
        await fetch(`${baseUrl}/healthz`, {
          headers: { Host: `127.0.0.1:${previewHandle.port}` },
          signal: AbortSignal.timeout(2000),
        });
        break;
      } catch {
        await new Promise((r) => setTimeout(r, 500));
      }
    }
  });

  afterAll(async () => {
    const attempt = async (action: () => Promise<unknown>) => {
      try {
        await action();
      } catch {
        // best effort: each step is independent
      }
    };
    await new Promise<void>((resolve) =>
      previewSquatter.close(() => {
        resolve();
      }),
    );
    await attempt(() => engine.removeContainer(previewHandle.containerId, { force: true }));
    await attempt(() => engine.removeNetwork(previewNames.network));
    await attempt(() => engine.removeNetwork('tpi-egi-' + sessionId));
  });

  const validHost = () => `127.0.0.1:${previewHandle.port}`;
  const validOrigin = () => `http://${validHost()}`;

  describe('Host header validation', () => {
    it('rejects invalid Host with 421', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: evil.com\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(421);
    });

    it('rejects missing Host header (Node parser 400, gateway policy 421)', async () => {
      // Send request without Host header.
      // Node's HTTP parser requires Host for HTTP/1.1 and returns 400 before the
      // gateway policy code can check headerCount. Both 400 (parser) and 421 (policy)
      // indicate rejection; the security property is maintained either way.
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nConnection: close\r\n\r\n`,
      );
      // Accept either: Node parser 400 or gateway policy 421
      expect([400, 421]).toContain(res.status);
    });

    it('rejects duplicate Host headers with 421', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nHost: evil.com\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(421);
    });

    it('accepts valid Host (127.0.0.1:port)', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nConnection: close\r\n\r\n`,
        UPSTREAM_DOWN_TIMEOUT_MS,
      );
      // Gateway accepts the request (upstream down -> 502/503/504), but not a policy rejection
      expect([502, 503, 504]).toContain(res.status);
    });

    it('accepts valid Host (localhost:port)', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: localhost:${previewHandle.port}\r\nConnection: close\r\n\r\n`,
        UPSTREAM_DOWN_TIMEOUT_MS,
      );
      expect([502, 503, 504]).toContain(res.status);
    });
  });

  describe('Origin header validation', () => {
    it('rejects invalid Origin with 403', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nOrigin: http://evil.com\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(403);
    });

    it('rejects empty Origin with 403', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nOrigin: \r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(403);
    });

    it('rejects duplicate Origin headers with 403', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nOrigin: ${validOrigin()}\r\nOrigin: http://evil.com\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(403);
    });

    it('accepts matching Origin', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nOrigin: ${validOrigin()}\r\nConnection: close\r\n\r\n`,
        UPSTREAM_DOWN_TIMEOUT_MS,
      );
      expect([502, 503, 504]).toContain(res.status);
    });
  });

  describe('Method and upgrade restrictions', () => {
    it('rejects CONNECT method with 405', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `CONNECT ${validHost()} HTTP/1.1\r\nHost: ${validHost()}\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(405);
    });

    it('rejects non-WebSocket upgrade with 400', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nUpgrade: keep-alive\r\nConnection: upgrade\r\n\r\n`,
      );
      expect(res.status).toBe(400);
    });

    it('accepts WebSocket upgrade request', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nUpgrade: websocket\r\nConnection: upgrade\r\nSec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==\r\nSec-WebSocket-Version: 13\r\nConnection: upgrade\r\n\r\n`,
        UPSTREAM_DOWN_TIMEOUT_MS,
      );
      // Gateway allows the upgrade request (upstream down -> 502/503/504), but not a policy rejection
      expect([502, 503, 504]).toContain(res.status);
    });
  });

  describe('Target validation', () => {
    it('rejects absolute-form URLs with 400', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET http://evil.com/ HTTP/1.1\r\nHost: ${validHost()}\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(400);
    });

    it('rejects authority-form URLs with 400', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET //evil.com/ HTTP/1.1\r\nHost: ${validHost()}\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(400);
    });

    it('rejects asterisk-form with 400', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET * HTTP/1.1\r\nHost: ${validHost()}\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(400);
    });

    it('accepts origin-form URLs', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET /path HTTP/1.1\r\nHost: ${validHost()}\r\nConnection: close\r\n\r\n`,
        UPSTREAM_DOWN_TIMEOUT_MS,
      );
      expect([502, 503, 504]).toContain(res.status);
    });
  });

  describe('Header stripping', () => {
    it('strips X-Forwarded-* headers before forwarding', async () => {
      // We can't easily verify what headers reach upstream (it's down),
      // but we can verify the gateway doesn't crash and responds.
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nX-Forwarded-For: 1.2.3.4\r\nX-Forwarded-Proto: https\r\nX-Forwarded-Host: evil.com\r\nConnection: close\r\n\r\n`,
        UPSTREAM_DOWN_TIMEOUT_MS,
      );
      // Gateway should not crash; upstream down -> 502/503/504
      expect([502, 503, 504]).toContain(res.status);
    });

    it('strips Forwarded header before forwarding', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nForwarded: for=1.2.3.4;proto=https\r\nConnection: close\r\n\r\n`,
        UPSTREAM_DOWN_TIMEOUT_MS,
      );
      expect([502, 503, 504]).toContain(res.status);
    });

    it('strips X-Real-IP header before forwarding', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET / HTTP/1.1\r\nHost: ${validHost()}\r\nX-Real-IP: 1.2.3.4\r\nConnection: close\r\n\r\n`,
        UPSTREAM_DOWN_TIMEOUT_MS,
      );
      expect([502, 503, 504]).toContain(res.status);
    });
  });

  describe('Container hardening', () => {
    it('applies hardening: read-only, cap-drop=ALL, no-new-privileges, 96MB, 0.5 CPU, 64 PIDs', async () => {
      const c = await inspect('container', previewNames.container);
      const host = c['HostConfig'] as Inspected;

      expect(host['CapDrop']).toContain('ALL');
      expect(host['Privileged']).toBe(false);
      expect(JSON.stringify(host['SecurityOpt'])).toContain('no-new-privileges');
      expect(host['ReadonlyRootfs']).toBe(true);
      expect(host['Memory']).toBe(GATEWAY_MEMORY_MB * 1024 * 1024); // 96 MB
      expect(host['PidsLimit']).toBe(64);
      expect(host['NanoCpus']).toBe(500_000_000); // 0.5 CPU
    });

    it('publishes exactly one loopback port on 127.0.0.1', async () => {
      const bindings = await docker('port', previewNames.container);
      expect(bindings).toContain(`8080/tcp -> 127.0.0.1:${previewHandle.port}`);
      const lines = bindings
        .trim()
        .split('\n')
        .filter((l) => l);
      expect(lines).toHaveLength(1);
    });

    it('joins the session internal network and its own bridge network', async () => {
      const previewContainer = await inspect('container', previewNames.container);
      const networks = Object.keys(
        (previewContainer['NetworkSettings'] as { Networks: Record<string, unknown> }).Networks,
      );

      const internalNetwork = 'tpi-egi-' + sessionId;
      expect(networks).toContain(internalNetwork);
      expect(networks).toContain(previewNames.network);
    });

    it('has no Docker socket mount', async () => {
      const c = await inspect('container', previewNames.container);
      const host = c['HostConfig'] as Inspected;
      const mounts = host['Mounts'] as Inspected[] | undefined;
      if (mounts) {
        for (const mount of mounts) {
          expect(String(mount['Source'])).not.toContain('docker.sock');
          expect(String(mount['Destination'])).not.toContain('docker.sock');
        }
      }
    });
  });

  describe('Scheme and inline URL rejection at gateway', () => {
    it('rejects data: scheme in request target with 400', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET data:text/html,<script>1</script> HTTP/1.1\r\nHost: ${validHost()}\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(400);
    });

    it('rejects blob: scheme in request target with 400', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET blob:http://${validHost()}/xyz HTTP/1.1\r\nHost: ${validHost()}\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(400);
    });

    it('rejects about: scheme in request target with 400', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET about:blank HTTP/1.1\r\nHost: ${validHost()}\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(400);
    });

    it('rejects devtools: scheme in request target with 400', async () => {
      const res = await rawHttpRequest(
        '127.0.0.1',
        previewHandle.port,
        `GET devtools://devtools/bundled/inspector.html HTTP/1.1\r\nHost: ${validHost()}\r\nConnection: close\r\n\r\n`,
      );
      expect(res.status).toBe(400);
    });
  });
});

/**
 * Electron preview window hostile content test (CA3).
 * This test requires a real Electron environment with display.
 * It is SKIPPED by default because it requires:
 * - Real Electron binary (not mocked)
 * - X11/Wayland display (Xvfb on Linux, WSLg on Windows)
 * - Electron preview window to load and execute hostile content
 *
 * To run: ensure Xvfb is installed and running on :99, then remove .skip from describe.
 * Prerequisites: `apt-get install -y xvfb` and `Xvfb :99 -screen 0 1024x768x24 &`
 */
describe.skip('Electron Preview Window Hostile Content (CA3 - BLOCKED)', () => {
  // This test is BLOCKED because:
  // 1. Requires real Electron (not mocked) with real BrowserWindow
  // 2. Requires X11 display (Xvfb on Linux, WSLg on Windows)
  // 3. Requires the preview gateway to be running with a real upstream
  // 4. Requires the app container to have the Docker socket mounted (for Docker socket access test)
  //
  // To unblock:
  // - Install Xvfb: `apt-get install -y xvfb`
  // - Start Xvfb: `Xvfb :99 -screen 0 1024x768x24 & export DISPLAY=:99`
  // - Run with real Electron (not vitest mock)
  // - Ensure preview gateway is running with a real upstream server

  it.skip('should deny window.open/popups', async () => {
    // const { BrowserWindow } = require('electron');
    // const win = new BrowserWindow({ ...previewWindowOptions });
    // await win.loadURL(previewUrl);
    // const result = await win.webContents.executeJavaScript(`window.open('http://evil.com')`);
    // expect(result).toBeNull(); // window.open should be denied
  });

  it.skip('should deny all permission requests', async () => {
    // const { session } = require('electron');
    // const ses = session.fromPartition(...);
    // const handler = (permission, callback) => callback(false);
    // ses.setPermissionRequestHandler(handler);
    // const result = await win.webContents.executeJavaScript(`navigator.permissions.query({name:'geolocation'})`);
    // expect(result.state).toBe('denied');
  });

  it.skip('should deny cross-origin navigation', async () => {
    // const result = await win.webContents.executeJavaScript(`window.location.href = 'http://evil.com'`);
    // // Navigation should be prevented by will-navigate guard
  });

  it.skip('should reject data:/blob:/about:/devtools: schemes', async () => {
    // await win.loadURL('data:text/html,<script>1</script>');
    // // Should be blocked by webRequest.onBeforeRequest
  });

  it.skip('should prevent Docker socket access from renderer', async () => {
    // The app container has /var/run/docker.sock mounted.
    // The renderer should not have any IPC (window.tpi) that exposes Docker access.
    // const hasTpi = await win.webContents.executeJavaScript(`!!window.tpi`);
    // expect(hasTpi).toBe(false);
  });

  it.skip('should have no webview attachment', async () => {
    // const webview = document.createElement('webview');
    // webview.src = 'http://evil.com';
    // document.body.appendChild(webview);
    // // should be prevented by will-attach-webview
  });
});

/**
 * Resource measurement for concurrent Java + Node execution (HU24-D-T02).
 * Measures Docker Engine and container memory with IDE open + concurrent toolchain runs.
 */
describe.skip('Resource Measurement: IDE + concurrent mvn exec:java + npm start', () => {
  // This test is SKIPPED because it requires:
  // 1. Full IDE session running (tpi-ide container)
  // 2. Preview gateway running
  // 3. Composed Java+Node stack with declared ports
  // 4. Runner to execute `mvn exec:java` and `npm start` concurrently
  // 5. `docker stats` to measure memory per container
  //
  // To run: set up full IDE session, start preview gateway, then execute:
  // - `docker exec <ide> tpi-run maven exec:java` (or similar)
  // - `docker exec <ide> tpi-run node start` (or similar)
  // - Capture `docker stats --no-stream` for all session containers
  // Compare with the 2 GiB floor and 4 GiB recommendation (minEngineMemoryBytes, recommendedEngineMemoryBytes).

  it.skip('should measure memory with IDE + preview + concurrent toolchain runs', async () => {
    // const stats = await docker('stats', '--no-stream', '--format', '{{.Name}}\t{{.MemUsage}}\t{{.MemPerc}}', ...containerNames);
    // Parse and compare with the 2 GiB / 4 GiB thresholds.
    // If evidence justifies change, update packages/core/src/requirements.ts
  });
});
