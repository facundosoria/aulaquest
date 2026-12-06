import type { TimelineItem, TimelinePreview } from '../../evidence-panel.models';
import { entryEvents, groupTimeline } from './evidence-timeline-grouping';

const TURN = 'turn-1';

function event(
  eventId: string,
  type: string,
  at: string,
  preview: Partial<TimelinePreview> = {},
): TimelineItem {
  return {
    eventId,
    sessionId: 's1',
    type,
    serverTs: `2026-11-15T23:${at}Z`,
    clientTs: null,
    confidence: null,
    confidenceExplanation: '',
    confidenceReferences: [],
    source: 'SERVER',
    summary: '',
    payloadAvailable: true,
    payloadErased: false,
    flagCodes: [],
    preview: {
      subject: null,
      detail: null,
      addedLines: null,
      removedLines: null,
      lines: null,
      characters: null,
      bytes: null,
      applied: null,
      ...preview,
    },
  };
}

/** One turn of attempt ce12ccd8: a listing, two reads, an accepted edit and a command. */
function agentTurn(): TimelineItem[] {
  return [
    event('req', 'AI_REQUEST', '15:05', { turnId: TURN }),
    event('list', 'AI_TOOL_CALL', '15:08', {
      turnId: TURN,
      toolKind: 'LIST',
      detail: 'list_dir',
      subject: '.',
      toolCallId: 'c-list',
    }),
    event('read1', 'AI_TOOL_CALL', '15:12', {
      turnId: TURN,
      toolKind: 'READ',
      subject: 'frontend/proxy.conf.json',
      toolCallId: 'c-r1',
    }),
    event('read2', 'AI_TOOL_CALL', '15:12', {
      turnId: TURN,
      detail: 'read_file',
      subject: 'frontend/package.json',
      toolCallId: 'c-r2',
    }),
    event('resp1', 'AI_RESPONSE', '15:13', { turnId: TURN }),
    event('edit', 'AI_TOOL_CALL', '15:21', {
      turnId: TURN,
      toolKind: 'EDIT',
      subject: 'frontend/proxy.conf.json',
      toolCallId: 'c-edit',
    }),
    event('proposed', 'AGENT_EDIT_PROPOSED', '15:22', {
      turnId: TURN,
      subject: 'frontend/proxy.conf.json',
      toolCallId: 'c-edit',
    }),
    event('resolved', 'AGENT_EDIT_RESOLVED', '15:24', {
      turnId: TURN,
      subject: 'frontend/proxy.conf.json',
      detail: 'ACCEPTED',
      toolCallId: 'c-edit',
    }),
    event('changed', 'FILE_CHANGED', '15:25', {
      subject: 'frontend/proxy.conf.json',
      detail: 'MODIFY',
      addedLines: 1,
      removedLines: 1,
    }),
    event('cmd', 'AI_TOOL_CALL', '15:54', {
      turnId: TURN,
      toolKind: 'COMMAND',
      subject: 'tpi-run maven run',
      toolCallId: 'c-cmd',
    }),
    event('pty', 'PTY_COMMAND', '15:55', {
      turnId: TURN,
      subject: 'tpi-run maven spring-boot:run',
      launchedBy: 'AGENT',
      toolCallId: 'c-cmd',
    }),
    event('run', 'RUN_STARTED', '15:55', { subject: 'mvn spring-boot:run', detail: 'RUN' }),
    event('resp2', 'AI_RESPONSE', '15:56', { turnId: TURN }),
    event('finished', 'AI_TURN_FINISHED', '15:57', { turnId: TURN }),
    event('applied', 'AGENT_EDIT_APPLIED', '23:26', {
      turnId: TURN,
      subject: 'frontend/proxy.conf.json',
      detail: 'AGENT_APPLIED',
      toolCallId: 'c-edit',
    }),
  ];
}

const ids = (entries: ReturnType<typeof groupTimeline>): string[] =>
  entries.map(entry => entry.item.eventId);

