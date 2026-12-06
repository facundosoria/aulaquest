import type { CourseContent } from '../../../courses/data-access/course-content.models';
import { contentPreviewKindOf } from '../../../courses/data-access/content-preview';
import { isHtmlPage } from '../../../courses/data-access/html-page';
import type { AttachmentType } from './world-types';

/**
 * What a content node of the world is, as the student sees it: a video, a file, a link or an HTML
 * page. The 3D world draws one icon per kind above the node's building.
 */
export type ContentKind = 'video' | 'file' | 'link' | 'html';

/** Every kind, in the order the editor offers them. */
export const CONTENT_KINDS: readonly ContentKind[] = ['video', 'file', 'link', 'html'];

/** The facts of a Courses content that tell its kind. */
export type ContentFacts = Pick<CourseContent, 'type' | 'fileName' | 'contentType' | 'externalUrl'>;

/**
 * Kind of a Courses content. An external video is a video, and so is an uploaded file the storage
 * says is one; a link and a GitHub repository are both something to follow, so they are links; an
 * interactive page, an uploaded `.html` file and a markdown text page are all pages, so HTML;
 * any other file is a file.
 * @param content the content linked to the node
 * @returns the kind the world draws
 */
export function contentKindOf(content: ContentFacts): ContentKind {
  switch (content.type) {
    case 'VIDEO_EXTERNAL':
      return 'video';
    case 'LINK':
    case 'GITHUB_REPO':
      return 'link';
    case 'HTML_INTERACTIVE':
      return 'html';
    default:
      if (isHtmlPage(content) || contentPreviewKindOf(content) === 'markdown') return 'html';
      return (content.contentType ?? '').toLowerCase().startsWith('video/') ? 'video' : 'file';
  }
}

/**
 * Kind a chest has before its Courses content is known (or when it has none): what the node says
 * about itself. Anything that is not a video or a link is drawn as a file.
 * @param type the chest's attachment type
 * @returns the kind to draw until the real one arrives
 */
export function defaultContentKindOf(type: AttachmentType): ContentKind {
  if (type === 'video') return 'video';
  if (type === 'link') return 'link';
  return 'file';
}
