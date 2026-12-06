import type { ContentIndexing } from '../../../courses/data-access/course-content-indexing';

/**
 * A resource of a Courses section as the roadmap nodes list shows it. Every resource is a reading
 * node of the unit: resources are linked to their node by `contentId`; the URL remains available
 * for opening external resources.
 * The page that embeds the list builds these from its own content, so the roadmap does not depend
 * on the Courses contracts.
 */
export interface SectionResource {
  /** Courses content id used by the reading node for files, links, and external videos. */
  readonly id: string;
  /** Courses section that owns this content; absent for course-level content. */
  readonly courseSectionId?: string | null;
  readonly title: string;
  readonly kind: 'FILE' | 'LINK' | 'VIDEO';
  /** Icon of the UI kit for the kind of resource: the one the resource assistant uses for it. */
  readonly icon: 'pdf' | 'folder' | 'link' | 'video' | 'book';
  /** Second line as Courses writes it: «Archivo · 240 KB», «Enlace externo». */
  readonly detail: string;
  /** Address of a link or video; null for a file, which is opened through Courses. */
  readonly url: string | null;
  /** Source format a teacher can edit in the node drawer. */
  readonly richContentFormat?: 'html' | 'markdown' | 'interactive';
  /** This Courses content is a GitHub repository, edited through its published file selection. */
  readonly repository?: boolean;
  /**
   * Its title opens and closes what the embedding page draws under the row (`resourceDetail`),
   * instead of asking the page to open it, e.g. the folders of a repository.
   */
  readonly expandable?: boolean;
  /**
   * What the resource is, written under its title like the type of a node: «Repositorio de
   * GitHub». Courses writes it already translated.
   */
  readonly kindLabel?: string;
  /**
   * Indexing state for the AI tutor, present only while the material is being prepared or could
   * not be: absent when it does not apply or is already indexed. `reason` is the code the
   * backend reported and is only meaningful with `failed`.
   */
  readonly indexing?: ContentIndexing;
}
