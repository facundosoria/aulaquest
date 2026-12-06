import { describe, expect, it } from 'vitest';

import { GenerationMaterialDocument } from './question-generator.models';
import { GenerationFormDocument, MAX_DOCUMENTS } from './question-generator.rules';
import {
  MATERIAL_SEARCH_THRESHOLD,
  chosenMaterial,
  filterMaterial,
  isAtDocumentLimit,
  showsMaterialSearch,
} from './generation-material.rules';

const doc = (id: string, name: string, pageCount = 10): GenerationMaterialDocument => ({
  id,
  name,
  pageCount,
});

const chosen = (documentId: string): GenerationFormDocument => ({
  documentId,
  pageFrom: null,
  pageTo: null,
});

const MATERIAL = [
  doc('trees', 'Árboles binarios.pdf', 30),
  doc('graphs', 'Grafos.pdf', 18),
  doc('stacks', 'Pilas y colas.pdf', 24),
];

describe('filterMaterial', () => {
  it('keeps every document, in its order, while nothing is typed', () => {
    expect(filterMaterial(MATERIAL, '')).toEqual(MATERIAL);
    expect(filterMaterial(MATERIAL, '   ')).toEqual(MATERIAL);
  });

  it('finds a document by part of its name, ignoring case and accents', () => {
    expect(filterMaterial(MATERIAL, 'arbol')).toEqual([MATERIAL[0]]);
    expect(filterMaterial(MATERIAL, 'GRAFOS')).toEqual([MATERIAL[1]]);
    expect(filterMaterial(MATERIAL, '  colas ')).toEqual([MATERIAL[2]]);
  });

  it('finds nothing when no name contains the text', () => {
    expect(filterMaterial(MATERIAL, 'hashing')).toEqual([]);
  });
});

describe('showsMaterialSearch', () => {
  it('offers the search only when the list is longer than the threshold', () => {
    expect(MATERIAL_SEARCH_THRESHOLD).toBe(8);
    expect(showsMaterialSearch(MATERIAL_SEARCH_THRESHOLD)).toBe(false);
    expect(showsMaterialSearch(MATERIAL_SEARCH_THRESHOLD + 1)).toBe(true);
  });
});

describe('isAtDocumentLimit', () => {
  it('is reached with as many documents as a request may use', () => {
    const ids = Array.from({ length: MAX_DOCUMENTS }, (_, index) => chosen(`doc-${index}`));

    expect(isAtDocumentLimit(ids.slice(0, MAX_DOCUMENTS - 1))).toBe(false);
    expect(isAtDocumentLimit(ids)).toBe(true);
  });
});

describe('chosenMaterial', () => {
  it('lists the chosen documents in the order they were chosen, with their name and pages', () => {
    const documents = [{ ...chosen('stacks'), pageFrom: 1, pageTo: 12 }, chosen('trees')];

    expect(chosenMaterial(MATERIAL, documents)).toEqual([
      { document: MATERIAL[2], choice: documents[0] },
      { document: MATERIAL[0], choice: documents[1] },
    ]);
  });

  it('leaves out a chosen document the course material no longer lists', () => {
    expect(chosenMaterial(MATERIAL, [chosen('gone'), chosen('graphs')])).toEqual([
      { document: MATERIAL[1], choice: chosen('graphs') },
    ]);
  });
});
