import {
  ChangeDetectionStrategy,
  Component,
  afterNextRender,
  booleanAttribute,
  ElementRef,
  inject,
  Injector,
  input,
  output,
  viewChildren,
} from '@angular/core';
import { ArcadeTone } from '../types';
import { GenericChatMessage, GenericChatRoleLabels } from './chat.models';

@Component({
  selector: 'generic-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './chat.html',
  styleUrl: './chat.css',
})
export class GenericChat {
  /** Name shown in the chat header and used in its accessible name. */
  readonly name = input('');
  /** Messages in display order. In editable mode the parent receives every change. */
  readonly messages = input<GenericChatMessage[]>([]);
  /** @deprecated No longer has any effect. */
  readonly tone = input<ArcadeTone>('primary');
  /** Subtitle under the name, e.g. "En línea". */
  readonly status = input('');
  /** Enables the editing controls (add, remove, change role and text of each message). */
  readonly editable = input(false, { transform: booleanAttribute });
  /** Names of the two roles, shown on the role button and in message names. */
  readonly roleLabels = input<GenericChatRoleLabels>({ me: 'You', them: 'Tutor' });
  /** Most messages an editable chat accepts; the add button disables at the limit. */
  readonly maxMessages = input(12);
  /** Text of the add button in editable mode. */
  readonly addLabel = input('Agregar mensaje');
  /** Text of the remove button in editable mode. */
  readonly removeLabel = input('Quitar');
  /** Longest text of one editable message. */
  readonly maxLength = input(2000);
  /** Emits the full list after any edit, add or remove. */
  readonly messagesChange = output<GenericChatMessage[]>();
  /** Emits when a message is added, with its role. */
  readonly messageAdd = output<{ from: 'me' | 'them' }>();
  /** Emits the index of a removed message. */
  readonly messageRemove = output<number>();
  private readonly injector = inject(Injector);
  /** Editable message fields, used to move focus after an add or remove. */
  readonly textareas = viewChildren<ElementRef<HTMLTextAreaElement>>('messageInput');

  addMessage(): void {
    if (!this.editable() || this.messages().length >= this.maxMessages()) return;
    const from = 'them' as const;
    const messages = [...this.messages(), { text: '', from }];
    this.messagesChange.emit(messages);
    this.messageAdd.emit({ from });
    afterNextRender(() => this.textareas().at(-1)?.nativeElement.focus(), {
      injector: this.injector,
    });
  }

  updateMessage(index: number, text: string): void {
    this.messagesChange.emit(
      this.messages().map((message, i) => (i === index ? { ...message, text } : message)),
    );
  }

  toggleRole(index: number): void {
    this.messagesChange.emit(
      this.messages().map((message, i) =>
        i === index ? { ...message, from: message.from === 'me' ? 'them' : 'me' } : message,
      ),
    );
  }

  removeMessage(index: number): void {
    this.messagesChange.emit(this.messages().filter((_, i) => i !== index));
    this.messageRemove.emit(index);
    afterNextRender(
      () =>
        this.textareas()
          .at(Math.max(0, index - 1))
          ?.nativeElement.focus(),
      { injector: this.injector },
    );
  }

  roleLabel(from: GenericChatMessage['from']): string {
    return from === 'me' ? this.roleLabels().me : this.roleLabels().them;
  }
}
