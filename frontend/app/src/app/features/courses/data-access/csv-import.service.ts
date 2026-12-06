import { Injectable, inject } from '@angular/core';
import { Observable, throwError } from 'rxjs';

import { HttpGenericService } from '../../../core/http';
import { skipErrorToast } from '../../../core/http/http-context-tokens';
import { ADD_ROSTER_ENTRY_ENDPOINT, AddRosterEntryRequest } from './csv-import.models';

/**
 * Data-access service for the single-email roster addition of the import page.
 *
 * The template is built in the browser (see `buildRosterTemplateCsv`), and
 * uploading the completed file is a roster mutation that lives in
 * {@link RosterUploadService}, so both upload channels (manual and CSV) share
 * one response normalization.
 */
@Injectable({ providedIn: 'root' })
export class CsvImportService {
  private readonly httpService = inject(HttpGenericService);

  /**
   * Adds one email to the cohort roster, with the same permissions as the CSV
   * upload. When the cohort is already ACTIVE, its invitation goes out at once.
   * The import page explains the failure next to the form, so no global toast.
   */
  addRosterEntry(cohortId: string, institutionalEmail: string): Observable<void> {
    if (!cohortId) {
      return throwError(() => new Error('Falta el identificador del curso.'));
    }
    const endpoint = ADD_ROSTER_ENTRY_ENDPOINT.replace('{cohortId}', encodeURIComponent(cohortId));
    const body: AddRosterEntryRequest = { institutionalEmail };
    return this.httpService.post<void, AddRosterEntryRequest>(endpoint, body, {
      context: skipErrorToast(),
    });
  }
}
