import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { setupTestDom } from './test-dom';
import { renderSubmitDialog } from './submit-dialog';
import type { MockElement } from './test-dom';

let restoreDom: (() => void) | undefined;
beforeEach(() => {
  restoreDom = setupTestDom();
});
afterEach(() => restoreDom?.());

describe('submit success dialog', () => {
  it('shows the frozen date and short receipt', () => {
    const host = document.createElement('div') as unknown as MockElement;
    renderSubmitDialog(
      host as unknown as HTMLElement,
      {
        kind: 'done',
        sha: '4468856abcdef012345678901234567890123456',
        submittedAt: new Date(2026, 9, 23, 13, 25).toISOString(),
      },
      { filesCount: 1, dirty: false },
    );

    const text = host.getAllText();
    expect(text).toContain('¡Entrega confirmada!');
    expect(text).toContain('Recibimos tu entrega el 23/10 a las 13:25.');
    expect(text).toContain('Comprobante: 4468856.');
    expect(text).toContain('El editor pasó a modo solo lectura.');
    expect(host.getAllText()).not.toContain('4468856abcdef');
  });

  it('keeps the date and omits receipt when no SHA is available', () => {
    const host = document.createElement('div') as unknown as MockElement;
    renderSubmitDialog(
      host as unknown as HTMLElement,
      {
        kind: 'done',
        submittedAt: new Date(2026, 9, 23, 13, 25).toISOString(),
      },
      { filesCount: 1, dirty: false },
    );

    expect(host.getAllText()).toContain('Recibimos tu entrega el 23/10 a las 13:25.');
    expect(host.getAllText()).not.toContain('Comprobante');
  });

  it('says an already submitted attempt stays submitted, without a new receipt', () => {
    const host = document.createElement('div') as unknown as MockElement;
    renderSubmitDialog(
      host as unknown as HTMLElement,
      { kind: 'done', sha: '4468856abcdef012345678901234567890123456', alreadyFrozen: true },
      { filesCount: 1, dirty: false },
    );

    expect(host.getAllText()).toContain('Intento ya entregado');
    expect(host.getAllText()).toContain('Tu intento ya había sido entregado.');
    expect(host.getAllText()).not.toContain('Recibimos tu entrega');
  });
});
