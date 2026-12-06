import { EvidenceFlag } from '../evidence-panel.models';
import { evidenceFlagFacts } from './evidence-flag-facts';
import {
  EvidenceSignalCategory,
  evidenceSignalCategory,
  evidenceSignalLabelKey,
  isKnownEvidenceSignal,
} from './evidence-review-signals';

const I18N = 'evidencePanel.charts.reviewSignals';

/** Why one signal was raised, as the translation keys and numbers the screens fill in. */
export interface EvidenceFlagReason {
  readonly code: string;
  readonly category: EvidenceSignalCategory;
  /** Key of the signal's name. */
  readonly titleKey: string;
  /** The code as the backend sent it when this screen does not know it; shown instead of a name. */
  readonly verbatimTitle: string | null;
  /** Key of the sentence with the concrete numbers, when the backend sent them. */
  readonly factsKey: string | null;
  readonly params: Readonly<Record<string, string | number>>;
  /** Key of the general reason the signal exists, used when there are no numbers. */
  readonly whyKey: string;
  /** Key of what the signal does not prove. */
  readonly limitKey: string;
  readonly eventIds: readonly string[];
}

/** The reason of every flag, in the order the backend sent them. */
export function evidenceFlagReasons(flags: readonly EvidenceFlag[]): readonly EvidenceFlagReason[] {
  return flags.map(flag => {
    const key = evidenceSignalLabelKey(flag.code);
    const params = evidenceFlagFacts(flag);
    return {
      code: flag.code,
      category: evidenceSignalCategory(flag),
      titleKey: `${I18N}.types.${key}`,
      verbatimTitle: isKnownEvidenceSignal(flag.code) ? null : flag.code,
      factsKey: params
        ? flag.code === 'CAPTURE_DISABLED'
          ? `${I18N}.facts.${key}.${params['reason']}`
          : `${I18N}.facts.${key}`
        : null,
      params: params ?? {},
      whyKey: `${I18N}.explain.${key}.why`,
      limitKey: `${I18N}.explain.${key}.limit`,
      eventIds: flag.evidenceEventIds,
    };
  });
}

/** The reasons of the flags that point at one event. */
export function evidenceFlagReasonsOf(
  flags: readonly EvidenceFlag[],
  eventId: string,
): readonly EvidenceFlagReason[] {
  return evidenceFlagReasons(flags.filter(flag => flag.evidenceEventIds.includes(eventId)));
}
