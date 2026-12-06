import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterRenderEffect,
  computed,
  inject,
  input,
  output,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCopyButton,
  GenericCountdownTimer,
  GenericIcon,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { AttemptReviewSession } from '../../practical-challenges/data-access/attempt-review-package.models';
import { LaunchShortCommandComponent } from '../../practical-challenges/ui/launch-short-command/launch-short-command.component';

/**
 * Moment of the desktop action: nothing asked yet, the code being requested, the code ready to
 * open the app, a code that expired, or a request that failed.
 */
export type ReviewSessionState = 'idle' | 'preparing' | 'ready' | 'expired' | 'error';

/**
 * Presentational action that opens the reviewed submission in the desktop assessment app.
 *
 * The teacher asked for a one-time code, so the moment is shown in place: the button while idle,
 * its busy label while the code is requested, the code with a copy button and the explicit
 * `Abrir Desktop` link once it exists, and a callout when it expired or the request failed. The
 * deep link is attempted by the page; the manual path stays on screen because a browser cannot
 * know whether the app opened. It owns no data: the page decides the state and reacts to
 * `prepare` and `expired`.
 */
@Component({
  selector: 'app-attempt-review-desktop-action',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCopyButton,
    GenericCountdownTimer,
    GenericIcon,
    LaunchShortCommandComponent,
    TPipe,
  ],
  template: `
    <p class="tpi-sr-only" role="status" aria-live="polite">{{ announcement() }}</p>

    @switch (state()) {
      @case ('preparing') {
        <generic-button variant="secondary" size="sm" [disabled]="true">
          {{ 'practicalReview.package.desktop.preparing' | t }}
        </generic-button>
        <p class="hint">{{ 'practicalReview.package.desktop.preparingHint' | t }}</p>
      }

      @case ('ready') {
        @if (session(); as current) {
          <div class="session" tabindex="-1">
            <p class="lead">{{ 'practicalReview.package.desktop.readyBody' | t }}</p>

            <div class="code-row">
              <span class="code-label" id="review-session-code-label">
                {{ 'practicalReview.package.desktop.codeLabel' | t }}
              </span>
              <code class="code" aria-labelledby="review-session-code-label">
                {{ current.code }}
              </code>
              <generic-copy-button
                [value]="current.code"
                [label]="'practicalReview.package.desktop.copy' | t"
                [copiedLabel]="'practicalReview.package.desktop.copied' | t"
                [errorLabel]="'practicalReview.package.desktop.copyFailed' | t"
              />
            </div>

            <p class="validity">
              <generic-icon name="clock" [size]="14" />
              <span>{{ 'practicalReview.package.desktop.validity' | t }}</span>
              <generic-countdown-timer
                [endsAt]="current.expiresAt"
                [label]="'practicalReview.package.desktop.countdownLabel' | t"
                [expiredLabel]="'practicalReview.package.desktop.announcementExpired' | t"
                [minuteUnit]="'kit.countdown.minuteUnit' | t"
                [pauseLabel]="'kit.countdown.pause' | t"
                [resumeLabel]="'kit.countdown.resume' | t"
                [showPauseControl]="false"
                (expired)="expired.emit()"
              />
            </p>

            <div class="actions">
              <a
                genericButton
                variant="primary"
                size="sm"
                [href]="current.launchUri"
                rel="noopener"
              >
                {{ 'practicalReview.package.desktop.open' | t }}
              </a>
              @if (current.downloadUrl; as download) {
                <a
                  genericButton
                  variant="secondary"
                  size="sm"
                  [href]="download"
                  target="_blank"
                  rel="noopener noreferrer"
                >
                  {{ 'practicalReview.package.desktop.download' | t }}
                </a>
              }
              <generic-button variant="ghost" size="sm" (click)="prepare.emit()">
                {{ 'practicalReview.package.desktop.regenerate' | t }}
              </generic-button>
            </div>

            @if (current.windowsLaunchCommand || current.unixLaunchCommand) {
              <generic-callout
                tone="info"
                [title]="'practicalReview.package.desktop.helpTitle' | t"
              >
                <p>{{ 'practicalReview.package.desktop.helpHint' | t }}</p>
                @if (current.ticket; as ticket) {
                  <div class="code-row">
                    <span class="code-label" id="review-session-ticket-label">
                      {{ 'practicalReview.package.desktop.ticketLabel' | t }}
                    </span>
                    <code class="code code-ticket" aria-labelledby="review-session-ticket-label">
                      {{ ticket }}
                    </code>
                    <generic-copy-button
                      [value]="ticket"
                      [label]="'practicalReview.package.desktop.copy' | t"
                      [copiedLabel]="'practicalReview.package.desktop.copied' | t"
                      [errorLabel]="'practicalReview.package.desktop.copyFailed' | t"
                    />
                  </div>
                }
                <app-launch-short-command
                  [windowsCommand]="current.windowsLaunchCommand"
                  [unixCommand]="current.unixLaunchCommand"
                />
              </generic-callout>
            } @else if (launchHelpVisible()) {
              <generic-callout
                tone="info"
                [title]="'practicalReview.package.desktop.helpTitle' | t"
              >
                <p>{{ 'practicalReview.package.desktop.helpUnavailable' | t }}</p>
              </generic-callout>
            }
          </div>
        }
      }

      @case ('expired') {
        <generic-callout
          tone="warning"
          [title]="'practicalReview.package.desktop.expiredTitle' | t"
          [live]="true"
        >
          <p>{{ 'practicalReview.package.desktop.expiredBody' | t }}</p>
          <generic-button
            action
            variant="primary"
            size="sm"
            data-focus-target
            (click)="prepare.emit()"
          >
            {{ 'practicalReview.package.desktop.regenerate' | t }}
          </generic-button>
        </generic-callout>
      }

      @case ('error') {
        <generic-callout
          tone="danger"
          [title]="'practicalReview.package.desktop.errorTitle' | t"
          [live]="true"
        >
          <p>{{ errorMessage() ?? ('practicalReview.package.errors.generic' | t) }}</p>
          <generic-button
            action
            variant="secondary"
            size="sm"
            data-focus-target
            (click)="prepare.emit()"
          >
            {{ 'common.actions.retry' | t }}
          </generic-button>
        </generic-callout>
      }

      @default {
        <generic-button variant="secondary" size="sm" (click)="prepare.emit()">
          <generic-icon name="play" [size]="16" />
          {{ 'practicalReview.package.desktop.action' | t }}
        </generic-button>
        <p class="hint">{{ 'practicalReview.package.desktop.actionHint' | t }}</p>
      }
    }
  `,
  styleUrl: './attempt-review-desktop-action.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AttemptReviewDesktopActionComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** Moment of the action, decided by the page. */
  readonly state = input.required<ReviewSessionState>();
  /** Current session, only while it is ready. */
  readonly session = input<AttemptReviewSession | null>(null);
  /** Localized failure of the request, or null when there is none to tell. */
  readonly errorMessage = input<string | null>(null);
  /**
   * Whether the page waited the launch grace period without the app taking focus. The launch
   * commands are always shown while a code is ready; this flag only adds the notice for a backend
   * that advertises no command yet.
   */
  readonly launchHelpVisible = input(false);

  /** The teacher asked for a code, or for another one. */
  readonly prepare = output<void>();
  /** The countdown of the current code reached zero. */
  readonly expired = output<void>();

  /**
   * Polite announcement of the moment. The failure callout is its own live region, so the error
   * copy is not announced twice.
   */
  readonly announcement = computed(() => {
    this.i18n.lang();
    switch (this.state()) {
      case 'preparing':
        return this.i18n.t('practicalReview.package.desktop.preparing');
      case 'ready':
        return this.i18n.t('practicalReview.package.desktop.announcementReady');
      case 'expired':
        return this.i18n.t('practicalReview.package.desktop.announcementExpired');
      default:
        return '';
    }
  });

  constructor() {
    // The block the teacher was reading is replaced when the code arrives, expires or fails, so
    // focus follows it instead of dropping to <body>. Nothing moves on the first render or when
    // the teacher is working elsewhere.
    let previous: ReviewSessionState | undefined;
    afterRenderEffect(() => {
      const state = this.state();
      const before = previous;
      previous = state;
      if (before === undefined || before === state) {
        return;
      }
      if (state === 'ready') {
        this.focusInside('.session');
      } else if (state === 'expired' || state === 'error') {
        this.focusInside('[data-focus-target] button');
      }
    });
  }

  /**
   * Moves focus to an element of the action, unless the teacher is focused outside it.
   * @param selector element to focus, inside this component
   */
  private focusInside(selector: string): void {
    const host = this.host.nativeElement;
    const active = host.ownerDocument.activeElement;
    if (active !== null && active !== host.ownerDocument.body && !host.contains(active)) {
      return;
    }
    host.querySelector<HTMLElement>(selector)?.focus();
  }
}
