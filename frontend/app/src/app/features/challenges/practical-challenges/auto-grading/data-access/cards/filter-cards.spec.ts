import { describe, expect, it } from 'vitest';

import { TestCard } from './test-card.model';
import { filterCards, matchesCard, normalizeText } from './filter-cards';

function createCard(overrides: Partial<TestCard> = {}): TestCard {
  return {
    uid: 'uid-1',
    typeId: 'methods',
    name: 'Prueba suma',
    id: 'prueba-suma',
    idEdited: false,
    points: 25,
    scoring: 'proportional',
    visibility: 'tests',
    className: 'ar.edu.utn.SumaTest',
    methods: ['testSumaPositivos', 'testSumaCero'],
    collapsed: false,
    ...overrides,
  };
}

describe('filterCards & matchesCard', () => {
  it('normalizes diacritics and case', () => {
    expect(normalizeText('  Árbol MÉTODOS  ')).toBe('arbol metodos');
    expect(normalizeText('')).toBe('');
    expect(normalizeText(null as unknown as string)).toBe('');
  });

  it('matches all cards when query is empty and onlyErrors is false', () => {
    const card = createCard();
    expect(matchesCard(card, '', false, false)).toBe(true);
    expect(matchesCard(card, '   ', false, false)).toBe(true);
  });

  it('matches card by name ignoring case and accents', () => {
    const card = createCard({ name: 'Operación División' });
    expect(matchesCard(card, 'operacion', false, false)).toBe(true);
    expect(matchesCard(card, 'division', false, false)).toBe(true);
    expect(matchesCard(card, 'DIVISIÓN', false, false)).toBe(true);
    expect(matchesCard(card, 'multiplicacion', false, false)).toBe(false);
  });

  it('matches card by class name', () => {
    const card = createCard({ className: 'ar.edu.utn.GrafoTest' });
    expect(matchesCard(card, 'grafo', false, false)).toBe(true);
    expect(matchesCard(card, 'GrafoTest', false, false)).toBe(true);
    expect(matchesCard(card, 'Arbol', false, false)).toBe(false);
  });

  it('matches card by method name', () => {
    const card = createCard({ methods: ['caminoMasCorto', 'recorridoBfs'] });
    expect(matchesCard(card, 'camino', false, false)).toBe(true);
    expect(matchesCard(card, 'mas corto', false, false)).toBe(false);
    expect(matchesCard(card, 'bfs', false, false)).toBe(true);
    expect(matchesCard(card, 'dfs', false, false)).toBe(false);
  });

  it('filters out cards without errors when onlyErrors is true', () => {
    const cardWithError = createCard({ uid: 'err-1' });
    const cardClean = createCard({ uid: 'clean-1' });

    expect(matchesCard(cardWithError, '', true, true)).toBe(true);
    expect(matchesCard(cardClean, '', true, false)).toBe(false);
  });

  it('combines text search and onlyErrors', () => {
    const card1 = createCard({ name: 'Suma', uid: 'c1' });
    const card2 = createCard({ name: 'Suma con error', uid: 'c2' });

    expect(matchesCard(card1, 'suma', true, false)).toBe(false);
    expect(matchesCard(card2, 'suma', true, true)).toBe(true);
  });

  it('filterCards returns matching cards preserving order', () => {
    const c1 = createCard({ uid: '1', name: 'Alpha' });
    const c2 = createCard({ uid: '2', name: 'Beta' });
    const c3 = createCard({ uid: '3', name: 'Alpha Beta' });

    const results = filterCards([c1, c2, c3], 'alpha', false, () => false);
    expect(results.map(c => c.uid)).toEqual(['1', '3']);
  });
});
