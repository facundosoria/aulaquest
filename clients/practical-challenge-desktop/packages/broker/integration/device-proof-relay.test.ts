import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { DeviceProofBridge, SessionTokenAccessor } from '@tpi/core';
import { buildUpstreamHeaders, DeviceProofRelay } from './device-proof-relay';
import { MockGatewayAdapter } from './mock-gateway-adapter';
import { FakeGuestAdapter } from './fake-guest-adapter';

const TEST_SESSION_ID = '00000000-0000-4000-8000-000000000001';
const TEST_BEARER = 'secret-bearer-token-12345';
const TEST_PROOF = 'ed25519-proof-signature-abcdef';
const TEST_INSTALL_ID = 'install-node-uuid-999';
const TEST_CHALLENGE_ID = 'challenge-nonce-777';

function decodeBody(envelope: Record<string, unknown>): string {
  const bodyBase64 = envelope['bodyBase64'];
  return Buffer.from(typeof bodyBase64 === 'string' ? bodyBase64 : '', 'base64').toString('utf8');
}

describe('DeviceProofRelay Integration', () => {
  it('uses the canonical Authorization header name for the gateway', () => {
    const headers = buildUpstreamHeaders(
      TEST_BEARER,
      TEST_CHALLENGE_ID,
      TEST_INSTALL_ID,
      TEST_PROOF,
    );
    expect(headers.Authorization).toBe(`Bearer ${TEST_BEARER}`);
    expect(headers.authorization).toBeUndefined();
  });

  let gateway: MockGatewayAdapter;
  let credentials: SessionTokenAccessor;
  let proof: DeviceProofBridge;
  let relay: DeviceProofRelay;
  let guest: FakeGuestAdapter;

  beforeEach(async () => {
    gateway = new MockGatewayAdapter({
      sessionId: TEST_SESSION_ID,
      expectedBearer: TEST_BEARER,
      expectedProof: TEST_PROOF,
      expectedInstallId: TEST_INSTALL_ID,
      expectedChallengeId: TEST_CHALLENGE_ID,
    });
    await gateway.start();

    credentials = {
      token: () => Promise.resolve(TEST_BEARER),
    };

    proof = {
      signerReady: () => Promise.resolve(true),
      proofHeaders: () =>
        Promise.resolve({
          ok: true,
          headers: {
            'X-Assessment-Challenge-Id': TEST_CHALLENGE_ID,
            'X-Assessment-Install-Id': TEST_INSTALL_ID,
            'X-Assessment-Device-Proof': TEST_PROOF,
          },
        }),
    };

    relay = new DeviceProofRelay({
      origin: gateway.baseUrl(),
      sessionId: TEST_SESSION_ID,
      credentials,
      proof,
    });

    guest = new FakeGuestAdapter(relay);
  });

  afterEach(async () => {
    await gateway.stop();
  });

  describe('Proof Injection & Upstream Contract', () => {
    it('injects device proof, install ID, challenge ID, bearer token, and contract version to upstream gateway', async () => {
      const response = await guest.requestUploadPackAdvertisement();
      expect(response.statusCode).toBe(200);

      const recorded = gateway.getRecordedRequests();
      expect(recorded.length).toBe(1);

      const req = recorded[0];
      expect(req).toBeDefined();
      if (!req) return;
      expect(req.method).toBe('GET');
      expect(req.url).toBe(
        `/api/practical-challenge/assessment/git/${TEST_SESSION_ID}/repo.git/info/refs?service=git-upload-pack`,
      );
      expect(req.headers['authorization']).toBe(`Bearer ${TEST_BEARER}`);
      expect(req.headers['x-assessment-contract']).toBe('1.0');
      expect(req.headers['x-assessment-device-proof']).toBe(TEST_PROOF);
      expect(req.headers['x-assessment-install-id']).toBe(TEST_INSTALL_ID);
      expect(req.headers['x-assessment-challenge-id']).toBe(TEST_CHALLENGE_ID);
    });

    it('injects X-Assessment-Push-Trigger for git-receive-pack operations', async () => {
      let currentTrigger: 'STUDENT' | 'AUTO_PERIODIC' | 'SUBMIT' = 'AUTO_PERIODIC';

      const customRelay = new DeviceProofRelay({
        origin: gateway.baseUrl(),
        sessionId: TEST_SESSION_ID,
        credentials,
        proof,
        pushTriggerProvider: () => currentTrigger,
      });
      const customGuest = new FakeGuestAdapter(customRelay);

      await customGuest.pushPack(Buffer.from('0000'));
      let recorded = gateway.getRecordedRequests();
      const firstRequest = recorded[0];
      expect(firstRequest).toBeDefined();
      if (!firstRequest) return;
      expect(firstRequest.headers['x-assessment-push-trigger']).toBe('AUTO_PERIODIC');

      gateway.clearRecordedRequests();
      currentTrigger = 'SUBMIT';
      await customGuest.pushPack(Buffer.from('0000'));
      recorded = gateway.getRecordedRequests();
      const secondRequest = recorded[0];
      expect(secondRequest).toBeDefined();
      if (!secondRequest) return;
      expect(secondRequest.headers['x-assessment-push-trigger']).toBe('SUBMIT');
    });

    it('derives exact Git Smart HTTP headers from the allowlisted route', async () => {
      await guest.requestUploadPackAdvertisement();
      await guest.sendGitRequest('git-upload-pack', 'POST', {
        bodyBase64: Buffer.from('0000').toString('base64'),
        contentType: 'text/plain',
      });
      await guest.requestReceivePackAdvertisement();
      await guest.sendGitRequest('git-receive-pack', 'POST', {
        bodyBase64: Buffer.from('0000').toString('base64'),
        contentType: 'application/json',
      });

      const recorded = gateway.getRecordedRequests();
      expect(recorded).toHaveLength(4);
      expect(
        recorded.map((request) => ({
          method: request.method,
          url: request.url,
          accept: request.headers['accept'],
          contentType: request.headers['content-type'],
        })),
      ).toEqual([
        {
          method: 'GET',
          url: `/api/practical-challenge/assessment/git/${TEST_SESSION_ID}/repo.git/info/refs?service=git-upload-pack`,
          accept: 'application/x-git-upload-pack-advertisement',
          contentType: undefined,
        },
        {
          method: 'POST',
          url: `/api/practical-challenge/assessment/git/${TEST_SESSION_ID}/repo.git/git-upload-pack`,
          accept: 'application/x-git-upload-pack-result',
          contentType: 'application/x-git-upload-pack-request',
        },
        {
          method: 'GET',
          url: `/api/practical-challenge/assessment/git/${TEST_SESSION_ID}/repo.git/info/refs?service=git-receive-pack`,
          accept: 'application/x-git-receive-pack-advertisement',
          contentType: undefined,
        },
        {
          method: 'POST',
          url: `/api/practical-challenge/assessment/git/${TEST_SESSION_ID}/repo.git/git-receive-pack`,
          accept: 'application/x-git-receive-pack-result',
          contentType: 'application/x-git-receive-pack-request',
        },
      ]);
    });
  });

  describe('Token Non-Leakage & Isolation', () => {
    it('never includes bearer token, proof signature, or install id in guest response frame', async () => {
      const response = await guest.requestUploadPackAdvertisement();
      const stringified = JSON.stringify(response);

      expect(stringified).not.toContain(TEST_BEARER);
      expect(stringified).not.toContain(TEST_PROOF);
      expect(stringified).not.toContain(TEST_INSTALL_ID);
    });

    it('rejects guest request immediately if guest attempts to pass privileged headers', async () => {
      const response = await guest.sendGitRequest('info/refs?service=git-upload-pack', 'GET', {
        tamperedHeader: {
          authorization: 'Bearer malicious-token',
        },
      });

      expect(response.statusCode).toBe(403);
      // Ensure request never reached the upstream gateway
      expect(gateway.getRecordedRequests().length).toBe(0);
    });

    it('rejects guest request if guest attempts to forge device proof headers', async () => {
      const response = await guest.sendGitRequest('info/refs?service=git-upload-pack', 'GET', {
        tamperedHeader: {
          'x-assessment-device-proof': 'fake-proof',
        },
      });

      expect(response.statusCode).toBe(403);
      expect(gateway.getRecordedRequests().length).toBe(0);
    });

    it('sanitizes response and redacts body if upstream accidentally echoes sensitive tokens', async () => {
      gateway.customHandler = (_req, res) => {
        res.writeHead(500, { 'content-type': 'text/plain' });
        // Simulating a broken upstream that leaks the bearer or proof in an error traceback
        res.end(`Internal Error: Failed with token ${TEST_BEARER} and proof ${TEST_PROOF}`);
        return true;
      };

      const response = await guest.requestUploadPackAdvertisement();
      const decodedBody = decodeBody(response);

      expect(decodedBody).not.toContain(TEST_BEARER);
      expect(decodedBody).not.toContain(TEST_PROOF);
      expect(decodedBody).toContain('redacted');
    });

    it('handles session expiration cleanly without disclosing tokens or internal state', async () => {
      const endedProof: DeviceProofBridge = {
        signerReady: () => Promise.resolve(false),
        proofHeaders: () =>
          Promise.resolve({
            ok: false,
            failure: { kind: 'session-ended' },
          }),
      };

      const relayExpired = new DeviceProofRelay({
        origin: gateway.baseUrl(),
        sessionId: TEST_SESSION_ID,
        credentials,
        proof: endedProof,
      });
      const guestExpired = new FakeGuestAdapter(relayExpired);

      const response = await guestExpired.requestUploadPackAdvertisement();
      expect(response.statusCode).toBe(401);
      const decoded = decodeBody(response);
      expect(decoded).not.toContain(TEST_BEARER);
      expect(decoded).toContain('device proof unavailable');
    });

    it('handles absent signer gracefully fail-closed with 503', async () => {
      const absentProof: DeviceProofBridge = {
        signerReady: () => Promise.resolve(false),
        proofHeaders: () =>
          Promise.resolve({
            ok: false,
            failure: { kind: 'signer-absent' },
          }),
      };

      const relayAbsent = new DeviceProofRelay({
        origin: gateway.baseUrl(),
        sessionId: TEST_SESSION_ID,
        credentials,
        proof: absentProof,
      });
      const guestAbsent = new FakeGuestAdapter(relayAbsent);

      const response = await guestAbsent.requestUploadPackAdvertisement();
      expect(response.statusCode).toBe(503);
      const decoded = decodeBody(response);
      expect(decoded).not.toContain(TEST_BEARER);
      expect(decoded).toContain('signer-absent');
    });
  });

  describe('Mock Gateway / Guest Exchange Protocol', () => {
    it('successfully completes git-upload-pack packfile exchange', async () => {
      const packfileReq = Buffer.from(
        '0032want 0123456789abcdef0123456789abcdef01234567\n00000009done\n',
      );
      const response = await guest.uploadPack(packfileReq);

      expect(response.statusCode).toBe(200);
      expect(response['contentType']).toBe('application/x-git-upload-pack-result');
      const body = decodeBody(response);
      expect(body).toContain('PACK');
    });

    it('successfully completes git-receive-pack push exchange', async () => {
      const pushReq = Buffer.from(
        '003b0000000000000000 0123456789abcdef refs/heads/main\0report-status\n0000',
      );
      const response = await guest.pushPack(pushReq);

      expect(response.statusCode).toBe(200);
      expect(response['contentType']).toBe('application/x-git-receive-pack-result');
      const body = decodeBody(response);
      expect(body).toContain('unpack ok');
    });
  });

  describe('Fixed Destination & Route Policy', () => {
    it('rejects routes outside the allowlisted GIT_ROUTES', async () => {
      const badRoutes = [
        'info/refs?service=git-malicious',
        'admin/delete',
        '../repo.git',
        '../../../etc/passwd',
        'info/refs',
        'git-upload-pack-extra',
      ];

      for (const route of badRoutes) {
        const response = await guest.sendGitRequest(route, 'GET');
        expect(response.statusCode).toBe(403);
      }
      expect(gateway.getRecordedRequests().length).toBe(0);
    });

    it('enforces correct HTTP method per route', async () => {
      // info/refs requires GET
      const res1 = await guest.sendGitRequest('info/refs?service=git-upload-pack', 'POST');
      expect(res1.statusCode).toBe(405);

      // git-upload-pack requires POST
      const res2 = await guest.sendGitRequest('git-upload-pack', 'GET');
      expect(res2.statusCode).toBe(405);

      // git-receive-pack requires POST
      const res3 = await guest.sendGitRequest('git-receive-pack', 'GET');
      expect(res3.statusCode).toBe(405);
    });

    it('enforces frame payload limit (fail-closed on > 512 KiB payload)', async () => {
      const giantBody = Buffer.alloc(512 * 1024 + 10, 'A');
      const response = await guest.uploadPack(giantBody);
      expect(response.statusCode).toBe(413);
      expect(gateway.getRecordedRequests().length).toBe(0);
    });

    it('rejects constructor options with invalid or dynamic origins', () => {
      expect(
        () =>
          new DeviceProofRelay({
            origin: 'ftp://bad-proto.com',
            sessionId: TEST_SESSION_ID,
            credentials,
            proof,
          }),
      ).toThrow('Invalid fixed Git backend origin');

      expect(
        () =>
          new DeviceProofRelay({
            origin: 'http://user:pass@host.com',
            sessionId: TEST_SESSION_ID,
            credentials,
            proof,
          }),
      ).toThrow('Invalid fixed Git backend origin');

      expect(
        () =>
          new DeviceProofRelay({
            origin: 'http://host.com/with/path',
            sessionId: TEST_SESSION_ID,
            credentials,
            proof,
          }),
      ).toThrow('Invalid fixed Git backend origin');
    });
  });
});
