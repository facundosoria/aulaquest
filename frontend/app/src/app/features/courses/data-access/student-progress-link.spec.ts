import { describe, expect, it } from 'vitest';

import {
  RETURN_TO_QUERY_PARAM,
  safeReturnPath,
  studentProgressLink,
} from './student-progress-link';

describe('studentProgressLink', () => {
  it('points at the progress of the student inside the course', () => {
    expect(studentProgressLink('cohort-1', 'user-9')).toEqual({
      commands: ['/courses', 'cohort-1', 'students', 'user-9', 'progress'],
      queryParams: {},
    });
  });

  it('carries the path "back" goes to when there is one', () => {
    expect(studentProgressLink('cohort-1', 'user-9', '/admin/reports/teacher/cohort-1')).toEqual({
      commands: ['/courses', 'cohort-1', 'students', 'user-9', 'progress'],
      queryParams: { [RETURN_TO_QUERY_PARAM]: '/admin/reports/teacher/cohort-1' },
    });
  });
});

describe('safeReturnPath', () => {
  it.each([
    ['/courses/cohort-1/participants', '/courses/cohort-1/participants'],
    ['/admin/reports/teacher/cohort-1', '/admin/reports/teacher/cohort-1'],
    ['  /courses/cohort-1/participants  ', '/courses/cohort-1/participants'],
  ])('accepts the in-app path %j', (raw, expected) => {
    expect(safeReturnPath(raw)).toBe(expected);
  });

  it('drops the query and the fragment, which "back" does not need', () => {
    expect(safeReturnPath('/courses/cohort-1/participants?page=2#top')).toBe(
      '/courses/cohort-1/participants',
    );
  });

  it.each([
    ['another host', 'https://evil.example/phish'],
    ['a protocol-relative url', '//evil.example/phish'],
    ['a backslash trick', '/\\evil.example'],
    ['a scheme', 'javascript:alert(1)'],
    ['a relative path', 'courses/cohort-1'],
    ['a path with spaces', '/courses/cohort 1'],
    ['an empty value', ''],
    ['only a query', '?returnTo=/x'],
  ])('refuses %s', (_name, raw) => {
    expect(safeReturnPath(raw)).toBeUndefined();
  });

  it('answers undefined when there is no parameter', () => {
    expect(safeReturnPath(null)).toBeUndefined();
    expect(safeReturnPath(undefined)).toBeUndefined();
  });
});
