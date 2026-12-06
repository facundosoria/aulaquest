import { Alert } from './alerts.models';
import { englishI18n, spanishI18n } from '../../../../../core/i18n/i18n-testing';
import { formatAlertDescription } from './alerts-formatter';

describe('alerts-formatter', () => {
  const es = spanishI18n();

  const baseAlert: Alert = {
    id: 'al-test',
    thresholdId: 'th-test',
    indicator: 'FAILURE_RATE',
    courseId: 'CURS-101',
    currentValue: 45,
    status: 'ACTIVE',
    triggeredAt: '2026-10-13T10:00:00Z',
    resolvedAt: null,
    details: null,
  };

  it('returns fallback when details is null or empty', () => {
    expect(formatAlertDescription({ ...baseAlert, details: null }, es)).toBe(
      'Sin detalles adicionales registrados.',
    );
    expect(formatAlertDescription({ ...baseAlert, details: '   ' }, es)).toBe(
      'Sin detalles adicionales registrados.',
    );
  });

  it('formats upper threshold breach with unit', () => {
    const alert: Alert = {
      ...baseAlert,
      currentValue: 55,
      details:
        'Indicator FAILURE_RATE breached threshold: current value=55 (boundaries: min=null, max=50)',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (55 %) superó el límite máximo tolerado de 50 %.',
    );
  });

  it('formats lower threshold breach with unit', () => {
    const alert: Alert = {
      ...baseAlert,
      indicator: 'CSAT_SATISFACTION',
      currentValue: 60,
      details:
        'Indicator CSAT_SATISFACTION breached threshold: current value=60 (boundaries: min=70, max=null)',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (60 %) cayó por debajo del límite mínimo tolerado de 70 %.',
    );
  });

  it('formats bounded range breach with both min and max', () => {
    const alert: Alert = {
      ...baseAlert,
      indicator: 'INACTIVITY_DAYS',
      currentValue: 25,
      details:
        'Indicator INACTIVITY_DAYS breached threshold: current value=25 (boundaries: min=5, max=20)',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (25 días) transgredió el rango aceptable (5 días — 20 días).',
    );
  });

  it('formats restored values message', () => {
    const alert: Alert = {
      ...baseAlert,
      currentValue: 20,
      status: 'RESOLVED',
      details:
        'Indicator FAILURE_RATE value 20 restored to acceptable boundaries (min: 0, max: 30)',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (20 %) se restableció dentro del rango aceptable (0 % — 30 %).',
    );
  });

  it('formats manual resolution standalone', () => {
    const alert: Alert = {
      ...baseAlert,
      status: 'RESOLVED',
      details: 'Alert resolved manually by administrator',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'Alerta resuelta manualmente por el administrador.',
    );
  });

  it('formats breach combined with manual resolution suffix', () => {
    const alert: Alert = {
      ...baseAlert,
      currentValue: 55,
      status: 'RESOLVED',
      details:
        'Indicator FAILURE_RATE breached threshold: current value=55 (boundaries: min=null, max=50) | Alert resolved manually by administrator',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (55 %) superó el límite máximo tolerado de 50 %. (Resuelta manualmente por el administrador)',
    );
  });

  it('shows the boundaries without the trailing zeros the backend prints', () => {
    const alert: Alert = {
      ...baseAlert,
      currentValue: 55,
      details:
        'Indicator FAILURE_RATE breached threshold: current value=55.00 (boundaries: min=null, max=50.00)',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (55 %) superó el límite máximo tolerado de 50 %.',
    );
  });

  it('keeps the manual resolution note on a bounded range breach', () => {
    const alert: Alert = {
      ...baseAlert,
      indicator: 'INACTIVITY_DAYS',
      currentValue: 25,
      status: 'RESOLVED',
      details:
        'Indicator INACTIVITY_DAYS breached threshold: current value=25 (boundaries: min=5, max=20) | Alert resolved manually by administrator',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (25 días) transgredió el rango aceptable (5 días — 20 días). (Resuelta manualmente por el administrador)',
    );
  });

  it('keeps the manual resolution note on a lower threshold breach', () => {
    const alert: Alert = {
      ...baseAlert,
      indicator: 'CSAT_SATISFACTION',
      currentValue: 60,
      status: 'RESOLVED',
      details:
        'Indicator CSAT_SATISFACTION breached threshold: current value=60 (boundaries: min=70, max=null) | Alert resolved manually by administrator',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (60 %) cayó por debajo del límite mínimo tolerado de 70 %. (Resuelta manualmente por el administrador)',
    );
  });

  it('says the threshold was crossed when the breach text has no boundaries', () => {
    const alert: Alert = { ...baseAlert, details: 'Indicator FAILURE_RATE breached threshold' };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (45 %) transgredió el umbral configurado.',
    );
  });

  it('says the threshold was crossed when both boundaries come as null', () => {
    const alert: Alert = {
      ...baseAlert,
      details:
        'Indicator FAILURE_RATE breached threshold: current value=45 (boundaries: min=null, max=null)',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (45 %) transgredió el umbral configurado.',
    );
  });

  it('names the missing boundary when a restored range has no minimum', () => {
    const alert: Alert = {
      ...baseAlert,
      currentValue: 20,
      status: 'RESOLVED',
      details:
        'Indicator FAILURE_RATE value 20 restored to acceptable boundaries (min: null, max: 30)',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (20 %) se restableció dentro del rango aceptable (sin mín. — 30 %).',
    );
  });

  it('formats the known legacy Spanish breach message in the current language', () => {
    const alert: Alert = {
      ...baseAlert,
      details: 'La tasa de reprobación superó el límite fijado.',
    };
    expect(formatAlertDescription(alert, es)).toBe(
      'El valor registrado (45 %) transgredió el umbral configurado.',
    );
  });

  it('preserves arbitrary custom text when there is no translation contract', () => {
    const alert: Alert = { ...baseAlert, details: 'Mensaje personalizado del equipo docente.' };
    expect(formatAlertDescription(alert, es)).toBe('Mensaje personalizado del equipo docente.');
  });
});

describe('alerts-formatter in English', () => {
  const en = englishI18n();
  const alert: Alert = {
    id: 'al-en',
    thresholdId: 'th-en',
    indicator: 'INACTIVITY_DAYS',
    courseId: 'CURS-101',
    currentValue: 12,
    status: 'ACTIVE',
    triggeredAt: '2026-10-13T10:00:00Z',
    resolvedAt: null,
    details: 'Value 12 breached threshold boundaries: min=null, max=7',
  };

  it('describes a breach with the value and the limit in English, with their unit', () => {
    expect(formatAlertDescription(alert, en)).toBe(
      'The recorded value (12 days) went over the maximum allowed of 7 days.',
    );
  });

  it('says in English that an alert has no details', () => {
    expect(formatAlertDescription({ ...alert, details: null }, en)).toBe(
      'No additional details recorded.',
    );
  });

  it('translates the known legacy Spanish breach message into English', () => {
    expect(
      formatAlertDescription(
        { ...alert, details: 'La tasa de reprobación superó el límite fijado.' },
        en,
      ),
    ).toBe('The recorded value (12 days) broke the configured threshold.');
  });
});
