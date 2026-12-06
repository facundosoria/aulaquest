import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  OnChanges,
  OnInit,
  SimpleChanges,
  afterRenderEffect,
  booleanAttribute,
  computed,
  inject,
  input,
  model,
  numberAttribute,
  signal,
  viewChild,
} from '@angular/core';
import { uniqueId } from '../a11y/ids';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';

/**
 * Collapsible section that follows the WAI-ARIA disclosure pattern: the title is a button inside
 * a heading, with `aria-expanded` and `aria-controls`, and the content is the element it controls.
 * The content has no `region` role: a page with a section per unit would list as many landmarks.
 * Closed, it shows a one-line summary under the title (beside it in `compact` density, where it
 * is the first thing to be truncated); the optional count stays visible next to the chevron.
 * Clicking the title, or any empty part of the header, toggles the section; whatever is projected
 * into a slot (controls, but also plain statistics and badges) keeps its own pointer events and
 * does not.
 *
 * The header has projection slots selected by attribute, placed next to the title button and never
 * inside it, so interactive controls are exposed to assistive technologies as separate controls;
 * everything else is the expanded content:
 * - `disclosureLead`: before the order and title, e.g. a drag affordance.
 * - `disclosureBadges`: next to the title, e.g. status badges.
 * - `disclosureStats`: after the badges, e.g. summary statistics.
 * - `disclosureActions`: at the end, before the chevron, e.g. an actions menu.
 *
 * Closed content uses `hidden="until-found"` where the browser supports it, so find-in-page opens
 * the section when it matches. With `previewLines`, closed content stays visible but clipped to
 * that many lines, and a "more / less" button under it appears only when the content overflows.
 *
 * @example
 * ```html
 * <generic-disclosure title="Unit 1" [order]="1" [(open)]="open">
 *   <span disclosureLead><generic-icon name="sort" [size]="16" /></span>
 *   <generic-badge disclosureBadges tone="success">Published</generic-badge>
 *   <span disclosureStats>6 challenges</span>
 *   <generic-dropdown disclosureActions iconOnly label="Unit 1 actions" [items]="menu" />
 *   <p>Expanded content</p>
 * </generic-disclosure>
 * ```
 */
@Component({
  selector: 'generic-disclosure',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, NgTemplateOutlet],
  templateUrl: './disclosure.html',
  styleUrl: './disclosure.css',
  host: { '[class.is-fill]': 'fill()' },
})
export class GenericDisclosure implements OnChanges, OnInit {
  private readonly uid = uniqueId('generic-disclosure');
  /** Id of the title button. */
  readonly buttonId = `${this.uid}-button`;
  /** Id of the title text, which is the button's whole accessible name: it never changes. */
  readonly titleId = `${this.uid}-title`;
  /** Id of the one-line summary, which describes the button only while the section is closed. */
  readonly summaryId = `${this.uid}-summary`;
  /** Id of the content, referenced by the button's `aria-controls`. */
  readonly bodyId = `${this.uid}-body`;

  /** Visible heading of the disclosure section. */
  readonly title = input.required<string>();
  /** Optional icon in an accent tile before the title, e.g. `book` for a course. */
  readonly icon = input<GenericIconName | null>(null);
  /**
   * Draws the section without a card: just a divider below it. For stacks of sections inside a
   * page (course units, form sections), where a card per section would weigh too much.
   */
  readonly flush = input(false, { transform: booleanAttribute });
  /** Position of the section, shown as a numeric chip before the title (tabular figures). */
  readonly order = input<number | undefined>(undefined);
  /** Shown only while closed: under the title, or beside it in `compact` density. */
  readonly summary = input('');
  /** Optional numeric badge shown on the right side of the header next to the chevron. */
  readonly count = input<number | undefined>(undefined);
  /**
   * Stretches the host and its inner section to the height of the grid or flex cell it sits in,
   * so the last section of a column ends level with its neighbour. Off by default.
   */
  readonly fill = input(false, { transform: booleanAttribute });
  /**
   * `'compact'` makes the header one tight line: smaller padding, a smaller title (body size, or
   * the small heading size in arcade) and the closed summary beside the title instead of under it.
   * A long title or summary ends in an ellipsis and keeps its full text in the native `title`
   * (the button's accessible name and description are unchanged); the summary shrinks first.
   * Slots, the `aria-expanded` button and the 28px chevron are unchanged. Badges and statistics
   * wrap on a narrow header, so the title keeps a readable width and nothing overlaps the count,
   * the actions or the chevron.
   */
  readonly density = input<'comfortable' | 'compact'>('comfortable');
  /** Open state (two-way). */
  readonly open = model(false);
  /**
   * Whether the person can fold and unfold the section. Default `true`. When `false` the content
   * is always shown, the title is plain text inside the heading (no button, no `aria-expanded`,
   * no chevron) and nothing announces an action that does not exist. `open` is kept, so turning
   * it back on restores the state the person left.
   */
  readonly collapsible = input(true, { transform: booleanAttribute });
  /**
   * Optional initial state of an uncontrolled collapsible section. Omit to start closed; `true`
   * starts open and `false` starts closed. A supplied `open` input always takes precedence, and
   * subsequent state is controlled by `open` / `openChange` as usual.
   */
  readonly initiallyOpen = input<boolean | undefined>(undefined, {
    transform: (value: unknown) => (value === undefined ? undefined : booleanAttribute(value)),
  });
  /** What the template shows: a section that cannot be folded is always expanded. */
  protected readonly expanded = computed(() => !this.collapsible() || this.open());
  /**
   * Where the chevron sits: `'end'` (default) at the far right, or `'start'` before the order chip
   * (chevron · order · title), so a long section reads as a toggle from its first glance.
   */
  readonly chevron = input<'start' | 'end'>('end');
  /**
   * CSS color resolved by the consumer (a hex or `var(--category-N)`) for the order chip and the
   * icon tile. The kit bounds how much of it is mixed in, so text and borders keep WCAG AA contrast
   * with any color. Color is never the only cue: the title and the order carry the meaning.
   */
  readonly accent = input<string | null>(null);
  /** Also tints the header row with `accent`, at a strength set by the theme. Needs `accent`. */
  readonly accentHeader = input(false, { transform: booleanAttribute });
  /** Keyboard shortcuts exposed on the title button through `aria-keyshortcuts`, e.g. `Alt+ArrowUp`. */
  readonly ariaKeyshortcuts = input<string | null>(null);
  /**
   * Lines of content shown while closed. `0` (default) hides the whole content when closed. A
   * positive value keeps the first lines visible and adds a toggle under them, shown only when
   * the content does not fit in those lines.
   */
  readonly previewLines = input(0, { transform: numberAttribute });
  /** Label of the preview toggle while closed. */
  readonly previewMoreLabel = input('Ver más');
  /** Label of the preview toggle while open. */
  readonly previewLessLabel = input('Ver menos');

