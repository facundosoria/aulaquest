import { afterEach, describe, expect, it } from 'vitest';
import { describeSupervision } from '../supervision/messages';
import { TUTOR_FAILURE_MESSAGES } from '../tutor/tutor-errors';
import { evaluateThresholds, type RequirementCheck } from '../requirements';
import {
  describeLinkRejection,
  describeLostReason,
  describePairingFailure,
  SERVICE_NOT_AVAILABLE_MESSAGE,
} from '../session-errors';
import { describeSetupFailure } from '../setup/view';
import {
  catalogFor,
  getMessageLocale,
  m,
  messageIn,
  setMessageLocale,
  type CoreMessageKey,
  type MessageLocale,
} from './index';

afterEach(() => {
  setMessageLocale('es');
});

/** A requirement check by id; the list holds holes for the checks that do not apply. */
const checkById = (
  checks: readonly (RequirementCheck | undefined)[],
  id: string,
): RequirementCheck | undefined => checks.find((check) => check?.id === id);

const LOCALES: readonly MessageLocale[] = ['es', 'en', 'pt'];
const keys = Object.keys(catalogFor('es')) as CoreMessageKey[];
const placeholdersOf = (text: string): string[] =>
  [...text.matchAll(/\{([a-zA-Z]+)\}/g)].map((match) => match[1] ?? '').sort();

describe('the catalogs', () => {
  it('start in Spanish', () => {
    expect(getMessageLocale()).toBe('es');
  });

  it.each(LOCALES)('%s has exactly the keys of the Spanish one, none empty', (locale) => {
    expect(Object.keys(catalogFor(locale)).sort()).toEqual([...keys].sort());
    for (const key of keys) expect(messageIn(locale, key).trim(), key).not.toBe('');
  });

  it.each(['en', 'pt'] as const)('%s keeps the placeholders of the Spanish sentence', (locale) => {
    for (const key of keys) {
      expect(placeholdersOf(messageIn(locale, key)), `${locale} ${key}`).toEqual(
        placeholdersOf(messageIn('es', key)),
      );
    }
  });

  it('English holds no Spanish characters or voseo', () => {
    for (const key of keys) {
      const text = messageIn('en', key);
      expect(text, key).not.toMatch(/[áéíóúñ¿¡]/i);
      expect(text, key).not.toMatch(/\b(probá|abrí|revisá|reiniciá|volvé|ejecutá)\b/i);
    }
  });

  it('Portuguese holds no Spanish voseo or inverted marks', () => {
    for (const key of keys) {
      const text = messageIn('pt', key);
      expect(text, key).not.toMatch(/[ñ¿¡]/);
      expect(text, key).not.toMatch(/\b(probá|abrí|revisá|reiniciá|volvé|ejecutá)\b/i);
    }
  });

  it.each(['en', 'pt'] as const)(
    '%s leaves a sentence of four words or more untranslated never',
    (locale) => {
      const same = keys.filter(
        (key) =>
          messageIn(locale, key) === messageIn('es', key) &&
          messageIn('es', key)
            .replace(/\{[a-zA-Z]+\}/g, '')
            .split(/\s+/)
            .filter(Boolean).length >= 4,
      );
      expect(same).toEqual([]);
    },
  );
});

describe('m', () => {
  it('fills placeholders, and leaves a missing one visible', () => {
    expect(m('sessionErrors.el-servidor-tuvo-un-problema', { status: 503 })).toBe(
      'El servidor tuvo un problema (HTTP 503). Probá de nuevo en unos minutos.',
    );
    expect(m('sessionErrors.el-servidor-tuvo-un-problema')).toContain('{status}');
  });

  it.each([
    ['es', 'El servidor tuvo un problema (HTTP 503). Probá de nuevo en unos minutos.'],
    ['en', 'The server had a problem (HTTP 503). Try again in a few minutes.'],
    ['pt', 'O servidor teve um problema (HTTP 503). Tente de novo em alguns minutos.'],
  ] as const)('words it in %s', (locale, expected) => {
    setMessageLocale(locale);
    expect(m('sessionErrors.el-servidor-tuvo-un-problema', { status: 503 })).toBe(expected);
  });
});

describe('the sentences the core builds follow the language', () => {
  const spanishOf = (build: () => string): string => build();

  it('lost-session, link-rejection and pairing sentences', () => {
    const lost = spanishOf(() => describeLostReason('expired'));
    const link = spanishOf(() => describeLinkRejection('invalid-code'));
    const pairing = spanishOf(
      () => describePairingFailure({ kind: 'network', timedOut: true }).message,
    );
    setMessageLocale('en');
    expect(describeLostReason('expired')).not.toBe(lost);
    expect(describeLostReason('expired')).toMatch(/Your session expired/);
    expect(describeLinkRejection('invalid-code')).not.toBe(link);
    expect(describePairingFailure({ kind: 'network', timedOut: true }).message).not.toBe(pairing);
    setMessageLocale('pt');
    expect(describeLostReason('expired')).toMatch(/A sua sessão venceu/);
  });

  it('constants that were evaluated at import are worded when they are read', () => {
    const spanish = SERVICE_NOT_AVAILABLE_MESSAGE();
    setMessageLocale('en');
    expect(SERVICE_NOT_AVAILABLE_MESSAGE()).not.toBe(spanish);
    expect(SERVICE_NOT_AVAILABLE_MESSAGE()).toMatch(/assessment service/);
  });

  it('tables read the language at the moment they are used', () => {
    const spanish = TUTOR_FAILURE_MESSAGES.offline;
    setMessageLocale('pt');
    expect(TUTOR_FAILURE_MESSAGES.offline).toBe('Conecte-se de novo antes de consultar o tutor.');
    expect(TUTOR_FAILURE_MESSAGES.offline).not.toBe(spanish);
    setMessageLocale('es');
    expect(TUTOR_FAILURE_MESSAGES.offline).toBe(spanish);
  });

  it('setup, supervision and requirement sentences', () => {
    const base = describeSetupFailure('FREE_DISK');
    const supervision = describeSupervision('editor', 'degraded');
    const checks = evaluateThresholds({
      totalRamBytes: 1,
      freeDiskBytes: 1,
      dockerRunning: true,
      dockerVersion: '20.10.7',
      wsl2: 'missing',
    });
    setMessageLocale('en');
    expect(describeSetupFailure('FREE_DISK')).not.toBe(base);
    expect(describeSetupFailure('FREE_DISK')).toMatch(/free disk space/);
    expect(describeSupervision('editor', 'degraded').title).not.toBe(supervision.title);
    expect(describeSupervision('editor', 'degraded').title).toBe('The editor stopped');
    const english = evaluateThresholds({
      totalRamBytes: 1,
      freeDiskBytes: 1,
      dockerRunning: true,
      dockerVersion: '20.10.7',
      wsl2: 'missing',
    });
    const ram = checkById(english, 'ram');
    expect(ram?.remediation).toMatch(/GB of RAM are needed/);
    expect(checkById(checks, 'ram')?.remediation).toMatch(/Hace falta/);
  });
});
