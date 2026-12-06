import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericIconButton,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';

import {
  PublishRequest,
  PublishedCodeComment,
  ReviewError,
} from '../../data-access/code-review.models';

/** A draft comment as the tray lists it. */
export type ReviewTrayComment = Pick<
  PublishedCodeComment,
  'commentId' | 'path' | 'startLine' | 'endLine' | 'body'
>;

/**
 * Floating tray, anchored to the bottom-right of the viewport, to publish the inline code comments:
 * a pill with how many are waiting, which opens a panel that lists them, takes an optional summary
 * and publishes. The panel itself is the confirmation step. The grade lives in the result card.
 */
@Component({
  selector: 'app-review-bar',
  imports: [
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericIcon,
    GenericIconButton,
    GenericTextarea,
    TPipe,
  ],
  templateUrl: './review-bar.component.html',
  styleUrl: './review-bar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(keydown.escape)': 'onEscape()' },
})
export class ReviewBarComponent {
  private readonly i18n = inject(I18nPort);
  private readonly injector = inject(Injector);
  private readonly document = inject(DOCUMENT);
  private readonly destroyRef = inject(DestroyRef);

  readonly draftCount = input(0);
  /** The draft comments, to list them and reveal each one in the code. */
  readonly drafts = input<readonly ReviewTrayComment[]>([]);
  /** A review request is in flight; the tray actions wait for it. */
  readonly reviewBusy = input(false);
  /**
   * The draft of the teacher was read and is current. Until then the draft may hold comments the
   * tray does not know about yet, and publishing would send them out under an "empty review" notice.
   */
  readonly reviewReady = input(false);
  /** Failure of the last review request, if any; the page clears it when a request starts. */
  readonly reviewError = input<ReviewError | null>(null);
  /** Publication of the draft with its optional summary. */
  readonly reviewPublish = output<PublishRequest>();
  /** A listed comment was picked: the page shows it in the code. */
  readonly commentOpen = output<{ readonly path: string; readonly line: number }>();

  readonly open = signal(false);
  readonly publishSummary = signal('');
  /**
   * The assistant bubble sits where the tray would be, so the tray steps aside. Only while both
   * really overlap: a bubble the person moved away leaves the tray at its usual corner.
   */
  readonly clearAssistant = signal(false);
  /** The publication is in flight, so its outcome settles the panel. */
  private publishing = false;

  private readonly pill = viewChild<ElementRef<HTMLButtonElement>>('pill');
  private readonly tray = viewChild<ElementRef<HTMLElement>>('tray');
  private readonly title = viewChild<ElementRef<HTMLElement>>('title');

  readonly canPublish = computed(() => this.reviewReady() && !this.reviewBusy());
  /** Failure of a publication or a deletion, told in the panel. */
  readonly notice = computed<string | null>(() => {
    const error = this.reviewError();
    return error && (error.action === 'publish' || error.action === 'delete')
      ? this.errorKey(error)
      : null;
  });
  readonly visible = computed(() => this.draftCount() > 0 || this.notice() !== null);

  /** The drafts in reading order: by file, then by line. */
  readonly sortedDrafts = computed(() =>
    [...this.drafts()].sort(
      (a, b) => a.path.localeCompare(b.path) || a.startLine - b.startLine || a.endLine - b.endLine,
    ),
  );

  /** Settles the publication when its request ends: clears the summary and folds the panel. */
  private readonly settle = effect(() => {
    const busy = this.reviewBusy();
    const error = this.reviewError();
    untracked(() => {
      if (busy || !this.publishing) return;
      this.publishing = false;
      if (error === null) {
        this.open.set(false);
        this.publishSummary.set('');
      }
    });
  });

  /** Label of the pill: how many draft comments wait to be published. */
  readonly pendingLabel = computed(() => {
    this.i18n.lang();
    const count = this.draftCount();
    return this.i18n.t(
      count === 1
        ? 'practicalReview.code.review.tray.pendingOne'
        : 'practicalReview.code.review.tray.pendingMany',
      { count },
    );
  });

