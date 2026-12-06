import { Observable, concatMap, first, forkJoin, from, map } from 'rxjs';

/** Sections read at once: a few in parallel, so the last of many is not a long wait. */
const MATERIAL_BATCH = 3;

/**
 * Finding the section of a course source, so its viewer can open it. Courses answers a student
 * the contents of one section at a time (`all_sections` is for the teaching staff), and the viewer
 * only finds a file of a unit when the link says its section, as the course page does.
 */

/** A section of the course, as the sections listing answers it. */
export interface NotebookMaterialSection {
  readonly id: string;
  readonly title: string;
}

/**
 * The order to read the sections in to find a source: the ones titled as its unit first, then the
 * rest (two sections with the same title, a renamed unit or a content moved to another section).
 * A source without a unit belongs to the course itself: none.
 * @param sections the active sections of the course
 * @param unit the title of the unit the notebook gave the source, if any
 * @returns the ids of the sections to look the content up in, in order
 */
export function materialSectionOrder(
  sections: readonly NotebookMaterialSection[],
  unit: string | null,
): string[] {
  if (unit === null) return [];
  const wanted = unit.trim().toLowerCase();
  const named = (section: NotebookMaterialSection): boolean =>
    section.title.trim().toLowerCase() === wanted;
  return [...sections.filter(named), ...sections.filter(section => !named(section))].map(
    section => section.id,
  );
}

/**
 * The section that holds a content. The first section (the one titled as the unit, nearly always
 * right) is read alone; the rest a few at a time, in order, stopping at the first that has it.
 * @param order the sections to read, in order
 * @param read reads the contents of one section
 * @param contentId the content of the source
 * @returns the section id, or null when none of them holds it
 */
export function findMaterialSection(
  order: readonly string[],
  read: (sectionId: string) => Observable<readonly { readonly id: string }[]>,
  contentId: string,
): Observable<string | null> {
  const batches: string[][] = order.length > 0 ? [order.slice(0, 1)] : [];
  for (let start = 1; start < order.length; start += MATERIAL_BATCH) {
    batches.push(order.slice(start, start + MATERIAL_BATCH));
  }
  return from(batches).pipe(
    concatMap(batch =>
      forkJoin(batch.map(sectionId => read(sectionId))).pipe(
        map(
          read =>
            batch.find((_, index) => read[index].some(content => content.id === contentId)) ?? null,
        ),
      ),
    ),
    first((sectionId): sectionId is string => sectionId !== null, null),
  );
}
