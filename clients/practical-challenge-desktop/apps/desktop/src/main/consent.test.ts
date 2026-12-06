import { createHash } from 'node:crypto';
import { describe, expect, it } from 'vitest';
import consentTextV2026_1 from './consent/consent-2026-1.md?raw';
import consentTextV2 from './consent/consent-2.es.md?raw';
import consentTextV3 from './consent/consent-3.es.md?raw';
import consentTextV5 from './consent/consent-5.es.md?raw';
import consentTextV6 from './consent/consent-6.es.md?raw';
import consentTextV7 from './consent/consent-7.es.md?raw';
import {
  AI_EVENTS_CONSENT_VERSION,
  consentCoversAiEvents,
  consentCoversDevtoolsConsole,
  DEVTOOLS_CONSOLE_CONSENT_VERSION,
} from '@tpi/contracts';
import { CONSENT_VERSION, currentConsentText } from './consent';
import { createConsentText } from './consent-text';

/**
 * SHA-256 of `consent/consent-2026-1.md`. If this test fails you edited a text that students may
 * already have accepted: create a new `consent-YYYY-N.md`, bump `CONSENT_VERSION` and pin the new
 * hash, but never change a published version in place.
 */
const PINNED_HASH_2026_1 = '6b83f45e11de65daaf62afe89ee893f3726c7cfe1bf1697a6a49b9d909d54394';

/** SHA-256 of `consent/consent-2.es.md`, a verbatim copy of the backend text, version 2. */
const PINNED_HASH_2 = '0920838f83a34cf51e0b60118e38dd6398e0e1bd1f10d322edcd53e3d247d20e';

/** SHA-256 of `consent/consent-3.es.md`, a verbatim copy of the backend text, version 3. */
const PINNED_HASH_3 = '017e217e617817b1182acda54d84ba3c7cc3ee2e0de3ffd78e78667abab2d011';

/** SHA-256 of `consent/consent-4.es.md`, a verbatim copy of the backend text, version 4. */
const PINNED_HASH_4 = '7cc82e47571445a29f32a563f0862ca1b24998ab438140fc5d5792c43ff77b0d';

/**
 * SHA-256 of `consent/consent-5.es.md`, a verbatim copy of the backend text, version 5. It is published
 * (it discloses the console messages of the preview) and must never change, not even a byte.
 */
const PINNED_HASH_5 = '28cb0687e2f4b076ebff853cfc6253cd13cd780f921ec5d8f0ccf68398d3fa97';

/**
 * SHA-256 of `consent/consent-6.es.md`, a verbatim copy of the backend text, version 6: version 5 plus
 * the AI assistant disclosures that `AI_EVENTS_CONSENT_VERSION` needs.
 */
const PINNED_HASH_6 = '2aba5a098997ebf9d4d1fd8abd9f37c8a09c3af6a8ce6f9ad6b1d3bac0a1ccf5';

/**
 * SHA-256 of `consent/consent-7.es.md`, a verbatim copy of the backend text, version 7: version 6 plus the
 * expressions typed in the console of the preview developer tools and their results.
 */
const PINNED_HASH_7 = '3c83ed3f42a59ff73f56bd1b9679f3754414afa9a8efdf90a795a856200b5865';

describe('createConsentText', () => {
  it('hashes the exact UTF-8 bytes of the text shown', async () => {
    const text = 'Línea con acento\r\ny salto CRLF\n';
    const { textHash } = await createConsentText({ version: 'x', text }).current();
    expect(textHash).toBe(createHash('sha256').update(Buffer.from(text, 'utf8')).digest('hex'));
    expect(textHash).toMatch(/^[0-9a-f]{64}$/);
  });

  it('gives a different hash for a one character change', async () => {
    const a = await createConsentText({ version: 'x', text: 'abc' }).current();
    const b = await createConsentText({ version: 'x', text: 'abd' }).current();
    expect(a.textHash).not.toBe(b.textHash);
  });
});

describe('published consent text 2026-1 (immutable)', () => {
  it('keeps the exact bytes students may already have accepted', () => {
    expect(createHash('sha256').update(Buffer.from(consentTextV2026_1, 'utf8')).digest('hex')).toBe(
      PINNED_HASH_2026_1,
    );
  });
});

