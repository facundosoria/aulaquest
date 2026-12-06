import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericDataList,
  GenericDisclosure,
} from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { HelpRichTextComponent } from '../../../../core/ui/help-steps/help-rich-text/help-rich-text.component';
import { HelpStepImageComponent } from '../../../../core/ui/help-steps/help-step-image/help-step-image.component';
import { HelpStepImage } from '../../../../core/ui/help-steps/help-steps.models';
import { HelpBlockItem, HelpFeatureBlock } from '../../data-access/help-manual.models';

/** Steps under one sub-heading; `heading` is null for the steps before the first one. */
interface StepGroup {
  readonly heading: string | null;
  readonly steps: readonly HelpBlockItem[];
}

/** A step image the reader asked to see large, and the control that asked, so the focus can go back. */
export interface HelpImageOpened {
  readonly image: HelpStepImage;
  readonly trigger: HTMLElement;
}

/**
 * One block of a manual guide. The backend sends every block as items; this only maps them to
 * kit components and never builds markup from the text.
 */
@Component({
  selector: 'app-help-block',
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericDataList,
    GenericDisclosure,
    HelpRichTextComponent,
    HelpStepImageComponent,
    TPipe,
  ],
  templateUrl: './help-block.component.html',
  styleUrl: './help-block.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpBlockComponent {
  readonly block = input.required<HelpFeatureBlock>();
  /** Id of the heading, so the in-page index can point at it. */
  readonly headingId = input.required<string>();

  /** Emits when the reader activates a step image (click or Enter) to see it large. */
  readonly imageOpened = output<HelpImageOpened>();

  private readonly items = computed(() => this.block().items);

  /** Items with a label read as definitions; the rest as paragraphs. */
  readonly definitions = computed(() =>
    this.items()
      .filter(item => item.label)
      .map(item => ({
        label: item.label ?? '',
        value: [item.text, ...item.children].join(' ').trim(),
      })),
  );
  readonly paragraphs = computed(() => this.items().filter(item => !item.label && item.text));

  /** A labelled item with no text is a sub-heading: the steps that follow belong to it. */
  readonly stepGroups = computed<readonly StepGroup[]>(() => groupSteps(this.items()));

  openImage(image: HelpStepImage, event: Event): void {
    this.imageOpened.emit({ image, trigger: event.currentTarget as HTMLElement });
  }

  /** "What to expect": the first item is the headline, the rest explains it. */
  readonly headline = computed(() => this.items()[0] ?? null);
  readonly outcomeRest = computed(() => this.items().slice(1));

  /** A message in guillemets is an error; the other labelled items are limits. */
  readonly errors = computed(() => this.items().filter(item => item.label?.startsWith('«')));
  /** Advice with no message in front ("Si el logotipo no se acepta, revisá…"): shown as plain text. */
  readonly notes = computed(() => this.items().filter(item => !item.label && item.text));
  readonly limits = computed(() =>
    this.items().filter(
      // i18n-exempt: label of the manual's own error list, matched against the server text
      item => item.label && !item.label.startsWith('«') && !item.label.startsWith('Resolución'),
    ),
  );
}

/**
 * Splits the items of a procedure into steps, grouped under their sub-heading.
 * @param items the items of the block
 * @returns the groups that have at least one step, in order
 */
export function groupSteps(items: readonly HelpBlockItem[]): readonly StepGroup[] {
  const groups: { heading: string | null; steps: HelpBlockItem[] }[] = [];
  for (const item of items) {
    if (item.label && !item.text) {
      groups.push({ heading: item.label, steps: item.children.map(text => toStep(text)) });
    } else {
      if (!groups.length || groups[groups.length - 1].heading !== null) {
        groups.push({ heading: null, steps: [] });
      }
      groups[groups.length - 1].steps.push(toStep(item));
    }
  }
  return groups.filter(group => group.steps.length > 0);
}

/** A sub-heading child is plain text; a real item keeps its image and rich text. */
function toStep(source: string | HelpBlockItem): HelpBlockItem {
  if (typeof source === 'string') return { label: null, text: source, children: [] };
  return {
    label: null,
    text: source.text,
    children: source.children,
    ...(source.image ? { image: source.image } : {}),
    ...(source.richText ? { richText: source.richText } : {}),
  };
}
