import {
  afterRenderEffect,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  input,
  numberAttribute,
  output,
  viewChild,
} from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { GenericButton } from '../button/button';

/** Look of an empty state: its own dashed box, no frame inside a container, or a full-page state. */
export type GenericEmptyStateAppearance = 'boxed' | 'plain' | 'page';

/** Size of an empty state: `compact` stacks the title above the description in smaller type. */
export type GenericEmptyStateSize = 'default' | 'compact';

/** Tone of an empty state: `error` marks a failed load and is announced as an alert. */
export type GenericEmptyStateTone = 'neutral' | 'error';

/**
 * Dashed empty-state box: optional illustration (`[illustration]`), icon (`[icon]`), message and action (`[action]`), as the mock's `.empty`.
 * With `title` the message leads in bold; without it, it is a plain one-line hint.
 * With `appearance="plain"` it draws no border or radius and fills the height that is left in a
 * column container (e.g. a `generic-card` with `fill`), centring its content on both axes.
 * With `appearance="page"` it renders a full-page state with a heading (`h1` by default, see
 * `headingLevel`; optionally preceded by `code`), moves focus to it once on first render (see
 * `autofocus`), and displays `description` below it.
 */
@Component({
  selector: 'generic-empty-state',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButton, NgTemplateOutlet],
  templateUrl: './empty-state.html',
  styleUrl: './empty-state.css',
  host: {
    '[class.is-plain]': "appearance() === 'plain'",
    '[class.is-page]': "appearance() === 'page'",
    '[class.is-compact]': "size() === 'compact'",
    '[class.is-error]': "tone() === 'error'",
  },
})
export class GenericEmptyState {
  /**
   * `boxed` (default) keeps the dashed border and radius. `plain` drops them, for a container
   * that already frames the content, and stretches to the free height of a column parent.
   * `page` renders a full-page empty/error state with a focusable heading and optional `code`.
   */
  readonly appearance = input<GenericEmptyStateAppearance>('boxed');
  /**
   * Optional status or error code (e.g. `'404'`) shown above the title in `page` appearance
   * and announced as part of the heading text.
   */
  readonly code = input('');
  /** Bold lead sentence (e.g. "Esta vitrina está vacía."). Optional. */
  readonly title = input('');
  /** Supporting text, shown after the title or alone. */
  readonly description = input('');
  /** Whether the title stays inline with the description or occupies its own line. */
  readonly layout = input<'inline' | 'stacked'>('inline');
  /**
   * `default` keeps the regular type scale. `compact` puts the title on its own line above the
   * description, both in smaller type (implies a stacked layout). Ignored in `page` appearance.
   */
  readonly size = input<GenericEmptyStateSize>('default');
  /**
   * `neutral` (default) is the regular empty state; `error` styles it as a failure and announces it
   * with `role="alert"`. The one exception is `page` appearance with `autofocus` on, which relies on
   * the focused heading instead (use `focusHeading()` to re-announce after a failed retry).
   */
  readonly tone = input<GenericEmptyStateTone>('neutral');
  /** Label of the retry button; when empty (default) no button is rendered. */
  readonly retryLabel = input('');
  /** Emits when the retry button is activated. */
  readonly retry = output<void>();

  /**
   * Optional accessible label for the projected illustration (`[illustration]`).
   * When provided, removes `aria-hidden="true"` and labels the illustration.
   */
  readonly illustrationAriaLabel = input('');

  /**
   * Whether the projected illustration (`[illustration]`) is purely decorative.
   * Defaults to `true` (`aria-hidden="true"`). Set to `false` or pass `illustrationAriaLabel` to opt out.
   */
  readonly illustrationDecorative = input(true);

  /** Whether the illustration wrapper should be aria-hidden. */
  readonly isIllustrationDecorative = computed(
    () => this.illustrationDecorative() && !this.illustrationAriaLabel(),
  );

  /**
   * Whether, in `page` appearance, the heading receives focus once on its first render.
   * Later `title`/`code` changes never move focus again. Set to `false` to opt out.
   */
  readonly autofocus = input(true, { transform: booleanAttribute });

  /**
   * Heading level of the `page` appearance heading: `1` (default), `2` or `3`. Accepts numeric
   * strings (`headingLevel="2"`) and falls back to `1` for any other value.
   */
  readonly headingLevel = input<1 | 2 | 3, unknown>(1, { transform: toHeadingLevel });

  /**
   * Whether the root is announced with `role="alert"`: error tone, except in `page` appearance
   * with `autofocus` on, where the focused heading is announced instead (avoiding a double announcement).
   */
  protected readonly isAlert = computed(
    () => this.tone() === 'error' && (this.appearance() !== 'page' || !this.autofocus()),
  );

  /** Heading text in `page` appearance: the title, or the description when no title or code is set. */
  protected readonly pageHeadingText = computed(
    () => this.title() || (this.code() ? '' : this.description()),
  );

  /** Whether the `page` heading is rendered: any of code, title or description is set. */
  protected readonly hasPageHeading = computed(() => !!this.code() || !!this.pageHeadingText());

  /** Whether the description paragraph is shown; it is omitted when the heading already uses it. */
  protected readonly showPageDescription = computed(
    () => !!this.description() && !!(this.title() || this.code()),
  );

  private readonly pageHeading = viewChild<ElementRef<HTMLElement>>('pageHeading');
  private hasFocusedHeading = false;

  constructor() {
    afterRenderEffect(() => {
      const heading = this.pageHeading();
      if (this.hasFocusedHeading || !heading || this.appearance() !== 'page' || !this.autofocus()) {
        return;
      }
      const element = heading.nativeElement;
      element.focus({ preventScroll: true });
      // Only mark the one-time focus as done when it actually landed (e.g. not in a hidden or detached subtree).
      this.hasFocusedHeading = element.ownerDocument.activeElement === element;
    });
  }

  /**
   * Moves focus to the `page` heading without scrolling. Call it after a retry that fails again,
   * so assistive technology announces the (unchanged) error state once more. Does nothing outside
   * `page` appearance or when no heading is rendered.
   */
  focusHeading(): void {
    if (this.appearance() !== 'page') {
      return;
    }
    this.pageHeading()?.nativeElement.focus({ preventScroll: true });
  }
}

/** Coerces a `headingLevel` input value (number or numeric string) to `1`, `2` or `3`, defaulting to `1`. */
function toHeadingLevel(value: unknown): 1 | 2 | 3 {
  const level = numberAttribute(value, 1);
  return level === 2 || level === 3 ? level : 1;
}
