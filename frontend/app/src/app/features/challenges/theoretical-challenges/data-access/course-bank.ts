import { Signal, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute } from '@angular/router';
import { combineLatest, map } from 'rxjs';

import { I18nPort } from '../../../../core/i18n';
import {
  BreadcrumbService,
  PageCrumb,
} from '../../../../core/layout/breadcrumb/breadcrumb.service';

/**
 * HU111: the bank lives inside a course. Its pages are mounted under
 * `/courses/:cohortId/question-bank`, so the course comes from a parent route.
 */
export const COHORT_PARAM = 'cohortId';

/** Path of the bank tab inside the course layout. */
export const COURSE_BANK_PATH = 'question-bank';

/**
 * Where to go when the course is not known (yet): the list of courses. There is no bank outside a
 * course; the course comes from the route, so in practice this is only the instant before it is read.
 */
const NO_COURSE = ['/courses'];

/**
 * The course of the current route, read from any ancestor. It follows the
 * route, because moving to another course reuses the same page component.
 * Must be called in an injection context.
 * @returns the course id, or undefined outside a course
 */
export const routeCohortId = (): Signal<string | undefined> => {
  const route = inject(ActivatedRoute);
  return toSignal(
    combineLatest(route.pathFromRoot.map(step => step.paramMap)).pipe(
      map(maps => maps.map(params => params.get(COHORT_PARAM)).find(Boolean) ?? undefined),
    ),
    { initialValue: undefined },
  );
};

/**
 * Where the bank is: the tab of the course.
 * @param cohortId the course; without it, the list of courses
 * @returns the router commands of the bank
 */
export const bankUrl = (cohortId: string | undefined): string[] =>
  cohortId ? ['/courses', cohortId, COURSE_BANK_PATH] : NO_COURSE;

/**
 * The generator is reached from the bank of a course, though its URL sits under the challenges:
 * its trail says the way the professor came. Call in an injection context.
 * @param cohortId the course, once it is known
 * @param courseName its name, once it is known
 */
export const bindCourseBankCrumbs = (
  cohortId: () => string | undefined,
  courseName: () => string | undefined,
): void => {
  const i18n = inject(I18nPort);
  inject(BreadcrumbService).bindPageCrumbs((): PageCrumb[] => {
    const id = cohortId();
    const name = courseName();
    return [
      { label: i18n.t('navbar.items.courses'), path: '/courses' },
      ...(id && name ? [{ label: name, path: `/courses/${id}/general` }] : []),
      ...(id ? [{ label: i18n.t('theoryBankUi.title'), path: bankUrl(id).join('/') }] : []),
    ];
  }, 'section');
};

/** The query param that carries the course of the generator (HU111). */
export const GENERATOR_COURSE_PARAM = 'course';

/**
 * Where the AI generator of a course is (HU120): it has no course picker, so the course always
 * travels in the URL.
 * @param cohortId the course; without it, the generator says to open it from a course
 * @param tab the tab to open, `history` for the professor's requests; the request form otherwise
 * @returns the URL of the generator
 */
export const generatorUrl = (cohortId: string | null | undefined, tab?: 'history'): string => {
  // Each parameter on its own, so the query is well formed with or without the course.
  const params = [
    ...(cohortId ? [`${GENERATOR_COURSE_PARAM}=${encodeURIComponent(cohortId)}`] : []),
    ...(tab ? [`tab=${tab}`] : []),
  ];
  return params.length
    ? `/challenges/theoretical/generator?${params.join('&')}`
    : '/challenges/theoretical/generator';
};

/**
 * Where a new question is created. Only inside a course: the backend creates no
 * question of the bank without one.
 * @param cohortId the course
 * @returns the router commands of the editor in creation mode
 */
export const newQuestionUrl = (cohortId: string): string[] => [
  ...bankUrl(cohortId),
  'questions',
  'new',
];

/** Path of the import page inside the bank of a course (HU108). */
export const IMPORT_QUESTIONS_PATH = 'import';

/**
 * HU108: where questions are imported from a file. Only inside a course: since HU111 the
 * backend imports into the bank of one course (`POST /items/imports?cohortId=`).
 * @param cohortId the course
 * @returns the router commands of the import page
 */
export const importQuestionsUrl = (cohortId: string): string[] => [
  ...bankUrl(cohortId),
  IMPORT_QUESTIONS_PATH,
];

/**
 * Where a question of the bank is edited, inside its course.
 * @param itemId the question
 * @param cohortId the course; without it, the list of courses
 * @returns the router commands of the editor in edit mode
 */
export const editQuestionUrl = (itemId: number | string, cohortId: string | undefined): string[] =>
  cohortId ? [...bankUrl(cohortId), 'questions', String(itemId), 'edit'] : NO_COURSE;
