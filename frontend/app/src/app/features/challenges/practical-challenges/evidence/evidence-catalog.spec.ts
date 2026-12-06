import { FakeI18nPort, spanishI18n } from '../../../../core/i18n/i18n-testing';
import es from '../../../../../assets/i18n/es.json';
import en from '../../../../../assets/i18n/en.json';

import {
  EVIDENCE_CATALOG_VERSION,
  EVIDENCE_EVENT_CATALOG,
  EVIDENCE_GROUPS,
  evidenceEventSummary,
  evidenceEventText,
  evidenceSkippedKeyText,
  evidenceText,
  evidenceValueText,
} from './evidence-catalog';
import { TimelineItem } from './evidence-panel.models';

describe('versioned evidence presentation catalog', () => {
  it('covers every current client, server and supported historical event in both languages', () => {
    const expected = [
      'CLIENT_LOGOUT',
      'APP_FOCUS_LOST',
      'APP_FOCUS_GAINED',
      'HEARTBEAT',
      'ENV_REPORTED',
      'FILE_CHANGED',
      'FILE_SNAPSHOT',
      'PTY_COMMAND',
      'PTY_OUTPUT',
      'RUN_STARTED',
      'RUN_FINISHED',
      'EGRESS_BLOCKED',
      'REDACTION_APPLIED',
      'BUFFER_RESUMED',
      'CAPTURE_INTERRUPTED',
      'CAPTURE_RESUMED',
      'EDITOR_COPY',
      'EDITOR_PASTE',
      'EDITOR_INSERTION',
      'PREVIEW_WINDOW_OPENED',
      'PREVIEW_WINDOW_CLOSED',
      'DEVTOOLS_OPENED',
      'DEVTOOLS_CLOSED',
      'BROWSER_CONSOLE_SUMMARY',
      'BROWSER_CONSOLE_LOG',
      'DEVTOOLS_CONSOLE_COMMAND',
      'APP_QUIT',
      'SESSION_STARTED',
      'SESSION_SUPERSEDED',
      'SESSION_REVOKED',
      'SESSION_ENDED',
      'SESSION_STATE_CHANGED',
      'SESSION_CONSENT_RECORDED',
      'GIT_PUSH_ACCEPTED',
      'GIT_PUSH_REJECTED',
      'AI_REQUEST',
      'AI_RESPONSE',
      'AI_REJECTED',
      'ATTEMPT_FROZEN',
      'BATCH_REJECTED',
      'PAYLOAD_ERASED',
      'ANCHOR_PUBLISHED',
      'CHAIN_VERDICT',
      'GAP_VERDICT',
      'RUN_OBSERVED',
      'PUSH_ACCEPTED',
      'GIT_FETCH',
      'TUTOR_INTERACTION',
      'INGESTION_REJECTED',
      'AI_POLICY_DENIED',
      'AI_TOOL_CALL',
      'AI_TURN_FINISHED',
      'AGENT_EDIT_APPLIED',
      'AGENT_EDIT_REVERTED',
      'AGENT_EDIT_PROPOSED',
      'AGENT_EDIT_RESOLVED',
      'IDE_AI_SETTINGS_CHANGED',
    ];
    expect(Object.keys(EVIDENCE_EVENT_CATALOG).sort()).toEqual(expected.sort());
    expect(EVIDENCE_CATALOG_VERSION).toBe('1');
    expect(EVIDENCE_GROUPS.length).toBe(5);
    expect(EVIDENCE_EVENT_CATALOG['ENV_REPORTED'].group).toBe('workspace');
    for (const type of [
      'BUFFER_RESUMED',
      'SESSION_CONSENT_RECORDED',
      'AI_REJECTED',
      'GIT_PUSH_REJECTED',
      'INGESTION_REJECTED',
    ])
      expect(EVIDENCE_EVENT_CATALOG[type].group).toBe('quality');
    for (const [type, entry] of Object.entries(EVIDENCE_EVENT_CATALOG)) {
      expect(EVIDENCE_GROUPS).toContain(entry.group);
      for (const dictionary of [es, en]) {
        const value =
          dictionary.evidencePanel.catalog.events[
            entry.key as keyof typeof dictionary.evidencePanel.catalog.events
          ];
        expect(value.name.length).toBeGreaterThan(5);
        expect(value.help.length).toBeGreaterThan(40);
        expect(value.name).not.toContain(type);
      }
    }
  });

  it('places the preview window events in the group that explains them, as the telemetry API does', () => {
    for (const type of [
      'PREVIEW_WINDOW_OPENED',
      'PREVIEW_WINDOW_CLOSED',
      'DEVTOOLS_OPENED',
      'DEVTOOLS_CLOSED',
    ])
      expect(EVIDENCE_EVENT_CATALOG[type].group).toBe('workspace');
    expect(EVIDENCE_EVENT_CATALOG['BROWSER_CONSOLE_SUMMARY'].group).toBe('execution');
    expect(EVIDENCE_EVENT_CATALOG['BROWSER_CONSOLE_LOG'].group).toBe('execution');
    expect(EVIDENCE_EVENT_CATALOG['APP_QUIT'].group).toBe('connection');
  });

  it('names the preview window events in Spanish and says developer tools edits leave no trace', () => {
    const i18n = spanishI18n();
    expect(evidenceEventText(i18n, 'PREVIEW_WINDOW_OPENED')).toBe(
      'Se abrió la vista previa de la aplicación',
    );
    expect(evidenceEventText(i18n, 'DEVTOOLS_OPENED', 'help')).toContain('no deja otro rastro');
    expect(evidenceEventText(i18n, 'BROWSER_CONSOLE_SUMMARY')).toBe(
      'Resumen de la consola de la vista previa',
    );
    expect(evidenceEventText(i18n, 'BROWSER_CONSOLE_LOG')).toBe(
      'Mensajes de la consola de la vista previa',
    );
    expect(evidenceEventText(i18n, 'BROWSER_CONSOLE_LOG', 'help')).toContain(
      'no muestra lo que el alumno escribió en las herramientas de desarrollo',
    );
    expect(evidenceEventText(i18n, 'APP_QUIT', 'help')).toContain('no es una sanción');
  });

  it('uses Spanish names and safe help without exposing codes or missing keys', () => {
    const i18n = spanishI18n();
    expect(evidenceEventText(i18n, 'APP_FOCUS_LOST')).toBe('La aplicación perdió el foco');
    expect(evidenceEventText(i18n, 'APP_FOCUS_LOST', 'help')).toContain(
      'No identifica otra aplicación',
    );
    for (const type of ['FUTURE_EVENT', '__proto__', 'toString']) {
      expect(evidenceEventText(i18n, type)).toBe(es.evidencePanel.catalog.unknown.name);
      expect(evidenceEventText(i18n, type, 'help')).toBe(es.evidencePanel.catalog.unknown.help);
    }
    const missing = new FakeI18nPort();
    expect(evidenceEventText(missing, 'FILE_CHANGED')).toBe(es.evidencePanel.catalog.unknown.name);
    expect(evidenceEventText(missing, 'FUTURE', 'help')).toBe(
      es.evidencePanel.catalog.unknown.help,
    );
    expect(evidenceText(missing, 'missing')).toBe(es.evidencePanel.catalog.unknown.name);
    expect(evidenceText(i18n, 'missing')).toBe(es.evidencePanel.catalog.unknown.name);
  });

  it('translates structured values, sanitizes arbitrary reasons and ignores free-form summaries', () => {
    const i18n = spanishI18n();
    expect(evidenceValueText(i18n, 'chain', 'OK')).toBe('Cadena continua');
    expect(evidenceValueText(i18n, 'reason', 'secret exception /tmp/private')).toBe(
      'Motivo no determinado',
    );
    expect(evidenceValueText(i18n, '__proto__', 'constructor')).toBe(
      es.evidencePanel.catalog.unknown.name,
    );
    expect(evidenceValueText(i18n, 'source', 'toString')).toBe('Origen no clasificado');
    expect(
      evidenceEventSummary(i18n, {
        source: 'SERVER',
        summary: 'FILE_CHANGED secret text',
      } as TimelineItem),
    ).toBe('Observado por el servidor');
  });

  it('words a skipped key by retention and keeps a dynamic provider id readable', () => {
    const i18n = spanishI18n();

    expect(
      evidenceSkippedKeyText(i18n, { provider: 'api-groq-com', reason: 'retention_not_allowed' }),
    ).toBe(
      'Se salteó la key de api-groq-com: el modelo no está aceptado para este nivel con key de alumno',
    );
    expect(
      evidenceSkippedKeyText(i18n, { provider: 'openai', reason: 'quota_cooldown' }),
    ).toContain('Se salteó la key de Openai');
  });
});
