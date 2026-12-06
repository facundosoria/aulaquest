import { HttpErrorResponse } from '@angular/common/http';

import { ApiError } from '../../../core/models/problem-details.model';
import { QuestionDraft, QuestionErrors } from './question-editor.models';

export const QUESTION_TITLE_MAX_LENGTH = 255;
export const QUESTION_CONTENT_MAX_LENGTH = 30000;

const UNICODE_SPACE = /\p{White_Space}+/gu;
const blank = (value: string): boolean => value.replace(UNICODE_SPACE, '').length === 0;

/** Match TagNormalizer, including code-point limits before and after NFD expansion. */
export function normalizeQuestionTag(value: string): string {
  const collapsed = value.normalize('NFD').replace(/\p{M}/gu, '').replace(UNICODE_SPACE, ' ');
  // Java strip removes these separators at the edges; ECMAScript trim also removes BOM.
  const stripSpace = (code: number): boolean => code === 32 || (code >= 28 && code <= 31);
  let start = 0;
  let end = collapsed.length;
  while (start < end && stripSpace(collapsed.charCodeAt(start))) start++;
  while (end > start && stripSpace(collapsed.charCodeAt(end - 1))) end--;
  return collapsed.slice(start, end).toLowerCase().replaceAll(' ', '-');
}

/** An unfinished trailing comma does not add an empty tag. */
export function parseQuestionTags(value: string): string[] {
  return value
    .split(',')
    .map(tag => tag.replace(/^\p{White_Space}+|\p{White_Space}+$/gu, ''))
    .filter(Boolean);
}

/** Match the question endpoint's limits; Java String length counts UTF-16 code units. */
export function validateQuestion(draft: QuestionDraft): QuestionErrors {
  const errors: QuestionErrors = {};
  if (
    blank(draft.title) ||
    draft.title.length < 10 ||
    draft.title.length > QUESTION_TITLE_MAX_LENGTH ||
    draft.title.includes('\0')
  )
    errors.title = 'title';
  if (
    blank(draft.contentMarkdown) ||
    draft.contentMarkdown.length > QUESTION_CONTENT_MAX_LENGTH ||
    draft.contentMarkdown.includes('\0')
  )
    errors.contentMarkdown = 'body';
  if (
    draft.tags.length > 5 ||
    draft.tags.some(tag => {
      const normalized = normalizeQuestionTag(tag);
      return (
        tag.includes('\0') || [...tag].length > 50 || !normalized || [...normalized].length > 50
      );
    })
  )
    errors.tags = 'tags';
  return errors;
}

/** Field names are string values, so the key conversion interceptor cannot convert them. */
export function questionServerErrors(error: unknown): QuestionErrors {
  const problem: unknown =
    error instanceof ApiError
      ? error.problem
      : error instanceof HttpErrorResponse
        ? error.error
        : undefined;
  if (
    typeof problem !== 'object' ||
    problem === null ||
    !('errors' in problem) ||
    !Array.isArray(problem.errors)
  )
    return {};
  const errors: QuestionErrors = {};
  for (const item of problem.errors as unknown[]) {
    if (
      typeof item !== 'object' ||
      item === null ||
      !('field' in item) ||
      typeof item.field !== 'string'
    )
      continue;
    if (item.field === 'title') errors.title = 'serverField';
    if (item.field === 'content_markdown' || item.field === 'contentMarkdown')
      errors.contentMarkdown = 'serverField';
    if (/^tags(?:\[|$)/u.test(item.field)) errors.tags = 'serverField';
  }
  return errors;
}
