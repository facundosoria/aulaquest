import { describe, expect, it } from 'vitest';

import {
  adjustToTotal,
  criteriaBlock,
  criteriaChanges,
  criteriaSignature,
  Criterion,
  criterionKey,
  criterionKeys,
  isNameTaken,
  rubricNameProblem,
  toDimensionInputs,
  weightTotal,
} from './authoring-criteria';

const criterion = (name: string, weight: number, description = 'Explica con sus palabras.') => ({
  name,
  weight,
  description,
});

describe('criterion keys', () => {
  it('derives the key from the name without accents or symbols', () => {
    expect(criterionKey('Claridad de la explicación')).toBe('claridad_de_la_explicacion');
    expect(criterionKey('  ¿Corrección técnica?  ')).toBe('correccion_tecnica');
    expect(criterionKey('Ñandú & Co.')).toBe('nandu_co');
  });

  it('falls back to a fixed key when nothing is left and keeps 40 characters at most', () => {
    expect(criterionKey('¿?')).toBe('criterio');
    const key = criterionKey('a'.repeat(39) + ' b c');
    expect(key.length).toBeLessThanOrEqual(40);
    expect(key.endsWith('_')).toBe(false);
  });

  it('numbers repeated keys and keeps them within 40', () => {
    expect(criterionKeys(['Claridad', 'claridad', 'CLARIDAD'])).toEqual([
      'claridad',
      'claridad_2',
      'claridad_3',
    ]);
    const long = 'x'.repeat(45);
    const [first, second] = criterionKeys([long, long]);
    expect(first).toHaveLength(40);
    expect(second).toHaveLength(40);
    expect(second.endsWith('_2')).toBe(true);
  });
});

describe('weights', () => {
  it('adds the weights with two decimals', () => {
    expect(weightTotal([criterion('A', 33.33), criterion('B', 33.33), criterion('C', 10)])).toBe(
      76.66,
    );
  });

  it('scales every weight in proportion to reach 100, like the practical challenges', () => {
    expect(
      adjustToTotal([criterion('A', 50), criterion('B', 70)]).map(item => item.weight),
    ).toEqual([41.67, 58.33]);
    expect(
      adjustToTotal([criterion('A', 20), criterion('B', 20), criterion('C', 10)]).map(
        item => item.weight,
      ),
    ).toEqual([40, 40, 20]);
    expect(adjustToTotal([criterion('A', 0), criterion('B', 0)]).map(item => item.weight)).toEqual([
      0, 0,
    ]);
    expect(adjustToTotal([])).toEqual([]);
  });

  it('sends trimmed criteria with their keys', () => {
    expect(toDimensionInputs([criterion(' Claridad ', 100, ' Mira la explicación. ')])).toEqual([
      { key: 'claridad', name: 'Claridad', weight: 100, description: 'Mira la explicación.' },
    ]);
  });
});

describe('same criteria and changes', () => {
  const base: Criterion[] = [criterion('Claridad', 60), criterion('Corrección', 40)];

  it('ignores order, case, accents and spaces in the fingerprint', () => {
    const other = [
      criterion('correccion ', 40, 'Explica  con sus palabras.'),
      criterion('CLARIDAD', 60),
    ];
    expect(criteriaSignature(other)).toBe(criteriaSignature(base));
    expect(criteriaSignature([criterion('Claridad', 61), base[1]])).not.toBe(
      criteriaSignature(base),
    );
  });

  it('lists what changed by name', () => {
    const after = [
      criterion('Claridad', 50, 'Otra descripción del criterio.'),
      criterion('Autonomía', 50),
    ];
    expect(criteriaChanges(base, after)).toEqual([
      { kind: 'weight', name: 'Claridad', from: 60, to: 50 },
      { kind: 'description', name: 'Claridad' },
      { kind: 'removed', name: 'Corrección' },
      { kind: 'added', name: 'Autonomía' },
    ]);
    expect(
      criteriaChanges(
        base,
        base.map(item => ({ ...item })),
      ),
    ).toEqual([]);
  });
});

describe('criteria block', () => {
  const ready = {
    nameReady: true,
    criteria: [criterion('Claridad', 100)],
    templateUnchanged: false,
    duplicateOf: null,
  };

  it('lets valid criteria move on', () => {
    expect(criteriaBlock(ready)).toBeNull();
  });

  it('gives the first reason, in the order the screen explains them', () => {
    expect(criteriaBlock({ ...ready, nameReady: false })).toBe('name');
    expect(criteriaBlock({ ...ready, criteria: [criterion('Claridad', 90)] })).toBe('weights');
    expect(criteriaBlock({ ...ready, criteria: [criterion(' ', 100)] })).toBe('criterionName');
    expect(criteriaBlock({ ...ready, criteria: [criterion('A', 50), criterion('a', 50)] })).toBe(
      'repeatedName',
    );
    expect(criteriaBlock({ ...ready, criteria: [criterion('A', 100, 'corta')] })).toBe(
      'shortDescription',
    );
    expect(criteriaBlock({ ...ready, templateUnchanged: true })).toBe('templateUnchanged');
    expect(criteriaBlock({ ...ready, duplicateOf: 'TP1' })).toBe('duplicate');
  });
});

describe('rubric name', () => {
  it('needs a name not used by another rubric of the course', () => {
    expect(rubricNameProblem('  ', [])).toBe('empty');
    expect(rubricNameProblem('Entrega TP1', ['entrega tp1'])).toBe('taken');
    expect(rubricNameProblem('x'.repeat(31), [])).toBe('tooLong');
    expect(rubricNameProblem('x'.repeat(30), [])).toBeNull();
    expect(rubricNameProblem('Entrega TP2', ['Entrega TP1'])).toBeNull();
  });

  it('compares names without case, accents or repeated spaces, like the server', () => {
    expect(isNameTaken('  Rúbrica   de Código ', ['rubrica de codigo'])).toBe(true);
    expect(isNameTaken('RUBRICA DE CODIGO', ['Rúbrica de Código'])).toBe(true);
    expect(isNameTaken('Rúbrica B', ['Rúbrica A'])).toBe(false);
    expect(isNameTaken('Cualquiera', [])).toBe(false);
  });
});
