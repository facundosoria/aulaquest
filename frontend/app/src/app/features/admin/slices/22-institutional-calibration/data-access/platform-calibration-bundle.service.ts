import { HttpHeaders } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { HttpGenericService } from '../../../../../core/http';
import { PlatformBundleCreated } from '../../../../course-calibration/data-access/authoring-scope';
import { BundleValidation } from '../../../../course-calibration/data-access/calibration-bundle.models';
import { QUIET_WIRE } from '../../../../course-calibration/data-access/course-calibration-api';

/** Base of the admin's authoring routes of llm-service. */
const ADMIN_BASE = '/llm/admin';

/**
 * The bundle the admin's agent builds, for the platform: the same download, check and load as the
 * teacher's, but loading it creates the institutional template and the platform golden set as
 * drafts (there is no draft of calibration). The JSON goes out as the agent wrote it.
 */
@Injectable({ providedIn: 'root' })
export class PlatformCalibrationBundleService {
  private readonly http = inject(HttpGenericService);

  /** The zip the agent reads to build a bundle (`GET /admin/calibration-package`). */
  downloadPackage(): Observable<Blob> {
    return this.http.getBlob(`${ADMIN_BASE}/calibration-package`, QUIET_WIRE);
  }

  /** Checks the bundle and returns its errors and warnings. Saves nothing. */
  validate(bundle: unknown): Observable<BundleValidation> {
    return this.http.post<BundleValidation>(
      `${ADMIN_BASE}/rubric-authoring/calibration-bundles:validate`,
      bundle,
      QUIET_WIRE,
    );
  }

  /** Creates the template and the golden set as drafts; the key makes a retry replay them. */
  create(bundle: unknown, idempotencyKey: string): Observable<PlatformBundleCreated> {
    return this.http.post<PlatformBundleCreated>(
      `${ADMIN_BASE}/rubric-authoring/calibration-bundles`,
      bundle,
      {
        ...QUIET_WIRE,
        headers: new HttpHeaders({
          'Idempotency-Key': idempotencyKey,
          'X-Request-Id': crypto.randomUUID(),
        }),
      },
    );
  }
}
