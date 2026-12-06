/** Display row for one course in `CoursePolicyTableComponent`. */
export interface CoursePolicyRow {
  readonly id: string;
  /** Course or cohort display name. */
  readonly course: string;
  /** Subject name; an empty string renders as '—'. */
  readonly subject: string;
  /** Formatted period; an empty string renders as '—'. */
  readonly period: string;
  /** Effective credential mode label (e.g. "Organización", "Docente", "Desactivada"). */
  readonly modeLabel: string;
  /** Whether the course defines its own policy exception instead of inheriting the general one. */
  readonly customized: boolean;
}

/** Filter values offered by the course policy table toolbar. */
export type CoursePolicyFilter = 'all' | 'own' | 'general';

/** Display order of the filter options in the toolbar select. */
export const COURSE_POLICY_FILTERS: readonly CoursePolicyFilter[] = ['all', 'own', 'general'];

/** Per-row action identifiers emitted from the row menu. */
export type CoursePolicyRowAction = 'edit' | 'remove' | 'customize';

/** Event payload emitted when the user selects a row menu action. */
export interface CoursePolicyRowActionEvent {
  readonly id: string;
  readonly action: CoursePolicyRowAction;
}

/** Bulk action identifiers emitted from the toolbar selection region. */
export type CoursePolicyBulkAction = 'clear' | 'remove' | 'customize';
