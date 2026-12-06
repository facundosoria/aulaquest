import { describe, expect, it } from 'vitest';

import { describesBeyondLabel } from './permission-browser.component';

describe('describesBeyondLabel', () => {
  it('hides the hint when there is no description', () => {
    expect(describesBeyondLabel({ label: 'Ver cursos', description: '' })).toBe(false);
    expect(describesBeyondLabel({ label: 'Ver cursos', description: '   ' })).toBe(false);
  });

  it('hides the hint when the description only restates the label', () => {
    expect(describesBeyondLabel({ label: 'Ver cursos', description: 'Consultar cursos' })).toBe(
      false,
    );
  });

  it('ignores case and accents when comparing words', () => {
    expect(
      describesBeyondLabel({
        label: 'Gestión de INSCRIPCIONES',
        description: 'gestion inscripciones',
      }),
    ).toBe(false);
  });

  it('shows the hint when the description adds information', () => {
    expect(
      describesBeyondLabel({
        label: 'Ver cursos',
        description: 'Permite ver los cursos de la organización y sus estudiantes inscriptos',
      }),
    ).toBe(true);
  });
});
