import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericModal,
  GenericSkeleton,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { ToastService } from '../../../../../core/services/toast.service';

import { placeholderLabel, promptMarkdown } from '../../data-access/llm-grading-prompt.markdown';
import {
  LlmGradingPrompt,
  prettyJson,
  promptInputView,
} from '../../data-access/llm-grading-prompt.models';
import { LlmGradingRubricService } from '../../data-access/llm-grading-rubric.service';
import { WriteHttpError } from '../../data-access/write-http-error';

/** Where the read of the preview stands. */
type PreviewState = 'idle' | 'loading' | 'ready' | 'empty' | 'failed';

/** Characters of the fingerprint shown to the teacher; the full value travels in the approval. */
const FINGERPRINT_PREVIEW_LENGTH = 12;

/**
 * Pop-up where the creator reads the exact grading prompt of the LLM evaluator and approves it.
 *
 * The backend refuses to activate the LLM evaluator, and to start new LLM attempts, until the
 * creator acknowledged the current version of the prompt. This dialog reads the private preview and
 * shows it as one readable document, in the order the model reads it: the fixed platform rules, the
 * criteria, the private guidance and the data each correction adds, named in plain words instead of
 * `{{…}}` tokens. The text wraps to the width of the dialog, so it never scrolls sideways. It only
 * sends the approval after an explicit action: the teacher ticks that they reviewed it and presses
 * approve, and the version and fingerprint go back exactly as they were read.
 *
 * It reads the preview by itself every time it opens. A prompt that is already approved closes the
 * dialog at once and reports `approved`, and an outdated preview (the rubric changed meanwhile,
 * answered with a `409`) is read again instead of being retried.
 */
