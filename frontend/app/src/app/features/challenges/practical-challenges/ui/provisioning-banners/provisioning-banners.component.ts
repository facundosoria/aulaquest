import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  effect,
  inject,
  input,
  output,
  untracked,
  viewChild,
} from '@angular/core';

import { GenericButton, GenericCallout } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { ChallengeProvisioningStatus } from '../../data-access/challenge-authoring.models';

/**
 * Presentational notices of the professor editor about the repository behind the challenge:
 * it is being created, its creation failed, its content is being verified against the snapshot
 * the editor was seeded from, or the repository differs from it.
 *
 * The container is a persistent polite live region and the callouts inside it do not announce
 * themselves, so every change is announced once. When the creation fails after the professor
 * was already editing, focus moves to the retry button so the recovery is one key away; any
 * other transition, READY included, never moves focus.
 */
@Component({
  selector: 'app-provisioning-banners',
  imports: [GenericButton, GenericCallout, TPipe],
  template: `
    <div #banners class="provisioning-banners" role="status" aria-live="polite" tabindex="-1">
      @if (status() === 'PROVISIONING') {
        <generic-callout
          id="provisioning-banner"
          tone="info"
          [live]="false"
          [title]="'challengeProvisioning.creatingTitle' | t"
        >
          <p>{{ 'challengeProvisioning.creatingBody' | t }}</p>
        </generic-callout>
      } @else if (status() === 'FAILED') {
        <generic-callout
          id="provisioning-banner"
          tone="danger"
          [live]="false"
          [title]="
            (errorCode() === 'not-found'
              ? 'challengeProvisioning.notFoundTitle'
              : errorCode() === 'access-denied'
                ? 'challengeProvisioning.accessDeniedTitle'
                : 'challengeProvisioning.failedTitle'
            ) | t
          "
        >
          @if (errorCode() === 'not-found') {
            <p>{{ 'challengeProvisioning.notFound' | t }}</p>
          } @else if (errorCode() === 'access-denied') {
            <p>{{ 'challengeProvisioning.accessDenied' | t }}</p>
          } @else {
            <p>
              {{
                (retryable()
                  ? 'challengeProvisioning.failedBody'
                  : 'challengeProvisioning.failedBodyFinal'
                ) | t
              }}
            </p>
          }
          @if (errorCode(); as code) {
            <p>{{ 'challengeProvisioning.errorCode' | t: { code: code } }}</p>
          }
          @if (retryFailed()) {
            <p>{{ 'challengeProvisioning.retryFailed' | t }}</p>
          }
          @if (retryable()) {
            <generic-button
              #retryButton
              action
              variant="secondary"
              size="sm"
              [disabled]="retrying()"
              (click)="requestRetry()"
            >
              {{
                (retrying() ? 'challengeProvisioning.retrying' : 'challengeProvisioning.retry') | t
              }}
            </generic-button>
          }
        </generic-callout>
      } @else if (verifying()) {
        <generic-callout
          id="provisioning-banner"
          tone="info"
          [live]="false"
          [title]="'challengeProvisioning.verifyingTitle' | t"
        />
      } @else if (verifyFailed()) {
        <generic-callout
          id="provisioning-banner"
          tone="danger"
          [live]="false"
          [title]="'challengeProvisioning.verifyFailedTitle' | t"
        >
          <p>{{ 'challengeProvisioning.verifyFailedBody' | t }}</p>
          <generic-button action variant="secondary" size="sm" (click)="verifyRetry.emit()">
            {{ 'challengeProvisioning.retry' | t }}
          </generic-button>
        </generic-callout>
      }
      @if (conflictPaths().length) {
        <generic-callout
          tone="warning"
          [live]="false"
          [title]="'challengeProvisioning.conflictTitle' | t"
        >
          <p>{{ 'challengeProvisioning.conflictBody' | t }}</p>
          <ul class="conflict-files" [attr.aria-label]="'challengeProvisioning.conflictFiles' | t">
            @for (path of conflictPaths(); track path) {
              <li>{{ path }}</li>
            }
          </ul>
          <generic-button action variant="ghost" size="sm" (click)="keepMine.emit()">
            {{ 'challengeProvisioning.keepMine' | t }}
          </generic-button>
          <generic-button action variant="secondary" size="sm" (click)="useRepository.emit()">
            {{ 'challengeProvisioning.useRepository' | t }}
          </generic-button>
        </generic-callout>
      }
    </div>
  `,
  styleUrl: './provisioning-banners.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProvisioningBannersComponent {
  readonly status = input.required<ChallengeProvisioningStatus | null>();
  readonly retryable = input(true);
  readonly errorCode = input<string | null>(null);
  readonly retrying = input(false);
  readonly retryFailed = input(false);
  readonly verifying = input(false);
  readonly verifyFailed = input(false);
  readonly conflictPaths = input<readonly string[]>([]);

  readonly retry = output<void>();
  readonly verifyRetry = output<void>();
  readonly keepMine = output<void>();
  readonly useRepository = output<void>();

  private readonly injector = inject(Injector);
  private readonly banners = viewChild<ElementRef<HTMLElement>>('banners');
  private readonly retryButton = viewChild<GenericButton, ElementRef<HTMLElement>>('retryButton', {
    read: ElementRef,
  });
  private previous: ChallengeProvisioningStatus | null | undefined;
  private retryRequested = false;

  constructor() {
    effect(() => {
      const status = this.status();
      untracked(() => {
        const previous = this.previous;
        this.previous = status;
        if (status === 'FAILED' && previous === 'PROVISIONING') this.focusRetry();
        if (this.retryRequested && previous === 'FAILED' && status === 'PROVISIONING') {
          this.retryRequested = false;
          this.focusBanners();
        }
      });
    });
    // If the retry request fails the button is rebuilt: return focus to it instead of losing it.
    effect(() => {
      const retrying = this.retrying();
      const status = this.status();
      untracked(() => {
        if (this.retryRequested && !retrying && status === 'FAILED') {
          this.retryRequested = false;
          this.focusRetry();
        }
      });
    });
  }

  /** Remembers that focus was on the retry button, so it is not lost when that button goes away. */
  protected requestRetry(): void {
    this.retryRequested = true;
    this.retry.emit();
  }

  private focusBanners(): void {
    afterNextRender(() => this.banners()?.nativeElement.focus(), { injector: this.injector });
  }

  private focusRetry(): void {
    afterNextRender(
      () => this.retryButton()?.nativeElement.querySelector<HTMLButtonElement>('button')?.focus(),
      { injector: this.injector },
    );
  }
}
