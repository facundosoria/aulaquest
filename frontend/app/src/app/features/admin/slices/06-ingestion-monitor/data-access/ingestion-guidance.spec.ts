import en from '../../../../../../assets/i18n/en.json';
import es from '../../../../../../assets/i18n/es.json';
import pt from '../../../../../../assets/i18n/pt.json';

import {
  connectionKey,
  disabledReasonKey,
  errorRatePercent,
  FAILURE_STATUS_GUIDE,
  reasonGuide,
  SOURCE_STATUS_GUIDE,
  SOURCE_STATUS_ORDER,
  stageKey,
} from './ingestion-guidance';
import {
  IngestionConnectionState,
  IngestionDisabledReason,
  IngestionFailureReason,
  IngestionFailureStage,
  IngestionSourceStatus,
} from './ingestion-monitor.model';

function textOf(dictionary: unknown, key: string): string {
  const value = key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        typeof node === 'object' && node !== null
          ? (node as Record<string, unknown>)[part]
          : undefined,
      dictionary,
    );
  return typeof value === 'string' ? value.trim() : '';
}

const statuses: IngestionSourceStatus[] = ['ACTIVE', 'IDLE', 'FAILING', 'DISCONNECTED', 'DISABLED'];
const reasons: IngestionFailureReason[] = [
  'MALFORMED_ENVELOPE',
  'MISSING_IDENTIFIERS',
  'MISSING_PRODUCER',
  'ORGANIZATION_MISMATCH',
  'INVALID_PAYLOAD',
  'PROCESSING_ERROR',
];
const connections: Exclude<IngestionConnectionState, 'CONNECTED'>[] = [
  'NO_PARTITIONS',
  'STOPPED',
  'NO_LISTENER',
];
const stages: IngestionFailureStage[] = ['ENVELOPE', 'PAYLOAD', 'PROCESSING'];
const disabledReasons: IngestionDisabledReason[] = ['FLAG_OFF', 'NO_AGREED_EVENT_TYPES'];

describe('ingestion guidance', () => {
  it('has a text in every language for every state, reason, stage and connection', () => {
    // GIVEN
    const keys = [
      ...statuses.flatMap(status => [
        SOURCE_STATUS_GUIDE[status].labelKey,
        SOURCE_STATUS_GUIDE[status].descriptionKey,
      ]),
      ...reasons.flatMap(reason => {
        const guide = reasonGuide(reason);
        return [guide.labelKey, guide.causeKey, guide.actionKey];
      }),
      ...connections.map(connectionKey),
      ...stages.map(stageKey),
      ...disabledReasons.map(disabledReasonKey),
      FAILURE_STATUS_GUIDE.FAILED.labelKey,
      FAILURE_STATUS_GUIDE.RECOVERED.labelKey,
    ];

    // WHEN
    const missing = [es, en, pt].flatMap(dictionary =>
      keys.filter(key => textOf(dictionary, key) === ''),
    );

    // THEN
    expect(missing).toEqual([]);
  });

  it('never presents the cause of a processing error as known', () => {
    // WHEN / THEN
    expect(reasonGuide('PROCESSING_ERROR').causeKnown).toBe(false);
    expect(
      reasons.filter(reason => reason !== 'PROCESSING_ERROR').every(r => reasonGuide(r).causeKnown),
    ).toBe(true);
  });

  it('does not alarm about an idle source: no expected frequency is configured', () => {
    // WHEN / THEN
    expect(SOURCE_STATUS_GUIDE.IDLE.tone).toBe('neutral');
    expect(SOURCE_STATUS_GUIDE.FAILING.tone).toBe('danger');
  });

  it('orders the sources that need attention first', () => {
    // WHEN
    const ordered = [...statuses].sort((a, b) => SOURCE_STATUS_ORDER[a] - SOURCE_STATUS_ORDER[b]);

    // THEN
    expect(ordered.slice(0, 2)).toEqual(['FAILING', 'DISCONNECTED']);
    expect(ordered.at(-1)).toBe('DISABLED');
  });

  it('turns the rate into a percentage and keeps "no rate" apart from 0', () => {
    // WHEN / THEN
    expect(errorRatePercent(0.0706)).toBe(7.06);
    expect(errorRatePercent(0)).toBe(0);
    expect(errorRatePercent(null)).toBeNull();
    expect(errorRatePercent(undefined)).toBeNull();
  });
});
