import { computed, effect, inject, Injectable, signal, untracked } from '@angular/core';
import type { Observable } from 'rxjs';

import { I18nPort } from '../../../../core/i18n';
import { PermissionsService } from '../../../../core/services/permissions.service';
import { ToastService } from '../../../../core/services/toast.service';
import { roadmapErrorMessage } from '../roadmap/roadmap-error-message';
import { RoadmapStore } from '../roadmap/roadmap.store';
import { RecoveryEventsService, type RecoveryStreamEvent } from './recovery-events.service';
import {
  recoveryJobIsPending,
  type RecoveryJob,
  type RecoveryModality,
  type RecoveryPool,
} from './recovery.models';
import { RecoveryService, type RecoveryRegenerateMode } from './recovery.service';

/**
 * Estado compartido de la recuperación automática: jobs de la cohorte y pool de cada sección.
 * Las mutaciones actualizan el job en el lugar y releen el pool; publicar además relee el
 * roadmap para que el nodo de recuperación aparezca sin recargar la página.
 */
@Injectable()
export class RecoveryStore {
  private readonly service = inject(RecoveryService);
  private readonly roadmap = inject(RoadmapStore);
  private readonly i18n = inject(I18nPort);
  private readonly events = inject(RecoveryEventsService);
  private readonly toast = inject(ToastService);
  private readonly permissions = inject(PermissionsService);

  /** Jobs de la cohorte abierta. */
  readonly jobs = signal<readonly RecoveryJob[]>([]);
  /** Pool por sección, a demanda del drawer. */
  readonly pools = signal<ReadonlyMap<string, RecoveryPool>>(new Map());
  /** Una lectura de jobs está en curso. */
  readonly loading = signal(false);
  /**
   * The first read of the open cohort's jobs finished, with or without them. A review waits for
   * it before deciding whether to generate: `generation-started` clears the job's proposal.
   */
  readonly jobsSettled = signal(false);
  /** Last failure of a recovery read or action, already translated; the drawer shows it. */
  readonly error = signal<string | null>(null);

  /** Jobs activos por sección, para la fila y el badge. */
  readonly pendingJobs = computed(() => this.jobs().filter(job => recoveryJobIsPending(job)));

  private courseCohortId = '';
  /** The teacher's view asked for the live stream; it stays on across cohort changes. */
  private readonly eventsWanted = signal(false);

  constructor() {
    effect(() => {
      const courseId = this.roadmap.courseCohortId();
      if (!courseId || courseId === this.courseCohortId) return;
      // The jobs are the teacher's: the endpoint answers 403 to a student, so it is not even asked.
      // Reading the capability here re-runs this once the snapshot of a late session arrives.
      if (!this.permissions.can('editRoadmap')) return;
      this.courseCohortId = courseId;
      this.jobsSettled.set(false);
      this.reload();
    });
    // `subscribe()` reads the stream the session may open, so this effect also re-subscribes when
    // the capability snapshot arrives after the editor mounted (a staff account with permission
    // packs and no legacy role starts on the student stream and moves to the staff one).
    effect(onCleanup => {
      const courseId = this.roadmap.courseCohortId();
      if (!courseId || !this.eventsWanted()) return;
      const unsubscribe = this.events.subscribe(courseId, (type, payload) =>
        untracked(() => this.onEvent(type, payload)),
      );
      onCleanup(unsubscribe);
    });
  }

  /**
   * Abre el SSE de la cohorte. Lo llama la vista del docente: un alumno no tiene permiso y el
   * navegador reintentaría el stream en vano.
   */
  connectEvents(): void {
    this.eventsWanted.set(true);
  }

  /** Aplica un evento SSE: refresca solo lo que cambió. */
  private onEvent(type: RecoveryStreamEvent, _payload: unknown): void {
    if (type === 'resync') {
      this.roadmap.reload();
      this.roadmap.refreshProgress();
      this.reload();
      return;
    }
    switch (type) {
      case 'progress_changed':
        this.roadmap.refreshProgress();
        return;
      case 'roadmaps_changed':
        this.roadmap.reload();
        return;
      case 'badges_changed':
      case 'ranking_changed':
        return;
      case 'recovery_node_created':
      case 'recovery_candidate_added':
      case 'roadmap_section_changed':
        this.roadmap.reload();
        this.roadmap.refreshProgress();
        this.reload();
        return;
      case 'recovery_retry_exhausted':
        this.reload();
        this.toast.error(this.i18n.t('recovery.retryExhausted'));
        return;
      case 'recovery_review_required':
        this.reload();
        this.toast.show('info', this.i18n.t('recovery.reviewPending'));
        return;
      default:
        this.reload();
    }
  }

  /** Job que pinta la fila de una sección, si hay uno activo. */
  pendingJobFor(sectionId: string): RecoveryJob | undefined {
    return this.pendingJobs().find(job => job.sectionId === sectionId);
  }

