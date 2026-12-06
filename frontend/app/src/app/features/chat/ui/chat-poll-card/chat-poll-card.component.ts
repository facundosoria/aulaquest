import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import { GenericBadge, GenericButtonStyle, GenericConfirmModal } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { ChatPoll } from '../../data-access/chat.models';

let nextPollCardId = 0;

/**
 * A poll inside its chat line: the question, the options with their votes and, while it is open,
 * the vote form. A single-choice poll takes one option (radio group), a multiple one up to
 * `maxSelections` (checkboxes). Voting again replaces the previous vote. Each result says its count
 * and share in text, so the bars are never the only cue.
 */
@Component({
  selector: 'app-chat-poll-card',
  standalone: true,
  imports: [GenericBadge, GenericButtonStyle, GenericConfirmModal, TPipe],
  template: `
    <section class="poll" [attr.aria-labelledby]="questionId">
      <header class="poll__head">
        <h3 class="poll__question" [id]="questionId">{{ poll().question }}</h3>
        @if (closed()) {
          <generic-badge tone="neutral" appearance="outline" size="sm">
            {{ 'chat.poll.closed' | t }}
          </generic-badge>
        }
      </header>

      <ul class="poll__options" [attr.aria-label]="poll().question">
        @for (option of poll().options; track option.optionId; let index = $index) {
          <li class="poll__option" [attr.data-tone]="index % 6">
            <div class="poll__option-top">
              @if (!closed()) {
                @if (poll().selectionMode === 'SINGLE') {
                  <!-- ui-kit#149: GenericRadioGroup is one fieldset, so the vote cannot sit beside its bar -->
                  <input
                    class="poll__choice"
                    type="radio"
                    [name]="questionId + '-options'"
                    [checked]="selection()[0] === option.optionId"
                    [disabled]="busy()"
                    [attr.aria-label]="option.text"
                    (change)="pickSingle(option.optionId)"
                  />
                } @else {
                  <!-- ui-kit#149: GenericCheckbox draws its own row, so the vote cannot sit beside its bar -->
                  <input
                    class="poll__choice"
                    type="checkbox"
                    [checked]="selection().includes(option.optionId)"
                    [disabled]="busy() || (!selection().includes(option.optionId) && full())"
                    [attr.aria-label]="option.text"
                    (change)="toggle(option.optionId, $any($event.target).checked)"
                  />
                }
              }
              <span class="poll__label">
                {{ option.text }}
                @if (poll().myOptionIds.includes(option.optionId)) {
                  <generic-badge tone="primary" appearance="solid" size="sm">
                    {{ 'chat.poll.yourVote' | t }}
                  </generic-badge>
                }
              </span>
              <span class="poll__count">{{ resultText(option.votes) }}</span>
            </div>
            <span class="poll__meter" aria-hidden="true">
              <span class="poll__fill" [style.width.%]="share(option.votes)"></span>
            </span>
          </li>
        }
      </ul>

      @if (!closed()) {
        <div class="poll__actions">
          <button
            genericButton
            size="sm"
            class="poll__vote"
            type="button"
            [disabled]="!canVote()"
            (click)="vote.emit(selection())"
          >
            {{
              (busy()
                ? 'chat.poll.voting'
                : poll().myOptionIds.length > 0
                  ? 'chat.poll.changeVote'
                  : 'chat.poll.vote'
              ) | t
            }}
          </button>
          @if (poll().canClose) {
            <button
              genericButton
              variant="ghost"
              size="sm"
              class="poll__close"
              type="button"
              [disabled]="busy()"
              (click)="confirmingClose.set(true)"
            >
              {{ 'chat.poll.close' | t }}
            </button>
          }
        </div>
      }

      <!-- Closing ends the voting for everyone and cannot be undone. -->
      <generic-confirm-modal
        [open]="confirmingClose()"
        [destructive]="true"
        [title]="'chat.poll.closeConfirm.title' | t"
        [message]="'chat.poll.closeConfirm.message' | t"
        [confirmLabel]="'chat.poll.closeConfirm.confirm' | t"
        [cancelLabel]="'common.actions.cancel' | t"
        (confirmed)="confirmClose()"
        (cancelled)="confirmingClose.set(false)"
      />
    </section>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }

    .poll {
      /* The bubble is light in both themes (ui-kit#253: no kit token stays dark on a light fill). */
      --poll-ink: #111;

      display: grid;
      gap: var(--space-2);
      min-width: 0;
      color: var(--poll-ink);
    }

    .poll__head {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: var(--space-2);
    }

    .poll__question {
      margin: 0;
      color: var(--poll-ink);
      font-size: var(--fs-body);
      overflow-wrap: anywhere;
    }

    .poll__options {
      display: grid;
      gap: var(--space-1);
      margin: 0;
      padding: 0;
      list-style: none;
    }

    .poll__option {
      display: flex;
      flex-direction: column;
      gap: var(--space-1);
      padding: var(--space-2) var(--space-3);
      border-radius: var(--radius-md, 0.5rem);
      background: color-mix(in srgb, var(--poll-tone, var(--tpi-primary)) 8%, transparent);
      min-width: 0;
      transition: background 0.2s ease;
    }

    .poll__option:hover {
      background: color-mix(in srgb, var(--poll-tone, var(--tpi-primary)) 14%, transparent);
    }

    .poll__option-top {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      min-width: 0;
    }

    .poll__count {
      flex-shrink: 0;
      margin-left: auto;
      text-align: right;
      color: color-mix(in srgb, var(--poll-ink) 60%, transparent);
      font-size: var(--fs-micro);
      font-variant-numeric: tabular-nums;
      white-space: nowrap;
    }

    .poll__choice {
      flex-shrink: 0;
      width: 1rem;
      height: 1rem;
      margin: 0;
      padding: 0;
      border: 0;
      background: transparent;
      accent-color: var(--poll-tone, var(--tpi-primary));
      cursor: pointer;
    }

    .poll__choice:disabled {
      cursor: not-allowed;
    }

    .poll__label {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--space-1);
      flex: 1;
      min-width: 0;
      overflow-wrap: anywhere;
      font-size: var(--fs-body);
    }

    .poll__meter {
      height: 0.625rem;
      overflow: hidden;
      border-radius: 999px;
      background: color-mix(in srgb, var(--poll-ink) 12%, transparent);
    }

    .poll__fill {
      display: block;
      height: 100%;
      border-radius: inherit;
      background: var(--poll-tone, var(--tpi-primary));
      transition: width 0.35s ease;
    }

    .poll__option[data-tone='0'] {
      --poll-tone: #38bdf8;
    }
    .poll__option[data-tone='1'] {
      --poll-tone: #f59e0b;
    }
    .poll__option[data-tone='2'] {
      --poll-tone: #a78bfa;
    }
    .poll__option[data-tone='3'] {
      --poll-tone: #34d399;
    }
    .poll__option[data-tone='4'] {
      --poll-tone: #fb7185;
    }
    .poll__option[data-tone='5'] {
      --poll-tone: #facc15;
    }

    /* The small kit button leaves 12px at each side, which is tight on the bubble. */
    button.poll__vote,
    button.poll__close {
      padding-inline: var(--space-4);
    }

    /* A disabled kit button fades to a pale fill that vanishes on the light bubble: keep it readable. */
    button.poll__vote:disabled {
      border-color: transparent;
      background: color-mix(in srgb, var(--accent-primary, var(--tpi-primary)) 35%, white);
      color: var(--poll-ink);
      cursor: not-allowed;
      opacity: 1;
    }

    /* The ghost kit button writes light text, which vanishes on the light bubble. */
    button.poll__close {
      border-color: color-mix(in srgb, var(--poll-ink) 55%, transparent);
      color: var(--poll-ink);
    }

    button.poll__close:hover:not(:disabled) {
      background: color-mix(in srgb, var(--poll-ink) 10%, transparent);
    }

    button.poll__close:disabled {
      cursor: not-allowed;
      opacity: 0.6;
    }

    .poll__actions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatPollCardComponent {
  private readonly i18n = inject(I18nPort);

  readonly poll = input.required<ChatPoll>();
  /** True while a vote or a close of this poll is in flight. */
  readonly busy = input(false);

  /** The options picked, replacing any previous vote. */
  readonly vote = output<readonly string[]>();
  /** The creator or the staff closed the poll. */
  readonly closePoll = output<void>();
  /** The confirmation that precedes closing is open. */
  protected readonly confirmingClose = signal(false);

  protected confirmClose(): void {
    this.confirmingClose.set(false);
    this.closePoll.emit();
  }

  readonly questionId = `chat-poll-${nextPollCardId++}`;

  /** What the form has checked: the viewer's vote until they change it. */
  readonly selection = linkedSignal<readonly string[]>(() => this.poll().myOptionIds);

  readonly closed = computed(() => this.poll().status === 'CLOSED');

  /** A multiple-choice poll took as many options as it allows. */
  readonly full = computed(() => this.selection().length >= this.poll().maxSelections);

  /** A valid choice that differs from the vote already counted. */
  readonly canVote = computed(() => {
    const picked = this.selection();
    const poll = this.poll();
    if (this.busy() || this.closed() || picked.length === 0) return false;
    if (poll.selectionMode === 'SINGLE' && picked.length !== 1) return false;
    if (picked.length > poll.maxSelections) return false;
    const mine = new Set(poll.myOptionIds);
    return picked.length !== mine.size || picked.some(id => !mine.has(id));
  });

  pickSingle(optionId: string | undefined): void {
    this.selection.set(optionId ? [optionId] : []);
  }

  toggle(optionId: string, checked: boolean): void {
    this.selection.update(current => {
      const without = current.filter(id => id !== optionId);
      return checked ? [...without, optionId] : without;
    });
  }

  /** "3 votos (60 %)": the count and the share, readable without the bar. */
  resultText(votes: number): string {
    return this.i18n.t('chat.poll.result', { count: votes, percent: this.share(votes) });
  }

  /** Share of the votes, from 0 to 100. An empty poll draws no fill. */
  share(votes: number): number {
    const total = this.poll().totalVoters;
    return total > 0 ? Math.round((votes / total) * 100) : 0;
  }
}
