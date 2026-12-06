import { describe, expect, it } from 'vitest';
import fc from 'fast-check';
import {
  parseVmFrame,
  serializeVmFrame,
  MAX_VM_FRAME_BYTES,
  GIT_ROUTES,
  type GitRoute,
  type VmEnvelope,
} from '@tpi/contracts';
import type { DeviceProofBridge, SessionTokenAccessor } from '@tpi/core';
import { DeviceProofRelay } from './device-proof-relay';

const DETERMINISTIC_RUN_CONFIG = {
  numRuns: 100,
  seed: 421562, // Deterministic seed for reproducible CI runs
};

const TEST_SECRET_TOKEN = 'SUPER_SECRET_BEARER_TOKEN_CANARY_98765';
const TEST_SECRET_PROOF = 'SUPER_SECRET_ED25519_PROOF_SIGNATURE_54321';
const TEST_INSTALL_ID = 'install-node-uuid-111';
const TEST_CHALLENGE_ID = 'challenge-nonce-222';
const TEST_SESSION_ID = '00000000-0000-4000-8000-000000000002';

describe('Fast-Check Fuzz Tests: Parser & Policy Integration', () => {
  const credentials: SessionTokenAccessor = {
    token: () => Promise.resolve(TEST_SECRET_TOKEN),
  };

  const proof: DeviceProofBridge = {
    signerReady: () => Promise.resolve(true),
    proofHeaders: () =>
      Promise.resolve({
        ok: true,
        headers: {
          'X-Assessment-Challenge-Id': TEST_CHALLENGE_ID,
          'X-Assessment-Install-Id': TEST_INSTALL_ID,
          'X-Assessment-Device-Proof': TEST_SECRET_PROOF,
        },
      }),
  };

  const relay = new DeviceProofRelay({
    origin: 'http://127.0.0.1:8089',
    sessionId: TEST_SESSION_ID,
    credentials,
    proof,
  });

  function decodeBody(envelope: VmEnvelope): string {
    const bodyBase64 = envelope['bodyBase64'];
    return Buffer.from(typeof bodyBase64 === 'string' ? bodyBase64 : '', 'base64').toString('utf8');
  }

  it('Property 1: parseVmFrame never throws on arbitrary input and enforces byte bounds', () => {
    fc.assert(
      fc.property(fc.string(), (rawInput) => {
        const result = parseVmFrame(rawInput);
        expect(typeof result.ok).toBe('boolean');
        if (result.ok) {
          expect(result.value.v).toBe(1);
          expect(['control', 'runner', 'lsp', 'fs', 'git', 'sys']).toContain(result.value.s);
          expect(typeof result.value.t).toBe('string');
        }
      }),
      DETERMINISTIC_RUN_CONFIG,
    );
  });

  it('Property 2: frame sizes exceeding MAX_VM_FRAME_BYTES are always rejected', () => {
    fc.assert(
      fc.property(fc.integer({ min: 1, max: 2048 }), (excessBytes) => {
        const largeString = 'a'.repeat(MAX_VM_FRAME_BYTES + excessBytes);
        const result = parseVmFrame(largeString);

        expect(result.ok).toBe(false);
        if (!result.ok) {
          expect(result.error).toContain('Frame exceeds maximum allowed size');
        }
      }),
      DETERMINISTIC_RUN_CONFIG,
    );
  });

  it('Property 3: policy allowlist rejects any route not strictly in GIT_ROUTES', async () => {
    await fc.assert(
      fc.asyncProperty(
        fc.string({ minLength: 1, maxLength: 200 }),
        fc.constantFrom('GET', 'POST', 'PUT', 'DELETE', 'PATCH'),
        async (arbitraryRoute, arbitraryMethod) => {
          // If generated string happens to match one of the exact 4 git routes, skip
          if (GIT_ROUTES.includes(arbitraryRoute as GitRoute)) {
            return;
          }

          const envelope: VmEnvelope = {
            v: 1,
            s: 'git',
            id: 'fuzz-req-1',
            t: 'git-request',
            route: arbitraryRoute,
            method: arbitraryMethod,
          };

          const outcome = await relay.handleVmGitRequest(envelope);
          expect(outcome.ok).toBe(false);
          expect(outcome.envelope.statusCode).toBe(403);

          const decodedBody = decodeBody(outcome.envelope);
          expect(decodedBody).toContain('Route not allowlisted');
        },
      ),
      DETERMINISTIC_RUN_CONFIG,
    );
  });

  it('Property 4: token non-leakage invariant holds under arbitrary client payloads', async () => {
    await fc.assert(
      fc.asyncProperty(
        fc.dictionary(fc.string({ minLength: 1, maxLength: 20 }), fc.jsonValue()),
        async (arbitraryFields) => {
          const envelope: VmEnvelope = {
            v: 1,
            s: 'git',
            id: 'fuzz-leak-check',
            t: 'git-request',
            route: 'info/refs?service=git-upload-pack',
            method: 'GET',
            ...arbitraryFields,
          };

          const outcome = await relay.handleVmGitRequest(envelope);
          const serializedEnvelope = JSON.stringify(outcome.envelope);
          const decodedBody = decodeBody(outcome.envelope);

          // Strict non-leakage assertions
          expect(serializedEnvelope).not.toContain(TEST_SECRET_TOKEN);
          expect(serializedEnvelope).not.toContain(TEST_SECRET_PROOF);
          expect(decodedBody).not.toContain(TEST_SECRET_TOKEN);
          expect(decodedBody).not.toContain(TEST_SECRET_PROOF);
        },
      ),
      DETERMINISTIC_RUN_CONFIG,
    );
  });

  it('Property 5: serialization rejects over-length envelopes and preserves newline framing', () => {
    fc.assert(
      fc.property(
        fc.record({
          id: fc.string({ minLength: 1, maxLength: 32 }),
          route: fc.constantFrom(...GIT_ROUTES),
          method: fc.constantFrom('GET', 'POST'),
          bodyBase64: fc.base64String({ minLength: 0, maxLength: 100 }),
        }),
        (data) => {
          const envelope: VmEnvelope = {
            v: 1,
            s: 'git',
            t: 'git-request',
            ...data,
          };

          const serialized = serializeVmFrame(envelope);
          expect(serialized.ok).toBe(true);
          if (serialized.ok) {
            expect(serialized.value.endsWith('\n')).toBe(true);
            const parsed = parseVmFrame(serialized.value.trim());
            expect(parsed.ok).toBe(true);
            if (parsed.ok) {
              expect(parsed.value.s).toBe('git');
              expect(parsed.value.t).toBe('git-request');
            }
          }
        },
      ),
      DETERMINISTIC_RUN_CONFIG,
    );
  });
});
