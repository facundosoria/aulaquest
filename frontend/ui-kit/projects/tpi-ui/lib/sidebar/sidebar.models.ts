import { GenericIconName } from '../icon/icon-names';

/** One navigation destination in the application sidebar. */
export interface GenericSidebarItem {
  /** Stable identifier supplied by the consumer. */
  id: string;
  /** Navigation URL. */
  path: string;
  /** Visible or screen-reader label. */
  label: string;
  /** Icon displayed for this destination. */
  icon: GenericIconName;
  /** Optional notification count. */
  count?: number;
}
