import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { Router } from '@angular/router';

import { Subscription, switchMap } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericQrCode,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';
import { pollEvery } from '../../../../../core/utils/poll-every';
import { attendanceErrorMessage } from '../../../data-access/attendance/attendance-errors';
import {
  ATTENDANCE_EXIT_POLL_SECONDS,
  AttendanceExitScanner,
  AttendanceExitScannerPairing,
  attendanceExitScannerPath,
  exitScannerPairingUrl,
} from '../../../data-access/attendance/attendance-exit.models';
import { AttendanceExitService } from '../../../data-access/attendance/attendance-exit.service';

/** Refresh rate of the countdown of the code. */
const COUNTDOWN_TICK_MS = 1000;

/**
 * Phones that scan the exit passes. The professor enables one phone at a time with a single-use
 * code shown only here, on their own screen, never on the projector; they can enable as many as
 * they need (their assistants) and remove any of them. A professor or assistant logged in on
 * their phone can also use that phone directly.
 */
@Component({
  selector: 'app-attendance-exit-scanners',
  standalone: true,
  imports: [GenericBadge, GenericButton, GenericCallout, GenericCard, GenericQrCode, TPipe],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="scanners" aria-labelledby="exit-scanners-title">
      <h3 id="exit-scanners-title">{{ 'courses.attendance.exit.scanners.title' | t }}</h3>
      <!-- The code goes beside the list, in the free half of the screen, so it never needs a scroll. -->
      <div class="layout">
        <div class="controls">
          <p class="hint">{{ 'courses.attendance.exit.scanners.hint' | t }}</p>
          @if (loadFailed()) {
            <generic-callout tone="warning">
              <p>{{ 'courses.attendance.exit.scanners.loadError' | t }}</p>
            </generic-callout>
          }
          @if (!open()) {
            <generic-callout tone="info">
              <p>{{ 'courses.attendance.exit.scanners.closedNotice' | t }}</p>
            </generic-callout>
          } @else {
            <div class="actions">
              <generic-button
                variant="primary"
                [disabled]="busy() || !organizationSlug()"
                (click)="enableAnother()"
              >
                {{
                  (busy()
                    ? 'courses.attendance.exit.scanners.enabling'
                    : 'courses.attendance.exit.scanners.enable'
                  ) | t
                }}
              </generic-button>
              <generic-button
                variant="secondary"
                [disabled]="busy() || !organizationSlug()"
                (click)="useThisDevice()"
              >
                {{ 'courses.attendance.exit.scanners.useThisDevice' | t }}
              </generic-button>
            </div>
          }

          @if (visibleScanners().length === 0) {
            <p class="empty">{{ 'courses.attendance.exit.scanners.empty' | t }}</p>
          } @else {
            <ul class="list">
              @for (scanner of visibleScanners(); track scanner.id) {
                <li class="row">
                  <span class="phone">
                    {{ 'courses.attendance.exit.scanners.phone' | t: { number: scanner.number } }}
                  </span>
                  <generic-badge
                    [tone]="scanner.status === 'ENABLED' ? 'success' : 'neutral'"
                    size="sm"
                  >
                    {{ 'courses.attendance.exit.scanners.statuses.' + scanner.status | t }}
                  </generic-badge>
                  <generic-button
                    variant="ghost"
                    size="sm"
                    [destructive]="true"
                    [disabled]="removing().has(scanner.id)"
                    (click)="remove(scanner)"
                  >
                    {{ 'courses.attendance.exit.scanners.remove' | t }}
                  </generic-button>
                </li>
              }
            </ul>
          }
        </div>

        @if (open() && pairingUrl(); as url) {
          <!-- Code and texts side by side: the card is as tall as the code, like the list beside it. -->
          <generic-card padding="md">
            <div class="pairing" aria-live="polite">
              <div class="code">
                <generic-qr-code
                  size="fill"
                  [value]="url"
                  [label]="'courses.attendance.exit.scanners.codeAlt' | t"
                />
              </div>
              <div class="pairing-text">
                <p class="code-title">{{ 'courses.attendance.exit.scanners.codeTitle' | t }}</p>
                <generic-callout tone="warning">
                  <p>{{ 'courses.attendance.exit.scanners.codeWarning' | t }}</p>
                </generic-callout>
                <p class="countdown">
                  {{
                    'courses.attendance.exit.scanners.expiresIn'
                      | t: { seconds: remainingSeconds() }
                  }}
                </p>
              </div>
            </div>
          </generic-card>
        }
      </div>
    </section>
  `,
  styles: `
    .scanners {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }

    h3 {
      margin: 0;
      font-size: var(--fs-body);
      color: var(--text-primary);
    }

    .hint,
    .empty,
    .countdown {
      margin: 0;
      color: var(--text-secondary);
    }

    .layout {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: 1.5rem;
      align-items: start;
    }

    .controls {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
      min-width: 0;
    }

    @media (max-width: 48rem) {
      .layout {
        grid-template-columns: minmax(0, 1fr);
      }
    }

    .actions {
      display: flex;
      flex-wrap: wrap;
      gap: 0.5rem;
    }

    .pairing {
      display: grid;
      grid-template-columns: 11rem minmax(0, 1fr);
      gap: 1rem;
      align-items: center;
    }

    .pairing-text {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
      min-width: 0;
    }

    .code-title {
      margin: 0;
      font-weight: 600;
      color: var(--text-primary);
    }

    .code {
      width: 100%;
    }

    @media (max-width: 30rem) {
      .pairing {
        grid-template-columns: minmax(0, 1fr);
      }

      .code {
        width: min(100%, 14rem);
      }
    }

    .list {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .row {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.75rem;
    }

    .phone {
      min-width: 6rem;
      font-weight: 600;
      color: var(--text-primary);
    }
  `,
})
export class AttendanceExitScannersComponent {
  private readonly service = inject(AttendanceExitService);
  private readonly router = inject(Router);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);

  readonly classId = input.required<string>();
  /** Phones are enabled only while the class is open. */
  readonly open = input<boolean>(true);
  /** Organization of the class; the links of the codes need it. */
  readonly organizationSlug = input<string | null>(null);

  private readonly scanners = signal<AttendanceExitScanner[]>([]);
  private readonly pairing = signal<AttendanceExitScannerPairing | undefined>(undefined);
  private readonly pairingExpiresAt = signal(0);
  protected readonly remainingSeconds = signal(0);
  protected readonly busy = signal(false);
  protected readonly removing = signal<ReadonlySet<string>>(new Set());
  /** The last read of the phones failed; the next tick tries again. */
  protected readonly loadFailed = signal(false);
  private loadRequest: Subscription | null = null;

  /** Removed phones and codes nobody scanned are not worth a row. */
  protected readonly visibleScanners = computed(() =>
    this.scanners().filter(scanner => scanner.status === 'ENABLED' || scanner.status === 'PENDING'),
  );

  protected readonly pairingUrl = computed(() => {
    const current = this.pairing();
    const slug = this.organizationSlug();
    if (!current || !slug || this.remainingSeconds() <= 0) return '';
    return exitScannerPairingUrl(
      this.document.location.origin,
      slug,
      this.classId(),
      current.pairingCode,
    );
  });

  constructor() {
    pollEvery(() => this.load(), {
      intervalMs: ATTENDANCE_EXIT_POLL_SECONDS * 1000,
      isBusy: () => this.loadRequest !== null,
    });
    effect(() => {
      // Another class: its own phones, and no code of the previous one left on screen.
      this.classId();
      untracked(() => {
        this.pairing.set(undefined);
        this.load();
      });
    });
    // The countdown only ticks while a code is on screen.
    effect(onCleanup => {
      if (!this.pairing()) return;
      const tick = setInterval(() => this.updateCountdown(), COUNTDOWN_TICK_MS);
      onCleanup(() => clearInterval(tick));
    });
  }

  /** Shows a new single-use code for one more phone. */
  protected enableAnother(): void {
    if (this.busy()) return;
    this.busy.set(true);
    this.service.enableScanner(this.classId()).subscribe({
      next: created => {
        this.busy.set(false);
        this.pairing.set(created);
        this.pairingExpiresAt.set(Date.now() + created.expiresInSeconds * 1000);
        this.updateCountdown();
        this.load();
      },
      error: (error: unknown) => this.fail(error),
    });
  }

  /** Enables the device the professor is using and opens the scanner on it. */
  protected useThisDevice(): void {
    const slug = this.organizationSlug();
    if (this.busy() || !slug) return;
    this.busy.set(true);
    const classId = this.classId();
    this.service
      .enableScanner(classId)
      .pipe(switchMap(created => this.service.pairScanner(classId, created.pairingCode)))
      .subscribe({
        next: () => {
          this.busy.set(false);
          void this.router.navigateByUrl(attendanceExitScannerPath(slug));
        },
        error: (error: unknown) => this.fail(error),
      });
  }

  protected remove(scanner: AttendanceExitScanner): void {
    if (this.removing().has(scanner.id)) return;
    this.removing.update(current => new Set([...current, scanner.id]));
    this.service.revokeScanner(this.classId(), scanner.id).subscribe({
      next: () => {
        this.forget(scanner.id);
        if (this.pairing()?.scanner.id === scanner.id) this.pairing.set(undefined);
        this.toast.success(
          this.i18n.t('courses.attendance.exit.scanners.removedToast', { number: scanner.number }),
        );
        this.load();
      },
      error: (error: unknown) => {
        this.forget(scanner.id);
        this.toast.error(attendanceErrorMessage(error, this.i18n));
      },
    });
  }

  /** Reads the phones; a newer read cancels the older one, so a late answer never wins. */
  private load(): void {
    const classId = this.classId();
    this.loadRequest?.unsubscribe();
    const request = this.service.scanners(classId).subscribe({
      next: scanners => {
        this.loadRequest = null;
        if (classId !== this.classId()) return;
        this.loadFailed.set(false);
        this.scanners.set(scanners);
        // Once a phone scanned the code, the code leaves the screen.
        const shown = this.pairing();
        if (
          shown &&
          scanners.some(item => item.id === shown.scanner.id && item.status !== 'PENDING')
        ) {
          this.pairing.set(undefined);
        }
      },
      error: () => {
        this.loadRequest = null;
        if (classId === this.classId()) this.loadFailed.set(true);
      },
    });
    // An answer that already arrived leaves nothing running.
    this.loadRequest = request.closed ? null : request;
  }

  private updateCountdown(): void {
    if (!this.pairing()) {
      this.remainingSeconds.set(0);
      return;
    }
    const remaining = Math.max(0, Math.ceil((this.pairingExpiresAt() - Date.now()) / 1000));
    this.remainingSeconds.set(remaining);
    if (remaining === 0) this.pairing.set(undefined);
  }

  private forget(scannerId: string): void {
    this.removing.update(current => {
      const next = new Set(current);
      next.delete(scannerId);
      return next;
    });
  }

  private fail(error: unknown): void {
    this.busy.set(false);
    this.toast.error(attendanceErrorMessage(error, this.i18n));
  }
}
