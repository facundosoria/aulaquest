import { EvidenceFlag } from '../evidence-panel.models';

const SIGNAL_KEYS: Readonly<Record<string, string>> = {
  CHAIN_BREAK: 'chainBreak',
  UNEXPLAINED_GAP: 'unexplainedGap',
  PUSH_WITHOUT_TELEMETRY: 'pushWithoutTelemetry',
  PASTE_BURST_VS_AI: 'pasteBurstVsAi',
  CLOCK_SKEW: 'clockSkew',
  UNEXPLAINED_DIFF_LINES: 'unexplainedDiffLines',
  IMAGE_DIGEST_MISMATCH: 'imageDigestMismatch',
  CAPTURE_DISABLED: 'captureDisabled',
  CAPTURE_LOST_WHILE_FILES_CHANGED: 'captureLostWhileFilesChanged',
  DEVICE_CHANGED: 'deviceChanged',
  EGRESS_BLOCKED: 'egressBlocked',
  EXTERNAL_PASTE: 'externalPaste',
  PASTE_AFTER_FOCUS_LOSS: 'pasteAfterFocusLoss',
  SUDDEN_COMPLETION: 'suddenCompletion',
  TYPING_PACE_EXCEEDED: 'typingPaceExceeded',
  EGRESS_TO_WATCHED_HOST: 'egressToWatchedHost',
  LARGE_INSERTION: 'largeInsertion',
  CUMULATIVE_EXTERNAL_PASTE: 'cumulativeExternalPaste',
  SHARED_EXTERNAL_PASTE: 'sharedExternalPaste',
  SHARED_DEVICE: 'sharedDevice',
  LINEAR_AUTHORSHIP: 'linearAuthorship',
  FIRST_RUN_SUCCESS: 'firstRunSuccess',
  RETURN_THEN_BURST: 'returnThenBurst',
  COPILOT_CUSTOMIZATION_IN_WORKSPACE: 'assistantCustomization',
  ASSISTANT_CUSTOMIZATION_IN_WORKSPACE: 'assistantCustomization',
  DELEGATED_STATEMENT: 'delegatedStatement',
  AI_REQUEST_UNRECOGNIZED_CLIENT: 'aiRequestUnrecognizedClient',
  AGENT_REVERT_THEN_PASTE: 'agentRevertThenPaste',
  LATE_AGENT_COMPLETION: 'lateAgentCompletion',
  AGENT_TEST_LOOP: 'agentTestLoop',
  SHARED_PROMPT: 'sharedPrompt',
};

/** Whether this screen has a name and an explanation for the code; an unknown one is shown as sent. */
export function isKnownEvidenceSignal(code: string): boolean {
  return Object.hasOwn(SIGNAL_KEYS, code);
}

/** The translation key suffix of a signal code; an unknown code has the human fallback `unknown`. */
export function evidenceSignalLabelKey(code: string): string {
  return Object.hasOwn(SIGNAL_KEYS, code) ? SIGNAL_KEYS[code] : 'unknown';
}

/**
 * What a signal tells the professor: behavior worth a look, how far the evidence can be
 * trusted, or technical context that explains a hole in the timeline.
 */
export type EvidenceSignalCategory = 'REVIEW_SIGNAL' | 'EVIDENCE_INTEGRITY' | 'TECHNICAL_NOTE';

/** Fallback for a backend that does not send the category yet. */
const CODE_CATEGORIES: Readonly<Record<string, EvidenceSignalCategory>> = {
  CHAIN_BREAK: 'EVIDENCE_INTEGRITY',
  IMAGE_DIGEST_MISMATCH: 'EVIDENCE_INTEGRITY',
  CAPTURE_DISABLED: 'EVIDENCE_INTEGRITY',
  UNEXPLAINED_GAP: 'TECHNICAL_NOTE',
  CLOCK_SKEW: 'TECHNICAL_NOTE',
  EGRESS_BLOCKED: 'TECHNICAL_NOTE',
};

