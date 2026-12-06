import { GenerationMaterialDocument } from './question-generator.models';
import { GenerationFormDocument, MAX_DOCUMENTS } from './question-generator.rules';
import { foldText } from '../../../../core/utils/fold-text';

/** Longest material list shown without a search field: a short one is read at a glance. */
export const MATERIAL_SEARCH_THRESHOLD = 8;

/** A chosen document with what the course material says about it. */
export interface ChosenMaterial {
  document: GenerationMaterialDocument;
  choice: GenerationFormDocument;
}

/**
 * The documents whose name contains the typed text, ignoring case and accents.
 * @param material the course material, in the order E10 lists it
 * @param query what the professor typed; blank keeps every document
 * @returns the matching documents, in their order
 */
export const filterMaterial = (
  material: readonly GenerationMaterialDocument[],
  query: string,
): GenerationMaterialDocument[] => {
  const text = foldText(query);
  return text ? material.filter(document => foldText(document.name).includes(text)) : [...material];
};

/**
 * Whether the material is long enough to need a search field.
 * @param count how many documents the course has
 */
export const showsMaterialSearch = (count: number): boolean => count > MATERIAL_SEARCH_THRESHOLD;

/**
 * Whether no other document can be chosen: llm-service rejects more than the limit.
 * @param documents the documents already chosen
 */
export const isAtDocumentLimit = (documents: readonly GenerationFormDocument[]): boolean =>
  documents.length >= MAX_DOCUMENTS;

/**
 * The chosen documents, in the order they were chosen, next to their name and pages.
 * A document the course material no longer lists is left out.
 * @param material the course material
 * @param documents the documents chosen in the form
 */
export const chosenMaterial = (
  material: readonly GenerationMaterialDocument[],
  documents: readonly GenerationFormDocument[],
): ChosenMaterial[] =>
  documents.flatMap(choice => {
    const document = material.find(candidate => candidate.id === choice.documentId);
    return document ? [{ document, choice }] : [];
  });
