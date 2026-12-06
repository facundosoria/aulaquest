import { describe, expect, it } from 'vitest';
import { MAX_VM_PORT_DATA_BYTES, vmEnvelopeSchema, vmPortFrameSchema } from './vm-channel';

const base = { v: 1, s: 'port', id: 'conn' };
describe('port channel schema', () => {
  it('accepts each bounded frame', () => {
    for (const frame of [
      { t: 'allow', ports: [4200, 5173] },
      { t: 'open', dir: 'to-guest', port: 4200 },
      { t: 'open', dir: 'to-host', target: 'egress' },
      { t: 'open-ack', ok: true },
      { t: 'open-ack', ok: false, reason: 'limit' },
      { t: 'data', b64: 'eA==' },
      { t: 'ack', bytes: 1024 },
      { t: 'close', reason: 'eof' },
    ])
      expect(vmPortFrameSchema.safeParse({ ...base, ...frame }).success).toBe(true);
  });
  it('fails closed for bad ports, targets, payloads and windows', () => {
    for (const frame of [
      { t: 'allow', ports: Array(9).fill(4200) },
      { t: 'open', dir: 'to-guest', port: 80 },
      { t: 'open', dir: 'to-host', target: 'arbitrary' },
      { t: 'data', b64: 'AAAA'.repeat(Math.ceil((MAX_VM_PORT_DATA_BYTES + 1) / 3)) },
      { t: 'data', b64: '%%%!' },
      { t: 'ack', bytes: 1024 * 1024 + 1 },
      { t: 'close', reason: 'unknown' },
    ])
      expect(vmEnvelopeSchema.safeParse({ ...base, ...frame }).success).toBe(false);
  });
});
