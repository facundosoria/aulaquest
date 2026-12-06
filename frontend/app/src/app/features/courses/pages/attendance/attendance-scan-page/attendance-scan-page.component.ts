import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';

import { GenericButton, GenericCallout, GenericCard, GenericSkeleton } from '@2026-p4-fe/ui';

import { AuthService } from '../../../../../core/auth/auth.service';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ErrorStateComponent } from '../../../../../core/ui/error-state/error-state.component';
import { organizationLoginTree } from '../../../../../core/organization/organization-route.util';
import { organizationSlugFromUrl } from '../../../../../core/organization/organization-slug.util';
import { attendanceErrorMessage } from '../../../data-access/attendance/attendance-errors';
import { errorCode } from '../../../data-access/http-error.utils';
import { attendanceScanPath, attendanceScanSlug } from '../attendance-scan-path';
import { AttendanceClaim } from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';

/** Where the student is in the scan flow. */
export type ScanState =
  'claiming' | 'login' | 'loading' | 'confirm' | 'confirming' | 'registered' | 'expired' | 'error';

/** Legacy, organization-less path of this page; QRs printed before the slug existed still open it. */
export const ATTENDANCE_SCAN_PATH = '/attendance/scan';

/** The QR carries the class and the token in the URL fragment: `#c=<classId>&t=<token>`. */
function readFragment(hash: string): { classId: string; token: string } | null {
  const params = new URLSearchParams(hash.startsWith('#') ? hash.slice(1) : hash);
  const classId = params.get('c');
  const token = params.get('t');
  if (params.getAll('c').length !== 1 || params.getAll('t').length !== 1) return null;
  // Tokens are opaque: reject blank/ambiguous values without assuming a backend encoding.
  if (!classId?.trim() || !token?.trim()) return null;
  if (classId !== classId.trim() || token !== token.trim()) return null;
  return { classId, token };
}

/**
 * Mobile page a student lands on after scanning the projected QR. Opening it never registers
 * attendance: the scan only asks the server for a ticket, and attendance is registered by the
 * button "Confirmar asistencia". The student never sees suspicion alerts.
 */
