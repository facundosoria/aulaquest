import type { Alignment, Side } from 'driver.js';

import type { PracticeNodeId } from './student-tour.state';

/** Page a step lives on: the tour navigates there before it looks for the element. */
export type TourPage = 'home' | 'course' | 'market' | 'backpack';

/**
 * One step of the student tour. `element` is a CSS selector (a list is tried in order); a home step
 * is left out when nothing matches it. `courses` keeps a step for students with (`true`) or without
 * (`false`) courses.
 */
export interface StudentTourStep {
  id: string;
  page: TourPage;
  element?: string;
  side?: Side;
  align?: Alignment;
  courses?: boolean;
  /** The student clicks the element itself to go on, instead of the next button. */
  clickToContinue?: boolean;
  /**
   * A node of the practice unit: the student enters it by its name, which takes them to a screen of
   * its own (see `PRACTICE_NODES`). The tour stops there and the course picks it up again when
   * they come back.
   */
  node?: PracticeNodeId;
  /**
   * Not part of the walk: a card the tour shows on its own (`announce`), once the student has done
   * what a handoff asked. Its button brings them back to the course.
   */
  standalone?: boolean;
}

/**
 * Selectors of the real screens, kept here so a markup change breaks one place. The copy lives in
 * `studentTour.steps.<id>.title|body` and never names a course or a person.
 */
export const STUDENT_TOUR_STEPS: readonly StudentTourStep[] = [
  { id: 'welcome', page: 'home' },
  {
    id: 'homeCourses',
    page: 'home',
    element: 'app-student-home [aria-labelledby="student-courses-title"]',
    side: 'bottom',
    align: 'start',
    courses: true,
  },
  {
    id: 'noCourses',
    page: 'home',
    element: 'app-student-home [aria-labelledby="student-courses-title"]',
    side: 'bottom',
    align: 'start',
    courses: false,
  },
  {
    id: 'summary',
    page: 'home',
    element: 'app-student-home [aria-labelledby="student-summary-title"]',
    side: 'top',
    align: 'start',
  },
  { id: 'inbox', page: 'home', element: 'app-topbar .inbox', side: 'bottom', align: 'end' },
  {
    id: 'account',
    page: 'home',
    element: 'app-topbar .me-chip',
    side: 'left',
    align: 'start',
  },
  {
    id: 'courses',
    page: 'home',
    // Pending enrollment cards have no link: point to the first course that can be opened.
    element: 'app-student-home .track > li:has(generic-course-card a[href])',
    side: 'bottom',
    align: 'start',
    courses: true,
    clickToContinue: true,
  },
  {
    id: 'courseNav',
    page: 'course',
    element: 'generic-course-header',
    side: 'bottom',
    align: 'start',
    courses: true,
  },
  {
    id: 'sections',
    page: 'course',
    // The first section's header, not the whole list: the list is taller than the screen, and the
    // card above it would be scrolled out of sight.
    // Students get the kit's disclosure; the other selector is the teachers' card.
    element:
      'app-cohort-general-page .section-list generic-disclosure .head, app-cohort-general-page .section-list .section-summary',
    side: 'top',
    align: 'start',
    courses: true,
  },
  {
    // The practice quiz leads back to this course on its own (`courseId`).
    id: 'theory',
    page: 'course',
    element: 'app-tour-practice-unit [data-tour-node="theory"]',
    side: 'bottom',
    align: 'start',
    courses: true,
    node: 'theory',
  },
  {
    // Said over the practice quiz when it is finished: the way back to the course, where the tour
    // goes on with the practical challenge.
    id: 'theoryDone',
    page: 'course',
    courses: true,
    standalone: true,
  },
  {
    // The "prepare my computer" page leads back to this course on its own (`courseId`).
    id: 'practical',
    page: 'course',
    element: 'app-tour-practice-unit [data-tour-node="practical"]',
    side: 'bottom',
    align: 'start',
    courses: true,
    node: 'practical',
  },
  {
    id: 'goShop',
    page: 'course',
    // The side menu's own entry: it opens the shop of the course the student is in.
    element: 'generic-app-shell a[href$="/market"]',
    side: 'right',
    align: 'center',
    courses: true,
    clickToContinue: true,
  },
  {
    id: 'shop',
    page: 'market',
    element: 'app-market-dashboard-page .section-title',
    side: 'top',
    align: 'start',
    courses: true,
  },
  {
    id: 'backpack',
    page: 'market',
    element: 'generic-app-shell a[href$="/accounting/inventory"]',
    side: 'right',
    align: 'center',
    courses: true,
    clickToContinue: true,
  },
  {
    id: 'equip',
    page: 'backpack',
    element: 'app-economy-inventory, app-inventory-suitcase .suitcase',
    side: 'right',
    align: 'start',
    courses: true,
  },
  {
    id: 'help',
    page: 'backpack',
    // The floating help bot; left out when this person has no help assistant.
    element: '.assistant-chat-launcher',
    side: 'top',
    align: 'end',
    courses: true,
  },
];

/**
 * Route of each page, without the organization prefix (the router adds it). `:course` is the course
 * the student opened during the tour.
 */
export const TOUR_PAGE_URL: Record<TourPage, string> = {
  home: '/dashboard',
  course: '/courses/:course/general',
  market: '/courses/:course/market',
  backpack: '/accounting/inventory',
};
