/** One section of the XP bar: a criterion or a boost, proportional to the XP earned. */
export interface XpBarSegment {
  /** Unique stable identifier for the segment. */
  readonly id: string;
  /** Accessible human-readable label (e.g. 'Code quality', 'Tests'). */
  readonly label?: string;
  /** Numeric XP value allocated to this segment. */
  readonly value?: number;
  /** Formatted string representation of the value (e.g. '120'). */
  readonly valueText?: string;
  /** Semantic tone ('primary', 'secondary', 'gold', 'success', 'danger') or CSS variable. */
  readonly tone?: string;
  /** Direct CSS color or token (e.g. 'var(--accent-primary)'). */
  readonly color?: string;
  /** Whether the segment is a boost, drawn with striped styling and a `+` sign. */
  readonly striped?: boolean;
  /** Whether this segment is disabled. */
  readonly disabled?: boolean;
  /** Explicit accessible name override for this segment. */
  readonly ariaLabel?: string;
}

/** Component-prefixed alias for {@link XpBarSegment}. */
export type GenericXpBarSegment = XpBarSegment;

/** One group label above the segmented XP bar (e.g. Criteria / Boosts). */
export interface XpBarGroup {
  /** Unique key identifying the group. */
  readonly key: string;
  /** Human-readable label for the group. */
  readonly label: string;
  /** Numeric XP sum for this group. */
  readonly value?: number;
  /** Formatted display text for the group value (e.g. '+70'). */
  readonly valueText?: string;
}

/** Component-prefixed alias for {@link XpBarGroup}. */
export type GenericXpBarGroup = XpBarGroup;

/** Resolved segment model used internally for template rendering and outputs. */
export interface DisplayXpBarSegment extends XpBarSegment {
  /** Guaranteed display label. */
  readonly resolvedLabel: string;
  /** Guaranteed non-negative numeric value. */
  readonly resolvedValue: number;
  /** Guaranteed display string of the value. */
  readonly formattedValue: string;
  /** Resolved CSS color variable or direct color. */
  readonly resolvedColor: string;
  /** Whether the striped boost appearance applies. */
  readonly isBoost: boolean;
  /** Flex-grow ratio used in flexbox layout. */
  readonly flexGrow: number;
}
