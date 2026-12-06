import { ArcadeSize } from '../types';

/** One option of a segmented control. */
export interface GenericSegmentedOption {
  value: string;
  label: string;
  /** Optional count shown next to the label. Kept for compatibility: the kit standard is options without a count. */
  count?: number;
  disabled?: boolean;
}

/**
 * Size of a `generic-segmented`: `sm` and `md` (default) are compact button rows, `lg` is kept for
 * `ArcadeSize` compatibility, and `control` matches the 38px outer height of form controls
 * (`generic-input`, `generic-select`) so they align on the same row.
 */
export type GenericSegmentedSize = ArcadeSize | 'control';

/** Fill applied to the selected option of a `generic-segmented`. */
export type GenericSegmentedTone = 'default' | 'primary';
