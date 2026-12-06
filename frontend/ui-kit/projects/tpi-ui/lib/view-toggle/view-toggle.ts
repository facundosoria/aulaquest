import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  input,
  model,
  viewChild,
} from '@angular/core';

/** How a list is laid out. */
export type ViewMode = 'cards' | 'list';

/**
 * Height of the toggle: `compact` is the default 28px button row, `control` matches the 38px
 * height of the form controls (`generic-select`, `generic-search-field`) it sits next to.
 */
export type ViewToggleSize = 'compact' | 'control';

/**
 * Switch between cards and grid (list) layouts for any collection. A WAI-ARIA radio group: one
 * tab stop, and the arrow keys move focus and selection.
 */
@Component({
  selector: 'generic-view-toggle',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './view-toggle.html',
  styleUrl: './view-toggle.css',
})
export class GenericViewToggle {
  /** Current layout (two-way). */
  readonly mode = model<ViewMode>('cards');
  /** Toggle height; use `control` in a toolbar next to 38px form controls. */
  readonly size = input<ViewToggleSize>('compact');
  /** Accessible label for the toggle group. */
  readonly groupLabel = input('Cómo ver la lista');
  /** Visible label of the cards option. */
  readonly cardsLabel = input('Cards');
  /** Tooltip of the cards option. */
  readonly cardsTitle = input('Ver como cards');
  /** Visible label of the list option. */
  readonly listLabel = input('Grilla');
  /** Tooltip of the list option. */
  readonly listTitle = input('Ver como grilla');

  private readonly cardsButton = viewChild.required<ElementRef<HTMLButtonElement>>('cards');
  private readonly listButton = viewChild.required<ElementRef<HTMLButtonElement>>('list');

  /** ArrowLeft/ArrowUp pick cards and ArrowRight/ArrowDown pick list; focus follows selection. */
  onKeydown(event: KeyboardEvent): void {
    // Alt+Arrow is browser history navigation, and Ctrl/Meta+Arrow belong to the browser or OS.
    if (event.altKey || event.ctrlKey || event.metaKey) return;
    if (event.key === 'ArrowLeft' || event.key === 'ArrowUp') {
      event.preventDefault();
      this.mode.set('cards');
      this.cardsButton().nativeElement.focus();
    } else if (event.key === 'ArrowRight' || event.key === 'ArrowDown') {
      event.preventDefault();
      this.mode.set('list');
      this.listButton().nativeElement.focus();
    }
  }
}
