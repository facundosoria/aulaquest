import { describe, expect, it } from 'vitest';

import { hasStaleWeights } from './prompt-parts';

const criteria = [
  { name: 'Claridad', weight: 40.5, description: 'Explica.' },
  { name: ' Uso de ejemplos ', weight: 59.5, description: 'Da ejemplos.' },
];
const block =
  '- Claridad (clave claridad, peso 40.5 %)\n- Uso de ejemplos (clave uso_de_ejemplos, peso 59.5 %)';
const text = `Quiero evaluar:\n${block}\nPara cada dimensión, tres niveles.\n\nArmá 3 casos.`;

describe('prompt parts', () => {
  it('tells a prompt made for other weights from one with no criteria lines at all', () => {
    const other = [{ ...criteria[0], weight: 50 }, criteria[1]];
    expect(hasStaleWeights(text, other)).toBe(true);
    expect(hasStaleWeights(text, criteria)).toBe(false);
    expect(hasStaleWeights('Armá una rúbrica', criteria)).toBe(false);
  });

  it('reads the weights anywhere in the single text, also after the teacher edited around them', () => {
    const edited = `Mi introducción propia.\n${block}\nY algo más al final.`;
    expect(hasStaleWeights(edited, criteria)).toBe(false);
    const typed = edited.replace('peso 40.5 %', 'peso 45 %');
    expect(hasStaleWeights(typed, criteria)).toBe(true);
  });

  it('reads the weights by criterion key, whatever the words around them', () => {
    const reworded = text.replace('- Claridad (clave', '- Qué tan clara es la explicación (clave');
    expect(hasStaleWeights(reworded, criteria)).toBe(false);
    expect(hasStaleWeights(reworded, [{ ...criteria[0], weight: 50 }, criteria[1]])).toBe(true);
  });

  it('is stale when old lines with other weights stay next to the new block', () => {
    const mixed = `${block}\nAntes:\n- Claridad (clave claridad, peso 30 %)`;
    expect(hasStaleWeights(mixed, criteria)).toBe(true);
  });

  it('is stale when it names a criterion the rubric no longer has', () => {
    expect(hasStaleWeights(text, [criteria[0]])).toBe(true);
  });

  it('is stale when a criterion of the rubric is left out of a prompt that names the others', () => {
    const added = [...criteria, { name: 'Ortografía', weight: 10, description: 'Escribe bien.' }];
    expect(hasStaleWeights(text, added)).toBe(true);
    expect(hasStaleWeights('Armá una rúbrica', added)).toBe(false);
  });
});
