import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { SKIP_ERROR_TOAST } from '../../../../../core/interceptors/auth.interceptor';
import { skipCaseConversion } from '../../../../../core/interceptors/case-converter.interceptor';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import {
  GoldenSetCaseInput,
  GoldenSetCaseSummary,
  GoldenSetDetail,
  GoldenSetVersion,
  Page,
} from '../../../../course-calibration/data-access/calibration.models';
import {
  CalibrationResource,
  safe,
} from '../../../../course-calibration/data-access/course-calibration-api';

/** Institutional golden sets of llm-service (T07, OpenAPI 4.19.0): ADMIN only. */
export const INSTITUTIONAL_GOLDEN_SETS_ENDPOINT = '/llm/admin/golden-sets';

/**
 * The wire casing: dimension keys (`AUTONOMY`) and the case's `challengeContext` would be rewritten
 * by the case converter. The global error toast stays off: every screen explains its own failures.
 */
const WIRE = { context: skipCaseConversion().set(SKIP_ERROR_TOAST, true) };

/**
 * Data-access of the institutional golden set (S12 cases): the golden set the institutional
 * calibration profile calibrates with and the one every course can copy as its base. Same shape
 * and rules as a course golden set (3 to 12 cases, scores from 0 to 100), with one more: every case
 * scores exactly the five institutional dimensions.
 */
@Injectable({ providedIn: 'root' })
export class InstitutionalGoldenSetsService {
  private readonly http = inject(HttpGenericService);
  private readonly permissions = inject(PermissionsService);

  /** @returns every institutional version, drafts included, with its cases summarized */
  goldenSetsResource(): CalibrationResource<Page<GoldenSetVersion>> {
    return safe(
      this.http.resource<Page<GoldenSetVersion>>(() =>
        this.permissions.can('viewInstitutionalGoldenSet')
          ? {
              url: INSTITUTIONAL_GOLDEN_SETS_ENDPOINT,
              context: WIRE.context,
            }
          : undefined,
      ),
    );
  }

  /** @param versionId a version, or undefined to stay idle @returns the version with its cases */
  detailResource(versionId: () => string | undefined): CalibrationResource<GoldenSetDetail> {
    return safe(
      this.http.resource<GoldenSetDetail>(() => {
        const id = versionId();
        return id && this.permissions.can('viewInstitutionalGoldenSet')
          ? { url: this.versionUrl(id), context: WIRE.context }
          : undefined;
      }),
    );
  }

  /** @param versionId a version @returns it with its full cases, read once and quietly */
  detail(versionId: string): Observable<GoldenSetDetail> {
    return this.http.get<GoldenSetDetail>(this.versionUrl(versionId), WIRE);
  }

  /** @param name the golden set @returns its first draft */
  create(name: string): Observable<GoldenSetVersion> {
    return this.http.post<GoldenSetVersion>(INSTITUTIONAL_GOLDEN_SETS_ENDPOINT, { name }, WIRE);
  }

  /** @param versionId a draft @param input the case @returns the case added */
  addCase(versionId: string, input: GoldenSetCaseInput): Observable<GoldenSetCaseSummary> {
    return this.http.post<GoldenSetCaseSummary>(`${this.versionUrl(versionId)}/cases`, input, WIRE);
  }

  /**
   * @param versionId a draft
   * @param caseId the case
   * @param input the whole case, as the PATCH replaces it
   * @returns the case updated
   */
  updateCase(
    versionId: string,
    caseId: string,
    input: GoldenSetCaseInput,
  ): Observable<GoldenSetCaseSummary> {
    return this.http.patch<GoldenSetCaseSummary>(this.caseUrl(versionId, caseId), input, WIRE);
  }

  /** @param versionId a draft @param caseId the case @returns completes when removed */
  deleteCase(versionId: string, caseId: string): Observable<void> {
    return this.http.delete<void>(this.caseUrl(versionId, caseId), WIRE);
  }

  /** @param versionId a draft with 3 to 12 cases @returns completes when published */
  publish(versionId: string): Observable<void> {
    return this.http.post<void, void>(`${this.versionUrl(versionId)}/publish`, undefined, WIRE);
  }

  /** @param versionId a published version @returns the next draft, with its cases copied */
  nextVersion(versionId: string): Observable<GoldenSetVersion> {
    return this.http.post<GoldenSetVersion, void>(
      `${this.versionUrl(versionId)}/next-version`,
      undefined,
      WIRE,
    );
  }

  /** @param versionId a draft no calibration used @returns completes when deleted */
  deleteDraft(versionId: string): Observable<void> {
    return this.http.delete<void>(this.versionUrl(versionId), WIRE);
  }

  private versionUrl(versionId: string): string {
    return `${INSTITUTIONAL_GOLDEN_SETS_ENDPOINT}/${encodeURIComponent(versionId)}`;
  }

  private caseUrl(versionId: string, caseId: string): string {
    return `${this.versionUrl(versionId)}/cases/${encodeURIComponent(caseId)}`;
  }
}
