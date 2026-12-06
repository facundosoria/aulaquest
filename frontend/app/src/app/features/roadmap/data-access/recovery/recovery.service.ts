import { Injectable, inject } from '@angular/core';
import { catchError, map, type Observable, throwError } from 'rxjs';

import { HttpGenericService } from '../../../../core/http/http-generic.service';
import { skipErrorToast } from '../../../../core/http/http-context-tokens';
import type { ApiResponse } from '../../../../core/models/api-response.model';
import { toRoadmapApiError } from '../roadmap-http/http-roadmap.adapter';
import type { RecoveryJob, RecoveryPool } from './recovery.models';

/** Same prefix as `HttpRoadmapAdapter`: the gateway routes `/api/roadmap/**` without rewriting. */
const ROADMAP_API_PREFIX = '/roadmap';

/** Regenerar: mismo tipo u otro. */
export type RecoveryRegenerateMode = 'SAME' | 'OTHER';

/**
 * Recuperación automática de vida contra `tpi-roadmap` (#469). Las lecturas y mutaciones
 * explican sus fallos en el drawer, así que no disparan el toast global.
 */
@Injectable({ providedIn: 'root' })
export class RecoveryService {
  private readonly http = inject(HttpGenericService);

  /** Jobs de la cohorte, del más nuevo al más viejo. */
  listJobs(courseCohortId: string): Observable<RecoveryJob[]> {
    return this.http
      .get<ApiResponse<RecoveryJob[]>>(
        `${ROADMAP_API_PREFIX}/courses/${encodeURIComponent(courseCohortId)}/recovery-jobs`,
        { context: skipErrorToast() },
      )
      .pipe(
        map(response => response.data),
        catchError((error: unknown) =>
          throwError(() => toRoadmapApiError('listRecoveryJobs', error)),
        ),
      );
  }

  /** Pool completo de una sección. */
  pool(sectionId: string): Observable<RecoveryPool> {
    return this.http
      .get<ApiResponse<RecoveryPool>>(
        `${ROADMAP_API_PREFIX}/sections/${encodeURIComponent(sectionId)}/recovery-pool`,
        { context: skipErrorToast() },
      )
      .pipe(
        map(response => response.data),
        catchError((error: unknown) => throwError(() => toRoadmapApiError('recoveryPool', error))),
      );
  }

  /** "Nuevo desafío": job manual con modalidad al azar. */
  manual(sectionId: string): Observable<RecoveryJob> {
    return this.mutation<RecoveryJob>(
      this.http.post<ApiResponse<RecoveryJob>>(
        `${ROADMAP_API_PREFIX}/sections/${encodeURIComponent(sectionId)}/recovery-jobs`,
        {},
        { context: skipErrorToast() },
      ),
      'manualRecovery',
    );
  }

  /** El front empezó a generar. */
  generationStarted(jobId: string): Observable<RecoveryJob> {
    return this.mutation<RecoveryJob>(
      this.http.post<ApiResponse<RecoveryJob>>(
        `${ROADMAP_API_PREFIX}/recovery-jobs/${encodeURIComponent(jobId)}/generation-started`,
        {},
        { context: skipErrorToast() },
      ),
      'recoveryGenerationStarted',
    );
  }

  /** Propuesta generada lista para revisar. */
  candidate(jobId: string, challengeId: string, title?: string): Observable<RecoveryJob> {
    return this.mutation<RecoveryJob>(
      this.http.post<ApiResponse<RecoveryJob>>(
        `${ROADMAP_API_PREFIX}/recovery-jobs/${encodeURIComponent(jobId)}/candidate`,
        { challengeId, ...(title ? { title } : {}) },
        { context: skipErrorToast() },
      ),
      'recoveryCandidate',
    );
  }

  /** Guarda la propuesta actual como borrador. */
  saveDraft(jobId: string, challengeId?: string, title?: string): Observable<RecoveryJob> {
    return this.mutation<RecoveryJob>(
      this.http.post<ApiResponse<RecoveryJob>>(
        `${ROADMAP_API_PREFIX}/recovery-jobs/${encodeURIComponent(jobId)}/save-draft`,
        { ...(challengeId ? { challengeId } : {}), ...(title ? { title } : {}) },
        { context: skipErrorToast() },
      ),
      'recoverySaveDraft',
    );
  }

  /** Regenera, guardando o descartando la propuesta actual. */
  regenerate(
    jobId: string,
    mode: RecoveryRegenerateMode,
    keepCurrent: boolean,
  ): Observable<RecoveryJob> {
    return this.mutation<RecoveryJob>(
      this.http.post<ApiResponse<RecoveryJob>>(
        `${ROADMAP_API_PREFIX}/recovery-jobs/${encodeURIComponent(jobId)}/regenerate`,
        { mode, keepCurrent },
        { context: skipErrorToast() },
      ),
      'recoveryRegenerate',
    );
  }

  /** Omite la recuperación por ahora. */
  defer(jobId: string): Observable<RecoveryJob> {
    return this.mutation<RecoveryJob>(
      this.http.post<ApiResponse<RecoveryJob>>(
        `${ROADMAP_API_PREFIX}/recovery-jobs/${encodeURIComponent(jobId)}/defer`,
        {},
        { context: skipErrorToast() },
      ),
      'recoveryDefer',
    );
  }

  /** Retoma una recuperación omitida, fallida o agotada. */
  resume(jobId: string): Observable<RecoveryJob> {
    return this.mutation<RecoveryJob>(
      this.http.post<ApiResponse<RecoveryJob>>(
        `${ROADMAP_API_PREFIX}/recovery-jobs/${encodeURIComponent(jobId)}/resume`,
        {},
        { context: skipErrorToast() },
      ),
      'recoveryResume',
    );
  }

  /** El front agotó sus reintentos de generación. */
  generationFailed(jobId: string, errorCode?: string): Observable<RecoveryJob> {
    return this.mutation<RecoveryJob>(
      this.http.post<ApiResponse<RecoveryJob>>(
        `${ROADMAP_API_PREFIX}/recovery-jobs/${encodeURIComponent(jobId)}/failure`,
        { ...(errorCode ? { errorCode } : {}) },
        { context: skipErrorToast() },
      ),
      'recoveryGenerationFailed',
    );
  }

  /** Publica el desafío y crea o amplía el pool. */
  publish(jobId: string, challengeId: string, title?: string): Observable<RecoveryJob> {
    return this.mutation<RecoveryJob>(
      this.http.post<ApiResponse<RecoveryJob>>(
        `${ROADMAP_API_PREFIX}/recovery-jobs/${encodeURIComponent(jobId)}/publish`,
        { challengeId, ...(title ? { title } : {}) },
        { context: skipErrorToast() },
      ),
      'recoveryPublish',
    );
  }

  /** Cancela la recuperación. */
  cancel(jobId: string): Observable<RecoveryJob> {
    return this.mutation<RecoveryJob>(
      this.http.post<ApiResponse<RecoveryJob>>(
        `${ROADMAP_API_PREFIX}/recovery-jobs/${encodeURIComponent(jobId)}/cancel`,
        {},
        { context: skipErrorToast() },
      ),
      'recoveryCancel',
    );
  }

  private mutation<T>(request: Observable<ApiResponse<T>>, operation: string): Observable<T> {
    return request.pipe(
      map(response => response.data),
      catchError((error: unknown) => throwError(() => toRoadmapApiError(operation, error))),
    );
  }
}
