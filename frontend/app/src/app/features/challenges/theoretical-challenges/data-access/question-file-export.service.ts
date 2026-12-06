import { Injectable, inject } from '@angular/core';

import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../core/http';
import { mapBlobProblem } from '../../../../core/http/blob-problem';
import { I18nPort } from '../../../../core/i18n';
import { inlineErrors } from '../../data-access/challenge-error-message';
import { ITEMS_PATH } from './theory-bank.service';

/** Formats produced by the question bank backend. */
export const QUESTION_EXPORT_FORMATS = ['json', 'xlsx', 'csv', 'gift', 'xml'] as const;
export type QuestionExportFormat = (typeof QUESTION_EXPORT_FORMATS)[number];

/**
 * Optional filters of the export: a theory item type, and the id of a category of the course.
 * The backend takes a numeric id only, so the "without category" choice is not a filter here.
 */
export interface QuestionExportFilters {
  type?: string;
  categoryId?: number;
}

/** A question the chosen format cannot write without losing data: the download leaves it out. */
export interface QuestionExportOmitted {
  itemId: number;
  statement: string;
  /** Why the format cannot write it, as the backend says it (Spanish only). */
  reason: string;
}

/** What a download would hold, asked before downloading (`GET /items/export/check`). */
export interface QuestionExportCheck {
  format: QuestionExportFormat;
  exportableCount: number;
  omitted: QuestionExportOmitted[];
}

const exportParams = (
  cohortId: string,
  format: QuestionExportFormat,
  filters: QuestionExportFilters,
): Record<string, string> => {
  const params: Record<string, string> = { cohortId, format };
  if (filters.type) params['type'] = filters.type;
  if (filters.categoryId !== undefined) params['categoryId'] = String(filters.categoryId);
  return params;
};

/** Downloads the course bank, or the part the filters choose, through the authenticated HTTP client. */
@Injectable({ providedIn: 'root' })
export class QuestionFileExportService {
  private readonly http = inject(HttpGenericService);
  private readonly i18n = inject(I18nPort);

  exportFile(
    cohortId: string,
    format: QuestionExportFormat,
    filters: QuestionExportFilters = {},
  ): Observable<Blob> {
    return mapBlobProblem(
      this.http.getBlob(`${ITEMS_PATH}/export`, {
        params: exportParams(cohortId, format, filters),
        context: inlineErrors(),
      }),
      this.i18n,
    );
  }

  /**
   * Asks which questions the format can write before downloading: the download leaves out the others.
   * @param cohortId the course
   * @param format the format of the download
   * @param filters the same filters of the download
   * @returns how many fit and which do not, with the reason
   */
  checkExport(
    cohortId: string,
    format: QuestionExportFormat,
    filters: QuestionExportFilters = {},
  ): Observable<QuestionExportCheck> {
    return this.http.get<QuestionExportCheck>(`${ITEMS_PATH}/export/check`, {
      params: exportParams(cohortId, format, filters),
      context: inlineErrors(),
    });
  }
}
