import { DestroyRef, Directive, ElementRef, inject, signal } from '@angular/core';

import {
  composerInsertion,
  stripUnsupportedEmoji,
  writeComposerField,
} from '../../data-access/chat-emoji.logic';

/** How long the notice about a removed emoji stays, in milliseconds. */
const NOTICE_MS = 5000;

/**
 * Keeps the text field of a composer to the emojis the chat accepts, whichever way text reaches it:
 * typing and dictation (the `input` event), paste, drop, and the emoji picker (`insert`).
 *
 * Put it on the composer form. It rewrites the field and raises an `input` event, so the owner of
 * the field sees the corrected edit as it would see a keystroke, and it exposes `removed` so the
 * composer can tell the person why a character did not stay.
 */
@Directive({
  selector: '[appChatEmojiComposer]',
  exportAs: 'appChatEmojiComposer',
  standalone: true,
  host: {
    '(input)': 'onInput($event)',
    '(paste)': 'onPaste($event)',
    '(drop)': 'onDrop($event)',
  },
})
export class ChatEmojiComposerDirective {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private clearTimer: ReturnType<typeof setTimeout> | null = null;

  private readonly noticeVisible = signal(false);

  /** True for a few seconds after an emoji the chat does not accept was taken out. */
  readonly removed = this.noticeVisible.asReadonly();

  constructor() {
    inject(DestroyRef).onDestroy(() => this.clearNotice());
  }

  /** Writes a picked emoji at the caret of the field and leaves the focus in it. */
  insert(emoji: string): void {
    const field = this.field();
    if (field === null) {
      return;
    }
    const result = composerInsertion(
      field.value,
      field.selectionStart,
      field.selectionEnd,
      emoji,
      this.limit(field),
    );
    writeComposerField(field, result.text, result.caret);
    field.focus();
  }

  protected onInput(event: Event): void {
    const field = event.target;
    if (!(field instanceof HTMLInputElement)) {
      return;
    }
    const cleaned = stripUnsupportedEmoji(field.value);
    if (!cleaned.removed) {
      return;
    }
    const caret = stripUnsupportedEmoji(field.value.slice(0, field.selectionStart ?? 0)).text
      .length;
    writeComposerField(field, cleaned.text, caret);
    this.showNotice();
  }

  protected onPaste(event: ClipboardEvent): void {
    this.takeIncoming(event, event.clipboardData);
  }

  protected onDrop(event: DragEvent): void {
    this.takeIncoming(event, event.dataTransfer);
  }

  /** Replaces the browser's own insertion with one that has been through the rule. */
  private takeIncoming(event: Event, data: DataTransfer | null): void {
    const field = event.target;
    if (!(field instanceof HTMLInputElement) || data === null) {
      return;
    }
    const incoming = data.getData('text');
    if (incoming === '') {
      return;
    }
    event.preventDefault();
    const result = composerInsertion(
      field.value,
      field.selectionStart,
      field.selectionEnd,
      incoming,
      this.limit(field),
    );
    writeComposerField(field, result.text, result.caret);
    if (result.removed) {
      this.showNotice();
    }
  }

  private field(): HTMLInputElement | null {
    return this.host.nativeElement.querySelector('input');
  }

  /** The field's own limit, so the picker and paste respect what typing already respects. */
  private limit(field: HTMLInputElement): number {
    return field.maxLength >= 0 ? field.maxLength : Number.MAX_SAFE_INTEGER;
  }

  private showNotice(): void {
    this.clearNotice();
    this.noticeVisible.set(true);
    this.clearTimer = setTimeout(() => this.noticeVisible.set(false), NOTICE_MS);
  }

  private clearNotice(): void {
    if (this.clearTimer !== null) {
      clearTimeout(this.clearTimer);
      this.clearTimer = null;
    }
  }
}
