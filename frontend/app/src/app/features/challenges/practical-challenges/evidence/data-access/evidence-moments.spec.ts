import { describe, expect, it } from 'vitest';

import type {
  EvidenceFlag,
  EvidenceGap,
  EvidenceSession,
  TimelineItem,
  TimelinePreview,
} from '../evidence-panel.models';
import type { AiUsage } from './evidence-ai-usage';
import {
  buildEvidenceProcess,
  filterMoments,
  momentCounts,
  momentMatches,
  momentOfEvent,
  momentsDuring,
  type EvidenceProcessInput,
} from './evidence-moments';
import type { EvidenceMoment, EvidenceMomentFilters } from './evidence-moments.models';

const BASE = Date.parse('2026-03-02T10:00:00.000Z');
const at = (seconds: number): number => BASE + seconds * 1000;
const iso = (seconds: number): string => new Date(at(seconds)).toISOString();

interface ItemOptions {
  readonly session?: string;
  readonly preview?: Partial<TimelinePreview> | null;
  readonly flags?: readonly string[];
}

/** One synthetic timeline item `seconds` after the base instant; the id defaults to the type. */
function item(type: string, seconds: number, id: string, options: ItemOptions = {}): TimelineItem {
  const preview =
    options.preview === undefined || options.preview === null
      ? null
      : {
          subject: null,
          detail: null,
          addedLines: null,
          removedLines: null,
          lines: null,
          characters: null,
          bytes: null,
          applied: null,
          ...options.preview,
        };
  return {
    eventId: id,
    sessionId: options.session ?? 's1',
    type,
    serverTs: iso(seconds),
    clientTs: iso(seconds),
    confidence: 'ATTESTED',
    confidenceExplanation: '',
    confidenceReferences: [],
    source: 'TEST',
    summary: `never read: ${type}`,
    payloadAvailable: true,
    payloadErased: false,
    flagCodes: options.flags ?? [],
    preview,
  };
}

const SESSION: EvidenceSession = {
  sessionId: 's1',
  state: 'CLOSED',
  startedAt: iso(0),
  endedAt: iso(600),
  chainVerdict: 'OK',
};

function input(
  items: readonly TimelineItem[],
  extra: Partial<EvidenceProcessInput> = {},
): EvidenceProcessInput {
  return {
    items,
    gaps: [],
    sessions: [SESSION],
    flags: [],
    aiUsage: null,
    nowMs: at(700),
    ...extra,
  };
}

function flag(code: string, category: string, ids: readonly string[] = []): EvidenceFlag {
  return { code, severity: 'LOW', category, evidenceEventIds: ids, detail: null };
}

const FILTERS: EvidenceMomentFilters = {
  category: 'all',
  query: '',
  showTechnical: false,
  signalsOnly: false,
};

const byId = (moments: readonly EvidenceMoment[], id: string): EvidenceMoment => {
  const found = moments.find(moment => moment.id === id);
  if (!found) throw new Error(`no moment ${id}`);
  return found;
};

const eventIds = (moment: EvidenceMoment): string[] => moment.events.map(event => event.eventId);

/** An agent turn with reads, an accepted edit, a command with its run, an answer and the applied edit. */
function agentTurnItems(): TimelineItem[] {
  const turn = 'T1';
  return [
    item('SESSION_STARTED', 0, 'started'),
    item('AI_REQUEST', 60, 'req', { preview: { turnId: turn } }),
    item('AI_TOOL_CALL', 61, 'r1', {
      preview: { turnId: turn, toolCallId: 'r1', toolKind: 'LIST', subject: '.' },
    }),
    item('AI_TOOL_CALL', 62, 'r2', {
      preview: { turnId: turn, toolCallId: 'r2', toolKind: 'READ', subject: 'src/a.ts' },
    }),
    item('AI_TOOL_CALL', 63, 'c3', {
      preview: {
        turnId: turn,
        toolCallId: 'c3',
        toolKind: 'EDIT',
        subject: 'src/a.ts',
        addedLines: 10,
        removedLines: 2,
      },
    }),
    item('AGENT_EDIT_PROPOSED', 64, 'prop', {
      preview: { turnId: turn, toolCallId: 'c3', subject: 'src/a.ts' },
    }),
    item('AGENT_EDIT_RESOLVED', 70, 'res', {
      preview: { turnId: turn, toolCallId: 'c3', subject: 'src/a.ts', detail: 'ACCEPTED' },
    }),
    item('APP_FOCUS_LOST', 70, 'lost1'),
    item('APP_FOCUS_GAINED', 75, 'gained1'),
    item('FILE_CHANGED', 72, 'fc', {
      preview: { subject: 'src/a.ts', detail: 'MODIFY', addedLines: 10, removedLines: 2 },
    }),
    item('AI_TOOL_CALL', 80, 'c4', {
      preview: { turnId: turn, toolCallId: 'c4', toolKind: 'COMMAND', subject: 'mvn test' },
    }),
    item('PTY_COMMAND', 81, 'pty4', {
      preview: {
        turnId: turn,
        toolCallId: 'c4',
        subject: 'tpi-run api -- mvn test',
        launchedBy: 'AGENT',
      },
    }),
    item('RUN_STARTED', 82, 'rs', {
      preview: { subject: 'mvn test', detail: 'TEST', launchedBy: 'AGENT' },
    }),
    item('RUN_FINISHED', 90, 'rf', { preview: { subject: 'mvn test', detail: 'TEST' } }),
    item('PTY_OUTPUT', 91, 'out'),
    item('AI_RESPONSE', 95, 'resp', { preview: { turnId: turn } }),
    item('AI_TURN_FINISHED', 96, 'fin', { preview: { turnId: turn } }),
    item('AGENT_EDIT_APPLIED', 100, 'applied1', { preview: { toolCallId: 'c3' } }),
  ];
}

