import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  OnInit,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import { Subscription } from 'rxjs';

import { GenericButton, GenericCallout, GenericModal, GenericSpinner } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { TPipe } from '../../../../../../core/i18n';
import { challengePublicationErrorKey } from '../../../../data-access/challenge-page-errors';
import { ChallengesService } from '../../../../data-access/challenges.service';
import { RevisionPublishedNoticeComponent } from '../revision-published-notice/revision-published-notice.component';

/** Where the publication of the new revision stands. */
type PublicationState = 'publishing' | 'failed' | 'published';

/**
 * Publishes, in silence, the revision a professor just left a published practical challenge with.
 *
 * The edit is already saved when this opens: the challenge is published the moment it is created, so there is no
 * "publish" step for the professor, only this freeze of the new revision so that new attempts and the retest use it.
 * A failure never loses the save: it says so, offers to try again, and lets the professor go on without it.
 *
 * It holds the screen with a dialog while it works, which is short. Once the revision is published the dialog tells
 * how many submitted attempts have an older one and offers to retest them (see `tpi-revision-published-notice`);
 * `finished` tells the parent when the professor can go on.
 */
@Component({
  selector: 'tpi-revision-publication',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButton,
    GenericCallout,
    GenericModal,
    GenericSpinner,
    OverlayFocusDirective,
    RevisionPublishedNoticeComponent,
    TPipe,
  ],
  template: `
    <generic-modal
      [open]="true"
      size="md"
      [title]="
        (state() === 'published' ? 'challengeRetest.publish.done' : 'challengeRetest.publish.title')
          | t
      "
      [closeLabel]="'challengeRetest.publish.skip' | t"
      [dismissable]="false"
    >
      @switch (state()) {
        @case ('failed') {
          <generic-callout tone="danger" [live]="true">
            {{ 'challengeRetest.publish.failed' | t }}
            <span class="revision-publication__reason">{{ failureReason() | t }}</span>
          </generic-callout>
        }
        @case ('published') {
          <tpi-revision-published-notice [challengeId]="challengeId()" (done)="finished.emit()" />
        }
        @default {
          <generic-spinner size="sm" [label]="'challengeRetest.publish.publishing' | t" />
        }
      }
      @if (state() === 'failed') {
        <div footer class="revision-publication__bar">
          <generic-button variant="ghost" (click)="finished.emit()">
            {{ 'challengeRetest.publish.skip' | t }}
          </generic-button>
          <generic-button variant="primary" (click)="publish()">
            {{ 'challengeRetest.publish.retry' | t }}
          </generic-button>
        </div>
      }
    </generic-modal>
  `,
  styles: `
    .revision-publication__reason {
      display: block;
      margin-block-start: var(--tpi-space-1, 0.25rem);
    }

    .revision-publication__bar {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: var(--tpi-space-2, 0.5rem);
    }
  `,
})
export class RevisionPublicationComponent implements OnInit {
  private readonly challenges = inject(ChallengesService);
  private readonly destroyRef = inject(DestroyRef);
  private running?: Subscription;

  /** The practical challenge whose new revision is published. */
  readonly challengeId = input.required<string>();

  /** The professor can leave: the revision was published, or the professor chose to go on without it. */
  readonly finished = output<void>();

  /** The freeze succeeded (not emitted when the professor goes on after a failure). */
  readonly frozen = output<void>();

  protected readonly state = signal<PublicationState>('publishing');
  private readonly failure = signal<unknown>(null);

  /** Why the freeze failed, as the key of its explanation. */
  protected readonly failureReason = computed(() => challengePublicationErrorKey(this.failure()));

  constructor() {
    this.destroyRef.onDestroy(() => this.running?.unsubscribe());
  }

  ngOnInit(): void {
    this.publish();
  }

  /** Freezes the revision, and again when the professor retries after a failure. */
  protected publish(): void {
    this.running?.unsubscribe();
    this.state.set('publishing');
    this.running = this.challenges.freezePublication(this.challengeId()).subscribe({
      next: () => this.published(),
      error: (error: unknown) => {
        this.failure.set(error);
        this.state.set('failed');
      },
    });
  }

  /** The freeze succeeded: the notice tells how many submitted attempts have an older revision. */
  private published(): void {
    this.state.set('published');
    this.frozen.emit();
  }
}
