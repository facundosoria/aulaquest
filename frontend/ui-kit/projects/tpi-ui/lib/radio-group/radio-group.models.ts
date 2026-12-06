import { GenericIconName } from '../icon/icon-names';

export type GenericRadioOptionIcon = { kind: 'image'; src: string } | GenericIconName;

export interface GenericRadioOption {
  value: string;
  label: string;
  description?: string;
  disabled?: boolean;
  icon?: GenericRadioOptionIcon;
  disabledReason?: string;
}
