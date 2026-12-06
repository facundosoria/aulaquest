import {
  afterNextRender,
  afterRenderEffect,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  linkedSignal,
  output,
  Signal,
  untracked,
} from '@angular/core';
import { FormsModule } from '@angular/forms';

import {
  GenericButton,
  GenericCallout,
  GenericChat,
  GenericChatMessage,
  GenericSpinner,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { ChatTokens, MAX_CHAT_MESSAGE_LENGTH } from '../../data-access/chat-stream';

/** Everything the administrator chat of one function shows. */
export interface FunctionChatState {
  /** Selector value of the model being probed. */
  readonly ref: string;
  /** Readable model ("Groq · llama-3.3-70b-versatile"). */
  readonly modelLabel: string;
  /**
   * The conversation and its state are signals: an answer streamed in many deltas only marks this
   * component, not the whole card (and drawer) that holds it.
   */
  readonly messages: Signal<GenericChatMessage[]>;
  readonly sending: Signal<boolean>;
  /** Already translated: the failure is shown as a banner without blocking the panel. */
  readonly error: Signal<string | null>;
  readonly tokens: Signal<ChatTokens | null>;
}

/** One message the administrator sent, with the identity that tells two equal texts apart. */
interface ChatQuestion {
  readonly key: string;
  readonly text: string;
}

/**
 * @param messages the conversation so far
 * @returns the last message the administrator sent, or null when there is none
 */
function lastQuestion(messages: readonly GenericChatMessage[]): ChatQuestion | null {
  for (let index = messages.length - 1; index >= 0; index -= 1) {
    const message = messages[index];
    if (message.from === 'me') {
      return { key: message.id ?? `index-${index}`, text: message.text };
    }
  }
  return null;
}

/**
 * Small administrator chat under one function of "Modelos por función". It only holds the
 * composer; the container registers the model and streams the answer, so this component stays
 * presentational and testable.
 */
@Component({
  selector: 'app-llm-chat-probe',
  imports: [
    FormsModule,
    GenericButton,
    GenericCallout,
    GenericChat,
    GenericSpinner,
    GenericTextarea,
    TPipe,
  ],
  templateUrl: './llm-chat-probe.component.html',
  styleUrl: './llm-chat-probe.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmChatProbeComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  /** The element that scrolls the conversation, found once (see `scrollToLatest`). */
  private scroller: HTMLElement | null = null;

  readonly chat = input.required<FunctionChatState>();

  readonly send = output<string>();
  readonly closeRequested = output<void>();

  readonly maxLength = MAX_CHAT_MESSAGE_LENGTH;

  /**
   * The message being written. It belongs to the model shown, so changing `ref` starts an empty
   * one, and it is only cleared once the container accepted the message (see the constructor):
   * a submit the container ignores keeps the text instead of losing it.
   */
  readonly draft = linkedSignal({
    source: () => this.chat().ref,
    computation: () => '',
  });

  readonly canSend = computed(
    () =>
      !this.chat().sending() &&
      this.draft().trim().length > 0 &&
      this.draft().trim().length <= MAX_CHAT_MESSAGE_LENGTH,
  );

  /** The question already processed, so a stream of deltas does not process it again. */
  private handledQuestion: string | null = null;

  constructor() {
    // The message appears as a question once the container took it: only then the composer is
    // emptied, so a submit that never reached the stream leaves the text where it was. Every
    // delta changes `messages`, so the question is identified by id: writing the same text again
    // while the answer arrives must not make it disappear.
    effect(() => {
      const question = lastQuestion(this.chat().messages());
      if (!question || question.key === this.handledQuestion) {
        return;
      }
      // The question is handled once, whether or not it matched the draft: a later delta must not
      // clear text the administrator wrote again while the answer was arriving.
      this.handledQuestion = question.key;
      if (question.text === untracked(() => this.draft()).trim()) {
        this.draft.set('');
      }
    });

    // The chat opens at the end of the drawer body, far from the button that opened it: take the
    // keyboard to the composer so it can be typed into without tabbing through the whole drawer.
    afterNextRender(() => this.focusComposer());

    // The answer grows below the fold: keep the newest text in view while it streams.
    afterRenderEffect(() => {
      const messages = this.chat().messages();
      const sending = this.chat().sending();
      if (messages.length > 0 || sending) {
        this.scrollToLatest();
      }
    });
  }

  /** Keeps the caret in the composer: sending is not a reason to have to click it again. */
  focusComposer(): void {
    this.host.nativeElement.querySelector<HTMLTextAreaElement>('textarea')?.focus();
  }

  /**
   * The kit's chat scrolls inside a container it does not expose, so that container is found by
   * what it is (the element that actually scrolls) instead of by one of its private class names,
   * which can be renamed without notice and would silence the auto-scroll.
   *
   * It is looked up once and reused: the effect runs on every delta, and measuring the whole
   * subtree and reading its computed styles hundreds of times forces a style and layout recalc.
   */
  private scrollToLatest(): void {
    if (!this.scroller?.isConnected) {
      this.scroller = this.findScroller();
    }
    if (this.scroller) {
      this.scroller.scrollTop = this.scroller.scrollHeight;
    }
  }

  private findScroller(): HTMLElement | null {
    const candidates = this.host.nativeElement.querySelectorAll<HTMLElement>('generic-chat *');
    for (const element of candidates) {
      const overflow = getComputedStyle(element).overflowY;
      if (overflow === 'auto' || overflow === 'scroll') {
        return element;
      }
    }
    return null;
  }

  submit(): void {
    if (!this.canSend()) {
      return;
    }
    this.send.emit(this.draft().trim());
    this.focusComposer();
  }

  /**
   * Enter sends the message. Shift + Enter keeps its native meaning (a line break), and an input
   * method keeps it too: while composing, Enter confirms the composition instead of sending.
   *
   * @param event the keydown that asked to send
   */
  onComposerKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Enter' || event.shiftKey) {
      return;
    }
    // Safari reports the Enter that confirms a composition with `isComposing` false and keyCode 229.
    if (event.isComposing || event.keyCode === 229) {
      return;
    }
    event.preventDefault();
    this.submit();
  }

  /** @returns the translated label of the send action while a reply is in flight */
  readonly sendLabel = computed(() => {
    const sending = this.chat().sending();
    return this.i18n.t(
      sending ? 'admin.llm.functions.chat.sending' : 'admin.llm.functions.chat.send',
    );
  });
}