  private hasInitialOpenBinding = false;

  /**
   * Whether the content is taller than the preview lines. Measured against the clip while closed
   * and against the line height while open, so a section that starts open (or opens before the
   * first measure) with short content shows no toggle. Starts true until the first measure.
   */
  protected readonly overflows = signal(true);
  private readonly clip = viewChild.required<ElementRef<HTMLElement>>('clip');
  private readonly content = viewChild.required<ElementRef<HTMLElement>>('content');

  constructor() {
    const observer =
      typeof ResizeObserver === 'undefined' ? null : new ResizeObserver(() => this.measure());
    // Projected nodes can be added or swapped without a size change: re-check the clip then too.
    const mutations =
      typeof MutationObserver === 'undefined' ? null : new MutationObserver(() => this.measure());
    afterRenderEffect(() => {
      observer?.disconnect();
      mutations?.disconnect();
      if (this.previewLines() <= 0) return;
      observer?.observe(this.clip().nativeElement);
      observer?.observe(this.content().nativeElement);
      mutations?.observe(this.content().nativeElement, { childList: true, subtree: true });
    });
    inject(DestroyRef).onDestroy(() => {
      observer?.disconnect();
      mutations?.disconnect();
    });
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['open']?.firstChange) this.hasInitialOpenBinding = true;
  }

  ngOnInit(): void {
    const initialOpen = this.initiallyOpen();
    if (!this.hasInitialOpenBinding && initialOpen !== undefined && this.open() !== initialOpen) {
      this.open.set(initialOpen);
    }
  }

  private measure(): void {
    const clip = this.clip().nativeElement;
    const content = this.content().nativeElement;
    const open = this.expanded();
    // Open, the clip is gone: compare against the height the preview lines would take.
    const style = open ? getComputedStyle(clip) : null;
    const limit = style
      ? (parseFloat(style.lineHeight) || parseFloat(style.fontSize) * 1.2) * this.previewLines()
      : clip.clientHeight;
    if (!Number.isNaN(limit)) this.overflows.set(content.offsetHeight > limit + 1);
    this.lockClippedControls(open ? null : clip.getBoundingClientRect().bottom);
  }

  /** Controls this component made inert because they sat below the preview clip. */
  private readonly lockedControls = new Set<HTMLElement>();

  /**
   * Makes the focusable elements below `clipBottom` inert, so Tab never lands on a control hidden
   * by the clip; `null` releases them. The visible preview text stays readable. Re-checked on
   * resize and whenever projected nodes are added or removed.
   */
  private lockClippedControls(clipBottom: number | null): void {
    for (const el of this.lockedControls) el.removeAttribute('inert');
    this.lockedControls.clear();
    if (clipBottom === null) return;
    const focusable = this.content().nativeElement.querySelectorAll<HTMLElement>(
      'a[href], area[href], button, input, select, textarea, iframe, summary, [tabindex], [contenteditable], audio[controls], video[controls]',
    );
    for (const el of focusable) {
      if (el.hasAttribute('inert') || el.getBoundingClientRect().bottom <= clipBottom + 1) continue;
      el.setAttribute('inert', '');
      this.lockedControls.add(el);
    }
  }
  /**
   * `'section'` draws a titled section card: the chevron leads the title (right when closed, down
   * when open), the closed card is neutral, and the open card gets an accented border and a tinted
   * header strip with a 4px accent bar. Slots, `open` and keyboard behavior are unchanged.
   */
  readonly appearance = input<'default' | 'section'>('default');
  /** Optional heading typography variant, preserving the existing title style by default. */
  readonly titleVariant = input<'default' | 'heading' | null>(null);
}
