import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericIcon,
  GenericIconButton,
  GenericInput,
  GenericSegmented,
  GenericSegmentedOption,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  CHAT_POLL_MAX_OPTIONS,
  CHAT_POLL_MIN_OPTIONS,
  CHAT_POLL_OPTION_MAX_LENGTH,
  CHAT_POLL_QUESTION_MAX_LENGTH,
  ChatPollSelectionMode,
} from '../../data-access/chat.models';

/** What the form hands up: the question, the options without blanks and how many may be picked. */
export interface ChatPollDraft {
  readonly question: string;
  readonly options: readonly string[];
  readonly selectionMode: ChatPollSelectionMode;
}

/**
 * Form above the composer of a course channel to start a poll: the question, two to ten options
 * and whether one or several may be picked. It owns only the draft; the container sends it and
 * says, through `busy` and `error`, how that went.
 */
@Component({
  selector: 'app-chat-poll-composer',
  standalone: true,
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericIcon,
    GenericIconButton,
    GenericInput,
    GenericSegmented,
    TPipe,
  ],
  template: `
    <form
      class="poll-form"
      [attr.aria-label]="'chat.poll.createTitle' | t"
      (submit)="$event.preventDefault(); submit()"
      (keydown.escape)="$event.stopPropagation(); cancelled.emit()"
    >
      <div class="poll-form__title-row">
        <span class="poll-form__name-label">
          {{ 'chat.poll.nameLabel' | t }}
          <span class="poll-form__required" aria-hidden="true">*</span>
        </span>
        <button
          genericIconButton
          size="sm"
          type="button"
          class="poll-form__close"
          [disabled]="busy()"
          [attr.aria-label]="'chat.poll.cancel' | t"
          [attr.title]="'chat.poll.cancel' | t"
          (click)="cancelled.emit()"
        >
          <generic-icon name="close" [size]="16" />
        </button>
      </div>
      <generic-input
        class="poll-form__name-input"
        [label]="'chat.poll.nameLabel' | t"
        [labelHidden]="true"
        [placeholder]="'chat.poll.createTitle' | t"
        [ariaLabel]="'chat.poll.nameLabel' | t"
        [maxlength]="questionMax"
        [required]="true"
        [disabled]="busy()"
        [value]="question()"
        (valueChange)="question.set($event)"
      />
      <div class="poll-form__options" role="group" [attr.aria-label]="'chat.poll.optionsLabel' | t">
        @for (option of options(); track $index; let index = $index) {
          <div class="poll-form__option">
            <generic-input
              [label]="'chat.poll.option' | t: { number: index + 1 }"
              [maxlength]="optionMax"
              [disabled]="busy()"
              [value]="option"
              (valueChange)="setOption(index, $event)"
            />
            @if (options().length > minOptions) {
              <button
                genericIconButton
                size="sm"
                type="button"
                [disabled]="busy()"
                [attr.aria-label]="'chat.poll.removeOption' | t: { number: index + 1 }"
                [attr.title]="'chat.poll.removeOption' | t: { number: index + 1 }"
                (click)="removeOption(index)"
              >
                <generic-icon name="close" [size]="14" />
              </button>
            }
          </div>
        }
      </div>
      <div class="poll-form__mode-row">
        @if (options().length < maxOptions) {
          <button
            genericIconButton
            size="sm"
            type="button"
            class="poll-form__add"
            [disabled]="busy()"
            [attr.aria-label]="'chat.poll.addOption' | t"
            [attr.title]="'chat.poll.addOption' | t"
            (click)="addOption()"
          >
            <generic-icon name="plus" [size]="16" />
          </button>
        }
        <generic-segmented
          class="poll-form__segmented"
          [label]="'chat.poll.modeLabel' | t"
          size="sm"
          [options]="modeOptions()"
          [value]="mode()"
          (valueChange)="setMode($event)"
        />
      </div>
      <div class="poll-form__expand-row">
        <button
          genericButton
          variant="ghost"
          size="sm"
          type="button"
          [disabled]="busy()"
          (click)="expandRequested.emit()"
        >
          {{ 'chat.poll.expand' | t }}
        </button>
      </div>
      @if (error(); as message) {
        <generic-callout tone="danger" [title]="'chat.poll.errorTitle' | t">
          <p>{{ message }}</p>
        </generic-callout>
      }
    </form>
  `,
  styles: `
    :host {
      display: flex;
      flex-direction: column;
    }

    .poll-form {
      display: grid;
      flex: 1 1 auto;
      align-content: start;
      gap: var(--space-2);
      padding: var(--space-2) 0;
      min-height: 0;
      overflow-y: auto;
    }

    .poll-form__title-row {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-2);
    }

    .poll-form__name-label {
      font-weight: 600;
      font-size: var(--fs-small);
      color: var(--text-primary);
    }

    .poll-form__required {
      color: var(--tpi-danger, #ef4444);
    }

    .poll-form__name-input {
      width: 100%;
      min-width: 0;
    }

    .poll-form__close {
      border: 0;
      background: transparent;
      box-shadow: none;
      flex: 0 0 auto;
    }

    .poll-form__options {
      display: grid;
      gap: var(--space-1);
    }

    .poll-form__option {
      display: grid;
      grid-template-columns: minmax(0, 1fr) auto;
      gap: var(--space-1);
      align-items: end;
    }

    .poll-form__mode-row {
      display: flex;
      align-items: flex-end;
      justify-content: flex-end;
      gap: var(--space-2);
      width: 100%;
    }

    .poll-form__segmented {
      flex: 0 1 auto;
      min-width: 0;
      margin-left: auto;
    }

    .poll-form__add {
      flex: 0 0 auto;
    }

    .poll-form__expand-row {
      display: flex;
      justify-content: flex-end;
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatPollComposerComponent {
  private readonly i18n = inject(I18nPort);

  /** True while the poll is being created. */
  readonly busy = input(false);
  /** Why the last attempt failed, already in words for the person. */
  readonly error = input<string | null>(null);

  readonly create = output<ChatPollDraft>();
  readonly cancelled = output<void>();
  /** Kept for API compatibility with host views. */
  readonly expandRequested = output<void>();

  readonly questionMax = CHAT_POLL_QUESTION_MAX_LENGTH;
  readonly optionMax = CHAT_POLL_OPTION_MAX_LENGTH;
  readonly minOptions = CHAT_POLL_MIN_OPTIONS;
  readonly maxOptions = CHAT_POLL_MAX_OPTIONS;

  readonly question = signal('');
  readonly options = signal<readonly string[]>(['', '']);
  readonly mode = signal<ChatPollSelectionMode>('SINGLE');

  readonly modeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    return [
      { value: 'SINGLE', label: this.i18n.t('chat.poll.modeSingle') },
      { value: 'MULTIPLE', label: this.i18n.t('chat.poll.modeMultiple') },
    ];
  });

  /** The options with text, trimmed, as they are sent. */
  private readonly filled = computed(() =>
    this.options()
      .map(option => option.trim())
      .filter(option => option.length > 0),
  );

  readonly valid = computed(
    () =>
      this.question().trim().length > 0 &&
      this.question().trim().length <= CHAT_POLL_QUESTION_MAX_LENGTH &&
      this.filled().length >= CHAT_POLL_MIN_OPTIONS &&
      this.filled().every(option => option.length <= CHAT_POLL_OPTION_MAX_LENGTH),
  );

  setOption(index: number, value: string): void {
    this.options.update(current => current.map((option, at) => (at === index ? value : option)));
  }

  addOption(): void {
    if (this.options().length < CHAT_POLL_MAX_OPTIONS) {
      this.options.update(current => [...current, '']);
    }
  }

  removeOption(index: number): void {
    if (this.options().length > CHAT_POLL_MIN_OPTIONS) {
      this.options.update(current => current.filter((_, at) => at !== index));
    }
  }

  setMode(value: string): void {
    this.mode.set(value === 'MULTIPLE' ? 'MULTIPLE' : 'SINGLE');
  }

  submit(): void {
    if (!this.valid() || this.busy()) return;
    this.create.emit({
      question: this.question().trim(),
      options: this.filled(),
      selectionMode: this.mode(),
    });
  }

  /** Empties the form after the poll was created. */
  reset(): void {
    this.question.set('');
    this.options.set(['', '']);
    this.mode.set('SINGLE');
  }
}
