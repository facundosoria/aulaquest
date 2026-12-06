import { EvidenceFlag } from '../evidence-panel.models';

export type EvidenceFlagFactParams = Readonly<Record<string, string | number>>;

const SECONDS_PER_MINUTE = 60;
const PERCENT = 100;

/**
 * The firm reasons the capture was found disabled, by the key of their sentence. Files changing while
 * the capture is silent is not one: it is the review signal CAPTURE_LOST_WHILE_FILES_CHANGED.
 */
export const CAPTURE_DISABLED_REASON_KEYS: Readonly<Record<string, string>> = {
  'extension-disabled': 'extensionDisabled',
};

function field(flag: EvidenceFlag, name: string): unknown {
  const detail = flag.detail;
  return detail && typeof detail === 'object'
    ? (detail as Record<string, unknown>)[name]
    : undefined;
}

function num(flag: EvidenceFlag, name: string): number | null {
  const value = field(flag, name);
  return typeof value === 'number' && Number.isFinite(value) ? value : null;
}

function text(flag: EvidenceFlag, name: string): string | null {
  const value = field(flag, name);
  return typeof value === 'string' && value.length > 0 ? value : null;
}

function allPresent(params: Record<string, string | number | null>): EvidenceFlagFactParams | null {
  return Object.values(params).some(value => value === null)
    ? null
    : (params as EvidenceFlagFactParams);
}

/**
 * The concrete numbers of one signal, to fill the sentence that says why it was raised.
 * Returns null when the backend did not send what the sentence needs, so the panel shows
 * the explanation without a half-empty line.
 */
export function evidenceFlagFacts(flag: EvidenceFlag): EvidenceFlagFactParams | null {
  switch (flag.code) {
    case 'PASTE_BURST_VS_AI': {
      const similarity = num(flag, 'similarity');
      return allPresent({
        chars: num(flag, 'pasteChars'),
        similarity: similarity === null ? null : Math.round(similarity * PERCENT),
        window: num(flag, 'windowSeconds'),
      });
    }
    case 'EXTERNAL_PASTE':
      return allPresent({ chars: num(flag, 'chars'), file: text(flag, 'file') });
    case 'PASTE_AFTER_FOCUS_LOSS':
      return allPresent({
        chars: num(flag, 'chars'),
        absence: num(flag, 'absenceSeconds'),
        after: num(flag, 'secondsAfterReturn'),
      });
    case 'SUDDEN_COMPLETION':
      return allPresent({ chars: num(flag, 'chars'), file: text(flag, 'path') });
    case 'TYPING_PACE_EXCEEDED':
      return allPresent({
        chars: num(flag, 'chars'),
        edits: num(flag, 'edits'),
        rate: num(flag, 'charsPerMinute'),
        max: num(flag, 'maxCharsPerMinute'),
      });
    case 'UNEXPLAINED_DIFF_LINES':
      return allPresent({
        added: num(flag, 'unexplainedAddedLines'),
        removed: num(flag, 'unexplainedRemovedLines'),
      });
    case 'PUSH_WITHOUT_TELEMETRY': {
      const seconds = num(flag, 'windowSeconds');
      return allPresent({
        minutes: seconds === null ? null : Math.max(1, Math.round(seconds / SECONDS_PER_MINUTE)),
      });
    }
    case 'EGRESS_BLOCKED':
    case 'EGRESS_TO_WATCHED_HOST':
      return allPresent({ count: num(flag, 'count'), host: text(flag, 'host') });
    case 'LARGE_INSERTION':
      return allPresent({ chars: num(flag, 'chars'), file: text(flag, 'file') });
    case 'CUMULATIVE_EXTERNAL_PASTE':
      return allPresent({ total: num(flag, 'totalChars'), events: num(flag, 'events') });
    case 'SHARED_EXTERNAL_PASTE':
      return allPresent({ chars: num(flag, 'chars'), others: num(flag, 'otherAttempts') });
    case 'SHARED_DEVICE':
      return allPresent({ others: num(flag, 'otherAttempts') });
    case 'LINEAR_AUTHORSHIP':
      return allPresent({ added: num(flag, 'addedChars'), removed: num(flag, 'removedChars') });
    case 'FIRST_RUN_SUCCESS':
      return allPresent({ added: num(flag, 'addedChars') });
    case 'RETURN_THEN_BURST':
      return allPresent({
        chars: num(flag, 'chars'),
        window: num(flag, 'windowSeconds'),
        absence: num(flag, 'absenceSeconds'),
      });
    case 'CAPTURE_DISABLED': {
      const reason = text(flag, 'reason');
      return reason !== null && Object.hasOwn(CAPTURE_DISABLED_REASON_KEYS, reason)
        ? { reason: CAPTURE_DISABLED_REASON_KEYS[reason] }
        : null;
    }
    default:
      return null;
  }
}
