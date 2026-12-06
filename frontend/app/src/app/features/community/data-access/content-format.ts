import type { GenericMarkupFormat } from '@2026-p4-fe/ui';

import type { CommentContentFormat, PostContentFormat } from './community.models';

/**
 * Format the kit's `generic-markup-view` reads a post or an answer in. A missing or `null` format
 * (an older backend, or a body masked as deleted) reads as Markdown, the default of the platform.
 */
export function postMarkupFormat(
  format: PostContentFormat | null | undefined,
): Extract<GenericMarkupFormat, 'markdown' | 'html'> {
  return format === 'HTML' ? 'html' : 'markdown';
}

/**
 * Format the kit's `generic-markup-view` reads a comment in. Comments written before formats
 * existed are `TEXT`, so a missing or `null` format reads as text: a `*` or `#` they contain keeps
 * its look.
 */
export function commentMarkupFormat(
  format: CommentContentFormat | null | undefined,
): Extract<GenericMarkupFormat, 'markdown' | 'text'> {
  return format === 'MARKDOWN' ? 'markdown' : 'text';
}

/** Draft format of a post or answer being edited: the stored one, Markdown when there is none. */
export function draftPostFormat(format: PostContentFormat | null | undefined): PostContentFormat {
  return format === 'HTML' ? 'HTML' : 'MARKDOWN';
}
