import { describe, expect, it } from 'vitest';

import { DEFAULT_ROSCO_LETTERS, RoscoAnswerState } from '../../data-access/rosco.models';
import { computeRoscoNodes } from './rosco-wheel.component';

describe('RoscoWheelComponent helpers (HU75)', () => {
  it('computes 27 Spanish alphabet nodes with trigonometric positions and pending status (PR475)', () => {
    const nodes = computeRoscoNodes(DEFAULT_ROSCO_LETTERS, {}, 0, false, false);
    expect(nodes.length).toBe(27);
    expect(nodes[14].letter).toBe('Ñ');
    expect(nodes[0].letter).toBe('A');
    expect(nodes[0].isCurrent).toBe(true);
    expect(nodes[0].status).toBe('PENDING');
    expect(nodes[0].ariaLabel).toContain('En foco');

    expect(nodes[1].letter).toBe('B');
    expect(nodes[1].isCurrent).toBe(false);
    expect(nodes[1].status).toBe('PENDING');
    expect(nodes[1].ariaLabel).toContain('Pendiente');
  });

  it('reflects student answers status (ANSWERED and PASSED)', () => {
    const answers: Record<string, RoscoAnswerState> = {
      A: { letter: 'A', given: 'ALGORITMO', status: 'ANSWERED' },
      B: { letter: 'B', given: '', status: 'PASSED' },
    };

    const nodes = computeRoscoNodes(DEFAULT_ROSCO_LETTERS, answers, 2, false, false);
    expect(nodes[0].status).toBe('ANSWERED');
    expect(nodes[0].ariaLabel).toContain('Respondida');

    expect(nodes[1].status).toBe('PASSED');
    expect(nodes[1].ariaLabel).toContain('Pasapalabra');

    expect(nodes[2].isCurrent).toBe(true);
  });

  it('reflects teacher mode with enabled/excluded labels', () => {
    const customLetters = [
      { ...DEFAULT_ROSCO_LETTERS[0], enabled: true },
      { ...DEFAULT_ROSCO_LETTERS[1], enabled: false },
    ];

    const nodes = computeRoscoNodes(customLetters, {}, 0, false, true);
    expect(nodes[0].ariaLabel).toContain('Habilitada');
    expect(nodes[1].ariaLabel).toContain('Excluida');
  });

  it('marks no node as current when finished is true', () => {
    const nodes = computeRoscoNodes(DEFAULT_ROSCO_LETTERS, {}, 0, true, false);
    expect(nodes.every(n => !n.isCurrent)).toBe(true);
  });
});