  constructor() {
    afterNextRender(
      () => {
        this.updateAssistantClearance();
        let frame = 0;
        const schedule = (): void => {
          if (frame !== 0) return;
          frame = requestAnimationFrame(() => {
            frame = 0;
            this.updateAssistantClearance();
          });
        };
        // The bubble can mount after the page data and can be dragged to either edge or raised:
        // measure again when the DOM around it changes and after every move.
        const observer = new MutationObserver(schedule);
        observer.observe(this.document.body, { childList: true, subtree: true });
        window.addEventListener('resize', schedule);
        this.document.addEventListener('pointerup', schedule, true);
        this.document.addEventListener('keyup', schedule, true);
        this.destroyRef.onDestroy(() => {
          observer.disconnect();
          window.removeEventListener('resize', schedule);
          this.document.removeEventListener('pointerup', schedule, true);
          this.document.removeEventListener('keyup', schedule, true);
          if (frame !== 0) cancelAnimationFrame(frame);
        });
      },
      { injector: this.injector },
    );
  }

  /**
   * Steps the tray aside only when an assistant bubble would cover its pill. The global assistant
   * and the course agent share the corner, but either can be dragged elsewhere.
   */
  private updateAssistantClearance(): void {
    const tray = this.tray()?.nativeElement;
    if (tray === undefined) {
      this.clearAssistant.set(false);
      return;
    }
    // The tray keeps its fixed corner while its content moves aside, so its rect is the
    // position without clearance. Measuring the moved pill made the flag flip every event.
    const trayRect = tray.getBoundingClientRect();
    const bubbles = this.document.querySelectorAll<HTMLElement>(
      '.assistant-chat-launcher, .agent-chat-launcher',
    );
    const gap = 8;
    const overlaps = Array.from(bubbles).some(bubble => {
      const bubbleRect = bubble.getBoundingClientRect();
      if (bubbleRect.width === 0 && bubbleRect.height === 0) return false;
      return !(
        bubbleRect.right + gap <= trayRect.left ||
        bubbleRect.left >= trayRect.right + gap ||
        bubbleRect.bottom + gap <= trayRect.top ||
        bubbleRect.top >= trayRect.bottom + gap
      );
    });
    this.clearAssistant.set(overlaps);
  }

  toggle(): void {
    if (this.open()) {
      this.collapse(false);
      return;
    }
    this.open.set(true);
    afterNextRender(() => this.title()?.nativeElement.focus(), { injector: this.injector });
  }

  /** Folds the panel; Esc also takes the focus back to the pill. */
  collapse(focusPill = true): void {
    this.open.set(false);
    if (focusPill) {
      afterNextRender(() => this.pill()?.nativeElement.focus(), { injector: this.injector });
    }
  }

  /** Esc folds the open panel and gives the focus back to the pill. */
  onEscape(): void {
    if (this.open()) this.collapse();
  }

  /** "File.java · L12–14", like the inline-comment picker. */
  location(comment: ReviewTrayComment): string {
    const file = comment.path.split('/').pop() ?? comment.path;
    const lines =
      comment.endLine > comment.startLine
        ? `L${comment.startLine}–${comment.endLine}`
        : `L${comment.startLine}`;
    return `${file} · ${lines}`;
  }

  openComment(comment: ReviewTrayComment): void {
    this.commentOpen.emit({ path: comment.path, line: comment.startLine });
  }

  publish(): void {
    if (!this.canPublish()) return;
    this.publishing = true;
    const summary = this.publishSummary().trim();
    this.reviewPublish.emit({ summary: summary === '' ? null : summary });
  }

  /** Translation of a failed review request, by its kind and, for a conflict, its action. */
  private errorKey(error: ReviewError): string {
    if (error.kind === 'conflict') {
      return error.action === 'publish'
        ? 'practicalReview.code.review.errors.conflictPublish'
        : 'practicalReview.code.review.errors.conflictSave';
    }
    return `practicalReview.code.review.errors.${error.kind}`;
  }
}
