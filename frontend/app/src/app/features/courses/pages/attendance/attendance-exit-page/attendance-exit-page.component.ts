import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { Subscription } from 'rxjs';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericConfirmModal,
  GenericEmptyState,
  GenericSkeleton,
  GenericTabItem,
  GenericTabs,
} from '@2026-p4-fe/ui';

import { organizationSlugFromUrl } from '../../../../../core/organization/organization-slug.util';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { ToastService } from '../../../../../core/services/toast.service';
import { pollEvery } from '../../../../../core/utils/poll-every';
import { attendanceErrorMessage } from '../../../data-access/attendance/attendance-errors';
import {
  ATTENDANCE_EXIT_POLL_SECONDS,
  AttendanceExitProgress,
} from '../../../data-access/attendance/attendance-exit.models';
import { AttendanceExitService } from '../../../data-access/attendance/attendance-exit.service';
import { AttendanceClassStatus } from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { attendanceScanSlug } from '../attendance-scan-path';
import { AttendanceExitProgressComponent } from './attendance-exit-progress.component';
import { AttendanceExitProjectorComponent } from './attendance-exit-projector.component';
import { AttendanceExitScannersComponent } from './attendance-exit-scanners.component';

/**
 * An exit QR class while it runs. The professor panel shows the exit and the phones that scan
 * the passes; the projector view shows only the code students scan to open their own pass.
 */
