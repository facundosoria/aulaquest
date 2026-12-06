import { GenericIconName } from '../icon/icon-names';

export interface GenericTabItem {
  id: string;
  label: string;
  disabled?: boolean;
  icon?: GenericIconName;
  /** Optional count shown after the label. Kept for compatibility: the kit standard is tabs without a count. */
  count?: number;
}
