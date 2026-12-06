import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterNextRender,
  inject,
  input,
  output,
} from '@angular/core';

import { GenericButtonStyle, GenericMenuItem } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';

/** Compose institutional actions at the worktree's context position. */
@Component({
  selector: 'app-authoring-context-menu',
  imports: [GenericButtonStyle, TPipe],
  host: {
    '(keydown)': 'onKeydown($event)',
    '(document:pointerdown)': 'onOutsidePointer($event)',
  },
  template: `
    <!-- UI kit extension draft: docs/design/ui-kit-authoring-extensions.md -->
    <div role="menu" [attr.aria-label]="'practicalAuthoringV2.contextActions' | t">
      @for (item of items(); track item.id) {
        <button
          genericButton
          variant="quiet"
          size="sm"
          type="button"
          role="menuitem"
          [destructive]="item.danger ?? false"
          [disabled]="item.disabled ?? false"
          (click)="picked.emit(item.id)"
        >
          {{ item.label }}
        </button>
      }
    </div>
  `,
  styleUrls: ['./authoring-context-menu.component.css'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuthoringContextMenuComponent {
  readonly items = input.required<GenericMenuItem[]>();
  readonly picked = output<string>();
  readonly dismissed = output<void>();
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  constructor() {
    afterNextRender(() => {
      this.menuButtons()[0]?.focus();
    });
  }

  onOutsidePointer(event: PointerEvent): void {
    if (event.target instanceof Node && !this.host.nativeElement.contains(event.target)) {
      this.dismissed.emit();
    }
  }
  onKeydown(event: KeyboardEvent): void {
    if (event.key === 'Escape' || event.key === 'Tab') {
      if (event.key === 'Escape') event.preventDefault();
      this.dismissed.emit();
      return;
    }
    const buttons = this.menuButtons();
    const index = buttons.findIndex(button => button === document.activeElement);
    const next =
      event.key === 'ArrowDown'
        ? (index + 1) % buttons.length
        : event.key === 'ArrowUp'
          ? (index - 1 + buttons.length) % buttons.length
          : event.key === 'Home'
            ? 0
            : event.key === 'End'
              ? buttons.length - 1
              : -1;
    if (next < 0) return;
    event.preventDefault();
    buttons[next]?.focus();
  }
  private menuButtons(): HTMLButtonElement[] {
    return Array.from(
      this.host.nativeElement.querySelectorAll<HTMLButtonElement>(
        '[role="menuitem"]:not(:disabled)',
      ),
    );
  }
}