@Component({
  selector: 'app-attendance-exit-page',
  standalone: true,
  imports: [
    RouterLink,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericConfirmModal,
    GenericEmptyState,
    GenericSkeleton,
    GenericTabs,
    AttendanceExitProgressComponent,
    AttendanceExitProjectorComponent,
    AttendanceExitScannersComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (detail.isLoading() && !detail.value()) {
      <generic-skeleton variant="card" />
    } @else if (detail.error() || !detail.value()) {
      <generic-empty-state
        role="status"
        [title]="'courses.attendance.exit.loadErrorTitle' | t"
        [description]="'courses.attendance.exit.loadErrorBody' | t"
      >
        <a action genericButton variant="primary" size="sm" [routerLink]="startLink()">
          {{ 'courses.attendance.manual.backToStart' | t }}
        </a>
      </generic-empty-state>
    } @else {
      <div class="exit">
        <header class="header">
          <h2>{{ classTitle() }}</h2>
          @if (canWrite()) {
            <div class="header-actions">
              <a
                genericButton
                variant="secondary"
                size="sm"
                [routerLink]="manualLink()"
                [queryParams]="{ classId: classId() }"
              >
                {{ 'courses.attendance.exit.manualMark' | t }}
              </a>
              <generic-button
                [variant]="isOpen() ? 'danger' : 'secondary'"
                size="sm"
                [disabled]="isChangingStatus()"
                (click)="requestToggleClass()"
              >
                {{
                  (isOpen() ? 'courses.attendance.exit.close' : 'courses.attendance.exit.reopen')
                    | t
                }}
              </generic-button>
            </div>
          }
        </header>

        <generic-tabs [tabs]="tabs()" [(activeId)]="activeTab" />

        @if (activeTab() === 'panel') {
          <section
            class="panel"
            role="tabpanel"
            [attr.aria-label]="'courses.attendance.exit.tabPanel' | t"
          >
            @if (progressFailed()) {
              <generic-callout tone="warning">
                <p>{{ 'courses.attendance.exit.progress.loadError' | t }}</p>
              </generic-callout>
            }
            <app-attendance-exit-progress [progress]="progress()" />
            @if (canWrite()) {
              <p class="manual-hint">{{ 'courses.attendance.exit.manualHint' | t }}</p>
            }
            @if (canWrite()) {
              <app-attendance-exit-scanners
                [classId]="classId()!"
                [open]="isOpen()"
                [organizationSlug]="organizationSlug()"
              />
            }
          </section>
        } @else {
          @if (isOpen()) {
            <section role="tabpanel" [attr.aria-label]="'courses.attendance.exit.tabProjector' | t">
              <app-attendance-exit-projector
                [classId]="classId()!"
                [organizationSlug]="organizationSlug()"
                [issued]="progress()?.issued ?? 0"
                [redeemed]="progress()?.redeemed ?? 0"
              />
            </section>
          } @else {
            <generic-empty-state
              [title]="'courses.attendance.exit.projector.closedTitle' | t"
              [description]="'courses.attendance.exit.projector.closedBody' | t"
            />
          }
        }
      </div>
    }

    <generic-confirm-modal
      [(open)]="closeConfirmOpen"
      [title]="'courses.attendance.exit.closeConfirm.title' | t"
      [message]="'courses.attendance.exit.closeConfirm.body' | t"
      [confirmLabel]="'courses.attendance.exit.closeConfirm.confirm' | t"
      [cancelLabel]="'common.actions.cancel' | t"
      [destructive]="true"
      (confirmed)="toggleClass()"
    />
  `,
  styles: `
    .exit {
      display: flex;
      flex-direction: column;
      gap: 1rem;
    }

    .header {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
    }

    h2 {
      margin: 0;
      font-size: var(--fs-h3);
      color: var(--text-primary);
      overflow-wrap: anywhere;
    }

    .header-actions {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem;
    }

    .manual-hint {
      margin: 0;
      color: var(--text-secondary);
    }

    .panel {
      display: flex;
      flex-direction: column;
      gap: 1.5rem;
    }
  `,
})
export class AttendanceExitPageComponent {
  private readonly attendance = inject(AttendanceService);
  private readonly exitService = inject(AttendanceExitService);
  private readonly facade = inject(CohortContextFacade);
  private readonly router = inject(Router);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);

  readonly classId = input<string | undefined>(undefined);
  readonly cohortId = input<string>();

  protected readonly detail = this.attendance.classDetail(() => this.classId());
  protected readonly canWrite = this.facade.canWriteAttendance;
  protected readonly activeTab = signal('panel');
  protected readonly isChangingStatus = signal(false);
  protected readonly closeConfirmOpen = signal(false);
  protected readonly progress = signal<AttendanceExitProgress | undefined>(undefined);
  /** The last read of the progress failed; the next tick tries again. */
  protected readonly progressFailed = signal(false);
  private progressRequest: Subscription | null = null;

  /** Status of the class: the loaded one, then whatever the professor changed it to. */
  private readonly classStatus = linkedSignal<AttendanceClassStatus>(
    () => this.detail.value()?.status ?? 'OPEN',
  );

  protected readonly isOpen = computed(() => this.classStatus() === 'OPEN');

  protected readonly organizationSlug = computed(() =>
    attendanceScanSlug(
      organizationSlugFromUrl(this.router.url),
      this.tokenStore.organizationSlug(),
    ),
  );

  protected readonly tabs = computed<GenericTabItem[]>(() => [
    { id: 'panel', label: this.i18n.t('courses.attendance.exit.tabPanel') },
    { id: 'projector', label: this.i18n.t('courses.attendance.exit.tabProjector') },
  ]);

  protected readonly classTitle = computed(() => {
    const current = this.detail.value();
    if (!current) return '';
    return current.label ? `${current.classDate} · ${current.label}` : current.classDate;
  });

  /** Manual list of this same class: for a student without a phone, before or after closing it. */
  protected readonly manualLink = computed(() => [...this.startLink(), 'manual']);

  protected readonly startLink = computed(() => [
    '/courses',
    this.cohortId() ?? this.facade.cohort()?.id ?? '',
    'attendance',
  ]);

  constructor() {
    // Only an open class moves: a closed one is read once, when it closes or the page opens.
    pollEvery(() => this.loadProgress(), {
      intervalMs: ATTENDANCE_EXIT_POLL_SECONDS * 1000,
      isBusy: () => this.progressRequest !== null || !this.isOpen(),
    });
    effect(() => {
      // Another class, or the same one closed or reopened: read it again right away.
      this.isOpen();
      if (this.classId()) this.loadProgress();
    });
  }

  /** Closing stops the passes and the phones, so it waits for a confirmation. */
  protected requestToggleClass(): void {
    if (this.isOpen()) this.closeConfirmOpen.set(true);
    else this.toggleClass();
  }

  protected toggleClass(): void {
    const classId = this.classId();
    if (!classId || this.isChangingStatus()) return;
    this.isChangingStatus.set(true);
    const closing = this.isOpen();
    const request = closing
      ? this.attendance.closeClass(classId)
      : this.attendance.reopenClass(classId);
    request.subscribe({
      next: updated => {
        this.isChangingStatus.set(false);
        this.classStatus.set(updated.status);
        this.toast.success(
          this.i18n.t(
            closing
              ? 'courses.attendance.exit.closedToast'
              : 'courses.attendance.exit.reopenedToast',
          ),
        );
      },
      error: (error: unknown) => {
        this.isChangingStatus.set(false);
        this.toast.error(attendanceErrorMessage(error, this.i18n));
      },
    });
  }

  /** Reads the progress; a newer read cancels the older one, so a late answer never wins. */
  private loadProgress(): void {
    const classId = this.classId();
    this.progressRequest?.unsubscribe();
    this.progressRequest = null;
    if (!classId) return;
    const request = this.exitService.progress(classId).subscribe({
      next: progress => {
        this.progressRequest = null;
        if (classId !== this.classId()) return;
        this.progressFailed.set(false);
        this.progress.set(progress);
      },
      error: () => {
        this.progressRequest = null;
        if (classId === this.classId()) this.progressFailed.set(true);
      },
    });
    // An answer that already arrived leaves nothing running.
    this.progressRequest = request.closed ? null : request;
  }
}
