import { describe, expect, it } from 'vitest';

import {
  RUN_KINDS,
  RUN_TERMINATIONS,
  BUILD_OUTCOMES,
  EGRESS_ORIGINS,
  EGRESS_PROTOCOLS,
  type RunKind,
  type RunTermination,
  type BuildOutcome,
  type EgressOrigin,
  type EgressProtocol,
  type RunStartedEvent,
  type RunFinishedEvent,
  type EgressBlockedEvent,
} from './run-events';

describe('run-events', () => {
  describe('RUN_KINDS', () => {
    it('contains exactly BUILD, RUN, TEST', () => {
      expect([...RUN_KINDS]).toEqual(['BUILD', 'RUN', 'TEST']);
    });

    it('has 3 values', () => {
      expect(RUN_KINDS).toHaveLength(3);
    });

    it('contains BUILD', () => {
      expect(RUN_KINDS).toContain('BUILD');
    });

    it('contains RUN', () => {
      expect(RUN_KINDS).toContain('RUN');
    });

    it('contains TEST', () => {
      expect(RUN_KINDS).toContain('TEST');
    });

    it('does not contain unknown kinds', () => {
      expect(RUN_KINDS).not.toContain('COMPILE');
      expect(RUN_KINDS).not.toContain('PACKAGE');
    });
  });

  describe('RUN_TERMINATIONS', () => {
    it('contains exactly 5 values', () => {
      expect(RUN_TERMINATIONS).toHaveLength(5);
    });

    it('contains EXIT', () => {
      expect(RUN_TERMINATIONS).toContain('EXIT');
    });

    it('contains TIMEOUT', () => {
      expect(RUN_TERMINATIONS).toContain('TIMEOUT');
    });

    it('contains OOM', () => {
      expect(RUN_TERMINATIONS).toContain('OOM');
    });

    it('contains CANCELLED', () => {
      expect(RUN_TERMINATIONS).toContain('CANCELLED');
    });

    it('contains DAEMON_ERROR', () => {
      expect(RUN_TERMINATIONS).toContain('DAEMON_ERROR');
    });

    it('has all 5 expected values in order', () => {
      expect([...RUN_TERMINATIONS]).toEqual([
        'EXIT',
        'TIMEOUT',
        'OOM',
        'CANCELLED',
        'DAEMON_ERROR',
      ]);
    });
  });

  describe('BUILD_OUTCOMES', () => {
    it('contains exactly 11 values', () => {
      expect(BUILD_OUTCOMES).toHaveLength(11);
    });

    it('contains SUCCESS', () => {
      expect(BUILD_OUTCOMES).toContain('SUCCESS');
    });

    it('contains UP_TO_DATE', () => {
      expect(BUILD_OUTCOMES).toContain('UP_TO_DATE');
    });

    it('contains COMPILE_ERROR', () => {
      expect(BUILD_OUTCOMES).toContain('COMPILE_ERROR');
    });

    it('contains TEST_COMPILE_ERROR', () => {
      expect(BUILD_OUTCOMES).toContain('TEST_COMPILE_ERROR');
    });

    it('contains TEST_FAILED', () => {
      expect(BUILD_OUTCOMES).toContain('TEST_FAILED');
    });

    it('contains DEPENDENCY', () => {
      expect(BUILD_OUTCOMES).toContain('DEPENDENCY');
    });

    it('contains CANCELLED', () => {
      expect(BUILD_OUTCOMES).toContain('CANCELLED');
    });

    it('contains TIMEOUT', () => {
      expect(BUILD_OUTCOMES).toContain('TIMEOUT');
    });

    it('contains OOM', () => {
      expect(BUILD_OUTCOMES).toContain('OOM');
    });

    it('contains DAEMON_ERROR', () => {
      expect(BUILD_OUTCOMES).toContain('DAEMON_ERROR');
    });

    it('contains UNKNOWN', () => {
      expect(BUILD_OUTCOMES).toContain('UNKNOWN');
    });

    it('has all 11 expected values', () => {
      expect([...BUILD_OUTCOMES]).toEqual([
        'SUCCESS',
        'UP_TO_DATE',
        'COMPILE_ERROR',
        'TEST_COMPILE_ERROR',
        'TEST_FAILED',
        'DEPENDENCY',
        'CANCELLED',
        'TIMEOUT',
        'OOM',
        'DAEMON_ERROR',
        'UNKNOWN',
      ]);
    });
  });

  describe('EGRESS_ORIGINS', () => {
    it('contains exactly 2 values', () => {
      expect(EGRESS_ORIGINS).toHaveLength(2);
    });

    it('contains RUNNER', () => {
      expect(EGRESS_ORIGINS).toContain('RUNNER');
    });

    it('contains IDE', () => {
      expect(EGRESS_ORIGINS).toContain('IDE');
    });
  });

  describe('EGRESS_PROTOCOLS', () => {
    it('contains exactly 2 values', () => {
      expect(EGRESS_PROTOCOLS).toHaveLength(2);
    });

    it('contains tcp', () => {
      expect(EGRESS_PROTOCOLS).toContain('tcp');
    });

    it('contains http', () => {
      expect(EGRESS_PROTOCOLS).toContain('http');
    });
  });

  describe('RunStartedEvent', () => {
    it('has correct type', () => {
      const event: RunStartedEvent = {
        type: 'RUN_STARTED',
        typeVersion: 1,
        payload: {
          runId: 'run-1',
          kind: 'BUILD',
          toolchainAlias: 'maven',
          imageDigest: 'sha256:abc',
          command: 'mvn clean',
        },
      };
      expect(event.type).toBe('RUN_STARTED');
      expect(event.typeVersion).toBe(1);
    });

    it('has correct payload shape', () => {
      const event: RunStartedEvent = {
        type: 'RUN_STARTED',
        typeVersion: 1,
        payload: {
          runId: 'run-1',
          kind: 'RUN',
          toolchainAlias: 'gradle',
          imageDigest: 'sha256:def',
          command: './gradlew build',
        },
      };
      expect(event.payload.runId).toBe('run-1');
      expect(event.payload.kind).toBe('RUN');
      expect(event.payload.toolchainAlias).toBe('gradle');
      expect(event.payload.imageDigest).toBe('sha256:def');
      expect(event.payload.command).toBe('./gradlew build');
    });
  });

  describe('RunFinishedEvent', () => {
    it('has correct type', () => {
      const event: RunFinishedEvent = {
        type: 'RUN_FINISHED',
        typeVersion: 1,
        payload: {
          runId: 'run-1',
          kind: 'BUILD',
          toolchainAlias: 'maven',
          imageDigest: 'sha256:abc',
          command: 'mvn clean',
          exitCode: 0,
          durationMs: 1000,
          terminatedBy: 'EXIT',
        },
      };
      expect(event.type).toBe('RUN_FINISHED');
    });

    it('has nullable exitCode', () => {
      const event: RunFinishedEvent = {
        type: 'RUN_FINISHED',
        typeVersion: 1,
        payload: {
          runId: 'run-1',
          kind: 'BUILD',
          toolchainAlias: 'maven',
          imageDigest: 'sha256:abc',
          command: 'mvn clean',
          exitCode: null,
          durationMs: 1000,
          terminatedBy: 'DAEMON_ERROR',
        },
      };
      expect(event.payload.exitCode).toBeNull();
    });

    it('has optional testSummary', () => {
      const event: RunFinishedEvent = {
        type: 'RUN_FINISHED',
        typeVersion: 1,
        payload: {
          runId: 'run-1',
          kind: 'TEST',
          toolchainAlias: 'maven',
          imageDigest: 'sha256:abc',
          command: 'mvn test',
          exitCode: 1,
          durationMs: 2000,
          terminatedBy: 'EXIT',
          testSummary: { passed: 5, failed: 2, skipped: 1 },
        },
      };
      expect(event.payload.testSummary).toEqual({ passed: 5, failed: 2, skipped: 1 });
    });

    it('has optional build observation', () => {
      const event: RunFinishedEvent = {
        type: 'RUN_FINISHED',
        typeVersion: 1,
        payload: {
          runId: 'run-1',
          kind: 'BUILD',
          toolchainAlias: 'maven',
          imageDigest: 'sha256:abc',
          command: 'mvn clean',
          exitCode: 0,
          durationMs: 1000,
          terminatedBy: 'EXIT',
          build: {
            outcome: 'SUCCESS',
            lastGoal: 'compiler:3.13.0:compile',
            evidence: ['Compiled 5 files'],
          },
        },
      };
      expect(event.payload.build?.outcome).toBe('SUCCESS');
    });
  });

  describe('EgressBlockedEvent', () => {
    it('has correct type', () => {
      const event: EgressBlockedEvent = {
        type: 'EGRESS_BLOCKED',
        typeVersion: 1,
        payload: {
          origin: 'RUNNER',
          runId: 'run-1',
          destinationHost: 'example.com',
          destinationPort: 443,
          protocol: 'tcp',
          count: 3,
        },
      };
      expect(event.type).toBe('EGRESS_BLOCKED');
    });

    it('has optional runId', () => {
      const event: EgressBlockedEvent = {
        type: 'EGRESS_BLOCKED',
        typeVersion: 1,
        payload: {
          origin: 'IDE',
          destinationHost: 'api.github.com',
          destinationPort: 443,
          protocol: 'http',
          count: 1,
        },
      };
      expect(event.payload.runId).toBeUndefined();
    });
  });

  describe('type guards', () => {
    it('RunKind accepts valid values', () => {
      const kinds: RunKind[] = ['BUILD', 'RUN', 'TEST'];
      expect(kinds).toHaveLength(3);
    });

    it('RunTermination accepts valid values', () => {
      const terms: RunTermination[] = ['EXIT', 'TIMEOUT', 'OOM', 'CANCELLED', 'DAEMON_ERROR'];
      expect(terms).toHaveLength(5);
    });

    it('BuildOutcome accepts valid values', () => {
      const outcomes: BuildOutcome[] = [
        'SUCCESS',
        'UP_TO_DATE',
        'COMPILE_ERROR',
        'TEST_COMPILE_ERROR',
        'TEST_FAILED',
        'DEPENDENCY',
        'CANCELLED',
        'TIMEOUT',
        'OOM',
        'DAEMON_ERROR',
        'UNKNOWN',
      ];
      expect(outcomes).toHaveLength(11);
    });

    it('EgressOrigin accepts valid values', () => {
      const origins: EgressOrigin[] = ['RUNNER', 'IDE'];
      expect(origins).toHaveLength(2);
    });

    it('EgressProtocol accepts valid values', () => {
      const protocols: EgressProtocol[] = ['tcp', 'http'];
      expect(protocols).toHaveLength(2);
    });
  });
});
