import { EvidenceFlag } from '../evidence-panel.models';
import es from '../../../../../../assets/i18n/es.json';
import { evidenceFlagReasons, evidenceFlagReasonsOf } from './evidence-flag-reasons';
import { evidenceFlagTone } from './evidence-review-signals';

/** Looks a dotted key up in the real Spanish dictionary. */
const lookup = (key: string): string | undefined =>
  key
    .split('.')
    .reduce<unknown>((node, part) => (node as Record<string, unknown> | undefined)?.[part], es) as
    string | undefined;

const flag = (code: string, ids: string[], detail: unknown = null): EvidenceFlag => ({
  code,
  severity: 'WARN',
  evidenceEventIds: ids,
  detail,
});

describe('evidenceFlagReasons', () => {
  it('uses the sentence with the numbers when the backend sent them', () => {
    const [reason] = evidenceFlagReasons([
      flag('EXTERNAL_PASTE', ['e1'], { chars: 56836, file: 'frontend/index.html' }),
    ]);
    expect(reason.factsKey).toBe('evidencePanel.charts.reviewSignals.facts.externalPaste');
    expect(reason.params).toEqual({ chars: 56836, file: 'frontend/index.html' });
    expect(reason.category).toBe('REVIEW_SIGNAL');
  });

  it('falls back to the general reason when there are no numbers', () => {
    const [reason] = evidenceFlagReasons([flag('EXTERNAL_PASTE', ['e1'])]);
    expect(reason.factsKey).toBeNull();
    expect(reason.whyKey).toBe('evidencePanel.charts.reviewSignals.explain.externalPaste.why');
  });

  it('keeps the flags that point at one event', () => {
    const flags = [flag('EXTERNAL_PASTE', ['e1']), flag('LARGE_INSERTION', ['e2'])];
    expect(evidenceFlagReasonsOf(flags, 'e2').map(reason => reason.code)).toEqual([
      'LARGE_INSERTION',
    ]);
    expect(evidenceFlagReasonsOf(flags, 'e3')).toEqual([]);
  });
});

describe('evidenceFlagReasons for AI signals', () => {
  it('names the signals of the AI phases', () => {
    const reasons = evidenceFlagReasons([
      flag('AGENT_REVERT_THEN_PASTE', ['e1']),
      flag('SHARED_PROMPT', ['e2']),
    ]);
    expect(reasons.map(reason => reason.verbatimTitle)).toEqual([null, null]);
    expect(reasons[0].titleKey).toBe(
      'evidencePanel.charts.reviewSignals.types.agentRevertThenPaste',
    );
  });

  it('keeps the code of a signal it does not know to show it verbatim', () => {
    const [reason] = evidenceFlagReasons([flag('SOME_FUTURE_FLAG', ['e1'])]);
    expect(reason.verbatimTitle).toBe('SOME_FUTURE_FLAG');
    expect(reason.category).toBe('REVIEW_SIGNAL');
  });
});

describe('evidenceFlagReasons for CAPTURE_DISABLED', () => {
  it('is an integrity signal with the strongest tone', () => {
    const [reason] = evidenceFlagReasons([flag('CAPTURE_DISABLED', ['e1'])]);
    expect(reason.category).toBe('EVIDENCE_INTEGRITY');
    expect(reason.verbatimTitle).toBeNull();
    expect(reason.titleKey).toBe('evidencePanel.charts.reviewSignals.types.captureDisabled');
    expect(evidenceFlagTone('CAPTURE_DISABLED')).toBe('danger');
    expect(evidenceFlagTone('CHAIN_BREAK')).toBe('neutral');
  });

  const REASONS: readonly (readonly [string, string, string])[] = [
    ['extension-disabled', 'extensionDisabled', 'otra extensión del entorno'],
  ];

  it('shows files changing during a silent capture as a review signal, never as the grave one', () => {
    const [reason] = evidenceFlagReasons([
      flag('CAPTURE_LOST_WHILE_FILES_CHANGED', ['e2'], { reason: 'heartbeat-lost-while-editing' }),
    ]);
    expect(reason.category).toBe('REVIEW_SIGNAL');
    expect(reason.verbatimTitle).toBeNull();
    expect(lookup(reason.titleKey)).toBe(
      'Dejó de registrarse la actividad mientras cambiaban archivos',
    );
    expect(lookup(reason.limitKey)?.toLowerCase()).toContain('no cambia la nota');
    expect(evidenceFlagTone('CAPTURE_LOST_WHILE_FILES_CHANGED')).not.toBe('danger');
  });

  for (const [reasonCode, suffix, words] of REASONS) {
    it(`gives the sentence of the reason ${reasonCode}`, () => {
      const [reason] = evidenceFlagReasons([
        flag('CAPTURE_DISABLED', ['e1'], { reason: reasonCode }),
      ]);
      expect(reason.factsKey).toBe(
        `evidencePanel.charts.reviewSignals.facts.captureDisabled.${suffix}`,
      );
      expect(lookup(reason.factsKey ?? '')?.toLowerCase()).toContain(words);
      expect(lookup(reason.titleKey)).toBe(
        'La extensión que registra la actividad quedó deshabilitada',
      );
    });
  }

  it('falls back to the general explanation for a reason it does not know', () => {
    const [reason] = evidenceFlagReasons([flag('CAPTURE_DISABLED', ['e1'], { reason: 'other' })]);
    expect(reason.factsKey).toBeNull();
    expect(lookup(reason.whyKey)).toBeDefined();
  });
});
