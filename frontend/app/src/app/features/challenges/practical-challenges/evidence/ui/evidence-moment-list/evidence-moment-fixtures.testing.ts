import type {
  EvidenceMoment,
  EvidenceMomentFacts,
  EvidencePhase,
} from '../../data-access/evidence-moments.models';
import type { TimelineItem } from '../../evidence-panel.models';

/** The instant the synthetic attempt starts at. */
export const TEST_START_MS = Date.parse('2026-10-20T06:00:00Z');

/** Facts of a moment with nothing known. */
export const NO_FACTS: EvidenceMomentFacts = {
  addedLines: null,
  removedLines: null,
  durationMs: null,
  operation: null,
  resolution: null,
  launchedBy: null,
  runKind: null,
  finished: null,
  count: null,
  steps: null,
  toolCalls: null,
  edits: null,
  commands: null,
  reads: null,
  turnReason: null,
};

/** A synthetic timeline event. */
export function testItem(eventId: string, overrides: Partial<TimelineItem> = {}): TimelineItem {
  return {
    eventId,
    sessionId: 'session-1',
    type: 'AI_REQUEST',
    serverTs: '2026-10-20T06:00:00Z',
    clientTs: null,
    confidence: 'ATTESTED',
    confidenceExplanation: '',
    confidenceReferences: [],
    source: 'SERVER',
    summary: '',
    payloadAvailable: true,
    payloadErased: false,
    flagCodes: [],
    ...overrides,
  };
}

/** What a test sets on a synthetic moment; the facts are completed with `NO_FACTS`. */
export type TestMomentOverrides = Omit<Partial<EvidenceMoment>, 'facts'> & {
  readonly facts?: Partial<EvidenceMomentFacts>;
};

/** A synthetic moment `minutes` after the start; its primary event has the same id. */
export function testMoment(
  id: string,
  minutes: number,
  overrides: TestMomentOverrides = {},
): EvidenceMoment {
  const startMs = TEST_START_MS + minutes * 60_000;
  const primary = overrides.primary === undefined ? testItem(id) : overrides.primary;
  return {
    id,
    kind: 'session',
    category: 'session',
    actor: 'system',
    startMs,
    endMs: startMs,
    primary,
    events: primary ? [primary] : [],
    gap: null,
    technical: false,
    subject: null,
    flagCodes: [],
    reviewFlagCodes: [],
    turnId: null,
    turnNumber: null,
    child: false,
    phaseId: 'p0',
    ...overrides,
    facts: { ...NO_FACTS, ...overrides.facts },
  };
}

/** A synthetic stretch of the attempt. */
export function testPhase(
  id: string,
  kind: EvidencePhase['kind'],
  fromMinute: number,
  toMinute: number,
  turnNumber: number | null = null,
): EvidencePhase {
  return {
    id,
    kind,
    turnNumber,
    startMs: TEST_START_MS + fromMinute * 60_000,
    endMs: TEST_START_MS + toMinute * 60_000,
  };
}
