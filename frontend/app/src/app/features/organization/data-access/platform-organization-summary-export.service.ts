import { Injectable, signal } from '@angular/core';
import { Observable } from 'rxjs';

import { skipErrorToast } from '../../../core/http/http-context-tokens';
import type { LangCode } from '../../../core/i18n';
import type {
  ReportExportJob,
  ReportExportRequest,
} from '../../admin/slices/07-admin-dashboard-shell/services/report-export.models';
import { ReportExportService } from '../../admin/slices/07-admin-dashboard-shell/services/report-export.service';

/** Body of the platform request: only the period; the Backoffice reads the courses itself. */
interface PlatformSummaryBody {
  from: string;
  to: string;
  language: LangCode;
}

/**
 * The period report of one organization asked from the platform console (T12
 * `/platform/organizations/{organizationId}/summary-exports`). Same job contract as the
 * organization exports, so the tracker follows and downloads it unchanged; only the route and the
 * body differ. Provide it in the section that shows the report, as its `ReportExportService`.
 */
@Injectable()
export class PlatformOrganizationSummaryExportService extends ReportExportService {
  private readonly organizationId = signal('');

  /**
   * Names the organization every following request is about.
   *
   * @param organizationId the organization of the platform detail
   */
  forOrganization(organizationId: string): void {
    this.organizationId.set(organizationId);
  }

  /**
   * Asks for the report of the period. The courses of the request are ignored: the Backoffice
   * reads the organization's own.
   *
   * @param request an ORGANIZATION_SUMMARY with its period
   * @returns the accepted job
   */
  override request(request: ReportExportRequest): Observable<ReportExportJob> {
    const period = request.organizationSummary;
    return this.http.post<ReportExportJob, PlatformSummaryBody>(
      this.endpoint(),
      { from: period?.from ?? '', to: period?.to ?? '', language: this.i18n.lang() },
      // The section shows the refusal in place; the global toast would repeat it.
      { context: skipErrorToast() },
    );
  }

  protected override endpoint(): string {
    return `/backoffice/platform/organizations/${encodeURIComponent(this.organizationId())}/summary-exports`;
  }
}