@Component({
  selector: 'app-attendance-scan-page',
  standalone: true,
  imports: [
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericSkeleton,
    ErrorStateComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <main class="scan">
      <generic-card padding="md">
        <h1>{{ 'courses.attendance.scan.title' | t }}</h1>

        <div aria-live="polite" [attr.aria-busy]="isBusy()">
          @switch (state()) {
            @case ('claiming') {
              <p class="tpi-sr-only">{{ 'courses.attendance.scan.claiming' | t }}</p>
              <generic-skeleton variant="text" [lines]="2" aria-hidden="true" />
            }
            @case ('loading') {
              <p class="tpi-sr-only">{{ 'courses.attendance.loading' | t }}</p>
              <generic-skeleton variant="text" [lines]="2" aria-hidden="true" />
            }
            @case ('login') {
              <p>{{ 'courses.attendance.scan.loginBody' | t }}</p>
              <generic-button variant="primary" [block]="true" (click)="goToLogin()">
                {{ 'courses.attendance.scan.login' | t }}
              </generic-button>
            }
            @case ('confirm') {
              <p class="class-line">{{ classLine() }}</p>
              <p>{{ 'courses.attendance.scan.account' | t: { name: accountName() } }}</p>
              <generic-button
                variant="primary"
                size="lg"
                [block]="true"
                [disabled]="isLoggingOut()"
                (click)="confirm()"
              >
                {{ 'courses.attendance.scan.confirm' | t }}
              </generic-button>
              <generic-button
                variant="link"
                [block]="true"
                [disabled]="isLoggingOut()"
                (click)="switchAccount()"
              >
                {{
                  (isLoggingOut()
                    ? 'courses.attendance.scan.loggingOut'
                    : 'courses.attendance.scan.notYou'
                  ) | t: { name: accountName() }
                }}
              </generic-button>
            }
            @case ('confirming') {
              <generic-button variant="primary" size="lg" [block]="true" [disabled]="true">
                {{ 'courses.attendance.scan.confirming' | t }}
              </generic-button>
            }
            @case ('registered') {
              <generic-callout tone="success" [title]="'courses.attendance.scan.registered' | t">
                <p>{{ classLine() }}</p>
              </generic-callout>
            }
            @case ('expired') {
              <generic-callout tone="warning" [title]="'courses.attendance.scan.expired' | t">
                <p>{{ errorMessage() }}</p>
              </generic-callout>
            }
            @case ('error') {
              <app-error-state
                [title]="'courses.attendance.scan.errorTitle' | t"
                [description]="errorMessage()"
                [retryLabel]="canRetry() ? ('common.actions.retry' | t) : null"
                (retry)="retry()"
              />
            }
          }
          @if (state() === 'error' || state() === 'expired') {
            <p>{{ 'courses.attendance.scan.manualFallback' | t }}</p>
          }
        </div>
      </generic-card>
    </main>
  `,
  styles: `
    :host {
      display: block;
      min-height: 100dvh;
      background: var(--bg-app);
    }

    .scan {
      display: flex;
      flex-direction: column;
      justify-content: center;
      max-width: 28rem;
      min-height: 100dvh;
      margin-inline: auto;
      padding: 1rem;
    }

    h1 {
      margin: 0 0 1rem;
      font-size: var(--fs-h3);
      color: var(--tpi-text);
    }

    p {
      color: var(--text-primary);
    }

    .class-line {
      font-weight: 600;
    }
  `,
})
export class AttendanceScanPageComponent {
  private readonly destroyRef = inject(DestroyRef);
  private readonly service = inject(AttendanceService);
  private readonly auth = inject(AuthService);
  private readonly tokenStore = inject(TokenStoreService);
  private readonly router = inject(Router);
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);

  protected readonly state = signal<ScanState>('claiming');
  protected readonly claim = signal<AttendanceClaim | undefined>(undefined);
  protected readonly errorMessage = signal('');
  protected readonly isLoggingOut = signal(false);
  protected readonly isBusy = computed(
    () => ['claiming', 'loading', 'confirming'].includes(this.state()) || this.isLoggingOut(),
  );
  private readonly retryAllowed = signal(false);

  /** QR data kept in memory until the claim succeeds, so a failed claim can be retried. */
  private pendingScan: { classId: string; token: string } | null = null;

  protected readonly accountName = computed(() => {
    const user = this.auth.currentUser();
    return user ? `${user.firstName} ${user.lastName}`.trim() || user.email : '';
  });

  protected readonly classLine = computed(() => {
    const current = this.claim();
    if (!current) return '';
    return current.label ? `${current.classDate} · ${current.label}` : current.classDate;
  });

  constructor() {
    this.start();
  }

  protected canRetry(): boolean {
    return this.state() === 'error' && this.retryAllowed();
  }

  /** Sends the student to the login of the organization named by the route or session. */
  protected goToLogin(): void {
    const slug = this.organizationSlug();
    if (!slug) {
      this.showMissingOrganizationError();
      return;
    }
    void this.router.navigateByUrl(
      organizationLoginTree(this.router, attendanceScanPath(slug), slug),
    );
  }

  protected switchAccount(): void {
    if (this.state() !== 'confirm' || this.isLoggingOut()) return;
    this.isLoggingOut.set(true);
    this.auth
      .logout()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.isLoggingOut.set(false);
          this.state.set('login');
        },
        error: () => {
          this.isLoggingOut.set(false);
          this.fail(undefined);
        },
      });
  }

  protected retry(): void {
    if (!this.canRetry()) return;
    this.state.set('loading');
    if (this.pendingScan) {
      this.claimTicket(this.pendingScan);
      return;
    }
    this.afterTicket();
  }

  protected confirm(): void {
    if (this.state() !== 'confirm' || this.isLoggingOut()) return;
    this.state.set('confirming');
    this.service
      .confirm()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: claim => {
          this.claim.set(claim);
          this.state.set(claim.registered ? 'registered' : 'confirm');
        },
        error: (error: unknown) => this.fail(error),
      });
  }

  /** Reads the QR data from the fragment, wipes it from the address bar and claims the ticket. */
  private start(): void {
    const hash = this.document.location.hash;
    if (!hash) {
      this.afterTicket();
      return;
    }
    // Clear even malformed fragments before displaying an error or making a request.
    const { pathname, search } = this.document.location;
    this.document.defaultView?.history.replaceState(null, '', `${pathname}${search}`);
    const scanned = readFragment(hash);
    if (!scanned) {
      this.retryAllowed.set(false);
      this.errorMessage.set(this.i18n.t('courses.attendance.scan.invalidCode'));
      this.state.set('error');
      return;
    }

    if (!this.organizationSlug()) {
      this.showMissingOrganizationError();
      return;
    }

    this.pendingScan = scanned;
    this.claimTicket(scanned);
  }

  private claimTicket(scanned: { classId: string; token: string }): void {
    this.service
      .claim(scanned.classId, scanned.token)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.pendingScan = null;
          this.afterTicket();
        },
        error: (error: unknown) => this.fail(error),
      });
  }

  /** The ticket cookie is in place: log in if needed, then show what is about to be confirmed. */
  private afterTicket(): void {
    if (!this.organizationSlug()) {
      this.showMissingOrganizationError();
      return;
    }
    if (!this.tokenStore.isAuthenticated()) {
      this.state.set('login');
      return;
    }
    this.state.set('loading');
    this.service
      .currentClaim()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: claim => {
          this.claim.set(claim);
          this.state.set(claim.registered ? 'registered' : 'confirm');
        },
        error: (error: unknown) => this.fail(error),
      });
  }

  private organizationSlug(): string | null {
    return attendanceScanSlug(
      organizationSlugFromUrl(this.router.url),
      this.tokenStore.organizationSlug(),
    );
  }

  private showMissingOrganizationError(): void {
    this.retryAllowed.set(false);
    this.errorMessage.set(this.i18n.t('courses.attendance.scan.missingOrganization'));
    this.state.set('error');
  }

  private fail(error: unknown): void {
    const code = errorCode(error);
    if (code === 'TOKEN_EXPIRED' || code === 'TICKET_INVALID' || code === 'TICKET_ALREADY_USED') {
      this.pendingScan = null;
      this.retryAllowed.set(false);
      this.errorMessage.set(attendanceErrorMessage(error, this.i18n));
      this.state.set('expired');
      return;
    }
    this.retryAllowed.set(true);
    this.errorMessage.set(attendanceErrorMessage(error, this.i18n));
    this.state.set('error');
  }
}
