import { describe, expect, it } from 'vitest';
import type { PreviewEntryStatus, PreviewStatus } from '../shared/ipc';
import { aggregatePreviewStatus } from './preview-status';

const entry = (
  alias: string,
  state: PreviewEntryStatus['state'],
  message?: string,
): PreviewEntryStatus => ({
  id: alias === 'frontend' ? 'preview' : `preview:${alias}`,
  alias,
  kind: alias === 'frontend' ? 'frontend' : 'backend',
  state,
  ...(message === undefined ? {} : { message }),
});

const of = (...previews: PreviewEntryStatus[]): PreviewStatus => ({ previews });

describe('aggregatePreviewStatus', () => {
  it('an empty list is unavailable', () => {
    const view = aggregatePreviewStatus(of());
    expect(view.tone).toBe('neutral');
    expect(view.title).toBe('Vista previa no disponible');
    expect(view.detail).toBe(
      'Inicia el frontend desde la terminal del editor para ver la vista previa.',
    );
    expect(view.tile).toBe('No disponible');
  });

  it('one ready entry reads as today', () => {
    const view = aggregatePreviewStatus(of(entry('frontend', 'ready')));
    expect(view.tone).toBe('ok');
    expect(view.title).toBe('Vista previa lista');
    expect(view.detail).toBe(
      'La aplicación está en ejecución. La pestaña Vista previa está disponible en el editor.',
    );
    expect(view.tile).toBe('Lista');
  });

  it('several ready entries count them', () => {
    const view = aggregatePreviewStatus(
      of(entry('frontend', 'ready'), entry('api', 'ready'), entry('java-backend', 'ready')),
    );
    expect(view.tone).toBe('ok');
    expect(view.tile).toBe('3/3 listas');
    expect(view.detail).toContain('3');
    expect(view.detail).not.toBe(aggregatePreviewStatus(of(entry('frontend', 'ready'))).detail);
  });

  it('counts only the ready ones when a preview is closed', () => {
    const view = aggregatePreviewStatus(of(entry('api', 'ready'), entry('java-backend', 'closed')));
    expect(view.tile).toBe('1/2 listas');
    expect(aggregatePreviewStatus(of(entry('api', 'closed'))).tile).toBe('Cerrada');
  });

  it('any error wins and names its component', () => {
    const view = aggregatePreviewStatus(
      of(
        entry('frontend', 'starting'),
        entry('api', 'ready'),
        entry('java-backend', 'error', 'Connection refused'),
      ),
    );
    expect(view.tone).toBe('fail');
    expect(view.title).toBe('Error en la vista previa');
    expect(view.detail).toContain('java-backend');
    expect(view.detail).toContain('Connection refused');
    expect(view.tile).toBe('Con error');
  });

  it('starting wins over ready', () => {
    const view = aggregatePreviewStatus(
      of(entry('api', 'ready'), entry('java-backend', 'starting')),
    );
    expect(view.tone).toBe('busy');
    expect(view.title).toBe('Iniciando la vista previa…');
    expect(view.tile).toBe('Iniciando…');
  });
});
