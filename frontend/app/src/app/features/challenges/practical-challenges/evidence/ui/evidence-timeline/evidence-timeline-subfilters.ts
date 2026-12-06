import { EvidenceTrailCategory, evidenceTrailCategory } from '../../evidence-catalog';

/**
 * A finer filter inside a trail category: the requests or the answers of the tutor, the commands or the
 * output of the terminal. `key` names its label under `evidencePanel.timeline.subfilters`; a subfilter of
 * the `other` category is one event type and is named after it.
 */
export interface TimelineSubfilter {
  readonly key: string;
  readonly types: readonly string[];
  /** True when the label is the name of the event type in `types`. */
  readonly byType: boolean;
}

const named = (key: string, types: readonly string[]): TimelineSubfilter => ({
  key,
  types,
  byType: false,
});

const SUBFILTERS: Readonly<
  Record<Exclude<EvidenceTrailCategory, 'other'>, readonly TimelineSubfilter[]>
> = {
  files: [named('fileChanges', ['FILE_CHANGED']), named('fileSnapshots', ['FILE_SNAPSHOT'])],
  ai: [
    named('aiRequests', ['AI_REQUEST']),
    named('aiResponses', ['AI_RESPONSE']),
    named('aiTurns', ['AI_TURN_FINISHED']),
    named('aiBlocked', ['AI_REJECTED', 'AI_POLICY_DENIED']),
  ],
  terminal: [
    named('terminalCommands', ['PTY_COMMAND']),
    named('terminalOutput', ['PTY_OUTPUT']),
    named('terminalRuns', ['RUN_STARTED', 'RUN_FINISHED', 'RUN_OBSERVED']),
    named('terminalGit', ['GIT_PUSH_ACCEPTED', 'GIT_PUSH_REJECTED', 'PUSH_ACCEPTED', 'GIT_FETCH']),
    named('devtoolsConsole', ['DEVTOOLS_CONSOLE_COMMAND']),
  ],
};

/**
 * Types of the `other` category not offered as a subfilter: bookkeeping of the session (the server started
 * it, the connection changed, consent was recorded) and the environment the team reported. They stay in the
 * list; they are just not worth a filter of their own. The tools and the agent edits of the tutor are not
 * offered either: they read inside the conversation of each turn.
 */
const NOT_OFFERED: ReadonlySet<string> = new Set([
  'ENV_REPORTED',
  'SESSION_STARTED',
  'SESSION_STATE_CHANGED',
  'SESSION_CONSENT_RECORDED',
]);

/**
 * The subfilters of a category that select at least one type recorded in the attempt, so an option never
 * empties the list by itself. The `other` category offers one per recorded type, but for the bookkeeping
 * ones in {@link NOT_OFFERED}.
 * @param category the active trail category
 * @param recorded the types recorded in the attempt
 * @returns the subfilters in display order
 */
export function timelineSubfilters(
  category: EvidenceTrailCategory,
  recorded: readonly string[],
): readonly TimelineSubfilter[] {
  if (category === 'other') {
    return [...new Set(recorded)]
      .filter(type => evidenceTrailCategory(type) === 'other' && !NOT_OFFERED.has(type))
      .sort()
      .map(type => ({ key: type, types: [type], byType: true }));
  }
  const present = new Set(recorded);
  return SUBFILTERS[category].filter(subfilter => subfilter.types.some(type => present.has(type)));
}

/**
 * The types the chosen subfilters select.
 * @param subfilters the subfilters offered
 * @param chosen the keys the professor chose
 * @returns the union of their types, empty when nothing is chosen
 */
export function subfilterTypes(
  subfilters: readonly TimelineSubfilter[],
  chosen: readonly string[],
): readonly string[] {
  return [
    ...new Set(
      subfilters
        .filter(subfilter => chosen.includes(subfilter.key))
        .flatMap(subfilter => subfilter.types),
    ),
  ];
}
