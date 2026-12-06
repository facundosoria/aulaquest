import type { LangCode } from '../../../core/i18n/i18n.models';

/**
 * Programming words the anonymous names are built from, one list per language with the same
 * meaning at each index. The Spanish adjectives do not change with gender ("Lambda veloz",
 * "Puntero veloz"), so any pair reads right.
 */
const NOUNS: Record<LangCode, readonly string[]> = {
  es: [
    'Lambda',
    'Puntero',
    'Bucle',
    'Bit',
    'Byte',
    'Compilador',
    'Kernel',
    'Commit',
    'Script',
    'Algoritmo',
    'Vector',
    'Nodo',
    'Píxel',
    'Hilo',
    'Socket',
    'Token',
    'Caché',
    'Proxy',
    'Router',
    'Array',
    'Stack',
    'Debugger',
    'Parser',
    'Closure',
    'Prompt',
    'Query',
    'Hash',
    'Booleano',
    'Binario',
    'Cursor',
    'Módulo',
    'Widget',
  ],
  en: [
    'Lambda',
    'Pointer',
    'Loop',
    'Bit',
    'Byte',
    'Compiler',
    'Kernel',
    'Commit',
    'Script',
    'Algorithm',
    'Vector',
    'Node',
    'Pixel',
    'Thread',
    'Socket',
    'Token',
    'Cache',
    'Proxy',
    'Router',
    'Array',
    'Stack',
    'Debugger',
    'Parser',
    'Closure',
    'Prompt',
    'Query',
    'Hash',
    'Boolean',
    'Binary',
    'Cursor',
    'Module',
    'Widget',
  ],
  pt: [
    'Lambda',
    'Ponteiro',
    'Laço',
    'Bit',
    'Byte',
    'Compilador',
    'Kernel',
    'Commit',
    'Script',
    'Algoritmo',
    'Vetor',
    'Nó',
    'Pixel',
    'Thread',
    'Socket',
    'Token',
    'Cache',
    'Proxy',
    'Roteador',
    'Array',
    'Pilha',
    'Depurador',
    'Parser',
    'Closure',
    'Prompt',
    'Consulta',
    'Hash',
    'Booleano',
    'Binário',
    'Cursor',
    'Módulo',
    'Widget',
  ],
};

const ADJECTIVES: Record<LangCode, readonly string[]> = {
  es: [
    'veloz',
    'audaz',
    'sagaz',
    'tenaz',
    'feliz',
    'valiente',
    'brillante',
    'elegante',
    'paciente',
    'constante',
    'inmutable',
    'ágil',
    'estelar',
    'genial',
    'leal',
    'global',
  ],
  en: [
    'Swift',
    'Bold',
    'Clever',
    'Tenacious',
    'Happy',
    'Brave',
    'Bright',
    'Elegant',
    'Patient',
    'Constant',
    'Immutable',
    'Agile',
    'Stellar',
    'Great',
    'Loyal',
    'Global',
  ],
  pt: [
    'veloz',
    'audaz',
    'sagaz',
    'tenaz',
    'feliz',
    'valente',
    'brilhante',
    'elegante',
    'paciente',
    'constante',
    'imutável',
    'ágil',
    'estelar',
    'genial',
    'leal',
    'global',
  ],
};

/** Names available per course: as many as there are pairs (512, above any cohort). */
const POOL = NOUNS.es.length * ADJECTIVES.es.length;

/** FNV-1a: a small stable hash, so each course gets its own order of names. */
function hash(text: string): number {
  let h = 0x811c9dc5;
  for (let i = 0; i < text.length; i++) {
    h ^= text.charCodeAt(i);
    h = Math.imul(h, 0x01000193);
  }
  return h >>> 0;
}

/**
 * Name of an anonymous row (RF-RNK-03), like the animals of a shared document: "Lambda veloz".
 * It depends only on the course and the place of the row in the list (1, 2, 3...), not on the
 * position: tied rows share a position, and each one still needs its own name. Nothing of it tells
 * who is behind the row. Within a course no two places share a name: the stride is odd and the
 * pool a power of two, so places 1..512 land on different pairs.
 * Returns null past the pool, and the caller keeps the backend's pseudonym.
 */
export function anonymousAlias(courseId: string, place: number, lang: LangCode): string | null {
  if (place < 1 || place > POOL) return null;
  const seed = hash(courseId);
  const stride = (seed >>> 9) | 1;
  const index = (seed + (place - 1) * stride) % POOL;
  const nouns = NOUNS[lang];
  const noun = nouns[index % nouns.length];
  const adjective = ADJECTIVES[lang][Math.floor(index / nouns.length)];
  return lang === 'en' ? `${adjective} ${noun}` : `${noun} ${adjective}`;
}
