import { CourseContent } from './course-content.models';

/**
 * Published resources (files, links, videos) among the contents of a section. A file still
 * uploading is not available yet, so it is left out, as the resource list does.
 */
export function countReadyResources(contents: readonly CourseContent[]): number {
  return contents.filter(content => content.status === 'READY').length;
}

/** Published resources of each section, keyed by section id. */
export function countReadyResourcesBySection(
  contentsBySection: Readonly<Record<string, readonly CourseContent[]>>,
): ReadonlyMap<string, number> {
  return new Map(
    Object.entries(contentsBySection).map(([sectionId, contents]) => [
      sectionId,
      countReadyResources(contents),
    ]),
  );
}

/**
 * Published resources of one section.
 *
 * @param counts counts per section, or null while they are unknown
 * @param sectionId section identifier
 * @returns the count, 0 for a section without resources, or null while it is unknown
 */
export function resourceCountOf(
  counts: ReadonlyMap<string, number> | null,
  sectionId: string,
): number | null {
  return counts ? (counts.get(sectionId) ?? 0) : null;
}
