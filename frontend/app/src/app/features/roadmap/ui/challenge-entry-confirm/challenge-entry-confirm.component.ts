import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import {
  GenericBadge,
  GenericButton,
  GenericConfirmModal,
  GenericIcon,
  GenericItemIcon,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { sectionOfRow } from '../../../accounting/data-access/accounting.models';
import type { ItemArt } from '../../../accounting/data-access/item-art';
import type {
  EntryItem,
  EntryRow,
} from '../../data-access/challenge-attempt/challenge-entry-items.service';
import { InventoryLinkComponent } from '../inventory-link/inventory-link.component';

/** Units of the same item, named once with how many go in. */
interface EntryItemGroup {
  name: string;
  art: ItemArt;
  count: number;
}

/**
 * Asks the student to confirm entering a challenge, before the attempt is created, naming the
 * equipped items it would reserve: once in, they are spent by the result. Cancelling never enters;
 * entering without items is a separate, explicit action offered only when there are items.
 * Leaving for the inventory also declines entry, so items can be changed there first.
 * When the inventory could not be read it says so, instead of telling the student they enter
 * without items while the Motor may still reserve some. Equipped items the challenge's rules leave
 * out are listed apart, marked as blocked by the challenge, so the student does not expect them.
 * Equipped items that sit in another row of the backpack are listed apart too, with the row they
 * have to move to (issue #2436): the row, not the item, decides which challenges use it.
 */
@Component({
  selector: 'app-challenge-entry-confirm',
  imports: [
    GenericBadge,
    GenericButton,
    GenericConfirmModal,
    GenericIcon,
    GenericItemIcon,
    InventoryLinkComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <generic-confirm-modal
      [open]="open()"
      [title]="(hasItems() ? 'attemptEntry.title' : 'attemptEntry.noItems.title') | t"
      [message]="message() | t"
      [confirmLabel]="(hasItems() ? 'attemptEntry.confirm' : 'attemptEntry.noItems.confirm') | t"
      [cancelLabel]="'attemptEntry.cancel' | t"
      (confirmed)="confirmed.emit()"
      (cancelled)="cancelled.emit()"
    >
      @if (hasItems()) {
        <div class="group">
          <ul class="items" [attr.aria-label]="'attemptEntry.listLabel' | t">
            @for (group of groups(); track group.name) {
              <li class="item">
                <generic-item-icon
                  [kind]="group.art.kind"
                  [tier]="group.art.tier"
                  [variant]="group.art.variant ?? 'default'"
                  [size]="28"
                />
                <span>{{ group.name }}</span>
                @if (group.count > 1) {
                  <span class="count">{{ 'attemptEntry.count' | t: { count: group.count } }}</span>
                }
              </li>
            }
          </ul>
          <div class="notes">
            <!-- Only when the rules were approximated: with the Motor item policy the list is
                 exactly what the reservation takes. -->
            @if (!exact()) {
              <p>{{ 'attemptEntry.note' | t }}</p>
            }
            <p>{{ 'attemptEntry.unequipHint' | t }}</p>
          </div>
          <generic-button variant="secondary" (click)="enteredWithoutItems.emit()">
            {{ 'attemptEntry.withoutItems' | t }}
          </generic-button>
        </div>
      } @else if (!unknown() && acceptsItems() && otherRowGroups().length === 0) {
        <!-- Only when the challenge takes some item: otherwise equipping is not the way in. With
             items in another row, their own note says where to move them instead. -->
        <div class="notes">
          <p>{{ 'attemptEntry.noItems.inventoryHint' | t }}</p>
        </div>
      }
      @if (blockedGroups().length > 0) {
        <div class="group blocked-group">
          <ul class="items" [attr.aria-label]="'attemptEntry.blocked.listLabel' | t">
            @for (group of blockedGroups(); track group.name) {
              <li class="item blocked">
                <generic-item-icon
                  [kind]="group.art.kind"
                  [tier]="group.art.tier"
                  [variant]="group.art.variant ?? 'default'"
                  [size]="28"
                />
                <!-- The badge sits next to the name, or under it when the name is long. -->
                <span class="blocked-text">
                  <span class="name">
                    {{ group.name }}
                    @if (group.count > 1) {
                      <span class="count">
                        {{ 'attemptEntry.count' | t: { count: group.count } }}
                      </span>
                    }
                  </span>
                  <generic-badge tone="neutral" appearance="outline" size="sm">
                    <generic-icon name="lock" [size]="14" />
                    {{ 'attemptEntry.blocked.badge' | t }}
                  </generic-badge>
                </span>
              </li>
            }
          </ul>
          <div class="notes">
            <p>{{ 'attemptEntry.blocked.note' | t }}</p>
          </div>
        </div>
      }
      @if (otherRowGroups().length > 0) {
        <div class="group blocked-group">
          <ul class="items" [attr.aria-label]="'attemptEntry.otherRow.listLabel' | t">
            @for (group of otherRowGroups(); track group.name) {
              <li class="item blocked">
                <generic-item-icon
                  [kind]="group.art.kind"
                  [tier]="group.art.tier"
                  [variant]="group.art.variant ?? 'default'"
                  [size]="28"
                />
                <span class="blocked-text">
                  <span class="name">
                    {{ group.name }}
                    @if (group.count > 1) {
                      <span class="count">
                        {{ 'attemptEntry.count' | t: { count: group.count } }}
                      </span>
                    }
                  </span>
                  <generic-badge tone="neutral" appearance="outline" size="sm">
                    <generic-icon name="backpack" [size]="14" />
                    {{ 'attemptEntry.otherRow.badge' | t }}
                  </generic-badge>
                </span>
              </li>
            }
          </ul>
          <div class="notes">
            <p>{{ 'attemptEntry.otherRow.note' | t: { row: (rowLabel() | t) } }}</p>
          </div>
        </div>
      }
      <!-- Always there, to unequip items or to equip some before entering. Leaving for the
           inventory declines the entry, so nothing stays waiting for an answer. It opens the
           backpack on the challenge's row, so an item equipped there goes in. -->
      <app-inventory-link [courseId]="courseId()" [row]="row()" (click)="cancelled.emit()" />
    </generic-confirm-modal>
  `,
  styleUrl: './challenge-entry-confirm.component.css',
})
export class ChallengeEntryConfirmComponent {
  /** True while the student has to answer. */
  readonly open = input.required<boolean>();
  /**
   * Units the challenge would reserve; none means the student enters without items, and null
   * that the inventory could not be read.
   */
  readonly items = input.required<readonly EntryItem[] | null>();
  /**
   * Equipped units the challenge's rules leave out (it takes no items, or its node does not allow
   * their effect): they are shown as blocked, stay equipped and are not spent.
   */
  readonly blocked = input<readonly EntryItem[]>([]);
  /**
   * Equipped units in a row of the backpack the challenge does not use, which would go in from
   * the row it uses: they are listed with the row to move them to, and are not spent.
   */
  readonly otherRow = input<readonly EntryItem[]>([]);
  /** Row of the backpack the challenge takes items from; null when it is not known. */
  readonly row = input<EntryRow | null>(null);
  /**
   * Whether the challenge takes some item at all: when it takes none, the hint to equip items in
   * the inventory is not shown, since equipping is not the way in.
   */
  readonly acceptsItems = input(true);
  /**
   * Whether the lists follow the Motor item policy, the rules the reservation applies: the note
   * that the challenge may take fewer items is shown only when they do not.
   */
  readonly exact = input(false);
  /** Cohort id of the course, for the link to the inventory. */
  readonly courseId = input.required<string>();

  /** The student enters with the items. */
  readonly confirmed = output<void>();
  /** The student explicitly chooses to enter without items. Nothing is reserved. */
  readonly enteredWithoutItems = output<void>();
  /** The student does not enter: cancel button, Esc, or leaving for the inventory. */
  readonly cancelled = output<void>();

  protected readonly hasItems = computed(() => (this.items()?.length ?? 0) > 0);
  protected readonly unknown = computed(() => this.items() === null);
  protected readonly message = computed(() =>
    this.hasItems()
      ? 'attemptEntry.message'
      : this.unknown()
        ? 'attemptEntry.unknown.message'
        : this.blocked().length > 0
          ? 'attemptEntry.blocked.message'
          : this.otherRowGroups().length > 0
            ? 'attemptEntry.otherRow.message'
            : 'attemptEntry.noItems.message',
  );

  protected readonly groups = computed(() => groupByName(this.items() ?? []));
  protected readonly blockedGroups = computed(() => groupByName(this.blocked()));
  /**
   * Items in another row; without the challenge's row there is no row to send them to, and a
   * challenge that takes no items has nothing to move them for.
   */
  protected readonly otherRowGroups = computed(() =>
    this.row() && this.acceptsItems() ? groupByName(this.otherRow()) : [],
  );
  /** Name of the challenge's row, as the backpack titles it. */
  protected readonly rowLabel = computed(() => {
    const row = this.row();
    return row ? sectionOfRow(row).labelKey : '';
  });
}

/** Units of the same item, named once with how many there are. */
function groupByName(items: readonly EntryItem[]): EntryItemGroup[] {
  const groups = new Map<string, EntryItemGroup>();
  for (const item of items) {
    const group = groups.get(item.itemName);
    if (group) group.count++;
    else groups.set(item.itemName, { name: item.itemName, art: item.art, count: 1 });
  }
  return [...groups.values()];
}
