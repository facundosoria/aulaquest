import { describe, expect, it } from 'vitest';
import { declinedNotice, logoutNotice, mainNotice } from './session-status';

describe('logoutNotice', () => {
  it('CA3: an offline logout says the server still holds the session', () => {
    const notice = logoutNotice({ wiped: true, backendNotified: false });
    expect(notice?.tone).toBe('warn');
    expect(notice?.text).toMatch(/No pudimos avisarle al servidor/);
    expect(notice?.text).toMatch(/sigue abierta/);
  });

  it('says nothing after a complete logout and warns about a partial wipe first', () => {
    expect(logoutNotice({ wiped: true, backendNotified: true })).toBeUndefined();
    expect(logoutNotice({ wiped: false, backendNotified: true })?.text).toMatch(
      /no se pudo borrar/,
    );
    expect(logoutNotice({ wiped: false, backendNotified: false })?.text).toMatch(
      /no se pudo borrar/,
    );
  });
});

describe('declinedNotice()', () => {
  it('says that nothing was created or sent and how to go on, without alarm', () => {
    expect(declinedNotice().tone).toBe('info');
    expect(declinedNotice().title).toBe('Rechazaste el consentimiento');
    expect(declinedNotice().text).toMatch(/ninguna sesión/);
    expect(declinedNotice().text).toMatch(/ni se envió nada/);
    expect(declinedNotice().text).toMatch(/volver a abrir el enlace/);
  });
});

describe('mainNotice', () => {
  it('shows the sentence of the main process as it came, under a plain title', () => {
    expect(mainNotice('A pairing link was ignored.')).toEqual({
      tone: 'info',
      title: 'Aviso',
      text: 'A pairing link was ignored.',
    });
  });
});
