import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  HostListener,
  booleanAttribute,
  inject,
  input,
  model,
  viewChild,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';

/** Display-only identity supplied to the account disclosure. */
export interface GenericAccountUser {
  /** Full display name. */
  name: string;
  /** Human-readable role. */
  role: string;
  /** Initials used when no image is available. */
  initials: string;
  /** Optional image URL supplied by the consuming application. */
  avatarUrl?: string;
}

/** Account disclosure with projected menu actions and focus-safe dismissal. */
@Component({
  selector: 'generic-account-menu',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './account-menu.html',
  styleUrl: './account-menu.css',
  host: { '[class.compact]': 'compact()' },
})
export class GenericAccountMenu {
  private readonly host = inject(ElementRef<HTMLElement>);
  private readonly trigger = viewChild<ElementRef<HTMLButtonElement>>('trigger');

  /** Identity shown in the trigger. */
  readonly user = input.required<GenericAccountUser>();
  /**
   * Shows only the avatar, e.g. in a `generic-topbar`. The name and role stay available to
   * assistive technology as the button's name.
   */
  readonly compact = input(false, { transform: booleanAttribute });
  /** Two-way disclosure state. */
  readonly open = model(false);
  /** Stable ID of the projected menu panel. */
  readonly menuId = uniqueId('generic-account-menu');

  /** Toggles the projected menu panel. */
  toggle(): void {
    this.open.update(value => !value);
  }

  /** Closes on Escape and restores focus to the trigger. */
  @HostListener('document:keydown', ['$event'])
  onEscape(event: KeyboardEvent): void {
    if (!this.open() || event.key !== 'Escape') return;
    event.preventDefault();
    this.open.set(false);
    this.trigger()?.nativeElement.focus();
  }

  /** Closes when a pointer interaction happens outside the disclosure. */
  @HostListener('document:pointerdown', ['$event'])
  onOutsidePointer(event: PointerEvent): void {
    if (this.open() && !this.host.nativeElement.contains(event.target as Node)) {
      this.open.set(false);
    }
  }

  /**
   * Closes when focus moves (e.g. via Tab) to an element outside the disclosure.
   * A null `relatedTarget` is ignored: Safari and Firefox on macOS leave it null when a
   * mousedown lands on a non-text-input element (e.g. a `<button>`) inside the panel, which
   * would otherwise close the menu before the click fires. Outside-pointer and Escape
   * handling already cover dismissal for those cases.
   */
  @HostListener('focusout', ['$event'])
  onFocusOut(event: FocusEvent): void {
    const next = event.relatedTarget as Node | null;
    if (this.open() && next && !this.host.nativeElement.contains(next)) {
      this.open.set(false);
    }
  }
}
