import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { GenericStatusIcon, GenericStatusTone, LegacyStatusTone } from '../status-icon/status-icon';

/** Tone of an inline message; the pre-0.5.0 names are still accepted (`neutral` renders as `info`). */
export type GenericCalloutTone = GenericStatusTone | LegacyStatusTone;

const LEGACY_CALLOUT: Record<LegacyStatusTone, GenericStatusTone> = {
  cyan: 'info',
  gold: 'warning',
  green: 'success',
  red: 'danger',
  neutral: 'info',
};

function toCalloutTone(value: GenericCalloutTone): GenericStatusTone {
  return value in LEGACY_CALLOUT
    ? LEGACY_CALLOUT[value as LegacyStatusTone]
    : (value as GenericStatusTone);
}

/**
 * Inline message (the mock's `.alert`): icon, title, body and an optional projected action
 * (`<generic-button action>`).
 */
@Component({
  selector: 'generic-callout',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './callout.html',
  styleUrl: './callout.css',
  imports: [GenericStatusIcon],
})
export class GenericCallout {
  /** Reduced spacing and inline title/body for notices inside dense surfaces. */
  readonly density = input<'comfortable' | 'compact'>('comfortable');
  /** Sets the border, background and icon colour. */
  readonly tone = input<GenericStatusTone, GenericCalloutTone>('info', {
    transform: toCalloutTone,
  });
  /** Optional bold first line. */
  readonly title = input<string | undefined>(undefined);
  /** Optional semantic heading level for the visible title. */
  readonly titleLevel = input<2 | 3 | 4 | 5 | 6 | undefined>(undefined);
  /**
   * Whether the callout is its own live region (`role="alert"` for `danger`, `role="status"`
   * otherwise). Set it to `false` when the callout sits inside a live region of the host, so the
   * message is announced once instead of twice.
   */
  readonly live = input(true);
}
