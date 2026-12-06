import { CdkTrapFocus } from '@angular/cdk/a11y';
import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { Router } from '@angular/router';

import {
  EMPTY,
  Subject,
  Observable,
  catchError,
  defer,
  expand,
  interval,
  map,
  retry,
  startWith,
  switchMap,
  throwError,
  timer,
} from 'rxjs';

import {
  GenericButton,
  GenericCallout,
  GenericProgress,
  GenericQrCode,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { errorStatus } from '../../../../../core/http/user-error-message';
import { TPipe } from '../../../../../core/i18n';
import { organizationSlugFromUrl } from '../../../../../core/organization/organization-slug.util';
import { TokenStoreService } from '../../../../../core/services/token-store.service';
import {
  AttendanceQrToken,
  MIN_QR_STEP_SECONDS,
} from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { attendanceScanPath, attendanceScanSlug } from '../attendance-scan-path';

/** Wait before asking again for a token that could not be fetched. */
const RETRY_DELAY_MS = 2000;
/** Failed fetches in a row after which the projector says the code is not being renewed. */
const FAILURES_BEFORE_WARNING = 3;
/** Lowest wait before asking for the next token, so a window that reports 0 seconds cannot loop. */
const MIN_REFETCH_MS = 1000;

/** Refresh rate of the countdown bar. */
const COUNTDOWN_TICK_MS = 100;

/**
 * How long a code whose window ended is still accepted: the backend takes the current and the
 * previous window, and a window lasts at least this long.
 */
const PREVIOUS_WINDOW_GRACE_MS = MIN_QR_STEP_SECONDS * 1000;

/**
 * What goes on the classroom projector, over the whole screen: the QR, how to register, the big
 * counter and the professor's actions. It shows no names and no alerts on purpose, because the
 * whole room sees it. The page that hosts it decides when it is shown and puts the browser in full
 * screen; this view covers the app either way.
 */
@Component({
  selector: 'app-attendance-qr-projector',
  standalone: true,
  imports: [
    CdkTrapFocus,
    GenericButton,
    GenericCallout,
    GenericProgress,
    GenericQrCode,
    GenericSkeleton,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div
      class="stage"
      role="dialog"
      aria-modal="true"
      aria-labelledby="projector-title"
      cdkTrapFocus
      [cdkTrapFocusAutoCapture]="true"
      [cdkTrapFocus]="trapFocus()"
      (keydown.escape)="exitRequested.emit()"
    >
      <header class="bar">
        <div class="heading">
          <h2 id="projector-title" tabindex="-1" cdkFocusInitial>{{ heading() }}</h2>
          @if (subtitle()) {
            <p class="subtitle">{{ subtitle() }}</p>
          }
        </div>
        <generic-button variant="secondary" size="sm" (click)="exitRequested.emit()">
          {{ 'courses.attendance.qr.fullscreen.exit' | t }}
        </generic-button>
      </header>

      <div class="main">
        <div class="code-box" [attr.aria-busy]="isLoading()">
          @if (renewalFailing() && isLoading()) {
            <!-- The old code has expired: say so, instead of a countdown stuck at zero. -->
            <generic-callout tone="warning" [title]="'courses.attendance.qr.renewFailedTitle' | t">
              <p>{{ 'courses.attendance.qr.renewFailedBody' | t }}</p>
            </generic-callout>
          }
          @if (scanUrl(); as url) {
            <div class="code">
              <generic-qr-code
                size="fill"
                [value]="url"
                [label]="'courses.attendance.qr.codeAlt' | t"
              />
            </div>
          } @else if (!organizationSlug()) {
            <generic-callout
              tone="warning"
              [title]="'courses.attendance.qr.tokenUnavailableTitle' | t"
            >
              <p>{{ 'courses.attendance.scan.missingOrganization' | t }}</p>
            </generic-callout>
          } @else {
            <div aria-live="polite">
              @if (loadFailed()) {
                <generic-callout
                  tone="danger"
                  [title]="'courses.attendance.qr.tokenUnavailableTitle' | t"
                >
                  <p>{{ 'courses.attendance.qr.tokenUnavailableBody' | t }}</p>
                  <generic-button
                    variant="secondary"
                    [disabled]="isLoading()"
                    (click)="retryToken()"
                  >
                    {{ 'common.actions.retry' | t }}
                  </generic-button>
                </generic-callout>
              } @else {
                <p>{{ 'courses.attendance.qr.tokenLoading' | t }}</p>
                <generic-skeleton variant="text" [lines]="2" aria-hidden="true" />
              }
            </div>
          }
        </div>

        <div class="side">
          <div class="counter" aria-live="polite">
            <span class="counter-label">{{ 'courses.attendance.qr.stats.present' | t }}</span>
            <span class="counter-value">
              {{
                'courses.attendance.qr.presentOfTotal' | t: { present: present(), total: total() }
              }}
            </span>
            <generic-progress
              size="lg"
              tone="primary"
              [value]="present()"
              [max]="presentMax()"
              [ariaLabel]="'courses.attendance.qr.stats.present' | t"
            />
          </div>

          @if (staticCode()) {
            <generic-callout tone="warning" [title]="'courses.attendance.qr.static.title' | t">
              <p>{{ 'courses.attendance.qr.howTo.body' | t }}</p>
              <p>{{ 'courses.attendance.qr.static.body' | t }}</p>
              <p>{{ 'courses.attendance.qr.wifiNotice' | t }}</p>
            </generic-callout>
          } @else {
            <generic-callout tone="info" [title]="'courses.attendance.qr.howTo.title' | t">
              <p>{{ 'courses.attendance.qr.howTo.body' | t }}</p>
              <p>{{ 'courses.attendance.qr.wifiNotice' | t }}</p>
              @if (scanUrl()) {
                <p class="countdown-text">
                  {{ 'courses.attendance.qr.changesIn' | t: { seconds: secondsLeft() } }}
                </p>
                <generic-progress
                  size="sm"
                  tone="primary"
                  [value]="remainingSeconds()"
                  [max]="windowSeconds()"
                  [ariaLabel]="'courses.attendance.qr.countdown' | t"
                />
              }
            </generic-callout>
          }
        </div>
      </div>

      @if (canWrite()) {
        <footer class="actions">
          <generic-button
            variant="secondary"
            [disabled]="busy()"
            (click)="staticToggleRequested.emit()"
          >
            {{
              (staticCode()
                ? 'courses.attendance.qr.static.disable'
                : 'courses.attendance.qr.static.enable'
              ) | t
            }}
          </generic-button>
          <generic-button variant="primary" [disabled]="busy()" (click)="closeRequested.emit()">
            {{ 'courses.attendance.qr.fullscreen.close' | t }}
          </generic-button>
        </footer>
      }
    </div>
  `,
  styles: `
    /* Over the app shell and its sticky bars, under the confirmations and the toasts. */
    .stage {
      position: fixed;
      inset: 0;
      z-index: calc(var(--z-modal) - 1);
      display: grid;
      grid-template-rows: auto 1fr auto;
      gap: 1.5rem;
      padding: 2rem 3rem;
      overflow: auto;
      background: var(--tpi-bg);
      color: var(--tpi-text);
    }

    .bar,
    .actions {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: 1rem;
    }

    /* The help bubble of the app floats over the bottom right corner, above this view. */
    .actions {
      padding-inline-end: 4.5rem;
    }

    .heading {
      display: flex;
      flex-direction: column;
      gap: 0.25rem;
      min-width: 0;
    }

    h2 {
      margin: 0;
      font-size: var(--fs-h1);
      overflow-wrap: anywhere;
    }

    h2:focus {
      outline: none;
    }

    h2:focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 4px;
    }

    .subtitle {
      margin: 0;
      color: var(--tpi-text-secondary);
    }

    .main {
      display: grid;
      grid-template-columns: minmax(0, auto) minmax(18rem, 34rem);
      align-items: center;
      justify-content: center;
      gap: 4rem;
    }

    .code-box {
      display: flex;
      flex-direction: column;
      gap: 0.75rem;
    }

    /* As big as the screen lets it, so the back rows can scan it. The code draws its own light
       background and margin. */
    .code {
      width: min(68vh, 40rem);
    }

    .side {
      display: flex;
      flex-direction: column;
      gap: 1.75rem;
    }

    .side p {
      margin: 0;
    }

    .counter {
      display: flex;
      flex-direction: column;
      gap: 0.5rem;
    }

    .counter-label,
    .countdown-text {
      color: var(--tpi-text-secondary);
    }

    /* ui-kit#599: no type step reads from the back of a room; replace with --fs-projector. */
    .counter-value {
      font-size: calc(var(--fs-display) * 2);
      font-weight: 800;
      line-height: 1.1;
    }

    @media (max-width: 64rem) {
      .stage {
        padding: 1.5rem;
      }

      .main {
        grid-template-columns: 1fr;
        justify-items: center;
        gap: 2rem;
      }

      .code {
        width: min(80vw, 28rem);
      }
    }
  `,
})
export class AttendanceQrProjectorComponent {
  private readonly service = inject(AttendanceService);
  private readonly document = inject(DOCUMENT);
  private readonly router = inject(Router);
  private readonly tokenStore = inject(TokenStoreService);

  readonly classId = input.required<string>();
  readonly present = input<number>(0);
  readonly total = input<number>(0);
  /** Day of the class, as the heading of the screen. */
  readonly heading = input<string>('');
  /** Name of the course, under the heading. */
  readonly subtitle = input<string>('');
  /** The code stays the same for the whole class instead of rotating. */
  readonly staticCode = input<boolean>(false);
  /** Whether the professor may close the class and change the code mode. */
  readonly canWrite = input<boolean>(false);
  /** A change of the class is in flight: its actions wait. */
  readonly busy = input<boolean>(false);
  /** Off while a confirmation of the page is open, so its buttons can take the focus. */
  readonly trapFocus = input<boolean>(true);

  readonly exitRequested = output<void>();
  readonly staticToggleRequested = output<void>();
  readonly closeRequested = output<void>();

  private readonly token = signal('');
  private readonly tokenClassId = signal('');
  private readonly retryRequests = new Subject<void>();
  protected readonly isLoading = signal(true);
  protected readonly loadFailed = signal(false);
  private readonly expiresAtMs = signal(0);
  /** Warns while the bounded automatic retries are still in progress. */
  protected readonly renewalFailing = signal(false);
  protected readonly windowSeconds = signal(1);
  protected readonly remainingSeconds = signal(0);
  protected readonly secondsLeft = computed(() => Math.ceil(this.remainingSeconds()));
  /** An empty class still draws an empty bar instead of a full one. */
  protected readonly presentMax = computed(() => Math.max(1, this.total()));

  protected readonly organizationSlug = computed(() =>
    attendanceScanSlug(
      organizationSlugFromUrl(this.router.url),
      this.tokenStore.organizationSlug(),
    ),
  );

  /** Clock of the countdown; it only ticks while a code is on screen. */
  private readonly nowMs = signal(0);

  /**
   * The QR carries the data in the fragment, so it is neither logged nor sent in a request. A code
   * whose window ended stays on screen until the next one arrives, so the projector never goes
   * blank between two codes: the backend still accepts the previous window. It goes away only once
   * the backend would refuse it too, when a renewal takes longer than that.
   */
  protected readonly scanUrl = computed(() => {
    const token = this.token();
    if (!token || this.tokenClassId() !== this.classId()) return '';
    if (this.nowMs() >= this.expiresAtMs() + PREVIOUS_WINDOW_GRACE_MS) return '';
    const origin = this.document.location.origin;
    const slug = this.organizationSlug();
    if (!slug) return '';
    return `${origin}${attendanceScanPath(slug)}#c=${encodeURIComponent(this.classId())}&t=${encodeURIComponent(token)}`;
  });

  constructor() {
    toObservable(this.classId)
      .pipe(
        switchMap(id =>
          this.retryRequests.pipe(
            startWith(undefined),
            switchMap(() => {
              this.token.set('');
              this.remainingSeconds.set(0);
              this.loadFailed.set(false);
              this.renewalFailing.set(false);
              if (!this.organizationSlug()) {
                this.isLoading.set(false);
                return EMPTY;
              }
              return this.tokens(id);
            }),
          ),
        ),
        takeUntilDestroyed(inject(DestroyRef)),
      )
      .subscribe(next => {
        this.tokenClassId.set(this.classId());
        this.renewalFailing.set(false);
        this.token.set(next.token);
        this.isLoading.set(false);
        this.loadFailed.set(false);
        const now = Date.now();
        this.nowMs.set(now);
        this.remainingSeconds.set(next.expiresInSeconds);
        this.windowSeconds.set(Math.max(1, next.expiresInSeconds));
        this.expiresAtMs.set(now + next.expiresInSeconds * 1000);
      });

    // The countdown only ticks while a token is on screen.
    toObservable(this.token)
      .pipe(
        switchMap(token => (token ? interval(COUNTDOWN_TICK_MS) : EMPTY)),
        takeUntilDestroyed(inject(DestroyRef)),
      )
      .subscribe(() => {
        const now = Date.now();
        this.nowMs.set(now);
        this.remainingSeconds.set(Math.max(0, (this.expiresAtMs() - now) / 1000));
      });
  }

  protected retryToken(): void {
    if (this.isLoading()) return;
    this.retryRequests.next();
  }

  /**
   * Retries transient failures three times; a rejected request waits for a manual retry. A fixed
   * code comes from the same request: the backend answers it with a long window, so this loop asks
   * again only when that window ends.
   */
  private tokens(classId: string): Observable<AttendanceQrToken> {
    const fetchToken = (): Observable<AttendanceQrToken> =>
      defer(() => {
        this.isLoading.set(true);
        return this.service.qrToken(classId);
      }).pipe(
        map(next => {
          if (
            !next.token?.trim() ||
            !Number.isFinite(next.expiresInSeconds) ||
            next.expiresInSeconds <= 0
          ) {
            throw new Error('Invalid attendance QR response');
          }
          return next;
        }),
        retry({
          count: 3,
          delay: (error: unknown, retryCount: number) => {
            if (retryCount >= FAILURES_BEFORE_WARNING) this.renewalFailing.set(true);
            this.loadFailed.set(true);
            const status = errorStatus(error);
            return status === 0 || status >= 500 ? timer(RETRY_DELAY_MS) : throwError(() => error);
          },
        }),
      );
    return fetchToken().pipe(
      expand((current: AttendanceQrToken) =>
        timer(Math.max(MIN_REFETCH_MS, current.expiresInSeconds * 1000)).pipe(
          switchMap(() => fetchToken()),
        ),
      ),
      catchError(() => {
        this.isLoading.set(false);
        this.loadFailed.set(true);
        return EMPTY;
      }),
    );
  }
}
