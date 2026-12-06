import { describe, expect, it } from 'vitest';

import {
  ASSESSMENT_STREAMS,
  CLIENT_EVENT_SOURCES,
  CAPTURE_INTERRUPTED,
  CAPTURE_RESUMED,
  CAPTURE_HEALTH_TYPES,
  type AssessmentStream,
  type ClientEventSource,
  type CaptureHealthType,
  type CaptureHealthPayload,
  type ClientEventInput,
  type ClientEventEnvelope,
  type AssessmentBatch,
} from './assessment-events';

describe('assessment-events', () => {
  describe('ASSESSMENT_STREAMS', () => {
    it('contains exactly CLIENT and SERVER', () => {
      expect([...ASSESSMENT_STREAMS]).toEqual(['CLIENT', 'SERVER']);
    });

    it('has 2 values', () => {
      expect(ASSESSMENT_STREAMS).toHaveLength(2);
    });

    it('contains CLIENT', () => {
      expect(ASSESSMENT_STREAMS).toContain('CLIENT');
    });

    it('contains SERVER', () => {
      expect(ASSESSMENT_STREAMS).toContain('SERVER');
    });
  });

  describe('CLIENT_EVENT_SOURCES', () => {
    it('contains exactly 4 values', () => {
      expect(CLIENT_EVENT_SOURCES).toHaveLength(4);
    });

    it('contains AGENT', () => {
      expect(CLIENT_EVENT_SOURCES).toContain('AGENT');
    });

    it('contains APP', () => {
      expect(CLIENT_EVENT_SOURCES).toContain('APP');
    });

    it('contains IDE', () => {
      expect(CLIENT_EVENT_SOURCES).toContain('IDE');
    });

    it('contains RUNNER', () => {
      expect(CLIENT_EVENT_SOURCES).toContain('RUNNER');
    });

    it('has all 4 expected values in order', () => {
      expect([...CLIENT_EVENT_SOURCES]).toEqual(['AGENT', 'APP', 'IDE', 'RUNNER']);
    });
  });

  describe('CAPTURE_HEALTH_TYPES', () => {
    it('contains exactly 2 values', () => {
      expect(CAPTURE_HEALTH_TYPES).toHaveLength(2);
    });

    it('contains CAPTURE_INTERRUPTED', () => {
      expect(CAPTURE_HEALTH_TYPES).toContain('CAPTURE_INTERRUPTED');
    });

    it('contains CAPTURE_RESUMED', () => {
      expect(CAPTURE_HEALTH_TYPES).toContain('CAPTURE_RESUMED');
    });

    it('CAPTURE_INTERRUPTED is correct string', () => {
      expect(CAPTURE_INTERRUPTED).toBe('CAPTURE_INTERRUPTED');
    });

    it('CAPTURE_RESUMED is correct string', () => {
      expect(CAPTURE_RESUMED).toBe('CAPTURE_RESUMED');
    });
  });

  describe('CaptureHealthPayload', () => {
    it('has component and optional reason', () => {
      const payload: CaptureHealthPayload = {
        component: 'pty',
        reason: 'process exited',
      };
      expect(payload.component).toBe('pty');
      expect(payload.reason).toBe('process exited');
    });

    it('reason is optional', () => {
      const payload: CaptureHealthPayload = { component: 'pty' };
      expect(payload.reason).toBeUndefined();
    });
  });

  describe('ClientEventInput', () => {
    it('has all required fields', () => {
      const input: ClientEventInput = {
        eventId: 'evt-1',
        sessionId: 'sess-1',
        clientTs: '2024-01-01T00:00:00Z',
        type: 'FILE_CHANGED',
        typeVersion: 1,
        payload: { path: 'src/Main.java' },
        source: 'AGENT',
      };
      expect(input.eventId).toBe('evt-1');
      expect(input.sessionId).toBe('sess-1');
      expect(input.clientTs).toBe('2024-01-01T00:00:00Z');
      expect(input.type).toBe('FILE_CHANGED');
      expect(input.typeVersion).toBe(1);
      expect(input.source).toBe('AGENT');
    });
  });

  describe('ClientEventEnvelope', () => {
    it('extends ClientEventInput with backend fields', () => {
      const envelope: ClientEventEnvelope = {
        eventId: 'evt-1',
        sessionId: 'sess-1',
        clientTs: '2024-01-01T00:00:00Z',
        type: 'FILE_CHANGED',
        typeVersion: 1,
        payload: { path: 'src/Main.java' },
        source: 'AGENT',
        stream: 'CLIENT',
        seq: 1,
        payloadHash: 'hash-1',
        prevHash: 'hash-0',
        hash: 'hash-1',
      };
      expect(envelope.stream).toBe('CLIENT');
      expect(envelope.seq).toBe(1);
      expect(envelope.payloadHash).toBe('hash-1');
      expect(envelope.prevHash).toBe('hash-0');
      expect(envelope.hash).toBe('hash-1');
    });
  });

  describe('AssessmentBatch', () => {
    it('has all required fields', () => {
      const batch: AssessmentBatch = {
        batchId: 'batch-1',
        sessionId: 'sess-1',
        stream: 'CLIENT',
        firstSeq: 1,
        lastSeq: 10,
        events: [],
        prevReceiptHash: 'prev-0',
        clientSentAt: '2024-01-01T00:00:00Z',
        keyId: 'key-1',
        batchHash: 'batch-hash-1',
        signature: 'sig-1',
      };
      expect(batch.batchId).toBe('batch-1');
      expect(batch.stream).toBe('CLIENT');
      expect(batch.firstSeq).toBe(1);
      expect(batch.lastSeq).toBe(10);
      expect(batch.events).toEqual([]);
      expect(batch.prevReceiptHash).toBe('prev-0');
      expect(batch.clientSentAt).toBe('2024-01-01T00:00:00Z');
      expect(batch.keyId).toBe('key-1');
      expect(batch.batchHash).toBe('batch-hash-1');
      expect(batch.signature).toBe('sig-1');
    });

    it('has optional treeHash', () => {
      const batch: AssessmentBatch = {
        batchId: 'batch-1',
        sessionId: 'sess-1',
        stream: 'CLIENT',
        firstSeq: 1,
        lastSeq: 10,
        events: [],
        treeHash: 'tree-hash-1',
        prevReceiptHash: 'prev-0',
        clientSentAt: '2024-01-01T00:00:00Z',
        keyId: 'key-1',
        batchHash: 'batch-hash-1',
        signature: 'sig-1',
      };
      expect(batch.treeHash).toBe('tree-hash-1');
    });
  });

  describe('type guards', () => {
    it('AssessmentStream accepts valid values', () => {
      const streams: AssessmentStream[] = ['CLIENT', 'SERVER'];
      expect(streams).toHaveLength(2);
    });

    it('ClientEventSource accepts valid values', () => {
      const sources: ClientEventSource[] = ['AGENT', 'APP', 'IDE', 'RUNNER'];
      expect(sources).toHaveLength(4);
    });

    it('CaptureHealthType accepts valid values', () => {
      const types: CaptureHealthType[] = ['CAPTURE_INTERRUPTED', 'CAPTURE_RESUMED'];
      expect(types).toHaveLength(2);
    });
  });
});
