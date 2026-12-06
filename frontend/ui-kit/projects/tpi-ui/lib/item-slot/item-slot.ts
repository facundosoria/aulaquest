import { ChangeDetectionStrategy, Component, input, output } from '@angular/core';
import type { ItemSize } from '../item-tile/item-tile';

/** Visual state of an equipment slot. */
export type ItemSlotState = 'empty' | 'ready' | 'off' | 'filled';

/**
 * Equipment slot. `ready` highlights a slot that accepts the item being placed,
 * `off` dims one that doesn't; `filled` shows the projected item and a remove button.
 * `readonly` renders a non-interactive glance, `removable=false` drops the remove button.
 */
@Component({
  selector: 'generic-item-slot',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './item-slot.html',
  styleUrl: './item-slot.css',
})
export class GenericItemSlot {
  readonly state = input<ItemSlotState>('empty');
  /**
   * Size of the slot. `lg` is 72px with a 2px border (and a 12px radius under Sober), and scales the
   * plus, the remove button and the projected art with it.
   */
  readonly size = input<ItemSize>('md');
  /** Accessible description, e.g. "Ranura libre de Prácticos". */
  readonly label = input.required<string>();
  /** Accessible label prefix of the remove button. The slot label is appended. */
  readonly removeLabel = input('Sacar:');
  /**
   * Draws the slot as a non-interactive element (`role="img"` with the label): no plus, no
   * remove button, not focusable. A filled slot still shows the projected content.
   */
  readonly readonly = input(false);
  /** Whether a filled slot shows its remove button. When false, `removed` is never emitted. */
  readonly removable = input(true);
  readonly placed = output<void>();
  readonly removed = output<void>();
}
