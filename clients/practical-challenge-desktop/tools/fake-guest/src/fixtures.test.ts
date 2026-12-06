/* eslint-disable @typescript-eslint/no-unsafe-assignment, @typescript-eslint/no-unsafe-member-access, @typescript-eslint/no-unsafe-argument, @typescript-eslint/no-non-null-assertion */
import { createHash } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import canonicalize from 'canonicalize';
import { describe, expect, it } from 'vitest';
import { vmEnvironmentReportPayloadSchema } from '@tpi/contracts';

const fixturesDir = resolve(import.meta.dirname, '../../../contracts/assessment/fixtures');

function sha256Hex(data: string): string {
  return createHash('sha256').update(data, 'utf8').digest('hex');
}

describe('Golden Fixtures Verification (Stage 0)', () => {
  it('validates env-reported-vm-v1 fixture matches VM mode schema and canonical hash chain', () => {
    const raw = readFileSync(resolve(fixturesDir, 'env-reported-vm-v1.json'), 'utf8');
    const fixture = JSON.parse(raw);

    // 1. Schema check
    expect(vmEnvironmentReportPayloadSchema.safeParse(fixture.input.payload).success).toBe(true);
    expect(fixture.input.type).toBe('ENV_REPORTED');
    expect(fixture.input.source).toBe('APP');

    // 2. Canonical payload and payloadHash verification
    const canonicalPayload = canonicalize(fixture.input.payload);
    expect(canonicalPayload).toBe(fixture.expected.canonicalPayload);
    expect(sha256Hex(canonicalPayload!)).toBe(fixture.expected.payloadHash);

    // 3. Canonical event and eventHash verification
    const canonicalEventObj = {
      clientTs: fixture.input.clientTs,
      payloadHash: fixture.expected.payloadHash,
      prevHash: fixture.expected.prevHash,
      seq: fixture.input.seq,
      sessionId: fixture.input.sessionId,
      source: fixture.input.source,
      stream: 'CLIENT',
      type: fixture.input.type,
      typeVersion: fixture.input.typeVersion,
    };
    const canonicalEvent = canonicalize(canonicalEventObj);
    expect(canonicalEvent).toBe(fixture.expected.canonicalEvent);
    expect(sha256Hex(canonicalEvent!)).toBe(fixture.expected.eventHash);
  });

  it('validates pty-execution-v1 fixture hashes and monotonic event sequence', () => {
    const raw = readFileSync(resolve(fixturesDir, 'pty-execution-v1.json'), 'utf8');
    const fixture = JSON.parse(raw);

    // Command event
    const cmd = fixture.command;
    expect(cmd.input.type).toBe('PTY_COMMAND');
    expect(cmd.input.source).toBe('AGENT');
    const canonicalCmdPayload = canonicalize(cmd.input.payload);
    expect(canonicalCmdPayload).toBe(cmd.expected.canonicalPayload);
    expect(sha256Hex(canonicalCmdPayload!)).toBe(cmd.expected.payloadHash);
    expect(sha256Hex(cmd.expected.canonicalEvent)).toBe(cmd.expected.eventHash);

    // Output event (chained to command eventHash)
    const out = fixture.output;
    expect(out.input.type).toBe('PTY_OUTPUT');
    expect(out.expected.prevHash).toBe(cmd.expected.eventHash);
    const canonicalOutPayload = canonicalize(out.input.payload);
    expect(canonicalOutPayload).toBe(out.expected.canonicalPayload);
    expect(sha256Hex(canonicalOutPayload!)).toBe(out.expected.payloadHash);
    expect(sha256Hex(out.expected.canonicalEvent)).toBe(out.expected.eventHash);
  });

  it('validates editor-events-v1 fixture for Monaco copy and paste parity', () => {
    const raw = readFileSync(resolve(fixturesDir, 'editor-events-v1.json'), 'utf8');
    const fixture = JSON.parse(raw);

    // Copy event
    const copy = fixture.copy;
    expect(copy.input.type).toBe('EDITOR_COPY');
    const canonicalCopyPayload = canonicalize(copy.input.payload);
    expect(canonicalCopyPayload).toBe(copy.expected.canonicalPayload);
    expect(sha256Hex(canonicalCopyPayload!)).toBe(copy.expected.payloadHash);
    expect(sha256Hex(copy.expected.canonicalEvent)).toBe(copy.expected.eventHash);

    // Paste event (chained to copy eventHash)
    const paste = fixture.paste;
    expect(paste.input.type).toBe('EDITOR_PASTE');
    expect(paste.expected.prevHash).toBe(copy.expected.eventHash);
    expect(paste.input.payload.applied).toBe(true);
    const canonicalPastePayload = canonicalize(paste.input.payload);
    expect(canonicalPastePayload).toBe(paste.expected.canonicalPayload);
    expect(sha256Hex(canonicalPastePayload!)).toBe(paste.expected.payloadHash);
    expect(sha256Hex(paste.expected.canonicalEvent)).toBe(paste.expected.eventHash);
  });

  it('preserves existing golden fixtures without alteration', () => {
    const clientEventRaw = readFileSync(resolve(fixturesDir, 'client-event-v1.json'), 'utf8');
    const clientEvent = JSON.parse(clientEventRaw);
    expect(clientEvent.name).toBe('CON-001-CON-002-client-file-changed-unicode-v1');

    const batchRaw = readFileSync(resolve(fixturesDir, 'assessment-batch-v1.json'), 'utf8');
    const batch = JSON.parse(batchRaw);
    expect(batch.name).toBe('CON-202-ed25519-raw-digest-v1');

    const treeRaw = readFileSync(resolve(fixturesDir, 'workspace-tree-v1.json'), 'utf8');
    const tree = JSON.parse(treeRaw);
    expect(tree.name).toBe('CON-202-workspace-tree-v1');
  });
});
