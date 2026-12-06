import { GenericStatusTone, LegacyStatusTone } from '../status-icon/status-icon';

/** Kind of toast notification as stored by the service. */
export type GenericToastKind = GenericStatusTone | 'neutral';

/** Tone accepted by `ToastService.show`; the pre-0.5.0 names are still accepted and mapped. */
export type GenericToastTone = GenericToastKind | LegacyStatusTone;

const LEGACY_TOAST: Record<LegacyStatusTone, GenericToastKind> = {
  cyan: 'info',
  gold: 'warning',
  green: 'success',
  red: 'danger',
  neutral: 'neutral',
};

/** Maps a legacy toast tone to the current one; current names pass through. */
export function toToastKind(value: GenericToastTone): GenericToastKind {
  return value in LEGACY_TOAST
    ? LEGACY_TOAST[value as LegacyStatusTone]
    : (value as GenericToastKind);
}

/** Action button of a toast (e.g. "Undo"). */
export interface GenericToastAction {
  /** Visible label of the action button. */
  label: string;
  /** Called when the action is activated; the toast is dismissed afterwards. */
  handler: () => void;
}

/** A toast notification as stored by `ToastService`. */
export interface GenericToastData {
  /** Unique identifier, used to dismiss the toast. */
  id: string;
  /** Text shown to the user. */
  message: string;
  /** Visual tone. */
  tone: GenericToastKind;
  /** Auto-dismiss delay in ms; `0` means it stays until dismissed. */
  duration: number;
  /** Optional bold lead line shown above the message. */
  title?: string;
  /** Optional action button (e.g. "Undo"). */
  action?: GenericToastAction;
  /** Toasts sharing a key are not stacked: a repeat refreshes the existing one. */
  dedupeKey?: string;
}
