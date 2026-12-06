import type { GenericIconName } from '../icon/icon-names';
import type { ThemeCategory } from '../styles/category-colors';

/**
 * Progress state of a section. Only `current` uses the accent; `locked` is grey and does not open.
 * Leaving it out keeps the plain module look.
 */
export type GenericOutlineSectionState = 'completed' | 'pending' | 'locked' | 'current';

/**
 * What the right side of an activity row shows:
 * - `read`: written «✓ Leído» status.
 * - `markAsRead`: a «Marcar como leído» button that emits `markAsRead`.
 * - `start`: the section's next step, a primary «Empezar» button that emits `start`.
 * - `locked`: written reason (for example «Bloqueado · sin vidas»); the row does not open.
 * - `pending`: written «Pendiente» status.
 */
export type GenericOutlineActivityAction = 'read' | 'markAsRead' | 'start' | 'locked' | 'pending';

export interface GenericOutlineLesson {
  id: string;
  label: string;
  completed?: boolean;
  locked?: boolean;
  /** Type icon of the activity. When set, the row uses the activity layout. */
  icon?: GenericIconName;
  /** Fixed colour of the type icon (`--category-N`); never the accent. */
  category?: ThemeCategory;
  /** Line under the name, already written (e.g. «Archivo · 205 KB · Obligatorio»). */
  meta?: string;
  /** Extra line, e.g. a deadline («Disponible hasta el 12/11/26 23:36»). */
  note?: string;
  /** Status or action on the right side of the row. When set, the row uses the activity layout. */
  action?: GenericOutlineActivityAction;
  /** Text of the status or button; defaults come from the component `labels`. */
  actionLabel?: string;
}

/** Optional level between a section and its activities. */
export interface GenericOutlineSubsection {
  id: string;
  label: string;
  /** Written count on the right (e.g. «5 actividades»). */
  statusLabel?: string;
  lessons: GenericOutlineLesson[];
}

export interface GenericOutlineModule {
  id: string;
  label: string;
  lessons: GenericOutlineLesson[];
  /** Section state. When set, the module uses the section layout and only `current` starts open. */
  state?: GenericOutlineSectionState;
  /**
   * Written status on the right (e.g. «✓ Completada», «4 actividades», «Se abre al completar la
   * anterior»). Replaces the `done/total` tag.
   */
  statusLabel?: string;
  /** Subsections shown before the module's own lessons. */
  subsections?: GenericOutlineSubsection[];
}

/** Payload of the activity outputs. */
export interface GenericOutlineActivityEvent {
  module: GenericOutlineModule;
  subsection: GenericOutlineSubsection | null;
  lesson: GenericOutlineLesson;
}

/** Default texts of the activity statuses and buttons. */
export interface GenericCourseOutlineLabels {
  read: string;
  markAsRead: string;
  start: string;
  locked: string;
  pending: string;
}
