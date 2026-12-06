import { Directive, booleanAttribute, input } from '@angular/core';

/** Offset that puts the bubble on the top-right corner of an icon-sized trigger. */
const CORNER_OFFSET = '-0.375rem';

/**
 * Solid count bubble for unread or pending counters (bell, chat, inboxes). Use it on a
 * `<generic-badge tone="danger" size="sm">`: it repaints the kit's soft danger chip with the
 * kit's own filled danger pair (`--accent-danger-fill` / `--on-accent-danger`, the same pair as
 * the danger button), so it follows the light, dark, sober and colorblind themes and keeps
 * the AA contrast the kit guarantees for that pair. Status chips keep the plain soft badge.
 *
 * With `corner`, the bubble sits on the top-right corner of its nearest positioned ancestor,
 * which must be the icon-sized trigger (give it `position: relative`).
 *
 * Stopgap until the kit ships a solid appearance for GenericBadge (ui-kit#177).
 */
@Directive({
  selector: 'generic-badge[appCountBubble]',
  host: {
    style:
      '--badge-danger-bg: var(--accent-danger-fill); ' +
      '--badge-danger-border: var(--accent-danger-fill); ' +
      '--badge-danger-text: var(--on-accent-danger); ' +
      'font-variant-numeric: tabular-nums;',
    '[style.position]': 'corner() ? "absolute" : null',
    '[style.top]': 'corner() ? cornerOffset : null',
    '[style.right]': 'corner() ? cornerOffset : null',
    '[style.pointer-events]': 'corner() ? "none" : null',
  },
})
export class CountBubbleDirective {
  /** Pins the bubble on the top-right corner of the trigger it decorates. */
  readonly corner = input(false, { transform: booleanAttribute });

  protected readonly cornerOffset = CORNER_OFFSET;
}
