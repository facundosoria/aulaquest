/**
 * Read-only view of what Roadmap consumes from Courses (`tpi-course`, base `/api/course`) to link a
 * content node to its material (HU-04, T-04.3): the sections of the cohort and the content of one
 * section. Only the fields used here are typed; Courses owns both contracts.
 */

import type { LinkableMaterial } from '../roadmap/roadmap.models';

/** A section as listed by `GET /course/course-cohorts/{id}/sections`. */
export interface CoursesSection {
  id: string;
  title: string;
}

/** Page of `GET /course/course-cohorts/{id}/sections`. */
export interface CoursesSectionPage {
  content?: CoursesSection[];
}

/** A content item as listed by `GET /course/course-cohorts/{id}/contents?course_section_id=`. */
export interface CoursesContent {
  id: string;
  type: string;
  title: string;
}

/** Largest page the sections listing accepts; a cohort is not expected to exceed it. */
export const COURSES_SECTIONS_PAGE_SIZE = 50;

/** Files, links, external videos and GitHub repositories can be linked: Courses' material batch lists them all. */
const LINKABLE_CONTENT_TYPES: readonly string[] = ['FILE', 'LINK', 'VIDEO_EXTERNAL', 'GITHUB_REPO'];

function sameName(a: string, b: string): boolean {
  return a.trim().toLowerCase() === b.trim().toLowerCase();
}

/**
 * Courses section a roadmap unit is anchored to, paired by name: the units sync (HU-36) keeps the
 * unit named after its section, and the roadmap response does not carry the section id. Returns
 * undefined when no section or more than one shares the name, so a wrong section is never guessed.
 */
export function matchCourseSection(
  unitName: string,
  courseSections: CoursesSection[],
): string | undefined {
  const candidates = courseSections.filter(section => sameName(section.title, unitName));
  return candidates.length === 1 ? candidates[0].id : undefined;
}

/** Content of a Courses section -> the materials a content node can be linked to. */
export function toLinkableMaterials(contents: CoursesContent[]): LinkableMaterial[] {
  return contents
    .filter(content => LINKABLE_CONTENT_TYPES.includes(content.type))
    .map(content => ({ contentId: content.id, title: content.title }));
}
