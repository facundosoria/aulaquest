import {
  NotebookCoursePdfSettings,
  NotebookCoursePdfValues,
} from '../../data-access/notebook-course-settings.models';

/** What the teacher edits of the PDF summaries, as typed (SDD 22, D14 and Q11). */
export interface NotebookPdfDraft {
  readonly enabled: boolean;
  readonly pages: string;
  /** Only edited here while the institution key answers: with the teacher key it is in "Archivos". */
  readonly files: string;
}

export type NotebookPdfDraftField = 'pages' | 'files';

/** The draft of what rules now. */
export function pdfDraftOf(settings: NotebookCoursePdfSettings): NotebookPdfDraft {
  return {
    enabled: settings.effective.pdfEnabled ?? settings.organization.pdfEnabled,
    pages: String(settings.effective.pdfMaxPages ?? settings.organization.pdfMaxPages),
    files: String(settings.effective.maxFiles ?? settings.organization.maxFiles),
  };
}

/** The ADMIN turned PDFs off: no course key turns them on (D14). */
export function pdfSwitchLocked(settings: NotebookCoursePdfSettings): boolean {
  return !settings.editable || !settings.organization.pdfEnabled;
}

/** The highest value a field takes: the organization's with the institution key, none otherwise. */
export function pdfCeilingOf(
  settings: NotebookCoursePdfSettings,
  field: NotebookPdfDraftField,
): number | null {
  if (!settings.restrictOnly) return null;
  return field === 'pages' ? settings.organization.pdfMaxPages : settings.organization.maxFiles;
}

function wholeNumber(text: string): number | null {
  const trimmed = text.trim();
  return /^\d+$/.test(trimmed) ? Number(trimmed) : null;
}

/** Fields that the backend would refuse (422): not a whole number from 1, or over the ceiling. */
export function pdfInvalidFields(
  settings: NotebookCoursePdfSettings,
  draft: NotebookPdfDraft,
): readonly NotebookPdfDraftField[] {
  const fields: NotebookPdfDraftField[] = ['pages'];
  if (settings.restrictOnly) fields.push('files');
  return fields.filter(field => {
    const value = wholeNumber(draft[field]);
    const ceiling = pdfCeilingOf(settings, field);
    return value === null || value < 1 || (ceiling !== null && value > ceiling);
  });
}

/**
 * The body of `PUT .../settings/pdf`, which replaces everything: `max_files` keeps what the course
 * stored unless the teacher lowered it here (institution key). A value equal to the organization's
 * with nothing stored stays `null`, so the course keeps following the organization.
 */
export function pdfChangeOf(
  settings: NotebookCoursePdfSettings,
  draft: NotebookPdfDraft,
): NotebookCoursePdfValues {
  const keep = <T>(stored: T | null, inherited: T, value: T): T | null =>
    stored === null && value === inherited ? null : value;
  const org = settings.organization;
  const stored = settings.stored;
  return {
    pdfEnabled: keep(stored.pdfEnabled, org.pdfEnabled, draft.enabled),
    pdfMaxPages: keep(stored.pdfMaxPages, org.pdfMaxPages, Number(draft.pages.trim())),
    maxFiles: settings.restrictOnly
      ? keep(stored.maxFiles, org.maxFiles, Number(draft.files.trim()))
      : stored.maxFiles,
  };
}