describe('buildEvidenceProcess', () => {
  it('returns an empty model for an attempt without evidence', () => {
    const model = buildEvidenceProcess(input([], { sessions: [] }));
    expect(model.moments).toEqual([]);
    expect(model.phases).toEqual([]);
    expect(model.stats.sessionCount).toBe(0);
    expect(model.stats.firstStartMs).toBeNull();
    expect(model.stats.aiSteps).toBeNull();
    expect(model.stats.humanLines).toBeNull();
  });

  describe('an agent turn', () => {
    const aiUsage: AiUsage = {
      turns: [
        {
          turnId: 'T1',
          questionPreview: 'make a CRUD',
          reason: 'error',
          steps: 4,
          initiator: 'STUDENT',
        },
      ],
      codeOriginBreakdown: { humanLines: 12 },
    };
    const model = buildEvidenceProcess(input(agentTurnItems(), { aiUsage }));

    it('lists the turn with its question and the figures of what it did', () => {
      const turn = byId(model.moments, 'req');
      expect(turn.kind).toBe('turn');
      expect(turn.category).toBe('ai');
      expect(turn.actor).toBe('student');
      expect(turn.subject).toBe('make a CRUD');
      expect(turn.turnId).toBe('T1');
      expect(turn.turnNumber).toBe(1);
      expect(turn.child).toBe(false);
      expect(eventIds(turn)).toEqual(['req', 'resp', 'fin']);
      expect(turn.startMs).toBe(at(60));
      expect(turn.endMs).toBe(at(96));
      expect(turn.facts).toMatchObject({
        steps: 1,
        toolCalls: 4,
        edits: 1,
        commands: 1,
        reads: 2,
        turnReason: 'error',
      });
    });

    it('folds the consecutive reads into one technical moment', () => {
      const reads = byId(model.moments, 'r1');
      expect(reads.kind).toBe('agentReads');
      expect(reads.technical).toBe(true);
      expect(reads.child).toBe(true);
      expect(reads.turnNumber).toBe(1);
      expect(reads.subject).toBe('.');
      expect(reads.facts.count).toBe(2);
      expect(eventIds(reads)).toEqual(['r1', 'r2']);
    });

    it('folds the proposal, the resolution and the file change into the edit', () => {
      const edit = byId(model.moments, 'c3');
      expect(edit.kind).toBe('agentEdit');
      expect(edit.category).toBe('files');
      expect(edit.actor).toBe('agent');
      expect(edit.technical).toBe(false);
      expect(edit.child).toBe(true);
      expect(edit.subject).toBe('src/a.ts');
      expect(eventIds(edit)).toEqual(['c3', 'prop', 'res', 'fc']);
      expect(edit.facts).toMatchObject({
        addedLines: 10,
        removedLines: 2,
        resolution: 'ACCEPTED',
        operation: 'MODIFY',
        durationMs: 6000,
      });
    });

    it('folds the command, its run, its end and its output into one command', () => {
      const command = byId(model.moments, 'pty4');
      expect(command.kind).toBe('command');
      expect(command.category).toBe('terminal');
      expect(command.actor).toBe('agent');
      expect(command.technical).toBe(false);
      expect(command.primary?.eventId).toBe('pty4');
      expect(eventIds(command)).toEqual(['c4', 'pty4', 'rs', 'rf', 'out']);
      expect(command.facts).toMatchObject({
        launchedBy: 'AGENT',
        runKind: 'TEST',
        finished: true,
        durationMs: 8000,
      });
    });

    it('does not fold the edits the server applied into the agent edit', () => {
      const applied = byId(model.moments, 'applied1');
      expect(applied.kind).toBe('aiEvent');
      expect(applied.category).toBe('files');
      expect(applied.actor).toBe('server');
      expect(applied.child).toBe(false);
      expect(applied.turnId).toBeNull();
      expect(applied.facts.count).toBe(1);
      expect(byId(model.moments, 'c3').events.map(event => event.type)).not.toContain(
        'AGENT_EDIT_APPLIED',
      );
    });

    it('computes the stats from the evidence and the AI usage read', () => {
      expect(model.stats).toMatchObject({
        aiRequests: 1,
        aiFailedTurns: 1,
        aiSteps: 1,
        acceptedAgentEdits: 1,
        humanLines: 12,
        runs: 1,
        runsByAgent: 1,
        testRuns: 1,
        buildRuns: 0,
        serverRuns: 0,
        awayMs: 5000,
        awayCount: 1,
      });
    });

    it('groups the moments by phase, putting the children in the phase of their turn', () => {
      expect(model.phases.map(phase => phase.id)).toEqual(['start', 'turn-1', 'afterAi']);
      expect(byId(model.moments, 'started').phaseId).toBe('start');
      expect(byId(model.moments, 'req').phaseId).toBe('turn-1');
      expect(byId(model.moments, 'c3').phaseId).toBe('turn-1');
      expect(byId(model.moments, 'pty4').phaseId).toBe('turn-1');
      expect(byId(model.moments, 'lost1').phaseId).toBe('turn-1');
      expect(byId(model.moments, 'applied1').phaseId).toBe('afterAi');
      const turnPhase = model.phases.find(phase => phase.id === 'turn-1');
      expect(turnPhase).toMatchObject({ kind: 'turn', turnNumber: 1, startMs: at(60) });
    });

    it('lists what else happened during the turn without technical or focus moments', () => {
      const turn = byId(model.moments, 'req');
      expect(momentsDuring(model.moments, turn).map(moment => moment.id)).toEqual(['c3', 'pty4']);
    });
  });

  it('leaves an edit call without a proposal as a technical edit', () => {
    const model = buildEvidenceProcess(
      input([
        item('AI_REQUEST', 10, 'req', { preview: { turnId: 'T1' } }),
        item('AI_TOOL_CALL', 11, 'edit', {
          preview: { turnId: 'T1', toolCallId: 'edit', toolKind: 'EDIT', subject: 'a.ts' },
        }),
        item('AI_TURN_FINISHED', 12, 'fin', { preview: { turnId: 'T1' } }),
      ]),
    );
    const edit = byId(model.moments, 'edit');
    expect(edit.kind).toBe('agentEdit');
    expect(edit.technical).toBe(true);
    expect(edit.facts.resolution).toBeNull();
  });

  it('treats a request without a turn id and the answers after it as one tutor turn', () => {
    const aiUsage: AiUsage = {
      turns: [
        { turnId: 'T9', questionPreview: 'hello', reason: 'end', steps: 2, initiator: 'AGENT' },
      ],
    };
    const model = buildEvidenceProcess(
      input(
        [
          item('AI_REQUEST', 10, 'tq'),
          item('AI_RESPONSE', 12, 'tr'),
          item('AI_REQUEST', 50, 'aq', { preview: { turnId: 'T9' } }),
          item('AI_REJECTED', 55, 'rej'),
          item('AI_TURN_FINISHED', 60, 'af', { preview: { turnId: 'T9' } }),
        ],
        { aiUsage },
      ),
    );
    const tutor = byId(model.moments, 'tq');
    expect(tutor).toMatchObject({ kind: 'turn', turnNumber: 1, turnId: null, actor: 'student' });
    expect(eventIds(tutor)).toEqual(['tq', 'tr']);
    expect(tutor.facts.steps).toBe(1);
    const agent = byId(model.moments, 'aq');
    expect(agent).toMatchObject({
      kind: 'turn',
      turnNumber: 2,
      turnId: 'T9',
      actor: 'agent',
      subject: 'hello',
    });
    expect(eventIds(agent)).toEqual(['aq', 'rej', 'af']);
    expect(agent.facts).toMatchObject({ steps: 2, turnReason: 'end' });
    expect(model.stats.aiRequests).toBe(2);
    expect(model.stats.aiFailedTurns).toBe(0);
    expect(model.stats.aiSteps).toBe(3);
    expect(model.phases.map(phase => phase.id)).toContain('turn-2');
  });

  it('keeps the AI steps unknown when no turn tells them, and sums the known ones', () => {
    const unknown = buildEvidenceProcess(
      input([item('AI_REQUEST', 20, 'q1', { preview: { subject: 'x', turnId: 'T1' } })]),
    );
    expect(unknown.stats.aiRequests).toBe(1);
    expect(unknown.stats.aiSteps).toBeNull();

    const mixed = buildEvidenceProcess(
      input([
        item('AI_REQUEST', 10, 'tq'),
        item('AI_RESPONSE', 12, 'tr'),
        item('AI_REQUEST', 50, 'aq', { preview: { turnId: 'T9' } }),
      ]),
    );
    expect(mixed.moments.map(moment => moment.facts.steps)).toEqual([1, null]);
    expect(mixed.stats.aiSteps).toBe(1);
  });

  it('keeps a rejection outside any turn as an AI event', () => {
    const model = buildEvidenceProcess(input([item('AI_REJECTED', 20, 'rej')]));
    expect(byId(model.moments, 'rej')).toMatchObject({ kind: 'aiEvent', category: 'ai' });
  });

  describe('focus', () => {
    it('pairs a loss with the next gain of its session and counts the time away', () => {
      const model = buildEvidenceProcess(
        input([
          item('APP_FOCUS_LOST', 10, 'lost'),
          item('APP_FOCUS_GAINED', 40, 'gained'),
          item('APP_FOCUS_LOST', 100, 'lost2'),
          item('FILE_CHANGED', 130, 'fc', { preview: { subject: 'a.ts', detail: 'MODIFY' } }),
        ]),
      );
      const away = byId(model.moments, 'lost');
      expect(away).toMatchObject({ kind: 'focusAway', category: 'focus', technical: false });
      expect(eventIds(away)).toEqual(['lost', 'gained']);
      expect(away.endMs).toBe(at(40));
      expect(away.facts.durationMs).toBe(30_000);
      const open = byId(model.moments, 'lost2');
      expect(open.kind).toBe('focusAway');
      expect(eventIds(open)).toEqual(['lost2']);
      expect(open.endMs).toBe(at(130));
      expect(open.facts.durationMs).toBe(30_000);
      expect(model.stats.awayMs).toBe(60_000);
      expect(model.stats.awayCount).toBe(2);
    });

    it('bounds an open loss by the end of its own session', () => {
      const s2: EvidenceSession = {
        sessionId: 's2',
        state: 'CLOSED',
        startedAt: iso(300),
        endedAt: iso(900),
        chainVerdict: 'OK',
      };
      const model = buildEvidenceProcess(
        input(
          [
            item('APP_FOCUS_LOST', 100, 'lost', { session: 's1' }),
            item('FILE_CHANGED', 800, 'fc', {
              session: 's2',
              preview: { subject: 'a.ts', detail: 'MODIFY' },
            }),
          ],
          { sessions: [SESSION, s2] },
        ),
      );
      const away = byId(model.moments, 'lost');
      expect(away.endMs).toBe(at(600));
      expect(away.facts.durationMs).toBe(500_000);
      const fileChange = byId(model.moments, 'fc');
      expect(momentsDuring(model.moments, away).map(moment => moment.id)).not.toContain(
        fileChange.id,
      );
      expect(model.stats.awayMs).toBe(500_000);
      expect(model.stats.awayMs).toBeLessThanOrEqual(model.stats.sessionMs);
      expect(model.stats.awayMs / model.stats.sessionMs).toBeLessThanOrEqual(1);
    });

    it('never reports more time away than the session lasted', () => {
      const short: EvidenceSession = { ...SESSION, endedAt: iso(50) };
      const model = buildEvidenceProcess(
        input([item('APP_FOCUS_LOST', 10, 'lost'), item('APP_FOCUS_GAINED', 500, 'gained')], {
          sessions: [short],
        }),
      );
      expect(model.stats.awayMs).toBeLessThanOrEqual(model.stats.sessionMs);
    });

    it('leaves a gain that pairs with nothing as a technical focus event', () => {
      const model = buildEvidenceProcess(input([item('APP_FOCUS_GAINED', 5, 'gained')]));
      expect(byId(model.moments, 'gained')).toMatchObject({ kind: 'focusEvent', technical: true });
      expect(model.stats.awayCount).toBe(0);
    });

    it('does not pair a loss with the gain of another session', () => {
      const model = buildEvidenceProcess(
        input([
          item('APP_FOCUS_LOST', 10, 'lost', { session: 's1' }),
          item('APP_FOCUS_GAINED', 20, 'gained', { session: 's2' }),
        ]),
      );
      expect(byId(model.moments, 'lost').events).toHaveLength(1);
      expect(byId(model.moments, 'gained').kind).toBe('focusEvent');
    });
  });

  it('gathers the starter files of a session into one technical moment', () => {
    const model = buildEvidenceProcess(
      input([
        item('SESSION_STARTED', 0, 'started'),
        item('FILE_CHANGED', 2, 'st1', {
          preview: { subject: 'a.ts', detail: 'CREATE', addedLines: 10 },
        }),
        item('FILE_CHANGED', 3, 'st2', {
          preview: { subject: 'b.ts', detail: 'CREATE', addedLines: 20 },
        }),
        item('FILE_CHANGED', 4, 'st3', {
          preview: { subject: 'c.ts', detail: 'CREATE', addedLines: 5 },
        }),
        item('FILE_CHANGED', 50, 'edit', {
          preview: { subject: 'a.ts', detail: 'MODIFY', addedLines: 1 },
        }),
        item('FILE_CHANGED', 100, 'late', {
          preview: { subject: 'd.ts', detail: 'CREATE', addedLines: 7 },
        }),
      ]),
    );
    const starter = byId(model.moments, 'st1');
    expect(starter).toMatchObject({ kind: 'starterLoad', technical: true, category: 'files' });
    expect(starter.facts).toMatchObject({ count: 3, addedLines: 35 });
    expect(eventIds(starter)).toEqual(['st1', 'st2', 'st3']);
    expect(byId(model.moments, 'edit')).toMatchObject({ kind: 'fileChange', technical: false });
    expect(byId(model.moments, 'late')).toMatchObject({ kind: 'fileChange', technical: false });
    expect(byId(model.moments, 'late').facts.operation).toBe('CREATE');
  });

  it('gathers the heartbeats of each session and lists them in the first phase', () => {
    const model = buildEvidenceProcess(
      input(
        [
          item('SESSION_STARTED', 0, 'started'),
          item('HEARTBEAT', 10, 'h1'),
          item('HEARTBEAT', 15, 'g1', { session: 's2' }),
          item('HEARTBEAT', 20, 'h2'),
          item('HEARTBEAT', 30, 'h3'),
          item('FILE_CHANGED', 200, 'fc', { preview: { subject: 'a.ts', detail: 'MODIFY' } }),
        ],
        { sessions: [SESSION] },
      ),
    );
    const beats = byId(model.moments, 'heartbeats:s1');
    expect(beats).toMatchObject({ kind: 'heartbeats', technical: true, category: 'session' });
    expect(beats.facts.count).toBe(3);
    expect(beats.startMs).toBe(at(10));
    expect(beats.endMs).toBe(at(30));
    expect(beats.primary?.eventId).toBe('h1');
    expect(byId(model.moments, 'heartbeats:s2').facts.count).toBe(1);
    expect(beats.phaseId).toBe(model.phases[0].id);
    expect(model.phases[0].id).toBe('start');
  });

  it('lists a gap with times as its own moment and keeps session events apart', () => {
    const gaps: EvidenceGap[] = [
      { kind: 'SEQ_GAP', from: 1, to: 2, fromAt: null, toAt: null, status: 'UNEXPLAINED' },
      {
        kind: 'HEARTBEAT_GAP',
        from: 3,
        to: 9,
        fromAt: iso(100),
        toAt: iso(160),
        status: 'UNEXPLAINED',
      },
    ];
    const model = buildEvidenceProcess(
      input([item('SESSION_STATE_CHANGED', 100, 'state'), item('BUFFER_RESUMED', 160, 'buffer')], {
        gaps,
        flags: [flag('UNEXPLAINED_GAP', 'TECHNICAL_NOTE')],
      }),
    );
    const gap = byId(model.moments, 'gap:1');
    expect(gap).toMatchObject({ kind: 'gap', category: 'session', primary: null, events: [] });
    expect(gap.gap).toBe(gaps[1]);
    expect(gap.startMs).toBe(at(100));
    expect(gap.endMs).toBe(at(160));
    expect(gap.facts.durationMs).toBe(60_000);
    expect(gap.flagCodes).toEqual(['UNEXPLAINED_GAP']);
    expect(gap.reviewFlagCodes).toEqual([]);
    expect(model.moments.some(moment => moment.id === 'gap:0')).toBe(false);
    expect(byId(model.moments, 'state').kind).toBe('session');
    expect(byId(model.moments, 'buffer')).toMatchObject({ kind: 'session', technical: true });
  });

  describe('signals', () => {
    const flags: EvidenceFlag[] = [
      flag('PASTE_BURST_VS_AI', 'REVIEW_SIGNAL', ['push']),
      flag('CLOCK_SKEW', 'TECHNICAL_NOTE', ['push', 'skewed']),
    ];
    const model = buildEvidenceProcess(
      input(
        [
          item('GIT_PUSH_ACCEPTED', 200, 'push', {
            preview: {
              subject: 'refs/heads/main',
              detail: 'SUBMIT',
              addedLines: 5,
              removedLines: 1,
            },
            flags: ['PASTE_BURST_VS_AI', 'CLOCK_SKEW'],
          }),
          item('GIT_PUSH_ACCEPTED', 150, 'skewed', {
            preview: {
              subject: 'refs/heads/main',
              detail: 'MANUAL',
              addedLines: 2,
              removedLines: 0,
            },
            flags: ['CLOCK_SKEW'],
          }),
          item('GIT_PUSH_ACCEPTED', 120, 'auto', {
            preview: { subject: 'refs/heads/main', detail: 'AUTO_PERIODIC' },
          }),
        ],
        { flags },
      ),
    );

    it('badges a moment only with the codes that set the review priority', () => {
      const push = byId(model.moments, 'push');
      expect(push.flagCodes).toEqual(['PASTE_BURST_VS_AI', 'CLOCK_SKEW']);
      expect(push.reviewFlagCodes).toEqual(['PASTE_BURST_VS_AI']);
      const skewed = byId(model.moments, 'skewed');
      expect(skewed.flagCodes).toEqual(['CLOCK_SKEW']);
      expect(skewed.reviewFlagCodes).toEqual([]);
    });

    it('marks a periodic push as technical and takes the last real push as the delivery', () => {
      expect(byId(model.moments, 'auto')).toMatchObject({ kind: 'push', technical: true });
      expect(model.stats.submittedAddedLines).toBe(5);
      expect(model.stats.submittedRemovedLines).toBe(1);
      expect(byId(model.moments, 'push').phaseId).toBe('delivery');
      expect(byId(model.moments, 'skewed').phaseId).toBe('work');
    });
  });

  it('has no submitted figures without an accepted push', () => {
    const model = buildEvidenceProcess(input([item('SESSION_STARTED', 0, 'started')]));
    expect(model.stats.submittedAddedLines).toBeNull();
    expect(model.stats.submittedRemovedLines).toBeNull();
    expect(model.phases.map(phase => phase.id)).toEqual(['start']);
  });

  describe('phases', () => {
    it('ends a turn where the delivery begins, so the two phases do not overlap', () => {
      const model = buildEvidenceProcess(
        input([
          item('AI_REQUEST', 10, 'tq'),
          item('AI_RESPONSE', 40, 'tr'),
          item('ATTEMPT_FROZEN', 20, 'frozen'),
          item('FILE_CHANGED', 30, 'fc', { preview: { subject: 'a.ts', detail: 'MODIFY' } }),
        ]),
      );
      const turn = model.phases.find(phase => phase.id === 'turn-1');
      const delivery = model.phases.find(phase => phase.id === 'delivery');
      expect(turn?.endMs).toBeLessThanOrEqual(delivery?.startMs ?? -1);
      expect(delivery?.startMs).toBe(at(20));
      expect(byId(model.moments, 'fc').phaseId).toBe('delivery');
      model.phases.slice(1).forEach((phase, index) => {
        expect(phase.startMs).toBeGreaterThanOrEqual(model.phases[index].endMs);
      });
    });

    it('does not let the start phase overlap the first turn, so moments stay in time order', () => {
      const model = buildEvidenceProcess(
        input([
          item('AI_REQUEST', 10, 'tq', { preview: { subject: 'help' } }),
          item('AI_RESPONSE', 12, 'tr'),
          item('FILE_CHANGED', 25, 'fc', { preview: { subject: 'a.ts', detail: 'MODIFY' } }),
        ]),
      );
      const turn = byId(model.moments, 'tq');
      const edit = byId(model.moments, 'fc');
      const rank = new Map(model.phases.map((phase, index) => [phase.id, index]));
      expect(rank.get(turn.phaseId)).toBeLessThanOrEqual(rank.get(edit.phaseId) ?? -1);
      expect(edit.phaseId).not.toBe('start');
      model.phases.slice(1).forEach((phase, index) => {
        expect(phase.startMs).toBeGreaterThanOrEqual(model.phases[index].endMs);
      });
      const phased = [...model.moments].sort(
        (a, b) => (rank.get(a.phaseId) ?? 0) - (rank.get(b.phaseId) ?? 0) || a.startMs - b.startMs,
      );
      expect(phased.map(moment => moment.id)).toEqual(
        [...model.moments].sort((a, b) => a.startMs - b.startMs).map(moment => moment.id),
      );
    });

    it('uses a single work phase when there are no turns', () => {
      const model = buildEvidenceProcess(
        input([
          item('SESSION_STARTED', 0, 'started'),
          item('FILE_CHANGED', 100, 'fc', { preview: { subject: 'a.ts', detail: 'MODIFY' } }),
          item('GIT_PUSH_ACCEPTED', 200, 'push', { preview: { detail: 'SUBMIT' } }),
          item('ATTEMPT_FROZEN', 210, 'frozen'),
        ]),
      );
      expect(model.phases.map(phase => phase.id)).toEqual(['start', 'work', 'delivery']);
      expect(byId(model.moments, 'fc').phaseId).toBe('work');
      expect(byId(model.moments, 'frozen').phaseId).toBe('delivery');
    });

    it('starts the delivery at the freeze when there is no push', () => {
      const model = buildEvidenceProcess(
        input([item('FILE_CHANGED', 100, 'fc'), item('ATTEMPT_FROZEN', 210, 'frozen')]),
      );
      const delivery = model.phases.find(phase => phase.id === 'delivery');
      expect(delivery?.startMs).toBe(at(210));
    });

    it('splits the time around the turns and omits the empty phases', () => {
      const model = buildEvidenceProcess(
        input([
          item('SESSION_STARTED', 0, 'started'),
          item('FILE_CHANGED', 100, 'before', { preview: { subject: 'a.ts', detail: 'MODIFY' } }),
          item('AI_REQUEST', 200, 'req1', { preview: { turnId: 'A' } }),
          item('AI_TURN_FINISHED', 210, 'fin1', { preview: { turnId: 'A' } }),
          item('AI_REQUEST', 300, 'req2', { preview: { turnId: 'B' } }),
          item('AI_TURN_FINISHED', 310, 'fin2', { preview: { turnId: 'B' } }),
          item('FILE_CHANGED', 400, 'after', { preview: { subject: 'a.ts', detail: 'MODIFY' } }),
          item('GIT_PUSH_ACCEPTED', 500, 'push', { preview: { detail: 'SUBMIT' } }),
        ]),
      );
      expect(model.phases.map(phase => phase.id)).toEqual([
        'start',
        'beforeAi',
        'turn-1',
        'turn-2',
        'afterAi',
        'delivery',
      ]);
      expect(model.phases.find(phase => phase.id === 'turn-1')?.endMs).toBe(at(300));
      expect(model.phases.find(phase => phase.id === 'turn-2')?.endMs).toBe(at(310));
      expect(byId(model.moments, 'before').phaseId).toBe('beforeAi');
      expect(byId(model.moments, 'after').phaseId).toBe('afterAi');
    });

    it('drops beforeAi when the first turn opens inside the starter window', () => {
      const model = buildEvidenceProcess(
        input([
          item('SESSION_STARTED', 0, 'started'),
          item('AI_REQUEST', 10, 'req', { preview: { turnId: 'A' } }),
          item('AI_TURN_FINISHED', 20, 'fin', { preview: { turnId: 'A' } }),
        ]),
      );
      expect(model.phases.map(phase => phase.id)).toEqual(['start', 'turn-1']);
    });
  });

  it('computes the session figures with an open session counting until now', () => {
    const sessions: EvidenceSession[] = [
      {
        sessionId: 's1',
        state: 'CLOSED',
        startedAt: iso(0),
        endedAt: iso(100),
        chainVerdict: 'OK',
      },
      { sessionId: 's2', state: 'ACTIVE', startedAt: iso(200), endedAt: null, chainVerdict: 'OK' },
    ];
    const model = buildEvidenceProcess(
      input([item('SESSION_STARTED', 0, 'started')], { sessions, nowMs: at(500) }),
    );
    expect(model.stats).toMatchObject({
      sessionMs: 100_000 + 300_000,
      sessionCount: 2,
      sessionOngoing: true,
      firstStartMs: at(0),
      lastEndMs: at(500),
    });
  });

  it('counts the runs by who launched them and by kind', () => {
    const model = buildEvidenceProcess(
      input([
        item('RUN_STARTED', 10, 'b', {
          preview: { subject: 'mvn compile', detail: 'BUILD', launchedBy: 'STUDENT' },
        }),
        item('RUN_FINISHED', 20, 'bf', { preview: { subject: 'mvn compile', detail: 'BUILD' } }),
        item('RUN_STARTED', 30, 'r', {
          preview: { subject: 'npm start', detail: 'RUN', launchedBy: 'AGENT' },
        }),
        item('RUN_STARTED', 40, 't', {
          preview: { subject: 'mvn test', detail: 'TEST', launchedBy: 'AGENT' },
        }),
      ]),
    );
    expect(model.stats).toMatchObject({
      runs: 3,
      runsByAgent: 2,
      buildRuns: 1,
      testRuns: 1,
      serverRuns: 1,
    });
    const build = byId(model.moments, 'b');
    expect(build).toMatchObject({ kind: 'command', actor: 'student' });
    expect(build.facts).toMatchObject({ finished: true, durationMs: 10_000, runKind: 'BUILD' });
    expect(byId(model.moments, 'r').facts.finished).toBe(false);
  });

  it('puts every input event in exactly one moment', () => {
    const items = [
      ...agentTurnItems(),
      item('HEARTBEAT', 5, 'hb'),
      item('FILE_SNAPSHOT', 6, 'snap', { preview: { subject: 'a.ts' } }),
      item('EDITOR_PASTE', 110, 'paste', { preview: { subject: 'a.ts', lines: 30 } }),
      item('PREVIEW_WINDOW_OPENED', 120, 'preview'),
      item('IDE_AI_SETTINGS_CHANGED', 125, 'settings'),
      item('PTY_COMMAND', 130, 'studentCmd', {
        preview: { subject: 'npm test', launchedBy: 'STUDENT' },
      }),
      item('PTY_OUTPUT', 131, 'studentOut'),
      item('AGENT_EDIT_APPLIED', 101, 'applied2', { preview: { toolCallId: 'c3' } }),
      item('ENV_REPORTED', 3, 'env'),
      item('SOMETHING_NEW', 140, 'unknown'),
      item('GIT_PUSH_REJECTED', 150, 'rejectedPush'),
      item('GIT_PUSH_ACCEPTED', 160, 'push', { preview: { detail: 'SUBMIT' } }),
      item('SESSION_REVOKED', 170, 'revoked'),
    ];
    const model = buildEvidenceProcess(input(items));
    const seen = model.moments.flatMap(moment => eventIds(moment));
    expect([...seen].sort()).toEqual(items.map(entry => entry.eventId).sort());
    expect(new Set(seen).size).toBe(items.length);
    expect(new Set(model.moments.map(moment => moment.id)).size).toBe(model.moments.length);
    expect(byId(model.moments, 'applied1').facts.count).toBe(2);
    expect(eventIds(byId(model.moments, 'studentCmd'))).toEqual(['studentCmd', 'studentOut']);
    expect(byId(model.moments, 'env')).toMatchObject({ kind: 'session', technical: true });
    expect(byId(model.moments, 'unknown').kind).toBe('session');
    expect(byId(model.moments, 'preview')).toMatchObject({ kind: 'preview', category: 'terminal' });
    expect(byId(model.moments, 'paste')).toMatchObject({ kind: 'editorInput', category: 'files' });
    expect(byId(model.moments, 'settings')).toMatchObject({ kind: 'aiEvent', category: 'ai' });
  });

  it('orders the moments by start and, on a tie, by the original order', () => {
    const model = buildEvidenceProcess(
      input([
        item('SESSION_STARTED', 10, 'first'),
        item('SESSION_CONSENT_RECORDED', 10, 'second'),
        item('ENV_REPORTED', 5, 'earlier'),
      ]),
    );
    expect(model.moments.map(moment => moment.id)).toEqual(['earlier', 'first', 'second']);
  });
});

