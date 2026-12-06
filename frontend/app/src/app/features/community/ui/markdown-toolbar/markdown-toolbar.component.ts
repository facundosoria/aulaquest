import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterRenderEffect,
  inject,
  input,
  signal,
} from '@angular/core';

import { GenericButtonStyle, GenericTooltip } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { MarkdownCommand, applyMarkdown } from '../../data-access/markdown-format';

interface ToolbarItem {
  command: MarkdownCommand;
  /** Visible glyph; the accessible name comes from the translated label. */
  glyph: string;
  labelKey: string;
}

const SHORTCUTS: Readonly<Record<string, MarkdownCommand>> = {
  b: 'bold',
  i: 'italic',
  k: 'link',
};

/**
 * Formatting toolbar for a Markdown textarea. It edits the textarea found by `textareaId`,
 * tells the form through an `input` event and gives focus and selection back to the textarea.
 * The host wires `handleShortcut` to the textarea `keydown` for Ctrl/Cmd+B, I and K.
 */
@Component({
  selector: 'app-markdown-toolbar',
  standalone: true,
  imports: [GenericButtonStyle, GenericTooltip, TPipe],
  templateUrl: './markdown-toolbar.component.html',
  styleUrl: './markdown-toolbar.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarkdownToolbarComponent {
  /** Id of the textarea this toolbar formats. */
  readonly textareaId = input.required<string>();
  readonly disabled = input(false);

  // TODO(ui-kit#K6): the kit has no format icons yet, so the buttons show letters and symbols.
  protected readonly items: readonly ToolbarItem[] = [
    { command: 'bold', glyph: 'B', labelKey: 'community.richEditor.toolbar.bold' },
    { command: 'italic', glyph: 'I', labelKey: 'community.richEditor.toolbar.italic' },
    { command: 'code', glyph: '</>', labelKey: 'community.richEditor.toolbar.code' },
    { command: 'link', glyph: 'Link', labelKey: 'community.richEditor.toolbar.link' },
    { command: 'list', glyph: '•', labelKey: 'community.richEditor.toolbar.list' },
    { command: 'heading', glyph: 'H', labelKey: 'community.richEditor.toolbar.heading' },
    { command: 'quote', glyph: '"', labelKey: 'community.richEditor.toolbar.quote' },
  ];

  /** Index of the button that holds the single tab stop (roving tabindex). */
  protected readonly activeIndex = signal(0);

  private readonly document = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  constructor() {
    // The kit styles a native button, so its tab stop can be kept in sync with the arrow keys.
    afterRenderEffect(() => {
      const active = this.activeIndex();
      this.buttons(false).forEach((button, index) => (button.tabIndex = index === active ? 0 : -1));
    });
  }

  protected run(command: MarkdownCommand): void {
    const textarea = this.textarea();
    if (!textarea || this.disabled()) return;
    const edit = applyMarkdown(
      textarea.value,
      textarea.selectionStart,
      textarea.selectionEnd,
      command,
    );
    textarea.value = edit.value;
    // The kit textarea listens to `input`, so the parent signal follows the new text.
    textarea.dispatchEvent(new Event('input', { bubbles: true }));
    textarea.focus();
    textarea.setSelectionRange(edit.selectionStart, edit.selectionEnd);
  }

  /** Ctrl/Cmd+B, I, K on the textarea, and Alt+F10 to reach the toolbar. */
  handleShortcut(event: KeyboardEvent): void {
    if (this.disabled()) return;
    if (event.altKey && event.key === 'F10') {
      event.preventDefault();
      this.focusButton(this.activeIndex());
      return;
    }
    if (!(event.ctrlKey || event.metaKey) || event.altKey || event.shiftKey) return;
    const command = SHORTCUTS[event.key.toLowerCase()];
    if (!command) return;
    event.preventDefault();
    this.run(command);
  }

  protected onKeydown(event: KeyboardEvent): void {
    const buttons = this.buttons(true);
    const current = buttons.indexOf(this.document.activeElement as HTMLButtonElement);
    const last = buttons.length - 1;
    let target: number | undefined;
    if (event.key === 'ArrowRight') target = current >= last ? 0 : current + 1;
    else if (event.key === 'ArrowLeft') target = current <= 0 ? last : current - 1;
    else if (event.key === 'Home') target = 0;
    else if (event.key === 'End') target = last;
    else if (event.key === 'Escape') {
      event.preventDefault();
      // Escape only leaves the bar: a host that cancels on Escape (the comment composer) must not.
      event.stopPropagation();
      this.textarea()?.focus();
      return;
    }
    if (target === undefined || last < 0) return;
    event.preventDefault();
    buttons[target].focus();
  }

  protected onFocusin(event: FocusEvent): void {
    const index = this.buttons(false).indexOf(event.target as HTMLButtonElement);
    if (index >= 0) this.activeIndex.set(index);
  }

  private focusButton(index: number): void {
    const all = this.buttons(false);
    (all[index]?.disabled ? this.buttons(true)[0] : all[index])?.focus();
  }

  private buttons(onlyEnabled: boolean): HTMLButtonElement[] {
    return Array.from(this.host.nativeElement.querySelectorAll<HTMLButtonElement>('button')).filter(
      button => !onlyEnabled || !button.disabled,
    );
  }

  private textarea(): HTMLTextAreaElement | null {
    return this.document.getElementById(this.textareaId()) as HTMLTextAreaElement | null;
  }
}
