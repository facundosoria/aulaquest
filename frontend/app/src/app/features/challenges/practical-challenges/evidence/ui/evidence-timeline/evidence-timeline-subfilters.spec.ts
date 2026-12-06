import { subfilterTypes, timelineSubfilters } from './evidence-timeline-subfilters';

describe('timeline subfilters', () => {
  const recorded = [
    'AI_REQUEST',
    'AI_RESPONSE',
    'AI_TOOL_CALL',
    'AGENT_EDIT_RESOLVED',
    'PTY_COMMAND',
    'FILE_CHANGED',
    'APP_FOCUS_LOST',
    'SESSION_STARTED',
  ];

  it('splits the tutor into requests and answers, without the tools nor the agent edits', () => {
    expect(timelineSubfilters('ai', recorded).map(subfilter => subfilter.key)).toEqual([
      'aiRequests',
      'aiResponses',
    ]);
    expect(
      timelineSubfilters('ai', ['IDE_AI_SETTINGS_CHANGED', 'AGENT_EDIT_APPLIED']).map(
        subfilter => subfilter.key,
      ),
    ).toEqual([]);
  });

  it('offers one subfilter per recorded type of the other category, but the session bookkeeping', () => {
    const other = timelineSubfilters('other', [
      ...recorded,
      'APP_FOCUS_LOST',
      'ENV_REPORTED',
      'SESSION_STATE_CHANGED',
      'SESSION_CONSENT_RECORDED',
    ]);

    expect(other.map(subfilter => subfilter.key)).toEqual(['APP_FOCUS_LOST']);
    expect(other.every(subfilter => subfilter.byType)).toBe(true);
  });

  it('selects the union of the types of the chosen subfilters', () => {
    const ai = timelineSubfilters('ai', [...recorded, 'AI_TURN_FINISHED']);

    expect(subfilterTypes(ai, ['aiRequests', 'aiResponses'])).toEqual([
      'AI_REQUEST',
      'AI_RESPONSE',
    ]);
    expect(subfilterTypes(ai, ['aiTurns'])).toEqual(['AI_TURN_FINISHED']);
    expect(subfilterTypes(ai, [])).toEqual([]);
  });

  it('keeps the terminal commands apart from their output', () => {
    expect(
      timelineSubfilters('terminal', ['PTY_COMMAND', 'PTY_OUTPUT', 'DEVTOOLS_CONSOLE_COMMAND']).map(
        subfilter => subfilter.key,
      ),
    ).toEqual(['terminalCommands', 'terminalOutput', 'devtoolsConsole']);
  });
});