describe('groupTimeline', () => {
  it('shows a closed turn as its request, with what the turn did', () => {
    const entries = groupTimeline(agentTurn());

    expect(ids(entries)).toEqual(['req', 'run']);
    expect(entries[0].turn).toEqual({
      turnId: TURN,
      expanded: false,
      members: 6,
      steps: 2,
      toolCalls: 5,
      edits: 1,
      commands: 1,
    });
    expect(entries[1].turn).toBeNull();
  });

  it('opens the turn of a revealed event under its request and makes one row of each action', () => {
    const entries = groupTimeline(agentTurn(), 'resp1');

    expect(ids(entries)).toEqual([
      'req',
      'list',
      'resp1',
      'edit',
      'cmd',
      'run',
      'resp2',
      'finished',
    ]);
    expect(entries.map(entry => entry.depth)).toEqual([0, 1, 1, 1, 1, 0, 1, 1]);
    const reads = entries[1];
    expect(reads.action).toBe('agentReads');
    expect(entryEvents(reads).map(item => item.eventId)).toEqual(['list', 'read1', 'read2']);
    const edit = entries[3];
    expect(edit.action).toBe('agentEdit');
    expect(edit.folded.map(item => item.eventId)).toEqual([
      'proposed',
      'resolved',
      'applied',
      'changed',
    ]);
    const command = entries[4];
    expect(command.action).toBe('agentCommand');
    expect(command.folded.map(item => item.eventId)).toEqual(['pty']);
  });

  it('keeps the file change of a rejected edit and of an edit far from it as the student work', () => {
    const items = agentTurn().map(item =>
      item.eventId === 'resolved'
        ? { ...item, preview: { ...item.preview, detail: 'REJECTED' } as TimelinePreview }
        : item,
    );
    expect(ids(groupTimeline(items))).toContain('changed');

    const late = agentTurn().map(item =>
      item.eventId === 'changed' ? { ...item, serverTs: '2026-11-15T23:15:40Z' } : item,
    );
    expect(ids(groupTimeline(late))).toContain('changed');
  });

  it('never hides a flag evidence: it keeps its own row and its turn opens', () => {
    const entries = groupTimeline(agentTurn(), 'changed');

    expect(ids(entries)).toContain('changed');
    expect(entries.flatMap(entry => entry.folded).map(item => item.eventId)).not.toContain(
      'changed',
    );

    const folded = groupTimeline(agentTurn(), 'pty');
    expect(ids(folded)).toContain('pty');
    expect(ids(folded)).toContain('edit');
  });

  it('opens the turn of a folded reveal through the row that holds it', () => {
    const entries = groupTimeline(agentTurn(), 'proposed');

    expect(ids(entries)).toContain('proposed');
    expect(entries[0].turn?.expanded).toBe(true);
  });

  it('leaves the events that belong to no turn or tool call as they were', () => {
    const items = [
      event('a', 'FILE_CHANGED', '10:00', { subject: 'src/A.java' }),
      event('b', 'PTY_COMMAND', '10:01', { subject: 'ls', launchedBy: 'STUDENT' }),
      event('c', 'AI_REQUEST', '10:02'),
    ];
    const entries = groupTimeline(items);

    expect(ids(entries)).toEqual(['a', 'b', 'c']);
    expect(entries.every(entry => entry.action === null && entry.turn === null)).toBe(true);
  });

  it('shows an agent edit whose tool call is not loaded in the row of its proposal', () => {
    const items = agentTurn().filter(item => item.eventId !== 'edit');
    const entries = groupTimeline(items, 'proposed');
    const edit = entries.find(entry => entry.item.eventId === 'proposed');

    expect(edit?.action).toBe('agentEdit');
    expect(edit?.folded.map(item => item.eventId)).toEqual(['resolved', 'applied', 'changed']);
  });

  it('does not make a turn header of a turn with a single row', () => {
    const items = [event('req', 'AI_REQUEST', '10:00', { turnId: 'lonely' })];

    expect(groupTimeline(items)[0].turn).toBeNull();
  });

  it('keeps every turn in the row of its request, whatever was opened before', () => {
    const entries = groupTimeline(agentTurn());

    expect(entries[0].item.eventId).toBe('req');
    expect(entries[0].turn?.expanded).toBe(false);
    expect(entries.filter(entry => entry.depth === 1)).toEqual([]);
  });

  it('folds a request without a turn and its own answer into one row', () => {
    const items = [
      event('q1', 'AI_REQUEST', '10:00'),
      event('a1', 'AI_RESPONSE', '10:01'),
      event('q2', 'AI_REQUEST', '10:02'),
    ];
    const entries = groupTimeline(items);

    expect(ids(entries)).toEqual(['q1', 'q2']);
    expect(entries[0].folded.map(item => item.eventId)).toEqual(['a1']);
  });

  it('never folds an answer into a request that another request followed', () => {
    const items = [
      event('q1', 'AI_REQUEST', '10:00'),
      event('q2', 'AI_REQUEST', '10:01'),
      event('a2', 'AI_RESPONSE', '10:02'),
      event('t1', 'AI_REQUEST', '10:03', { turnId: 'agent' }),
      event('stray', 'AI_RESPONSE', '10:04'),
    ];
    const entries = groupTimeline(items);

    expect(entries.find(entry => entry.item.eventId === 'q1')?.folded).toEqual([]);
    expect(entries.find(entry => entry.item.eventId === 'q2')?.folded.map(i => i.eventId)).toEqual([
      'a2',
    ]);
    expect(ids(entries)).toContain('stray');
  });
});
