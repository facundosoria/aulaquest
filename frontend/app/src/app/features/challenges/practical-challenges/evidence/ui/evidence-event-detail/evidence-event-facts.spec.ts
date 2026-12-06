import { toEventDetail } from '../../evidence-event-detail.state';
import { eventFacts, EventFactsContext } from './evidence-event-facts';

import es from '../../../../../../../assets/i18n/es.json';

/** Looks a dotted key up in the real Spanish dictionary. */
const lookup = (key: string): string | undefined =>
  key
    .split('.')
    .reduce<unknown>((node, part) => (node as Record<string, unknown> | undefined)?.[part], es) as
    string | undefined;

const ctx: EventFactsContext = {
  t: key => lookup(key) ?? key,
  has: key => lookup(key) !== undefined,
  time: value => `T(${value})`,
};

/** The rows of one event as `label: value`, built from the payload the back or the desktop writes. */
const rows = (type: string, payload: unknown): string[] =>
  (eventFacts(toEventDetail(type, payload), ctx)?.rows ?? []).map(
    row => `${row.label}: ${row.value}`,
  );

describe('eventFacts with the real payloads', () => {
  it('gives the freeze mode and the frozen commit', () => {
    expect(
      rows('ATTEMPT_FROZEN', { mode: 'AUTO_DEADLINE', submittedSha: '0123456789abcdef' }),
    ).toEqual(['Modo: Cerró el plazo', 'Commit entregado: 01234567']);
  });

  it('gives the reason of a revoked session in words, with who revoked it', () => {
    expect(rows('SESSION_REVOKED', { reason: 'TECHNICAL_ABORT', actorId: 'prof-1' })).toEqual([
      'Motivo: Se abortó el intento por un problema técnico',
      'Quién: prof-1',
    ]);
  });

  it('gives the liveness change in words', () => {
    expect(rows('SESSION_STATE_CHANGED', { from: 'ONLINE', to: 'OFFLINE' })).toEqual([
      'Estado anterior: Conectado',
      'Estado nuevo: Sin conexión',
    ]);
  });

  it('says that a fetch has no further detail', () => {
    const facts = eventFacts(toEventDetail('GIT_FETCH', {}), ctx);
    expect(facts?.rows).toEqual([]);
    expect(facts?.note).toContain('fetch');
  });

  it('gives the outage of a resumed buffer with its cause', () => {
    expect(
      rows('BUFFER_RESUMED', {
        bufferedCount: 12,
        outageStart: '2026-11-13T22:00:00Z',
        outageEnd: '2026-11-13T22:05:00Z',
        cause: 'DISK_FULL',
      }),
    ).toEqual([
      'Cantidad: 12',
      'Inicio del corte: T(2026-11-13T22:00:00Z)',
      'Fin del corte: T(2026-11-13T22:05:00Z)',
      'Causa: Disco lleno',
    ]);
  });

  it('gives the range and the status of a gap', () => {
    expect(rows('GAP_VERDICT', { kind: 'SEQ_GAP', from: 4, to: 7, status: 'UNEXPLAINED' })).toEqual(
      ['Tipo de hueco: Faltan eventos', 'Veredicto: Sin explicar', 'Secuencias: 4–7'],
    );
  });

  it('gives the reason and the range of a rejected batch', () => {
    expect(rows('BATCH_REJECTED', { reasonCode: 'CHAIN_BREAK', firstSeq: 8, lastSeq: 9 })).toEqual([
      'Motivo: La cadena no continúa',
      'Secuencias: 8–9',
    ]);
  });

  it('gives how an agent edit was reverted', () => {
    expect(rows('AGENT_EDIT_REVERTED', { path: 'a.cs', linesRemoved: 3, via: 'undo' })).toEqual([
      'Archivo: a.cs',
      'Líneas quitadas: 3',
      'Vía del revert: Deshacer',
    ]);
  });

  it('names the capture extension and gives each reason of an interruption in words', () => {
    expect(
      rows('CAPTURE_INTERRUPTED', {
        component: 'ide-capture-extension',
        reason: 'extension-disabled',
      }),
    ).toEqual([
      'Componente: Extensión de captura del editor',
      'Motivo: Otra extensión del entorno la vio deshabilitada',
    ]);
    expect(
      rows('CAPTURE_INTERRUPTED', {
        component: 'ide-capture-extension',
        reason: 'heartbeat-lost-while-editing',
      })[1],
    ).toBe('Motivo: Dejó de registrar mientras seguía modificando archivos');
    expect(
      rows('CAPTURE_INTERRUPTED', {
        component: 'ide-capture-extension',
        reason: 'heartbeat-lost',
      })[1],
    ).toBe('Motivo: Dejó de dar señal de vida (puede ser un cuelgue o una recarga)');
    expect(rows('CAPTURE_RESUMED', { component: 'ide-capture-extension' })).toEqual([
      'Componente: Extensión de captura del editor',
    ]);
  });
});