describe('published consent text 2 (immutable)', () => {
  it('keeps the exact bytes the sessions paired under version 2 accepted', () => {
    expect(createHash('sha256').update(Buffer.from(consentTextV2, 'utf8')).digest('hex')).toBe(
      PINNED_HASH_2,
    );
  });
});

describe('published consent text 3 (immutable)', () => {
  it('keeps the exact bytes the sessions paired under version 3 accepted', () => {
    expect(createHash('sha256').update(Buffer.from(consentTextV3, 'utf8')).digest('hex')).toBe(
      PINNED_HASH_3,
    );
  });

  it('still discloses the preview window and what is not recorded of it', () => {
    expect(consentTextV3).toMatch(/vista previa de tu aplicación/);
    expect(consentTextV3).toMatch(/no se registra qué escribís ni qué modificás ahí/);
    expect(consentTextV3).not.toMatch(/atajo de pegar/);
  });
});

describe('bundled consent text, version 4 (DSK-004)', () => {
  it('mirrors the backend version 4 and keeps the hash pinned', async () => {
    const consent = await currentConsentText().current();
    expect(consent.version).toBe('4');
    expect(CONSENT_VERSION).toBe('4');
    expect(consent.textHash).toBe(PINNED_HASH_4);
  });

  it('discloses the insertions, the device fingerprint and the comparison between students', async () => {
    const { text } = await currentConsentText().current();
    expect(text).toMatch(/sin que uses el atajo de pegar/);
    expect(text).toMatch(/nunca el texto en sí/);
    expect(text).toMatch(/una huella de tu equipo/);
    expect(text).toMatch(/detectar copias entre entregas/);
    expect(text).toMatch(/mismo desafío y curso/);
    expect(text).toMatch(/No son una acusación ni cambian tu nota por sí solas/);
    expect(text).toMatch(/A los demás alumnos no se les muestra tu código/);
    expect(text).toMatch(/el texto de los bloques que entran sin el atajo de pegar/);
  });

  it('keeps the preview window disclosures of version 3', async () => {
    const { text } = await currentConsentText().current();
    expect(text).toMatch(/vista previa de tu aplicación/);
    expect(text).toMatch(/herramientas para desarrolladores del navegador/);
    expect(text).toMatch(/tachan los secretos/);
    expect(text).toMatch(/dirección distinta de la permitida/);
    expect(text).toMatch(/no se registra qué escribís ni qué modificás ahí/);
  });

  it('is in Spanish with the seven numbered sections of the backend text', async () => {
    const { text } = await currentConsentText().current();
    for (const heading of [
      '# Consentimiento para el entorno de práctica',
      '## 1. Qué se registra',
      '## 2. Qué no se registra',
      '## 3. Para qué sirve',
      '## 4. Comparación entre alumnos',
      '## 5. Quién puede verlo',
      '## 6. Cuánto tiempo se guarda',
      '## 7. Qué pasa si no aceptás',
    ]) {
      expect(text).toContain(heading);
    }
  });

  it('discloses clipboard and focus capture, who sees it and for how long', async () => {
    const { text } = await currentConsentText().current();
    expect(text).toMatch(/copiar y pegar en el IDE/);
    expect(text).toMatch(/pierde y recupera el foco/);
    expect(text).toMatch(/Los profesores del curso y el personal autorizado de la cátedra/);
    expect(text).toMatch(/Se guarda durante cinco años/);
  });

  it('says that declining records nothing', async () => {
    const { text } = await currentConsentText().current();
    expect(text).toMatch(/Si no aceptás, la aplicación no inicia la sesión y no se registra nada/);
  });

  it('uses LF line endings on every platform, so the hash is stable', async () => {
    const { text } = await currentConsentText().current();
    expect(text).not.toContain('\r');
  });
});

describe('consent text 5 (published, pinned, not offered by the bundled flow)', () => {
  it('is a verbatim copy of the backend text', () => {
    expect(createHash('sha256').update(Buffer.from(consentTextV5, 'utf8')).digest('hex')).toBe(
      PINNED_HASH_5,
    );
  });

  it('discloses the console messages and keeps the developer tools unrecorded', () => {
    expect(consentTextV5).toContain('los mensajes que tu página escribe en esa consola');
    expect(consentTextV5).toContain('no la expresión que escribiste');
  });

  it('does not disclose the AI assistant events, so they are never recorded under it', () => {
    expect(consentTextV5).not.toContain('asistente de inteligencia artificial');
    expect(consentTextV5).not.toContain('los cambios que el asistente propone');
    expect(consentCoversAiEvents('5')).toBe(false);
  });

  it('is not the version the bundled flow offers', () => {
    expect(CONSENT_VERSION).toBe('4');
  });
});

