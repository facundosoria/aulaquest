import { METHODS_CARD_TYPE_ID, TestCard } from './test-card.model';

export interface AvailableClassInfo {
  readonly className: string;
  readonly freeMethods: readonly string[];
  readonly totalMethods: number;
}

/**
 * Derives a human-readable display name from a test class name or filename.
 * E.g. SumaTest -> Suma, BasicDijkstraTest -> Basic dijkstra, grafo.test.js -> Grafo.
 *
 * @param className binary class name or filename
 * @param fallback translated name used when nothing is left of the class name
 * @returns friendly test name
 */
export function nameFromClass(className: string, fallback: string): string {
  let cleaned = className;
  if (cleaned.endsWith('.test.js') || cleaned.endsWith('.test.ts')) {
    cleaned = cleaned.replace(/\.test\.(js|ts)$/, '');
    if (cleaned.includes('/')) {
      cleaned = cleaned.split('/').pop() ?? cleaned;
    }
  } else {
    if (cleaned.includes('.')) {
      cleaned = cleaned.split('.').pop() ?? cleaned;
    }
    if (cleaned.length > 4) {
      cleaned = cleaned.replace(/Test$/, '');
    }
  }

  const base = cleaned
    .replace(/([a-z])([A-Z])/g, '$1 $2')
    .toLowerCase()
    .trim();

  if (!base) {
    return fallback;
  }
  return base.charAt(0).toUpperCase() + base.slice(1);
}

/**
 * Finds all repository classes that have at least one method not claimed by an existing test card.
 * A card that selects its whole class (no specific methods) claims every method of that class.
 *
 * @param availableClasses map of class names to all their declared methods
 * @param existingCards current list of cards
 * @returns list of classes that have free methods
 */
export function findAvailableClassesWithFreeMethods(
  availableClasses: Readonly<Record<string, readonly string[]>>,
  existingCards: readonly TestCard[],
): AvailableClassInfo[] {
  const claimedMethods = new Set<string>();
  const wholeClasses = new Set<string>();
  for (const card of existingCards) {
    // A card compiles without `methods` (the whole class) unless it is a methods card with some.
    if (card.typeId !== METHODS_CARD_TYPE_ID || card.methods.length === 0) {
      wholeClasses.add(card.className);
      continue;
    }
    for (const method of card.methods) {
      claimedMethods.add(`${card.className}|${method}`);
    }
  }

  const result: AvailableClassInfo[] = [];

  for (const [className, methods] of Object.entries(availableClasses)) {
    if (wholeClasses.has(className)) {
      continue;
    }
    const free = methods.filter(m => !claimedMethods.has(`${className}|${m}`));
    if (free.length > 0) {
      result.push({
        className,
        freeMethods: free,
        totalMethods: methods.length,
      });
    }
  }

  return result;
}

/**
 * Calculates even point distribution for newly created classes so that remaining points
 * up to 100 are distributed equally in cents (so the total is exactly 100), with each new test receiving at least 1 point.
 *
 * @param currentTotalPoints current sum of points across all cards
 * @param pickedCount number of classes selected to create
 * @returns points array for each selected class in order
 */
export function calculateEvenClassPoints(
  currentTotalPoints: number,
  pickedCount: number,
): number[] {
  if (pickedCount <= 0) {
    return [];
  }
  // Work in cents so the new tests complete exactly 100 (66.67 used + 1 new -> 33.33).
  const remainingCents = Math.max(0, 10000 - Math.round(currentTotalPoints * 100));
  if (remainingCents < pickedCount * 100) {
    return Array.from({ length: pickedCount }, () => 1);
  }
  const baseCents = Math.floor(remainingCents / pickedCount);
  const extraCents = remainingCents - baseCents * pickedCount;
  return Array.from(
    { length: pickedCount },
    (_, index) => (baseCents + (index < extraCents ? 1 : 0)) / 100,
  );
}
