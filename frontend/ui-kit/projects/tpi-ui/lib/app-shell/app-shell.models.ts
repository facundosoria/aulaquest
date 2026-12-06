import { GenericIconName } from '../icon/icon-names';

/** One navigation destination in the application shell rail. */
export interface GenericShellItem {
  /** Stable identifier supplied by the consumer. */
  id: string;
  /** Visible label (shown under the icon when collapsed, beside it when expanded). */
  label: string;
  /**
   * Icon displayed for this destination. Any string is accepted so a projected `genericShellItemIcon`
   * template can map it to the consumer's own glyphs; without that template it must be a
   * `GenericIconName`.
   */
  icon: GenericIconName | (string & {});
  /** Optional navigation URL; without it the item renders as a button. */
  href?: string;
}
