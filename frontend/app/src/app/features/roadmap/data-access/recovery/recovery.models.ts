/**
 * Contrato de la recuperación automática de vida (`/api/roadmap/.../recovery-*`).
 * El interceptor de casos convierte el snake_case del backend a estas propiedades.
 */

/** Estado del job de recuperación. */
export type RecoveryJobStatus =
  | 'QUEUED'
  | 'GENERATING'
  | 'READY_FOR_REVIEW'
  | 'DRAFT_SAVED'
  | 'DEFERRED'
  | 'PUBLISHING'
  | 'DONE'
  | 'FAILED'
  | 'EXHAUSTED'
  | 'CANCELLED';

/** Modalidad del desafío de recuperación. */
export type RecoveryModality = 'THEORETICAL' | 'PRACTICAL';

/** Origen del job. */
export type RecoveryJobTrigger = 'AUTO' | 'MANUAL';

/** Estado de un candidato del pool. */
export type RecoveryCandidateStatus = 'DRAFT' | 'PUBLISHED' | 'DISCARDED' | 'ARCHIVED';

/** Origen de un candidato. */
export type RecoveryCandidateSource = 'NODE' | 'GENERATED' | 'MANUAL';

/** Job de recuperación de una sección. */
export interface RecoveryJob {
  readonly id: string;
  readonly courseCohortId: string;
  readonly roadmapId: string;
  readonly sectionId: string;
  readonly sourceNodeId?: string | null;
  readonly sourceChallengeId?: string | null;
  readonly trigger: RecoveryJobTrigger;
  readonly modality: RecoveryModality;
  readonly status: RecoveryJobStatus;
  readonly currentChallengeId?: string | null;
  readonly reviewedBy?: string | null;
  readonly attempts: number;
  readonly nextAttemptAt?: string | null;
  readonly errorCode?: string | null;
  readonly createdAt: string;
  readonly updatedAt: string;
}

/**
 * A review the drawer asks the course to open: the job that saves and publishes it and, for a
 * draft chosen in the drawer, the challenge to review instead of a new proposal.
 */
export interface RecoveryReviewRequest {
  readonly job: RecoveryJob;
  readonly challengeId?: string;
}

/** Desafío generado o manual del pool. */
export interface RecoveryCandidate {
  readonly id: string;
  readonly challengeId: string;
  readonly title?: string | null;
  readonly type: RecoveryModality;
  readonly source: RecoveryCandidateSource;
  readonly status: RecoveryCandidateStatus;
  readonly jobId?: string | null;
  readonly createdAt: string;
}

/** Una fila del drawer: ancla, desafío de la sección o candidato. */
export interface RecoveryRotationItem {
  readonly challengeId: string;
  readonly title?: string | null;
  readonly type: RecoveryModality;
  readonly nodeId?: string | null;
  readonly candidateId?: string | null;
  readonly source: RecoveryCandidateSource;
  readonly status: 'ACTIVE' | 'ROTATION' | 'DRAFT';
}

/** Drawer de recuperación de una sección. */
export interface RecoveryPool {
  readonly sectionId: string;
  readonly sectionName: string;
  readonly recoveryNodeId?: string | null;
  readonly activeChallengeId?: string | null;
  readonly jobs: readonly RecoveryJob[];
  readonly candidates: readonly RecoveryCandidate[];
  readonly rotation: readonly RecoveryRotationItem[];
}

/** Lo que el job está haciendo, para la fila y el drawer. */
export function recoveryJobIsPending(job: RecoveryJob): boolean {
  return job.status !== 'DONE' && job.status !== 'CANCELLED';
}

/** Estado legible de la fila de recuperación. */
export function recoveryJobLabel(job: RecoveryJob | undefined): string {
  if (!job) return '';
  switch (job.status) {
    case 'QUEUED':
      return 'recovery.status.queued';
    case 'GENERATING':
      return 'recovery.status.generating';
    case 'READY_FOR_REVIEW':
      return 'recovery.status.review';
    case 'DRAFT_SAVED':
      return 'recovery.status.draftSaved';
    case 'DEFERRED':
      return 'recovery.status.deferred';
    case 'PUBLISHING':
      return 'recovery.status.publishing';
    case 'FAILED':
    case 'EXHAUSTED':
      return 'recovery.status.failed';
    default:
      return '';
  }
}
