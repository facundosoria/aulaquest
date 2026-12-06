import { ApiError } from '../../../../../core/models/problem-details.model';

/** Highest pages of a PDF when the backend does not send its own technical cap (SDD 22, Q12). */
export const NOTEBOOK_PDF_TECHNICAL_MAX_PAGES = 100;

/** `PUT /llm/admin/notebook/settings/pdf`: both fields are required. */
export interface NotebookPdfSettingsValues {
  readonly pdfEnabled: boolean;
  readonly pdfMaxPages: number;
}

/**
 * `GET /llm/admin/notebook/settings/pdf`: the PDF summaries of the whole organization. An
 * organization that never saved them has them off. The optional fields are read-only and come
 * with a later backend; without them the screen keeps working.
 */
export interface NotebookPdfSettings extends NotebookPdfSettingsValues {
  /** `false` when the service flag is off: nothing the ADMIN sets applies until it is turned on. */
  readonly serviceEnabled?: boolean;
  /** Technical cap of any PDF, also with the student's own key. */
  readonly technicalMaxPages?: number;
  readonly updatedAt?: string | null;
  readonly updatedBy?: string | null;
}

/** The form controls of the section that a validation error can point at. */
export type NotebookPdfField = 'pdfMaxPages';

export interface NotebookPdfFieldError {
  readonly key: 'min' | 'max' | 'integer';
  readonly max?: number;
}

export type NotebookPdfErrors = Partial<Record<NotebookPdfField, NotebookPdfFieldError>>;

/** Field names the backend uses in a 400/422, mapped to the form control. */
const BACKEND_FIELDS: Readonly<Record<string, NotebookPdfField>> = {
  pdf_max_pages: 'pdfMaxPages',
  pdfMaxPages: 'pdfMaxPages',
};

/** The cap the form uses: the backend's when it sends a valid one. */
export function pdfTechnicalMax(settings: NotebookPdfSettings | null): number {
  const cap = settings?.technicalMaxPages;
  return typeof cap === 'number' && Number.isInteger(cap) && cap >= 1
    ? cap
    : NOTEBOOK_PDF_TECHNICAL_MAX_PAGES;
}

/** Same checks as the backend, so the ADMIN learns them before saving. */
export function validateNotebookPdf(
  values: NotebookPdfSettingsValues,
  technicalMax: number,
): NotebookPdfErrors {
  const pages = values.pdfMaxPages;
  if (!Number.isInteger(pages)) return { pdfMaxPages: { key: 'integer' } };
  if (pages < 1) return { pdfMaxPages: { key: 'min' } };
  if (pages > technicalMax) return { pdfMaxPages: { key: 'max', max: technicalMax } };
  return {};
}

/**
 * What a save answered, keeping what the service said before about itself when the answer leaves
 * it out: the flag and the technical cap describe the service, not the saved values, so a `PUT`
 * that does not repeat them must not drop the warning or the cap.
 */
export function withServiceFields(
  saved: NotebookPdfSettings,
  previous: NotebookPdfSettings | null,
): NotebookPdfSettings {
  return {
    ...saved,
    serviceEnabled: saved.serviceEnabled ?? previous?.serviceEnabled,
    technicalMaxPages: saved.technicalMaxPages ?? previous?.technicalMaxPages,
  };
}

/** Only the editable values, for the request and the dirty check. */
export function pdfValuesOf(settings: NotebookPdfSettingsValues): NotebookPdfSettingsValues {
  return { pdfEnabled: settings.pdfEnabled, pdfMaxPages: settings.pdfMaxPages };
}

/** Whether two sets of values are the same; `NaN` pages (an empty field) differ from any number. */
export function samePdfValues(
  left: NotebookPdfSettingsValues,
  right: NotebookPdfSettingsValues,
): boolean {
  return left.pdfEnabled === right.pdfEnabled && left.pdfMaxPages === right.pdfMaxPages;
}

/** The form control a backend field name stands for, or `null` when the section has none. */
export function pdfFieldOf(field: string | undefined | null): NotebookPdfField | null {
  return field ? (BACKEND_FIELDS[field] ?? null) : null;
}

/**
 * The field errors of a rejected save, keyed by form control. The backend names the field in
 * `errors[].field` and the top in `params.max`; anything it does not name stays out.
 */
export function pdfServerErrors(error: unknown): NotebookPdfErrors {
  if (!(error instanceof ApiError)) return {};
  const errors: Partial<Record<NotebookPdfField, NotebookPdfFieldError>> = {};
  for (const entry of error.errors) {
    const field = pdfFieldOf(entry.field);
    if (!field) continue;
    const max = entry.params?.['max'];
    // A top means the value went over it; without one the backend only checks `>= 1`.
    errors[field] = typeof max === 'number' ? { key: 'max', max } : { key: 'min' };
  }
  return errors;
}
