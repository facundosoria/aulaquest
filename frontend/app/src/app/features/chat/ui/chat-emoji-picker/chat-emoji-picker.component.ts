import { ChangeDetectionStrategy, Component, input, model, output, signal } from '@angular/core';

import { GenericButtonStyle, GenericPopover } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import {
  CHAT_EMOJI_GROUPS,
  ChatEmojiGroupId,
  displayEmoji,
} from '../../data-access/chat-emoji.catalog';

/** One emoji of the picker, with its place in the whole list and the range of its group. */
interface EmojiCell {
  readonly display: string;
  readonly index: number;
  readonly groupStart: number;
  readonly groupEnd: number;
}

/** One named block of the picker. */
interface EmojiGroupView {
  readonly id: ChatEmojiGroupId;
  readonly cells: readonly EmojiCell[];
}

/** Emojis per row of the grid; the arrow keys move by this much up and down. */
const COLUMNS = 9;

/** How far each arrow key moves the focus along the list. */
const ARROW_STEP: Readonly<Record<string, number>> = {
  ArrowRight: 1,
  ArrowLeft: -1,
  ArrowDown: COLUMNS,
  ArrowUp: -COLUMNS,
};

/** Lays the agreed list out as the picker shows it, numbering every emoji once. */
function buildGroups(): readonly EmojiGroupView[] {
  let next = 0;
  return CHAT_EMOJI_GROUPS.map(group => {
    const groupStart = next;
    const groupEnd = groupStart + group.emojis.length - 1;
    const cells = group.emojis.map((emoji, offset) => ({
      display: displayEmoji(emoji),
      index: groupStart + offset,
      groupStart,
      groupEnd,
    }));
    next = groupEnd + 1;
    return { id: group.id, cells };
  });
}

/**
 * Inline emoji picker for chat. Renders inside the chat composer/dropdown so it stays within the
 * chat panel. Arrow keys walk the grid, Enter/Space picks, Escape closes.
 */
@Component({
  selector: 'app-chat-emoji-picker',
  standalone: true,
  imports: [GenericButtonStyle, GenericPopover, TPipe],
  template: `
    <generic-popover
      [triggerLabel]="'chat.emoji.trigger' | t"
      [panelLabel]="'chat.emoji.panel' | t"
      [open]="open()"
      (openChange)="open.set($event)"
      (opened)="onOpened()"
      placement="top"
      alignment="start"
      triggerAppearance="ghost-icon"
      [disabled]="disabled()"
      [width]="360"
    >
      <span popoverTrigger class="emoji-trigger-content" aria-hidden="true">&#128578;</span>
      <div class="picker" [attr.aria-label]="'chat.emoji.panel' | t">
        @for (group of groups; track group.id) {
          <div class="group" role="group" [attr.aria-label]="'chat.emoji.groups.' + group.id | t">
            <p class="group-title" aria-hidden="true">
              {{ 'chat.emoji.groups.' + group.id | t }}
            </p>
            <div class="grid">
              @for (cell of group.cells; track cell.index) {
                <button
                  genericButton
                  variant="quiet"
                  size="sm"
                  type="button"
                  class="cell"
                  [attr.tabindex]="cell.index === active() ? 0 : -1"
                  (click)="pick(cell.display)"
                  (keydown)="onCellKeydown($event, cell)"
                >
                  {{ cell.display }}
                </button>
              }
            </div>
          </div>
        }
      </div>
    </generic-popover>
  `,
  styleUrl: './chat-emoji-picker.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChatEmojiPickerComponent {
  /** True while the composer cannot take text, so it cannot take an emoji either. */
  readonly disabled = input(false);

  /** Whether the picker panel is open. */
  readonly open = model(false);

  /** An emoji of the agreed list, in the form that renders as an emoji. */
  readonly emojiSelected = output<string>();

  /** The emoji that holds the single tab stop of the grid. */
  protected readonly active = signal(0);

  protected readonly groups = buildGroups();

  protected onOpened(): void {
    this.active.set(0);
    queueMicrotask(() => this.focusActiveCell());
  }

  private focusActiveCell(): void {
    const panel = document.querySelector<HTMLElement>('.picker');
    const cells = panel ? Array.from(panel.querySelectorAll<HTMLButtonElement>('.cell')) : [];
    cells[this.active()]?.focus();
  }

  /** Hands the emoji up and closes. */
  protected pick(display: string): void {
    this.emojiSelected.emit(display);
    this.open.set(false);
  }

  protected onCellKeydown(event: KeyboardEvent, cell: EmojiCell): void {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      this.pick(cell.display);
      return;
    }
    this.moveWithinGroup(event, cell);
  }

  /**
   * Walks the grid with the arrow keys, keeping the focus inside the emoji's own group.
   */
  private moveWithinGroup(event: KeyboardEvent, cell: EmojiCell): void {
    const step = ARROW_STEP[event.key];
    if (step === undefined || !this.open()) {
      return;
    }
    event.preventDefault();
    const target = Math.min(Math.max(cell.index + step, cell.groupStart), cell.groupEnd);
    this.active.set(target);
    const picker = (event.currentTarget as HTMLElement | null)?.closest('.picker');
    picker?.querySelectorAll<HTMLButtonElement>('.cell')[target]?.focus();
  }
}
