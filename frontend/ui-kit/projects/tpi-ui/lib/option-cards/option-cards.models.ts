import { TemplateRef } from '@angular/core';
import { GenericIconName } from '../icon/icon-names';
import { ItemKind } from '../item-icon/item-icon';
import { Tone } from '../types';

/** One large selectable option, for choices that need an explanation. */
export interface GenericOptionCard {
  value: string;
  title: string;
  description?: string;
  icon?: GenericIconName;
  /** Pixel-art item shown as the card art. Takes precedence over `icon`. */
  item?: ItemKind;
  /** Sprite tier of `item`, clamped by the item icon. */
  itemTier?: number;
  /**
   * Custom art drawn inside the card's art box (same size as `icon`, inherits the card colour via
   * `currentColor`, hidden from assistive technology). Takes precedence over `item` and `icon`.
   */
  art?: TemplateRef<unknown>;
  /** Small label under the description, e.g. the item type. */
  tag?: string;
  /** Colour of the `tag` badge. Defaults to `primary`. */
  tagTone?: Tone;
  /** CSS colour used for the selected border and tint of this card. */
  color?: string;
  /**
   * Keeps the option in the group but unselectable: it gets `aria-disabled="true"`, is skipped by
   * arrow keys and ignores clicks.
   */
  disabled?: boolean;
  /** Why the option is unavailable. Shown under the description when `disabled` is set. */
  disabledReason?: string;
}
