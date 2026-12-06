import { request as httpRequest } from 'node:http';
import { request as httpsRequest } from 'node:https';
import { URL } from 'node:url';
import { GIT_ROUTES, type GitRoute, type VmEnvelope, MAX_VM_FRAME_BYTES } from '@tpi/contracts';
import type { BrokerDeviceProofRelayOptions, RelayOutcome } from './types';

const CLEAN_ORIGIN = /^[a-z][a-z0-9+.-]*:\/\/[^/?#]+$/i;
const API_PREFIX = '/api/practical-challenge';
const CONTRACT_VERSION = '1.0';
const FORBIDDEN_CLIENT_HEADER_KEYS = [
  'authorization',
  'x-assessment-device-proof',
  'x-assessment-install-id',
  'x-assessment-challenge-id',
  'x-assessment-push-trigger',
  'x-assessment-contract',
  'x-tpi-git-relay',
  'x-tpi-operation',
];

const GIT_UPSTREAM_ROUTE_HEADERS: Record<string, { accept: string; contentType?: string }> = {
  'info/refs?service=git-upload-pack': {
    accept: 'application/x-git-upload-pack-advertisement',
  },
  'info/refs?service=git-receive-pack': {
    accept: 'application/x-git-receive-pack-advertisement',
  },
  'git-upload-pack': {
    accept: 'application/x-git-upload-pack-result',
    contentType: 'application/x-git-upload-pack-request',
  },
  'git-receive-pack': {
    accept: 'application/x-git-receive-pack-result',
    contentType: 'application/x-git-receive-pack-request',
  },
};

export function buildUpstreamHeaders(
  bearerToken: string,
  challengeId: string,
  installId: string,
  deviceProof: string,
): Record<string, string> {
  return {
    Authorization: `Bearer ${bearerToken}`,
    'X-Assessment-Contract': CONTRACT_VERSION,
    'X-Assessment-Challenge-Id': challengeId,
    'X-Assessment-Install-Id': installId,
    'X-Assessment-Device-Proof': deviceProof,
  };
}

export class DeviceProofRelay {
  private readonly originUrl: URL;
  private readonly sessionId: string;
  private readonly options: BrokerDeviceProofRelayOptions;

  constructor(options: BrokerDeviceProofRelayOptions) {
    if (!CLEAN_ORIGIN.test(options.origin)) {
      throw new Error(
        `Invalid fixed Git backend origin: "${options.origin}". Must be protocol://host without paths or query.`,
      );
    }
    const origin = new URL(options.origin);
    if (!['http:', 'https:'].includes(origin.protocol) || origin.username || origin.password) {
      throw new Error('Invalid fixed Git backend origin protocol or credentials.');
    }
    this.originUrl = origin;
    this.sessionId = options.sessionId;
    this.options = options;
  }

  get fixedOrigin(): string {
    return this.originUrl.origin;
  }

  get targetSessionId(): string {
    return this.sessionId;
  }

  /**
   * Processes an incoming VM channel frame for the 'git' stream, validates policy,
   * injects host-custodied device proof and bearer token, dispatches to the fixed
   * backend, sanitizes the response, and returns the response frame.
   */
  async handleVmGitRequest(env: VmEnvelope): Promise<RelayOutcome> {
    const reqId = env.id;

    // Fail-closed envelope validation
    if ((env as { v: unknown }).v !== 1 || (env as { s: unknown }).s !== 'git') {
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: 400,
          contentType: 'text/plain',
          bodyBase64: Buffer.from('400 Bad Request: Invalid stream or envelope version').toString(
            'base64',
          ),
        },
      };
    }

    if (env.t !== 'git-request') {
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: 400,
          contentType: 'text/plain',
          bodyBase64: Buffer.from('400 Bad Request: Expected git-request frame').toString('base64'),
        },
      };
    }

    // Inspect if client attempted to pass forbidden credentials in the payload
    for (const forbidden of FORBIDDEN_CLIENT_HEADER_KEYS) {
      if (env[forbidden] !== undefined) {
        return {
          ok: false,
          envelope: {
            v: 1,
            s: 'git',
            id: reqId,
            t: 'git-response',
            statusCode: 403,
            contentType: 'text/plain',
            bodyBase64: Buffer.from('403 Forbidden: Client supplied privileged header').toString(
              'base64',
            ),
          },
        };
      }
    }

    const route = typeof env['route'] === 'string' ? env['route'] : '';
    if (!GIT_ROUTES.includes(route as GitRoute)) {
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: 403,
          contentType: 'text/plain',
          bodyBase64: Buffer.from('403 Forbidden: Route not allowlisted').toString('base64'),
        },
      };
    }

    const method = env['method'];
    if (route.startsWith('info/refs') && method !== 'GET') {
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: 405,
          contentType: 'text/plain',
          bodyBase64: Buffer.from('405 Method Not Allowed: info/refs requires GET').toString(
            'base64',
          ),
        },
      };
    }

    if ((route === 'git-upload-pack' || route === 'git-receive-pack') && method !== 'POST') {
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: 405,
          contentType: 'text/plain',
          bodyBase64: Buffer.from(`405 Method Not Allowed: ${route} requires POST`).toString(
            'base64',
          ),
        },
      };
    }

    // Decode body if present and verify size
    let reqBody = Buffer.alloc(0);
    if (typeof env['bodyBase64'] === 'string') {
      try {
        reqBody = Buffer.from(env['bodyBase64'], 'base64');
      } catch {
        return {
          ok: false,
          envelope: {
            v: 1,
            s: 'git',
            id: reqId,
            t: 'git-response',
            statusCode: 400,
            contentType: 'text/plain',
            bodyBase64: Buffer.from('400 Bad Request: Invalid Base64 payload').toString('base64'),
          },
        };
      }
    }

    if (reqBody.byteLength > MAX_VM_FRAME_BYTES) {
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: 413,
          contentType: 'text/plain',
          bodyBase64: Buffer.from('413 Payload Too Large: Frame size limit exceeded').toString(
            'base64',
          ),
        },
      };
    }

    // Retrieve host-custodied device proof headers
    const proofResult = await this.options.proof.proofHeaders(this.sessionId);
    if (!proofResult.ok) {
      const statusCode = proofResult.failure.kind === 'session-ended' ? 401 : 503;
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode,
          contentType: 'text/plain',
          bodyBase64: Buffer.from(
            `Git relay error: device proof unavailable (${proofResult.failure.kind})`,
          ).toString('base64'),
        },
      };
    }

    const challengeId = proofResult.headers['X-Assessment-Challenge-Id'];
    const installId = proofResult.headers['X-Assessment-Install-Id'];
    const deviceProof = proofResult.headers['X-Assessment-Device-Proof'];

    if (!challengeId.trim() || !installId.trim() || !deviceProof.trim()) {
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: 503,
          contentType: 'text/plain',
          bodyBase64: Buffer.from('Git relay error: invalid device proof headers').toString(
            'base64',
          ),
        },
      };
    }

    // Retrieve session bearer token
    let bearerToken: string;
    try {
      bearerToken = await this.options.credentials.token(60_000);
    } catch {
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: 401,
          contentType: 'text/plain',
          bodyBase64: Buffer.from('Git relay error: session bearer unavailable').toString('base64'),
        },
      };
    }

    if (!bearerToken.trim() || /[\r\n]/.test(bearerToken)) {
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: 401,
          contentType: 'text/plain',
          bodyBase64: Buffer.from('Git relay error: invalid session bearer').toString('base64'),
        },
      };
    }

    // Construct fixed destination URL
    const targetPath = `${API_PREFIX}/assessment/git/${this.sessionId}/repo.git/${route}`;
    const targetUrl = new URL(targetPath, this.originUrl);

    // Prepare headers for upstream backend request
    const upstreamHeaders: Record<string, string | number> = buildUpstreamHeaders(
      bearerToken,
      challengeId,
      installId,
      deviceProof,
    );
    upstreamHeaders.connection = 'close';
    upstreamHeaders.host = targetUrl.host;

    const routeHeaders = GIT_UPSTREAM_ROUTE_HEADERS[route];
    if (!routeHeaders) {
      throw new Error(`Missing upstream headers for allowlisted Git route: ${route}`);
    }
    upstreamHeaders.accept = routeHeaders.accept;
    if (routeHeaders.contentType) {
      upstreamHeaders['content-type'] = routeHeaders.contentType;
    }

    let pushTrigger: string | undefined;
    if (route === 'git-receive-pack' && method === 'POST') {
      pushTrigger = this.options.pushTriggerProvider
        ? this.options.pushTriggerProvider()
        : 'STUDENT';
      upstreamHeaders['X-Assessment-Push-Trigger'] = pushTrigger;
    }

    if (reqBody.byteLength > 0) {
      upstreamHeaders['content-length'] = reqBody.byteLength;
    }

    // Dispatch request to upstream HTTP gateway
    const timeoutMs = this.options.timeoutMs ?? 30_000;
    const transport = targetUrl.protocol === 'https:' ? httpsRequest : httpRequest;

    try {
      const response = await new Promise<{
        statusCode: number;
        contentType?: string | undefined;
        body: Buffer;
      }>((resolve, reject) => {
        const clientReq = transport(
          {
            protocol: targetUrl.protocol,
            hostname: targetUrl.hostname,
            port: targetUrl.port || undefined,
            method: method as string,
            path: `${targetUrl.pathname}${targetUrl.search}`,
            headers: upstreamHeaders,
            timeout: timeoutMs,
          },
          (res) => {
            const chunks: Buffer[] = [];
            res.on('data', (chunk: Buffer) => chunks.push(chunk));
            res.on('end', () => {
              const resContentType =
                typeof res.headers['content-type'] === 'string'
                  ? res.headers['content-type']
                  : undefined;
              resolve({
                statusCode: res.statusCode ?? 502,
                contentType: resContentType,
                body: Buffer.concat(chunks),
              });
            });
          },
        );

        clientReq.on('timeout', () => {
          clientReq.destroy(new Error('Gateway request timed out'));
        });

        clientReq.on('error', (err) => {
          reject(err);
        });

        if (reqBody.byteLength > 0) {
          clientReq.write(reqBody);
        }
        clientReq.end();
      });

      // Token Non-Leakage Invariant Check:
      // Verify that response body does not accidentally contain bearerToken or deviceProof
      let sanitizedBody = response.body;
      const rawBodyText = response.body.toString('utf8');
      if (rawBodyText.includes(bearerToken) || rawBodyText.includes(deviceProof)) {
        sanitizedBody = Buffer.from(
          '502 Bad Gateway: Upstream response contained sensitive tokens (redacted)',
        );
      }

      return {
        ok: response.statusCode >= 200 && response.statusCode < 300,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: response.statusCode,
          ...(response.contentType ? { contentType: response.contentType } : {}),
          bodyBase64: sanitizedBody.toString('base64'),
        },
        injectedHeaders: {
          authorization: `Bearer ${bearerToken}`,
          deviceProof,
          installId,
          challengeId,
          ...(pushTrigger ? { pushTrigger } : {}),
        },
      };
    } catch {
      return {
        ok: false,
        envelope: {
          v: 1,
          s: 'git',
          id: reqId,
          t: 'git-response',
          statusCode: 503,
          contentType: 'text/plain',
          bodyBase64: Buffer.from('503 Service Unavailable: Gateway upstream unreachable').toString(
            'base64',
          ),
        },
      };
    }
  }
}