@Component({
  selector: 'app-llm-prompt-approval-modal',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericModal,
    GenericSkeleton,
    OverlayFocusDirective,
    TPipe,
  ],
  template: `
    <generic-modal
      size="xl"
      [(open)]="open"
      [dismissable]="!approving()"
      [title]="'llmPromptApproval.title' | t"
      [subtitle]="'llmPromptApproval.subtitle' | t"
      [closeLabel]="'llmPromptApproval.close' | t"
      (closed)="dismiss()"
    >
      <div class="approval" [attr.aria-busy]="state() === 'loading' || approving()">
        @switch (state()) {
          @case ('loading') {
            <generic-skeleton variant="card" [lines]="6" />
          }
          @case ('failed') {
            <generic-callout tone="danger" [title]="'llmPromptApproval.errors.loadTitle' | t">
              <p>{{ 'llmPromptApproval.errors.loadBody' | t }}</p>
              <generic-button action variant="secondary" size="sm" (click)="load()">
                {{ 'llmPromptApproval.errors.retry' | t }}
              </generic-button>
            </generic-callout>
          }
          @case ('empty') {
            <generic-callout tone="warning" [title]="'llmPromptApproval.empty.title' | t">
              <p>{{ 'llmPromptApproval.empty.body' | t }}</p>
            </generic-callout>
          }
          @case ('ready') {
            @if (prompt(); as current) {
              <generic-callout tone="info" [title]="'llmPromptApproval.why.title' | t">
                <p>{{ 'llmPromptApproval.why.body' | t }}</p>
              </generic-callout>

              @if (stale()) {
                <generic-callout tone="warning" [title]="'llmPromptApproval.stale.title' | t">
                  <p>{{ 'llmPromptApproval.stale.body' | t }}</p>
                </generic-callout>
              }

              <p class="identity">
                <generic-badge tone="gold" size="sm" appearance="outline">
                  {{ 'llmPromptApproval.private' | t }}
                </generic-badge>
                <span class="muted">
                  {{ 'llmPromptApproval.template' | t: { version: current.promptTemplateVersion } }}
                </span>
                <span class="muted">
                  {{ 'llmPromptApproval.fingerprint' | t: { value: fingerprint() } }}
                </span>
              </p>

              <p class="muted">{{ 'llmPromptApproval.document.intro' | t }}</p>
              <div
                class="prompt-text"
                role="region"
                tabindex="0"
                [attr.aria-label]="'llmPromptApproval.document.label' | t"
                [textContent]="promptMarkdown()"
              ></div>

              <generic-checkbox
                [label]="'llmPromptApproval.confirm' | t"
                [description]="'llmPromptApproval.confirmHint' | t"
                [disabled]="approving()"
                [(checked)]="reviewed"
              />

              @if (approveError(); as failure) {
                <generic-callout tone="danger" [title]="failure" />
              }
            }
          }
        }
      </div>

      <div footer class="actions">
        <generic-button variant="ghost" [disabled]="approving()" (click)="dismiss()">
          {{ 'llmPromptApproval.later' | t }}
        </generic-button>
        <generic-button variant="primary" [disabled]="!canApprove()" (click)="approve()">
          {{ (approving() ? 'llmPromptApproval.approving' : 'llmPromptApproval.approve') | t }}
        </generic-button>
      </div>
    </generic-modal>
  `,
  styles: `
    :host {
      display: contents;
    }

    .approval {
      display: grid;
      gap: 1rem;
      min-width: 0;
    }

    .identity {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: 0.5rem 0.9rem;
      margin: 0;
    }

    .muted {
      margin: 0;
      color: var(--tpi-text-secondary);
    }

    /* One block of text, as the model reads it: the Markdown wraps to the width of the dialog. */
    .prompt-text {
      min-width: 0;
      padding: 1rem 1.25rem;
      border: 1px solid var(--tpi-border);
      border-radius: var(--tpi-radius-md);
      background: var(--tpi-surface-subtle);
      font-family: var(--font-mono);
      font-size: var(--fs-small);
      line-height: 1.6;
      white-space: pre-wrap;
      overflow-wrap: anywhere;
    }

    .actions {
      display: flex;
      flex-wrap: wrap;
      justify-content: flex-end;
      gap: 0.5rem;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmPromptApprovalModalComponent {
  readonly challengeId = input.required<string>();
  /** Two-way: the parent opens it, and it closes itself on approval or when the teacher leaves. */
  readonly open = model(false);
  /** The prompt in force is approved, whether just now or already before the dialog opened. */
  readonly approved = output<LlmGradingPrompt>();
  /** The teacher left without approving; nothing was written. */
  readonly dismissed = output<void>();

  private readonly service = inject(LlmGradingRubricService);
  private readonly toast = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly state = signal<PreviewState>('idle');
  readonly prompt = signal<LlmGradingPrompt | null>(null);
  /** The teacher ticked that they read it. It resets with every preview that is read. */
  readonly reviewed = signal(false);
  readonly approving = signal(false);
  /** The preview was replaced because the rubric changed while the teacher was reading it. */
  readonly stale = signal(false);
  private readonly failure = signal<string | null>(null);
  /** Set once the dialog reported its outcome, so closing it afterwards says nothing more. */
  private settled = false;

  readonly inputView = computed(() => {
    const current = this.prompt();
    return current ? promptInputView(current.inputJson) : null;
  });
  /** The input as the backend wrote it, for the case its shape is not the one the view reads. */
  readonly inputText = computed(() => prettyJson(this.prompt()?.inputJson ?? ''));

  /**
   * The prompt as one Markdown text, in the order the model reads it. The sections are the ones of
   * the preview; the markers of each attempt are named in plain words instead of `{{…}}` tokens.
   */
  readonly promptMarkdown = computed(() => {
    this.i18n.lang();
    const current = this.prompt();
    return current ? promptMarkdown(current, (key, params) => this.i18n.t(key, params)) : '';
  });
  readonly fingerprint = computed(() =>
    (this.prompt()?.previewSha256 ?? '').slice(0, FINGERPRINT_PREVIEW_LENGTH),
  );
  readonly approveError = this.failure.asReadonly();
  readonly canApprove = computed(
    () => this.state() === 'ready' && !!this.prompt() && this.reviewed() && !this.approving(),
  );

  constructor() {
    // Every opening reads the preview again: it names the version the teacher is about to accept.
    effect(() => {
      if (!this.open()) return;
      untracked(() => {
        this.stale.set(false);
        this.load();
      });
    });
  }

  /** @returns the plain-language meaning of a `{{token}}`, or nothing when it is not a known one */
  placeholderLabel(token: string): string {
    return placeholderLabel(token, (key, params) => this.i18n.t(key, params));
  }

  /** Reads the saved prompt. A prompt that is already approved needs no review. */
  load(): void {
    this.settled = false;
    this.state.set('loading');
    this.reviewed.set(false);
    this.failure.set(null);
    this.service
      .readPrompt(this.challengeId())
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: current => this.previewRead(current),
        error: () => this.state.set('failed'),
      });
  }

  /** Sends the approval of exactly the version and fingerprint on screen. */
  approve(): void {
    const current = this.prompt();
    if (!current || !this.canApprove()) return;
    this.approving.set(true);
    this.failure.set(null);
    this.service
      .approvePrompt(this.challengeId(), {
        rubricVersionId: current.rubricVersionId,
        previewSha256: current.previewSha256,
      })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: approved => {
          this.approving.set(false);
          this.finish(approved);
          this.toast.success(this.i18n.t('llmPromptApproval.approved'));
        },
        error: (error: unknown) => this.approvalRejected(error),
      });
  }

  /** The teacher leaves without approving; the parent keeps showing that approval is pending. */
  dismiss(): void {
    if (this.approving()) return;
    this.open.set(false);
    if (this.settled) return;
    this.settled = true;
    this.dismissed.emit();
  }

  private previewRead(current: LlmGradingPrompt | null): void {
    if (!current) {
      this.prompt.set(null);
      this.state.set('empty');
      return;
    }
    if (current.approvalStatus === 'APPROVED') {
      this.finish(current);
      return;
    }
    this.prompt.set(current);
    this.state.set('ready');
  }

  private finish(approved: LlmGradingPrompt): void {
    this.settled = true;
    this.open.set(false);
    this.approved.emit(approved);
  }

  /**
   * A `409` means the rubric changed after the preview was read: the preview is read again and
   * the teacher reviews the new one, instead of the approval being sent a second time. Any other
   * failure keeps the dialog open so it can be retried.
   */
  private approvalRejected(error: unknown): void {
    this.approving.set(false);
    if (error instanceof WriteHttpError && error.status === 409) {
      this.load();
      this.stale.set(true);
      return;
    }
    this.failure.set(
      this.i18n.t(
        error instanceof WriteHttpError && error.status === 403
          ? 'llmPromptApproval.errors.forbidden'
          : 'llmPromptApproval.errors.approve',
      ),
    );
  }
}