  /** Pool leído de una sección, o undefined mientras no se abrió. */
  poolFor(sectionId: string): RecoveryPool | undefined {
    return this.pools().get(sectionId);
  }

  /** Relee los jobs de la cohorte. */
  reload(): void {
    if (!this.courseCohortId) return;
    this.loading.set(true);
    this.service.listJobs(this.courseCohortId).subscribe({
      next: jobs => {
        this.jobs.set(jobs);
        this.loading.set(false);
        this.jobsSettled.set(true);
      },
      error: (error: unknown) => {
        this.loading.set(false);
        this.jobsSettled.set(true);
        this.error.set(this.messageOf(error));
      },
    });
  }

  /** Relee el pool de una sección. */
  loadPool(sectionId: string): void {
    this.error.set(null);
    this.service.pool(sectionId).subscribe({
      next: pool => this.pools.update(pools => new Map(pools).set(sectionId, pool)),
      error: (error: unknown) => this.error.set(this.messageOf(error)),
    });
  }

  /** "Nuevo desafío" del drawer; avisa el job creado para abrir su revisión. */
  newChallenge(sectionId: string, onDone?: (job: RecoveryJob) => void): void {
    this.run(this.service.manual(sectionId), onDone);
  }

  /**
   * Marca el inicio de la generación solo si el job todavía no tiene una propuesta esperando
   * revisión: abrir una propuesta ya generada no debe borrar su desafío actual.
   * @param jobId job
   */
  beginGeneration(jobId: string): void {
    const job = this.jobs().find(candidate => candidate.id === jobId);
    // An unknown job is never started: the backend would clear a proposal it may still hold.
    if (
      !job ||
      (job.status !== 'QUEUED' &&
        job.status !== 'FAILED' &&
        job.status !== 'EXHAUSTED' &&
        job.status !== 'DEFERRED')
    ) {
      return;
    }
    this.run(this.service.generationStarted(jobId));
  }

  /** El docente empieza a generar la propuesta. */
  generationStarted(jobId: string): void {
    this.run(this.service.generationStarted(jobId));
  }

  /** La propuesta quedó lista para revisar. */
  candidate(jobId: string, challengeId: string, title?: string): void {
    this.run(this.service.candidate(jobId, challengeId, title));
  }

  /** Guarda el borrador y deja el job listo para otra propuesta. */
  saveDraft(jobId: string, challengeId?: string, title?: string): void {
    this.run(this.service.saveDraft(jobId, challengeId, title));
  }

  /** Regenera la propuesta, conservando o descartando la actual. */
  regenerate(jobId: string, mode: RecoveryRegenerateMode, keepCurrent: boolean): void {
    this.run(this.service.regenerate(jobId, mode, keepCurrent));
  }

  /** Omite la recuperación por ahora. */
  defer(jobId: string): void {
    this.run(this.service.defer(jobId));
  }

  /** Reanuda una recuperación omitida, fallida o agotada. */
  resume(jobId: string): void {
    this.run(this.service.resume(jobId));
  }

  /** Reporta que el front agotó sus reintentos. */
  generationFailed(jobId: string, errorCode?: string): void {
    this.run(this.service.generationFailed(jobId, errorCode));
  }

  /** Publica y crea o amplía el pool. */
  publish(jobId: string, challengeId: string, title?: string): void {
    this.run(this.service.publish(jobId, challengeId, title), () => {
      this.roadmap.reload();
      this.reload();
    });
  }

  /** Cancela la recuperación. */
  cancel(jobId: string): void {
    this.run(this.service.cancel(jobId));
  }

  /** Modalidad del job, para el botón "Cambiar". */
  modalityOf(job: RecoveryJob | undefined): RecoveryModality | undefined {
    return job?.modality;
  }

  private run(request: Observable<RecoveryJob>, onDone?: (job: RecoveryJob) => void): void {
    this.error.set(null);
    request.subscribe({
      next: job => {
        this.replace(job);
        this.loadPool(job.sectionId);
        onDone?.(job);
      },
      error: (error: unknown) => this.error.set(this.messageOf(error)),
    });
  }

  private replace(job: RecoveryJob): void {
    this.jobs.update(jobs => {
      const index = jobs.findIndex(candidate => candidate.id === job.id);
      if (index < 0) return [job, ...jobs];
      const next = [...jobs];
      next[index] = job;
      return next;
    });
  }

  /**
   * Error text for the drawer, translated from its code. Never the backend `detail` nor the
   * adapter's technical message: backend texts are not shown to the user (AGENTS #12).
   */
  private messageOf(error: unknown): string {
    return roadmapErrorMessage(error, this.i18n.t('recovery.genericError'), this.i18n);
  }
}
