import { createHash } from 'node:crypto';
import { describe, expect, it } from 'vitest';
import textV2 from '../main/consent/consent-2.es.md?raw';
import textV3 from '../main/consent/consent-3.es.md?raw';
import bundledText from '../main/consent/consent-4.es.md?raw';
import { CONSENT_VERSION } from '../main/consent';
import { SUMMARISED_SOURCES, consentSummary } from './consent-summary';

const sha = (text: string): string =>
  createHash('sha256').update(Buffer.from(text, 'utf8')).digest('hex');

describe('consentSummary is keyed by version and pinned to the text it summarizes', () => {
  it('is written for the version the app bundles and for the text it replaced', () => {
    expect(Object.keys(SUMMARISED_SOURCES).sort()).toEqual(['2', '3', CONSENT_VERSION]);
    expect(consentSummary(CONSENT_VERSION)).toBeDefined();
  });

  it('the text is byte for byte the one the summary was written for', () => {
    // Fails when the text changes: review the summary, then update its hash in consent-summary.ts.
    expect(sha(bundledText)).toBe(SUMMARISED_SOURCES[CONSENT_VERSION]);
    expect(sha(textV3)).toBe(SUMMARISED_SOURCES['3']);
    expect(sha(textV2)).toBe(SUMMARISED_SOURCES['2']);
  });

  it('is not shown for any other version: it never describes a text it was not derived from', () => {
    for (const version of ['1', '5', '6', '7', '2026-1', '2026-2', '2027-1', '']) {
      expect(consentSummary(version)).toBeUndefined();
    }
  });
});

describe('summary of version 2', () => {
  const summary = consentSummary('2');
  const bundledText = textV2;

  it('has the three points and is labelled as a summary of the full text', () => {
    expect(summary?.points.map((p) => p.title)).toEqual([
      'Qué se registra',
      'Qué no se registra',
      'Quién lo ve y por cuánto tiempo',
    ]);
    expect(summary?.note).toBe('Resumen. Lo que aceptás es el texto completo (versión 2).');
  });

  it('keeps the facts of the full text point by point', () => {
    for (const fact of [
      'los archivos de tu proyecto',
      'la terminal del entorno',
      'Git:',
      'el tutor de inteligencia artificial',
      'el estado de conexión de la aplicación',
      'copiar y pegar en el IDE',
      'pierde y recupera el foco',
      'el resto de tu computadora',
      'la cámara',
      'el micrófono',
      'la pantalla',
      'tus pulsaciones de teclado fuera del IDE',
      'tu portapapeles fuera de las operaciones de pegar',
      'Los profesores del curso y el personal autorizado de la cátedra. Nadie más.',
      'Se guarda durante cinco años.',
    ]) {
      expect(bundledText, fact).toContain(fact);
    }
    const [recorded, notRecorded, who] = summary?.points.map((p) => p.text) ?? [];
    for (const word of [
      'archivos',
      'terminal',
      'Git',
      'tutor de IA',
      'conexión',
      'copiás y pegás',
      'foco',
    ]) {
      expect(recorded, word).toContain(word);
    }
    for (const word of [
      'resto de tu computadora',
      'cámara',
      'micrófono',
      'pantalla',
      'fuera del IDE',
      'portapapeles',
    ]) {
      expect(notRecorded, word).toContain(word);
    }
    expect(who).toContain('profesores del curso');
    expect(who).toContain('personal autorizado de la cátedra');
    expect(who).toContain('cinco años');
  });
});

describe('summary of version 3', () => {
  const summary = consentSummary('3');

  it('has the same three points and is labelled as a summary of the full text', () => {
    expect(summary?.points.map((p) => p.title)).toEqual([
      'Qué se registra',
      'Qué no se registra',
      'Quién lo ve y por cuánto tiempo',
    ]);
    expect(summary?.note).toBe('Resumen. Lo que aceptás es el texto completo (versión 3).');
  });

  it('keeps the facts of version 2 and adds the preview window and its limits', () => {
    const [recorded, notRecorded, who] = summary?.points.map((p) => p.text) ?? [];
    for (const word of [
      'archivos',
      'terminal',
      'Git',
      'tutor de IA',
      'conexión',
      'copiás y pegás',
      'foco',
      'ventana de vista previa',
      'herramientas para desarrolladores',
      'errores de la consola',
      'otra dirección',
    ]) {
      expect(recorded, word).toContain(word);
    }
    for (const word of [
      'resto de tu computadora',
      'cámara',
      'micrófono',
      'pantalla',
      'fuera del IDE',
      'portapapeles',
      'contenido de la vista previa',
      'dentro de las herramientas para desarrolladores',
    ]) {
      expect(notRecorded, word).toContain(word);
    }
    expect(who).toContain('profesores del curso');
    expect(who).toContain('cinco años');
  });

  it('every disclosure of the summary is in the full text', () => {
    for (const fact of [
      'la vista previa de tu aplicación',
      'herramientas para desarrolladores del navegador',
      'un resumen de los errores que tu página escribe en la consola',
      'dirección distinta de la permitida',
      'el contenido de la página que ves en la vista previa',
      'lo que hacés dentro de las herramientas para desarrolladores',
    ]) {
      expect(textV3, fact).toContain(fact);
    }
  });
});

describe('summary of version 4', () => {
  const summary = consentSummary('4');

  it('has the same three points and is labelled as a summary of the full text', () => {
    expect(summary?.points.map((p) => p.title)).toEqual([
      'Qué se registra',
      'Qué no se registra',
      'Quién lo ve y por cuánto tiempo',
    ]);
    expect(summary?.note).toBe('Resumen. Lo que aceptás es el texto completo (versión 4).');
  });

  it('keeps the facts of version 3 and adds the insertions, the device and the comparison', () => {
    const [recorded, notRecorded, who] = summary?.points.map((p) => p.text) ?? [];
    for (const word of [
      'archivos',
      'terminal',
      'Git',
      'tutor de IA',
      'copiás y pegás',
      'foco',
      'ventana de vista previa',
      'sin el atajo de pegar',
      'solo su tamaño y una huella',
      'huella de tu equipo',
    ]) {
      expect(recorded, word).toContain(word);
    }
    for (const word of [
      'resto de tu computadora',
      'cámara',
      'portapapeles',
      'contenido de la vista previa',
      'texto de los bloques que entran sin el atajo de pegar',
    ]) {
      expect(notRecorded, word).toContain(word);
    }
    expect(who).toContain('profesores del curso');
    expect(who).toContain('cinco años');
    expect(who).toContain('mismo desafío y curso');
    expect(who).toContain('no una acusación');
  });

  it('every disclosure of the summary is in the full text', () => {
    for (const fact of [
      'sin que uses el atajo de pegar',
      'una huella de tu equipo',
      'el texto de los bloques que entran sin el atajo de pegar',
      'mismo desafío y curso',
      'No son una acusación',
    ]) {
      expect(bundledText, fact).toContain(fact);
    }
  });
});
