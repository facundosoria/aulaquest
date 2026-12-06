import { describe, expect, it } from 'vitest';

import {
  describeEvidenceChip,
  describeTelemetryStatus,
  evidenceAlert,
  evidenceAlertSentence,
} from './telemetry-status';

describe('evidence alerts (announced on change, shown as a banner)', () => {
  const status = (state: 'online' | 'blocked' | 'stopped') =>
    ({ state, queuedEvents: 0, queuedBytes: 0, capacityBytes: 1000 }) as const;

  it('is `attention` when blocked and `stopped` only once the student is working', () => {
    expect(evidenceAlert(status('blocked'), 'during')).toBe('attention');
    expect(evidenceAlert(status('blocked'), 'before')).toBe('attention');
    expect(evidenceAlert(status('stopped'), 'during')).toBe('stopped');
    expect(evidenceAlert(status('stopped'), 'before')).toBeUndefined();
    expect(evidenceAlert(status('online'), 'during')).toBeUndefined();
    expect(evidenceAlert(status('blocked'), 'submitted')).toBeUndefined();
    expect(evidenceAlert(undefined, 'during')).toBeUndefined();
  });

  it('has one polite sentence per CHANGE and none while the alert stays the same', () => {
    expect(evidenceAlertSentence(undefined, undefined)).toBeUndefined();
    expect(evidenceAlertSentence('attention', 'attention')).toBeUndefined();
    expect(evidenceAlertSentence(undefined, 'attention')).toMatch(/requiere atención/);
    expect(evidenceAlertSentence(undefined, 'stopped')).toMatch(/se detuvo/);
    expect(evidenceAlertSentence('attention', undefined)).toMatch(/volvió a registrarse/);
    expect(evidenceAlertSentence('attention', 'stopped')).toMatch(/se detuvo/);
  });
});

describe('describeEvidenceChip', () => {
  const status = (state: 'starting' | 'online' | 'offline' | 'blocked' | 'stopped') =>
    ({ state, queuedEvents: 0, queuedBytes: 0, capacityBytes: 1000 }) as const;

  it('says the state in words, never by colour alone', () => {
    expect(describeEvidenceChip(status('online'), 'during')).toEqual({
      tone: 'ok',
      label: 'Evidencia activa',
    });
    expect(describeEvidenceChip(status('starting'), 'during')).toEqual({
      tone: 'info',
      label: 'Evidencia iniciando',
    });
    expect(describeEvidenceChip(status('offline'), 'during')).toEqual({
      tone: 'warn',
      label: 'Evidencia en cola',
    });
    expect(describeEvidenceChip(status('blocked'), 'during')).toEqual({
      tone: 'bad',
      label: 'Evidencia: requiere atención',
    });
  });

  it('is neutral before the student started and warns when capture stopped during the attempt', () => {
    expect(describeEvidenceChip(undefined, 'before')).toEqual({
      tone: 'neutral',
      label: 'Evidencia sin iniciar',
    });
    expect(describeEvidenceChip(status('stopped'), 'before').label).toBe('Evidencia sin iniciar');
    expect(describeEvidenceChip(status('stopped'), 'during')).toEqual({
      tone: 'warn',
      label: 'Evidencia detenida',
    });
  });

  it('warns about a nearly full queue and about an interrupted capturer', () => {
    expect(describeEvidenceChip({ ...status('online'), queuedBytes: 950 }, 'during').label).toBe(
      'Evidencia: cola casi llena',
    );
    expect(
      describeEvidenceChip(
        { ...status('online'), capturers: [{ component: 'clipboard', status: 'interrupted' }] },
        'during',
      ),
    ).toEqual({ tone: 'warn', label: 'Evidencia con interrupciones' });
  });

  it('shows the evidence as sent once the attempt was submitted', () => {
    expect(describeEvidenceChip(status('stopped'), 'submitted')).toEqual({
      tone: 'ok',
      label: 'Evidencia enviada',
    });
  });
});

describe('describeTelemetryStatus', () => {
  it('shows offline buffer usage without implying evidence was lost', () => {
    expect(
      describeTelemetryStatus({
        state: 'offline',
        queuedEvents: 4,
        queuedBytes: 1536,
        capacityBytes: 1024 * 1024,
      }),
    ).toEqual({
      title: 'Sin conexión con el backend: la evidencia queda en cola',
      detail: '4 eventos en cola (1,5 KiB). El agente reintenta solo.',
      tone: 'warn',
    });
  });

  it('shows a blocked state separately from a network outage', () => {
    expect(
      describeTelemetryStatus({
        state: 'blocked',
        queuedEvents: 0,
        queuedBytes: 0,
        capacityBytes: 1024,
      }),
    ).toMatchObject({
      title: 'El registro de evidencia necesita atención',
      tone: 'fail',
    });
  });

  it('warns at 90 percent of the bounded local buffer', () => {
    expect(
      describeTelemetryStatus({
        state: 'online',
        queuedEvents: 90,
        queuedBytes: 900,
        capacityBytes: 1_000,
      }),
    ).toMatchObject({ title: 'La cola de evidencia está casi llena', tone: 'warn' });
  });

  it('names an interrupted capturer and its observed reason', () => {
    const view = describeTelemetryStatus({
      state: 'online',
      queuedEvents: 1,
      queuedBytes: 10,
      capacityBytes: 1_000,
      capturers: [
        { component: 'clipboard', status: 'interrupted', reason: 'clipboard-read-unavailable' },
      ],
    });

    expect(view.tone).toBe('warn');
    expect(view.detail).toContain(
      'se interrumpió la captura de clipboard (clipboard-read-unavailable)',
    );
  });

  it('does not change a healthy status when every capturer records', () => {
    expect(
      describeTelemetryStatus({
        state: 'online',
        queuedEvents: 0,
        queuedBytes: 0,
        capacityBytes: 1_000,
        capturers: [],
      }),
    ).toMatchObject({ tone: 'ok' });
  });
});
