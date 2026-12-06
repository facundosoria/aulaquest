import { describe, expect, it, vi } from 'vitest';
import type { CompositionRejection } from '@tpi/core';
import {
  createCompositionStart,
  describeComposition,
  describeCompositionFailure,
  type CompositionAnswer,
  type CompositionStartState,
} from './composition-start';

const flush = async (): Promise<void> => {
  for (let i = 0; i < 5; i += 1) await Promise.resolve();
};

const ready: CompositionAnswer = {
  ok: true,
  value: { status: 'ready', components: [], internal: [], previews: [] },
};

const refused = (code: CompositionRejection['code']): CompositionAnswer => ({
  ok: false,
  error: { code, message: 'The session has no Runner: start the IDE first.' },
});

/** A channel whose answer the test decides, so the in-flight state can be observed. */
function pending(): {
  start: () => Promise<CompositionAnswer>;
  answer: (a: CompositionAnswer) => void;
} {
  let settle: ((answer: CompositionAnswer) => void) | undefined;
  return {
    start: vi.fn(
      () =>
        new Promise<CompositionAnswer>((resolve) => {
          settle = resolve;
        }),
    ),
    answer: (answer: CompositionAnswer) => settle?.(answer),
  };
}

const recorded = (start: () => Promise<CompositionAnswer>) => {
  const states: CompositionStartState[] = [];
  return {
    states,
    controller: createCompositionStart({ start, onChange: (state) => states.push(state) }),
  };
};

describe('starting the servers of the challenge', () => {
  it('asks the channel once and ignores a second press while it runs', () => {
    const channel = pending();
    const { controller, states } = recorded(channel.start);
    controller.start();
    controller.start();
    expect(channel.start).toHaveBeenCalledTimes(1);
    expect(states).toEqual([{ kind: 'starting' }]);
    expect(controller.state).toEqual({ kind: 'starting' });
  });

  it('goes back to idle when every server is ready, and can be asked again', async () => {
    const channel = pending();
    const { controller } = recorded(channel.start);
    controller.start();
    channel.answer(ready);
    await flush();
    expect(controller.state).toEqual({ kind: 'idle' });
    controller.start();
    expect(channel.start).toHaveBeenCalledTimes(2);
  });

  it('reports the editor that is not ready yet, in its own words', async () => {
    const channel = pending();
    const { controller } = recorded(channel.start);
    controller.start();
    channel.answer(refused('no-session'));
    await flush();
    expect(controller.state).toEqual({
      kind: 'failed',
      message:
        'El editor todavía no está listo. Esperá a que termine de arrancar y volvé a intentarlo.',
    });
  });

  it('reports a composition that did not get every server ready', async () => {
    const channel = pending();
    const { controller } = recorded(channel.start);
    controller.start();
    channel.answer({
      ok: true,
      value: { status: 'partial', components: [], internal: [], previews: [] },
    });
    await flush();
    expect(controller.state.kind).toBe('failed');
  });

  it('reports a channel that cannot be reached instead of doing nothing', async () => {
    const { controller } = recorded(() => Promise.reject(new Error('ipc down')));
    controller.start();
    await flush();
    expect(controller.state).toEqual({
      kind: 'failed',
      message: 'No se pudo pedir el inicio de los servidores. Probá de nuevo en unos segundos.',
    });
  });

  it('keeps a start in flight across a reset, so its answer still lands', async () => {
    const channel = pending();
    const { controller } = recorded(channel.start);
    controller.start();
    controller.reset();
    expect(controller.state).toEqual({ kind: 'starting' });
    channel.answer(refused('no-session'));
    await flush();
    expect(controller.state.kind).toBe('failed');
  });

  it('forgets the failure of the previous attempt on reset', async () => {
    const channel = pending();
    const { controller } = recorded(channel.start);
    controller.start();
    channel.answer(refused('missing-command'));
    await flush();
    controller.reset();
    expect(controller.state).toEqual({ kind: 'idle' });
  });
});

describe('describeCompositionFailure', () => {
  const cases: readonly (readonly [CompositionRejection['code'], string])[] = [
    [
      'no-session',
      'El editor todavía no está listo. Esperá a que termine de arrancar y volvé a intentarlo.',
    ],
    ['in-progress', 'Ya hay un inicio de servidores en curso.'],
    [
      'invalid-request',
      'El desafío no declara cómo iniciar sus servidores. Avisale a quien dicta la materia.',
    ],
    [
      'unsupported-stack',
      'El desafío no declara cómo iniciar sus servidores. Avisale a quien dicta la materia.',
    ],
    [
      'unknown-component',
      'El desafío no declara cómo iniciar sus servidores. Avisale a quien dicta la materia.',
    ],
    [
      'missing-command',
      'El desafío no declara cómo iniciar sus servidores. Avisale a quien dicta la materia.',
    ],
    [
      'invalid-command',
      'El desafío no declara cómo iniciar sus servidores. Avisale a quien dicta la materia.',
    ],
  ];

  it.each(cases)('translates %s', (code, expected) => {
    expect(describeCompositionFailure(refused(code))).toBe(expected);
  });

  it('says that some server did not come up, and never repeats the engine text', () => {
    const answer: CompositionAnswer = {
      ok: true,
      value: { status: 'failed', components: [], internal: [], previews: [] },
    };
    const message = describeCompositionFailure(answer);
    expect(message).toBe(
      'Alguno de los servidores no llegó a estar listo. Mirá “Detalles técnicos” para ver su salida.',
    );
    expect(message).not.toContain('The session has no Runner');
  });
});

describe('describeComposition', () => {
  it('offers to start them when nothing is running', () => {
    expect(describeComposition({ kind: 'idle' })).toEqual({
      label: 'Iniciar los servidores',
      busy: false,
    });
  });

  it('shows the start in flight and cannot be pressed again', () => {
    expect(describeComposition({ kind: 'starting' })).toEqual({
      label: 'Iniciando los servidores…',
      busy: true,
      notice: {
        tone: 'busy',
        title: 'Iniciando los servidores…',
        text: 'Se están iniciando los servicios del desafío. Esto tarda unos segundos.',
      },
    });
  });

  it('shows why they could not start and offers to retry', () => {
    expect(describeComposition({ kind: 'failed', message: 'No se pudo.' })).toEqual({
      label: 'Reintentar',
      busy: false,
      notice: { tone: 'fail', title: 'No se pudieron iniciar los servidores', text: 'No se pudo.' },
    });
  });
});
