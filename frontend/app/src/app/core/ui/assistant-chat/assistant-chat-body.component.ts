import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  model,
  output,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericEmptyState,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../i18n';
import { HelpStepsCarouselComponent } from '../help-steps/help-steps-carousel/help-steps-carousel.component';
import {
  AssistantChatMessage,
  AssistantChatNotice,
  AssistantChatTarget,
} from './assistant-chat.models';

/**
 * What goes under the heading of an assistant panel: the log, the "thinking" line, the failure of
 * the last question and the composer. The floating shell and the course agent's panel both draw
 * it, so a target answered from either place looks and behaves the same. Presentational: the
 * caller owns the conversation.
 *
 * Its host does not draw a box (`display: contents`): the lines belong to the panel around it.
 */
@Component({
  selector: 'app-assistant-chat-body',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericEmptyState,
    GenericTextarea,
    HelpStepsCarouselComponent,
    TPipe,
  ],
  templateUrl: './assistant-chat-body.component.html',
  styleUrl: './assistant-chat-body.component.css',
})
export class AssistantChatBodyComponent {
  /** The target being talked to: its texts, limit and availability. */
  readonly target = input.required<AssistantChatTarget>();
  readonly messages = input<readonly AssistantChatMessage[]>([]);
  /** The question on its way: shown at the end of the log until it is answered. */
  readonly pending = input<string | null>(null);
  readonly sending = input(false);
  readonly notice = input<AssistantChatNotice | null>(null);
  /** The text being written (two-way). */
  readonly draft = model('');
  /** A question was sent: from the button or the Enter key. */
  readonly send = output<void>();

  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  readonly canSend = computed(
    () => !this.sending() && this.target().available && this.draft().trim().length > 0,
  );

  constructor() {
    // The log shows its end: the new answer, or the question while it is awaited.
    effect(() => {
      this.messages();
      this.pending();
      this.afterRender(() => this.scrollToEnd());
    });
  }

  onComposerKeydown(event: KeyboardEvent): void {
    if (event.key !== 'Enter' || event.shiftKey || event.isComposing) return;
    event.preventDefault();
    this.submit();
  }

  submit(): void {
    if (!this.canSend()) return;
    this.send.emit();
    // The composer is disabled while the answer is awaited, which drops its focus: take it back.
    this.afterRender(() => this.focusComposer());
  }

  /** The composer when it takes a question; the log when it is disabled. */
  focusComposer(): void {
    const composer = this.query<HTMLTextAreaElement>('textarea');
    if (composer && !composer.disabled) composer.focus();
    else this.query<HTMLElement>('.assistant-chat-log')?.focus();
  }

  private scrollToEnd(): void {
    const log = this.query<HTMLElement>('.assistant-chat-log');
    if (log) log.scrollTop = log.scrollHeight;
  }

  private afterRender(fn: () => void): void {
    afterNextRender(fn, { injector: this.injector });
  }

  private query<T extends Element>(selector: string): T | null {
    return this.host.nativeElement.querySelector<T>(selector);
  }
}
