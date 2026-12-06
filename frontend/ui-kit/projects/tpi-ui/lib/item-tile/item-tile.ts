import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

/** Where an item can be equipped; drives the small marker (a colour and a shape per scope). */
export type ItemScope = 'general' | 'practice' | 'theory' | 'llm';

/** Size of an item tile or slot. `md` is the default; `lg` is 25% (tile) or 20% (slot) larger. */
export type ItemSize = 'md' | 'lg';

/**
 * Inventory tile: projected item art, quantity badge and a scope marker. The marker has a shape
 * per scope (general circle, practice square, theory triangle, llm diamond) as well as a colour.
 */
@Component({
  selector: 'generic-item-tile',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './item-tile.html',
  styleUrl: './item-tile.css',
})
export class GenericItemTile {
  /** Item name used in the accessible name. */
  readonly label = input.required<string>();
  /** Available count of the item; `0` dims the tile. */
  readonly quantity = input(1);
  /** Accessible noun appended after the quantity, e.g. "disponibles". */
  readonly quantityLabel = input('disponibles');
  /** Equipment scope; selects both the corner marker shape and its colour. */
  readonly scope = input<ItemScope>('general');
  /**
   * Translated scope name read after the label, e.g. "alcance práctica", so screen reader users
   * also get the scope. Empty (the default) leaves it out of the accessible name.
   */
  readonly scopeLabel = input('');
  /**
   * Size of the tile. `lg` is 25% larger (65px) and scales the art, the scope marker and the
   * quantity badge with it. The size is a class on the button itself, so a copy of the tile (a drag
   * preview) keeps it.
   */
  readonly size = input<ItemSize>('md');
  /** Whether the tile is currently selected. */
  readonly selected = input(false);
  /** Emits when the tile is activated. */
  readonly picked = output<void>();

  /** Label, scope name when given, and quantity, e.g. "Poción de vida, alcance práctica, 2 disponibles". */
  readonly accessibleName = computed(() =>
    [this.label(), this.scopeLabel(), `${this.quantity()} ${this.quantityLabel()}`]
      .filter(Boolean)
      .join(', '),
  );
}
