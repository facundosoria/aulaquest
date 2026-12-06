import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService, skipErrorToast } from '../../../../../core/http';
import {
  NotebookPdfSettings,
  NotebookPdfSettingsValues,
  pdfValuesOf,
} from './notebook-pdf-settings.models';
import { NotebookSettings, NotebookSettingsValues, valuesOf } from './notebook-settings.models';

const SETTINGS_URL = '/llm/admin/notebook/settings';
/** The PDF summaries go apart: they are edited with another rule than the rest (SDD 22, §14). */
const PDF_SETTINGS_URL = `${SETTINGS_URL}/pdf`;

/**
 * llm-service API of the student notebook for the whole organization. The screen tells every
 * failure itself, so the requests skip the global toast.
 */
@Injectable({ providedIn: 'root' })
export class NotebookSettingsService {
  private readonly http = inject(HttpGenericService);

  settings(): Observable<NotebookSettings> {
    return this.http.get<NotebookSettings>(SETTINGS_URL, { context: skipErrorToast() });
  }

  /** Replaces every value of the organization; the response is the same shape as the GET. */
  save(values: NotebookSettingsValues): Observable<NotebookSettings> {
    return this.http.put<NotebookSettings, NotebookSettingsValues>(SETTINGS_URL, valuesOf(values), {
      context: skipErrorToast(),
    });
  }

  /** Whether the students may turn a summary into a PDF, and how many pages it may have. */
  pdfSettings(): Observable<NotebookPdfSettings> {
    return this.http.get<NotebookPdfSettings>(PDF_SETTINGS_URL, { context: skipErrorToast() });
  }

  /** Replaces both PDF values; the read-only fields never travel. */
  savePdf(values: NotebookPdfSettingsValues): Observable<NotebookPdfSettings> {
    return this.http.put<NotebookPdfSettings, NotebookPdfSettingsValues>(
      PDF_SETTINGS_URL,
      pdfValuesOf(values),
      { context: skipErrorToast() },
    );
  }
}
