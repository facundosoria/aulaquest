import { describe, expect, it } from 'vitest';
import { SETUP_STEP_IDS, type SetupStepStatus, type SetupView } from '@tpi/core';
import { formatBytes, nowLabel, setupProgress } from './setup-progress';

const steps = (
  overrides: Partial<Record<(typeof SETUP_STEP_IDS)[number], SetupStepStatus>>,
): SetupView['steps'] => SETUP_STEP_IDS.map((id) => ({ id, status: overrides[id] ?? 'pending' }));

const view = (overrides: Partial<SetupView>): SetupView => ({
  state: 'running',
  steps: steps({ validate: 'done', images: 'active' }),
  canCancel: true,
  canRetry: false,
  ...overrides,
});

describe('formatBytes', () => {
  it.each([
    [0, '0 B'],
    [-5, '0 B'],
    [Number.NaN, '0 B'],
    [512, '512 B'],
    [2048, '2,0 KB'],
    [640 * 1024 * 1024, '640 MB'],
    [1.1 * 1024 ** 3, '1,1 GB'],
    [25 * 1024 ** 2, '25,0 MB'],
  ])('formats %d as %s', (bytes, text) => {
    expect(formatBytes(bytes)).toBe(text);
  });
});

describe('setupProgress', () => {
  it('has nothing to measure without an active step', () => {
    expect(setupProgress(view({ steps: steps({ validate: 'done' }) }))).toBeUndefined();
  });

  it('counts finished steps when the detail says nothing more', () => {
    const progress = setupProgress(view({ steps: steps({ validate: 'done', images: 'active' }) }));
    expect(progress?.percent).toBe(17);
    expect(progress?.label).toBe('Descargando las herramientas del entorno');
    expect(progress?.valueText).toBe('');
  });

  it('uses the bytes of the image being downloaded when the core reports them', () => {
    const progress = setupProgress(
      view({
        detail: {
          kind: 'images',
          done: 1,
          total: 4,
          current: 'toolchain',
          bytesDone: 512 * 1024 ** 2,
          bytesTotal: 1024 * 1024 ** 2,
        },
      }),
    );
    expect(progress?.valueText).toBe('imagen 2 de 4 · 512 MB de 1,0 GB');
    // 1 step done + (1 image + half of the next) / 4 of the step = 1 + 0.375, over 6 steps.
    expect(progress?.percent).toBe(Math.round(((1 + 1.5 / 4) / 6) * 100));
  });

  it('falls back to the image count when no bytes are reported (what the core does today)', () => {
    const progress = setupProgress(
      view({ detail: { kind: 'images', done: 2, total: 4, current: 'ide' } }),
    );
    expect(progress?.valueText).toBe('imagen 3 de 4');
    expect(progress?.percent).toBe(Math.round(((1 + 2 / 4) / 6) * 100));
  });

  it('shows the repository percentage', () => {
    const progress = setupProgress(
      view({
        steps: steps({ validate: 'done', images: 'done', workspace: 'done', repository: 'active' }),
        detail: { kind: 'repository', phase: 'transferring', percent: 42 },
      }),
    );
    expect(progress?.valueText).toBe('42%');
    expect(progress?.label).toBe('Preparando el repositorio');
  });

  it('never reaches 100 while a step still runs, and never goes below the finished steps', () => {
    const last = setupProgress(
      view({
        steps: steps({
          validate: 'done',
          images: 'done',
          workspace: 'done',
          repository: 'done',
          editor: 'done',
          report: 'active',
        }),
      }),
    );
    expect(last?.percent).toBeLessThan(100);
    const early = setupProgress(view({ steps: steps({ validate: 'active' }) }));
    expect(early?.percent).toBe(0);
  });

  it('does not divide by zero while the images are still being resolved', () => {
    const progress = setupProgress(view({ detail: { kind: 'images', done: 0, total: 0 } }));
    expect(progress?.valueText).toBe('');
    expect(Number.isFinite(progress?.percent)).toBe(true);
  });

  it('names the sentence of each step', () => {
    expect(nowLabel('validate')).toBe('Revisando el desafío');
    expect(nowLabel('editor')).toBe('Iniciando el editor');
  });
});
