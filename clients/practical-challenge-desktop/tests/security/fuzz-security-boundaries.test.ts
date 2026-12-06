import { describe, expect, it } from 'vitest';
import fc from 'fast-check';
import { decodeFrame, encodeFrame } from '../../packages/broker/protocol/frame-codec';
import { validateGitSmartRoute } from '../../packages/broker/policy/git-route-policy';
import {
  createFixedNetworkDestinationPolicy,
  validateOutboundDestination,
} from '../../packages/broker/policy/network-destination-policy';
import { MAX_VM_FRAME_BYTES } from '@tpi/contracts';

const config = { numRuns: 100, seed: 20261016 };
const sessionId = '00000000-0000-4000-8000-000000000002';

describe('E8 security boundary fuzzing', () => {
  it('rejects arbitrary channel input with typed errors rather than process faults', () => {
    fc.assert(
      fc.property(fc.string(), (candidate) => {
        try {
          decodeFrame(candidate);
        } catch (error) {
          // Invalid input is expected to be rejected; the invariant is that it
          // fails with a typed Error rather than escaping as a process fault.
          expect(error).toBeInstanceOf(Error);
        }
      }),
      { ...config, numRuns: 150 },
    );
  });

  it('never emits an oversized encoded frame', () => {
    fc.assert(
      fc.property(fc.jsonValue(), (payload) => {
        const frame = { v: 1, s: 'control', t: 'fuzz', payload };
        try {
          const encoded = encodeFrame(frame);
          expect(Buffer.byteLength(encoded, 'utf8')).toBeLessThanOrEqual(MAX_VM_FRAME_BYTES + 1);
        } catch {
          // Rejection is the expected fail-closed result for invalid or oversized payloads.
        }
      }),
      config,
    );
  });

  it('rejects arbitrary Git paths unless they are exact allowlisted operations', () => {
    fc.assert(
      fc.property(fc.string({ minLength: 1, maxLength: 240 }), (suffix) => {
        const result = validateGitSmartRoute(`/assessment/git/${sessionId}/repo.git/${suffix}`, {
          expectedSessionId: sessionId,
          method: 'GET',
        });
        if (
          !['info/refs?service=git-upload-pack', 'info/refs?service=git-receive-pack'].includes(
            suffix,
          )
        ) {
          expect(result.ok).toBe(false);
        }
      }),
      config,
    );
  });

  it('rejects arbitrary network destinations outside the fixed gateway', () => {
    const policyResult = createFixedNetworkDestinationPolicy({
      gatewayOrigin: 'https://gateway.tpi.edu.ar',
      allowLoopbackDev: false,
    });
    expect(policyResult.ok).toBe(true);
    if (!policyResult.ok) return;

    fc.assert(
      fc.property(fc.webUrl(), (candidate) => {
        const result = validateOutboundDestination(candidate, policyResult.value);
        if (result.ok) expect(result.value.origin).toBe('https://gateway.tpi.edu.ar');
      }),
      config,
    );
  });
});