describe('moment filters', () => {
  const model = buildEvidenceProcess(
    input(
      [
        item('SESSION_STARTED', 0, 'started'),
        item('HEARTBEAT', 5, 'hb1'),
        item('FILE_CHANGED', 100, 'fc1', {
          preview: { subject: 'src/App.ts', detail: 'MODIFY', addedLines: 3 },
        }),
        item('PTY_COMMAND', 120, 'pty1', {
          preview: { subject: 'npm test', launchedBy: 'STUDENT' },
        }),
        item('APP_FOCUS_LOST', 130, 'lost'),
        item('APP_FOCUS_GAINED', 150, 'gained'),
        item('GIT_PUSH_ACCEPTED', 200, 'push', {
          preview: { detail: 'SUBMIT' },
          flags: ['PASTE_BURST_VS_AI'],
        }),
      ],
      { flags: [flag('PASTE_BURST_VS_AI', 'REVIEW_SIGNAL', ['push'])] },
    ),
  );
  const ids = (filters: Partial<EvidenceMomentFilters>): string[] =>
    filterMoments(model.moments, { ...FILTERS, ...filters }).map(moment => moment.id);

  it('hides the technical moments unless asked', () => {
    expect(ids({})).toEqual(['started', 'fc1', 'pty1', 'lost', 'push']);
    expect(ids({ showTechnical: true })).toContain('heartbeats:s1');
  });

  it('filters by category', () => {
    expect(ids({ category: 'terminal' })).toEqual(['pty1']);
    expect(ids({ category: 'focus' })).toEqual(['lost']);
    expect(ids({ category: 'ai' })).toEqual([]);
  });

  it('keeps only the moments with a review signal', () => {
    expect(ids({ signalsOnly: true })).toEqual(['push']);
  });

  it('searches the subject of the moment and of its events, ignoring case', () => {
    expect(ids({ query: 'app' })).toEqual(['fc1']);
    expect(ids({ query: 'APP.TS' })).toEqual(['fc1']);
    expect(ids({ query: 'nothing here' })).toEqual([]);
    expect(ids({ query: 'NPM' })).toEqual(['pty1']);
    expect(ids({ query: 'src/app' })).toEqual(['fc1']);
  });

  it('shows technical moments that match a search even with the switch off', () => {
    const technical = buildEvidenceProcess(
      input([
        item('FILE_SNAPSHOT', 5, 'snap', { preview: { subject: 'src/Hidden.ts' } }),
        item('FILE_CHANGED', 6, 'fc', { preview: { subject: 'src/Other.ts', detail: 'MODIFY' } }),
      ]),
    );
    expect(
      filterMoments(technical.moments, { ...FILTERS, query: 'hidden' }).map(moment => moment.id),
    ).toEqual(['snap']);
    expect(filterMoments(technical.moments, FILTERS).map(moment => moment.id)).toEqual(['fc']);
  });

  it('ignores the category when asked, for the chip counts', () => {
    const push = byId(model.moments, 'push');
    expect(momentMatches(push, { ...FILTERS, category: 'focus' })).toBe(false);
    expect(momentMatches(push, { ...FILTERS, category: 'focus' }, true)).toBe(true);
  });

  it('counts what each chip would show with the other filters applied', () => {
    expect(momentCounts(model.moments, FILTERS)).toEqual({
      all: 5,
      ai: 0,
      files: 1,
      terminal: 1,
      focus: 1,
      session: 2,
    });
    expect(momentCounts(model.moments, { ...FILTERS, category: 'files' })).toEqual(
      momentCounts(model.moments, FILTERS),
    );
    expect(momentCounts(model.moments, { ...FILTERS, showTechnical: true })).toMatchObject({
      all: 6,
      session: 3,
    });
    expect(momentCounts(model.moments, { ...FILTERS, signalsOnly: true })).toEqual({
      all: 1,
      ai: 0,
      files: 0,
      terminal: 0,
      focus: 0,
      session: 1,
    });
  });
});

