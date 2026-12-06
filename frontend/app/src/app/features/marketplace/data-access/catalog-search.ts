import { foldText } from '../../../core/utils/fold-text';

/** Lower-cased, trimmed and without accents, so "runico" finds "Rúnico". */
export function searchable(text: string | null | undefined): string {
  return foldText(text ?? '');
}

/** Normalizes catalog text for case- and accent-insensitive matching. */
export function normalizeCatalogSearch(value: string): string {
  return value
    .normalize('NFD')
    .replace(/n\u0303/gi, match => (match.startsWith('N') ? '\u00D1' : '\u00F1'))
    .replace(/[\u0300-\u036f]/g, '')
    .trim()
    .toLocaleLowerCase('es-AR');
}
