import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { AppearanceService, GenericIcon, GenericIconName } from '@2026-p4-fe/ui';
import { TheoryItemType } from '../../data-access/theory-bank.models';

/** A drawing of our own, in the two sets of the kit: pixel (arcade) and line (sober). */
interface OwnIcon {
  /** Squares of 2 px on the 24 px grid, filled, as the kit draws its pixel icons. */
  pixel: string;
  /** Strokes on the same grid, as the kit draws its line icons. */
  line: string;
}

/** The types the kit already has an icon for. */
const KIT_ICONS: Partial<Record<TheoryItemType, GenericIconName>> = {
  MULTIPLE_CHOICE: 'quiz',
  TRUE_FALSE: 'check',
  SHORT_ANSWER: 'edit',
  MATCHING: 'link',
  ORDERING: 'sort',
};

/** The types the kit has no icon for, drawn here in its two styles (HU122). */
const OWN_ICONS: Partial<Record<TheoryItemType, OwnIcon>> = {
  // A page with lines: an answer written freely and graded by hand. The kit's scroll has no line
  // version, so the sober appearance would show nothing.
  OPEN_ANSWER: {
    pixel: 'M5 2h14v2H5zm0 18h14v2H5zM5 4h2v16H5zm12 0h2v16h-2zM9 8h6v2H9zm0 4h6v2H9zm0 4h4v2H9z',
    line: 'M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM9 8h6M9 12h6M9 16h4',
  },
  // A number sign: the answer is a number.
  NUMERIC: {
    pixel: 'M8 3h2v18H8zm6 0h2v18h-2zM3 8h18v2H3zm0 6h18v2H3z',
    line: 'M9 3v18M15 3v18M4 9h16M4 15h16',
  },
  // A line of text with one blank box in it.
  MISSING_WORD: {
    pixel:
      'M2 4h20v2H2zm0 7h6v2H2zm8-2h8v2h-8zm0 6h8v2h-8zm0-4h2v4h-2zm6 0h2v4h-2zm4 0h2v2h-2zM2 19h14v2H2z',
    line: 'M3 5h18M3 12h4M17 12h4M9 9h6v6H9zM3 19h12',
  },
  // A text with two blanks: several answers inside one text.
  CLOZE: {
    pixel:
      'M2 4h6v2H2zm8-2h8v2h-8zm0 6h8v2h-8zm0-4h2v4h-2zm6 0h2v4h-2zM2 12h8v2H2zm0 6h8v2H2zm0-4h2v4H2zm6 0h2v4H8zm6 1h8v2h-8zM2 20h14v2H2z',
    line: 'M3 5h4M10 2h7v6h-7zM3 12h7v6H3zM13 15h8M3 21h12',
  },
  // A calculator: values drawn at random and a formula.
  CALCULATED: {
    pixel:
      'M4 2h16v2H4zm0 18h16v2H4zM4 4h2v16H4zm14 0h2v16h-2zM8 6h8v4H8zm0 7h2v2H8zm3 0h2v2h-2zm3 0h2v2h-2zm-6 3h2v2H8zm3 0h2v2h-2zm3 0h2v2h-2z',
    line: 'M6 2h12a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2zM8 6h8v4H8zM8 14h.01M12 14h.01M16 14h.01M8 18h.01M12 18h.01M16 18h.01',
  },
  // "x =": one variable and a simple formula.
  CALCULATED_SIMPLE: {
    pixel:
      'M2 6h2v2H2zm8 0h2v2h-2zM4 8h2v2H4zm4 0h2v2H8zm-2 2h2v2H6zm-2 2h2v2H4zm4 0h2v2H8zm-6 2h2v2H2zm8 0h2v2h-2zm6-5h6v2h-6zm0 4h6v2h-6z',
    line: 'M3 7l8 9M11 7l-8 9M15 10h6M15 14h6',
  },
  // A box with "=" in it: pick the result of a formula among options.
  CALCULATED_MULTIPLE_CHOICE: {
    pixel: 'M2 2h20v2H2zm0 18h20v2H2zM2 4h2v16H2zm18 0h2v16h-2zM7 9h10v2H7zm0 4h10v2H7z',
    line: 'M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM8 10h8M8 14h8',
  },
};

/**
 * Icon of a type of question (HU122). It uses the kit icon when there is one, and otherwise its
 * own drawing in the set the kit shows for the current appearance, so every type looks alike.
 */
@Component({
  selector: 'app-question-type-icon',
  imports: [GenericIcon],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (kitIcon(); as name) {
      <generic-icon [name]="name" [size]="size()" />
    } @else if (ownIcon(); as icon) {
      <span class="icon" [style.width.px]="size()" [style.height.px]="size()">
        @if (sober()) {
          <svg
            viewBox="0 0 24 24"
            fill="none"
            stroke="currentColor"
            stroke-width="1.75"
            stroke-linecap="round"
            stroke-linejoin="round"
            aria-hidden="true"
          >
            <path [attr.d]="icon.line" />
          </svg>
        } @else {
          <svg viewBox="0 0 24 24" aria-hidden="true" shape-rendering="crispEdges">
            <path [attr.d]="icon.pixel" fill="currentColor" />
          </svg>
        }
      </span>
    }
  `,
  styles: `
    :host {
      display: inline-flex;
      line-height: 0;
    }

    .icon,
    .icon svg {
      display: block;
      width: 100%;
      height: 100%;
      image-rendering: var(--icon-rendering);
    }
  `,
})
export class QuestionTypeIconComponent {
  private readonly appearance = inject(AppearanceService);

  readonly type = input.required<TheoryItemType>();
  readonly size = input(24);

  readonly kitIcon = computed(() => KIT_ICONS[this.type()]);
  readonly ownIcon = computed(() => OWN_ICONS[this.type()]);
  readonly sober = computed(() => this.appearance.appearance() === 'sober');
}