describe('momentOfEvent', () => {
  const model = buildEvidenceProcess(
    input([
      item('APP_FOCUS_LOST', 10, 'lost'),
      item('APP_FOCUS_GAINED', 20, 'gained'),
      item('FILE_CHANGED', 30, 'fc', { preview: { subject: 'a.ts', detail: 'MODIFY' } }),
    ]),
  );

  it('finds the moment of any of its events', () => {
    expect(momentOfEvent(model.moments, 'gained')?.id).toBe('lost');
    expect(momentOfEvent(model.moments, 'fc')?.id).toBe('fc');
  });

  it('returns null for an event no moment gathers', () => {
    expect(momentOfEvent(model.moments, 'missing')).toBeNull();
  });
});

describe('momentsDuring', () => {
  it('lists the non-technical moments that start inside a long moment, without itself or focus', () => {
    const model = buildEvidenceProcess(
      input(
        [
          item('SESSION_STATE_CHANGED', 100, 'state'),
          item('FILE_CHANGED', 120, 'inside', { preview: { subject: 'a.ts', detail: 'MODIFY' } }),
          item('APP_FOCUS_LOST', 130, 'lost'),
          item('APP_FOCUS_GAINED', 135, 'gained'),
          item('HEARTBEAT', 140, 'hb'),
          item('FILE_CHANGED', 200, 'outside', { preview: { subject: 'b.ts', detail: 'MODIFY' } }),
        ],
        {
          gaps: [
            {
              kind: 'HEARTBEAT_GAP',
              from: 1,
              to: 2,
              fromAt: iso(110),
              toAt: iso(160),
              status: 'RECONCILED',
            },
          ],
        },
      ),
    );
    const gap = byId(model.moments, 'gap:0');
    expect(momentsDuring(model.moments, gap).map(moment => moment.id)).toEqual(['inside']);
  });
});