const CATEGORIES: readonly string[] = ['REVIEW_SIGNAL', 'EVIDENCE_INTEGRITY', 'TECHNICAL_NOTE'];

/** The category of a flag; an unknown code stays a signal to review, shown with a human fallback. */
export function evidenceSignalCategory(flag: EvidenceFlag): EvidenceSignalCategory {
  if (flag.category && CATEGORIES.includes(flag.category)) {
    return flag.category as EvidenceSignalCategory;
  }
  return Object.hasOwn(CODE_CATEGORIES, flag.code) ? CODE_CATEGORIES[flag.code] : 'REVIEW_SIGNAL';
}

/** Signals so serious that their badge always takes the strongest tone, whatever the count. */
const GRAVE_SIGNAL_CODES: ReadonlySet<string> = new Set(['CAPTURE_DISABLED']);

/** Whether the signal is a grave one: firm proof that the activity capture was switched off. */
export function isGraveEvidenceSignal(code: string): boolean {
  return GRAVE_SIGNAL_CODES.has(code);
}

/** The badge tone of a flag: the strongest one for a grave signal, neutral for the rest. */
export function evidenceFlagTone(code: string): 'danger' | 'neutral' {
  return isGraveEvidenceSignal(code) ? 'danger' : 'neutral';
}

/** Visual review priority by signal volume, not a misconduct severity or verdict. */
export function evidenceReviewSignalTone(count: number): 'info' | 'warning' | 'danger' {
  if (count > 5) return 'danger';
  return count > 1 ? 'warning' : 'info';
}

export interface EvidenceReviewSignalSummary {
  readonly count: number;
  readonly eventCount: number;
  readonly groups: readonly {
    readonly code: string;
    readonly labelKey: string;
    readonly count: number;
    readonly eventCount: number;
    readonly eventIds: readonly string[];
    readonly flags: readonly EvidenceFlag[];
  }[];
}

/** Counts persisted review signals, never inferring suspicion from ordinary activity. */
export function evidenceReviewSignals(flags: readonly EvidenceFlag[]): EvidenceReviewSignalSummary {
  const grouped = new Map<
    string,
    { code: string; labelKey: string; count: number; ids: Set<string>; flags: EvidenceFlag[] }
  >();
  const eventIds = new Set<string>();
  for (const flag of flags) {
    const group = grouped.get(flag.code) ?? {
      code: flag.code,
      labelKey: Object.hasOwn(SIGNAL_KEYS, flag.code) ? SIGNAL_KEYS[flag.code] : 'unknown',
      count: 0,
      ids: new Set<string>(),
      flags: [],
    };
    group.count++;
    group.flags.push(flag);
    for (const id of flag.evidenceEventIds) {
      group.ids.add(id);
      eventIds.add(id);
    }
    grouped.set(flag.code, group);
  }
  return {
    count: flags.length,
    eventCount: eventIds.size,
    groups: [...grouped.values()].map(group => ({
      code: group.code,
      labelKey: group.labelKey,
      count: group.count,
      eventCount: group.ids.size,
      eventIds: [...group.ids],
      flags: group.flags,
    })),
  };
}

/** The signals of an attempt split by what they mean; only the review ones set the priority. */
export interface EvidenceSignalSections {
  readonly review: EvidenceReviewSignalSummary;
  readonly integrity: EvidenceReviewSignalSummary;
  readonly technical: EvidenceReviewSignalSummary;
}

export function evidenceSignalSections(flags: readonly EvidenceFlag[]): EvidenceSignalSections {
  const of = (category: EvidenceSignalCategory) =>
    evidenceReviewSignals(flags.filter(flag => evidenceSignalCategory(flag) === category));
  return {
    review: of('REVIEW_SIGNAL'),
    integrity: of('EVIDENCE_INTEGRITY'),
    technical: of('TECHNICAL_NOTE'),
  };
}