describe('consent text 6 (AI assistant disclosures, pinned)', () => {
  it('is a verbatim copy of the backend text', () => {
    expect(createHash('sha256').update(Buffer.from(consentTextV6, 'utf8')).digest('hex')).toBe(
      PINNED_HASH_6,
    );
    expect(consentTextV6).not.toContain('\r');
  });

  it('is the version the AI client events need', () => {
    expect(AI_EVENTS_CONSENT_VERSION).toBe(6);
    expect(consentCoversAiEvents('6')).toBe(true);
  });

  it('keeps every disclosure of version 5', () => {
    const v5Lines = consentTextV5.split('\n').filter((line) => line.trim() !== '');
    const purpose = v5Lines.find((line) => line.startsWith('Sirve para conocer'));
    for (const line of v5Lines) {
      if (line === purpose) continue; // version 6 extends this paragraph
      expect(consentTextV6, line.slice(0, 60)).toContain(line);
    }
    expect(consentTextV6).toContain('Sirve para conocer cómo resolviste el desafío');
  });

  it('names the assistant requests, answers and returned code', () => {
    expect(consentTextV6).toContain('el uso del asistente de inteligencia artificial del entorno');
    expect(consentTextV6).toContain('las preguntas que le hacés y las respuestas que recibís');
    expect(consentTextV6).toContain('el código que te devuelve');
  });

  it('names the proposed edits: path, patch hash, line fingerprints and the resolution', () => {
    expect(consentTextV6).toContain('los cambios que el asistente propone en tus archivos');
    expect(consentTextV6).toContain('la ruta del archivo');
    expect(consentTextV6).toContain('una huella del cambio propuesto');
    expect(consentTextV6).toContain('una huella de cada línea que agrega (no su texto)');
    expect(consentTextV6).toMatch(/si lo aceptás entero.*si lo rechazás/);
    expect(consentTextV6).toContain(
      'deshacés o borrás líneas que venían de un cambio del asistente',
    );
  });

  it('names the launcher of a run and the hashes of the IDE AI settings', () => {
    expect(consentTextV6).toContain('quién lanzó cada ejecución de tu código');
    expect(consentTextV6).toContain('una huella de sus valores');
    expect(consentTextV6).toContain('fuera de la carpeta de tu proyecto');
    expect(consentTextV6).toContain('la huella alcanza para deducir el valor');
  });

  it('says what the AI evidence is for', () => {
    expect(consentTextV6).toContain('cuánta ayuda de inteligencia artificial usaste');
  });
});

describe('consent text 7 (developer tools console disclosure, pinned)', () => {
  it('is a verbatim copy of the backend text', () => {
    expect(createHash('sha256').update(Buffer.from(consentTextV7, 'utf8')).digest('hex')).toBe(
      PINNED_HASH_7,
    );
    expect(consentTextV7).not.toContain('\r');
  });

  it('is the version the developer tools console event needs', () => {
    expect(DEVTOOLS_CONSOLE_CONSENT_VERSION).toBe(7);
    expect(consentCoversDevtoolsConsole('7')).toBe(true);
    expect(consentCoversDevtoolsConsole('6')).toBe(false);
    expect(consentCoversDevtoolsConsole('2026-1')).toBe(false);
    expect(consentCoversDevtoolsConsole(undefined)).toBe(false);
  });

  it('discloses the expressions typed in the console and their result', () => {
    expect(consentTextV7).toContain(
      'lo que escribís en la consola de las herramientas para desarrolladores de la vista previa',
    );
    expect(consentTextV7).toContain(
      'cada expresión que ejecutás (acortada y con los secretos tachados)',
    );
    expect(consentTextV7).toContain('o el error si falló');
  });

  it('no longer says that what is typed in the console is not recorded', () => {
    expect(consentTextV6).toContain('no la expresión que escribiste');
    expect(consentTextV7).not.toContain('no la expresión que escribiste');
    expect(consentTextV7).toContain(
      'lo que hacés dentro de las herramientas para desarrolladores fuera de su consola',
    );
  });
});
