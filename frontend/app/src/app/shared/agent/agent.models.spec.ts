import { stripInlineCitations } from './agent.models';

describe('agent models', () => {
  it('removes parenthetical inline citations like (ver archivo.pdf) cleanly', () => {
    expect(
      stripInlineCitations(
        'Docker es una plataforma de contenedores (ver TUP_4C_PIV_BE_TEO_U3_Docker.pdf)',
      ),
    ).toBe('Docker es una plataforma de contenedores');
    expect(stripInlineCitations('Docker (ver doc.pdf) es una plataforma.')).toBe(
      'Docker es una plataforma.',
    );
    expect(stripInlineCitations('Docker (ver apunte.pdf, pág. 12). Es modular.')).toBe(
      'Docker. Es modular.',
    );
    expect(stripInlineCitations('(ver guia.pdf) Inicio de texto.')).toBe('Inicio de texto.');
    expect(stripInlineCitations('Sin citas en el texto')).toBe('Sin citas en el texto');
  });

  it('keeps parentheticals that are not file citations and the line breaks of the text', () => {
    expect(stripInlineCitations('Mirá el esquema (ver Figura 3) y seguí.')).toBe(
      'Mirá el esquema (ver Figura 3) y seguí.',
    );
    expect(stripInlineCitations('Paso 1\n\n: detalle (ver guia.pdf)')).toBe('Paso 1\n\n: detalle');
    expect(stripInlineCitations('Ver (ver apunte (v2).pdf) aparte')).toBe(
      'Ver (ver apunte (v2).pdf) aparte',
    );
  });

  it('removes references to the cited documents even without a known file extension', () => {
    const citations = [
      { documentName: 'Apunte Unidad 3', excerpt: 'LIFO' },
      { documentName: 'clase (1).ipynb', pageNumber: 2, excerpt: 'Pila' },
    ];

    expect(stripInlineCitations('Una pila es LIFO (ver Apunte Unidad 3).', citations)).toBe(
      'Una pila es LIFO.',
    );
    expect(stripInlineCitations('Pila (fuente: clase (1).ipynb, pág. 2) y cola.', citations)).toBe(
      'Pila y cola.',
    );
    expect(stripInlineCitations('Ver (ver Otro apunte) aparte', citations)).toBe(
      'Ver (ver Otro apunte) aparte',
    );
  });
});
