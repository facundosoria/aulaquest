import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
} from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  recoveryJobIsPending,
  recoveryJobLabel,
  type RecoveryCandidate,
  type RecoveryJob,
  type RecoveryModality,
  type RecoveryReviewRequest,
  type RecoveryRotationItem,
} from '../../data-access/recovery/recovery.models';
import { RecoveryStore } from '../../data-access/recovery/recovery.store';

/**
 * Drawer de recuperación de vida de una sección (#469). Lista el desafío ancla, los que están
 * en rotación y los borradores/pendientes, y deja revisar, reanudar u omitir.
 */
@Component({
  selector: 'app-recovery-drawer',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericSpinner,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './recovery-drawer.component.html',
  styleUrl: './recovery-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RecoveryDrawerComponent {
  private readonly store = inject(RecoveryStore);
  private readonly i18n = inject(I18nPort);

  /** Whether the drawer is open; two-way bound by the host. */
  readonly open = model(false);
  /** Section whose pool is shown. */
  readonly sectionId = input.required<string>();
  /** Whether the course has the platform AI on. */
  readonly aiEnabled = input(true);

  /** A pending recovery or a chosen draft needs the review screen. */
  readonly review = output<RecoveryReviewRequest>();
  /** Without AI, "Nuevo desafío" opens the normal challenge-node creation. */
  readonly createChallengeNode = output<void>();

  /** Whether the section has a recovery node whose challenge can be chosen by hand. */
  readonly canPick = input(false);
  /** The teacher wants to choose the challenge of the section's recovery node. */
  readonly pickChallenge = output<void>();

  /** Last failure of a read or action, already translated; null while everything works. */
  readonly error = this.store.error;

  /** Pool read for the section, or undefined while it loads. */
  readonly pool = computed(() => this.store.poolFor(this.sectionId()));

  /** Jobs that still need work, newest first. */
  readonly activeJobs = computed<readonly RecoveryJob[]>(() => {
    const pool = this.pool();
    if (!pool) return [];
    return pool.jobs.filter(job => job.status !== 'DONE' && job.status !== 'CANCELLED');
  });

  /** Rotation rows that already belong to the pool. */
  readonly rotation = computed<readonly RecoveryRotationItem[]>(() => this.pool()?.rotation ?? []);

  /** Why the rotation is empty: the state of a recovery job that has no challenge yet, or the plain fact. */
  readonly emptyReason = computed(() => {
    this.i18n.lang();
    const job = this.activeJobs()[0];
    return job
      ? this.i18n.t('recovery.emptyJob', { status: this.i18n.t(recoveryJobLabel(job)) })
      : this.i18n.t('recovery.emptyReason');
  });

  constructor() {
    effect(() => {
      if (this.open() && this.sectionId()) {
        this.store.loadPool(this.sectionId());
      }
    });
  }

  /** Reads the section's pool again after a failure; clears the error as it starts. */
  retry(): void {
    this.store.loadPool(this.sectionId());
  }

  /** Asks the host to open its challenge picker; the drawer stays open behind it. */
  pick(): void {
    this.pickChallenge.emit();
  }

  /** Text of the modality badge. */
  modalityLabel(item: { type?: RecoveryModality; modality?: RecoveryModality }): string {
    const modality = item.modality ?? item.type;
    return modality === 'PRACTICAL'
      ? this.i18n.t('recovery.modality.practical')
      : this.i18n.t('recovery.modality.theoretical');
  }

  /** Candidate of a draft rotation row. */
  candidateOf(item: RecoveryRotationItem): RecoveryCandidate | undefined {
    return this.pool()?.candidates.find(candidate => candidate.id === item.candidateId);
  }

  /** Label of the job state. */
  statusLabel(job: RecoveryJob): string {
    return recoveryJobLabel(job);
  }

  /** Opens the review screen for the job. */
  reviewJob(job: RecoveryJob | undefined, challengeId?: string): void {
    if (!job) return;
    this.open.set(false);
    this.review.emit(challengeId ? { job, challengeId } : { job });
  }

  /**
   * A draft row opens that draft, not a new proposal of its job. When its job already finished
   * (published or cancelled), a new job of the section takes it: the backend links the draft's
   * candidate to the job that publishes it.
   */
  reviewCandidate(candidate: RecoveryCandidate): void {
    const job = this.pool()?.jobs.find(candidateJob => candidateJob.id === candidate.jobId);
    if (job && recoveryJobIsPending(job)) {
      this.reviewJob(job, candidate.challengeId);
      return;
    }
    this.store.newChallenge(this.sectionId(), next => this.reviewJob(next, candidate.challengeId));
  }

  /** "Nuevo desafío": con IA genera; sin IA abre la creación de nodo de desafío. */
  newChallenge(): void {
    if (this.aiEnabled()) {
      this.store.newChallenge(this.sectionId(), job => this.reviewJob(job));
      return;
    }
    this.open.set(false);
    this.createChallengeNode.emit();
  }

  /** Retoma un job omitido, fallido o agotado. */
  resume(job: RecoveryJob): void {
    this.store.resume(job.id);
  }

  /** Omite el job por ahora. */
  defer(job: RecoveryJob): void {
    this.store.defer(job.id);
  }

  /** Cierra el drawer. */
  close(): void {
    this.open.set(false);
  }

  /** A row still working shows its spinner. */
  busy(job: RecoveryJob): boolean {
    return job.status === 'QUEUED' || job.status === 'GENERATING' || job.status === 'PUBLISHING';
  }

  /** A row that can be opened in the review screen, including an abandoned generation. */
  reviewable(job: RecoveryJob): boolean {
    return (
      job.status === 'READY_FOR_REVIEW' ||
      job.status === 'DRAFT_SAVED' ||
      job.status === 'QUEUED' ||
      job.status === 'GENERATING'
    );
  }

  /** A row that can be resumed. */
  resumable(job: RecoveryJob): boolean {
    return job.status === 'DEFERRED' || job.status === 'FAILED' || job.status === 'EXHAUSTED';
  }

  /** Badge tone of a rotation row. */
  toneOf(item: RecoveryRotationItem): 'success' | 'primary' | 'neutral' {
    if (item.status === 'ACTIVE') return 'success';
    return item.status === 'ROTATION' ? 'primary' : 'neutral';
  }
}
