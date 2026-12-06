import {
  afterRenderEffect,
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  ElementRef,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { RouterLink } from '@angular/router';

import { GenericButtonStyle } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../core/i18n';
import { HelpRichTextComponent } from '../../../../core/ui/help-steps/help-rich-text/help-rich-text.component';
import { HelpStepImageService } from '../../../../core/ui/help-steps/help-step-image.service';
import { HelpStepImageComponent } from '../../../../core/ui/help-steps/help-step-image/help-step-image.component';
import { HelpStepViewerComponent } from '../../../../core/ui/help-steps/help-step-viewer/help-step-viewer.component';
import { HelpStep, HelpStepImage } from '../../../../core/ui/help-steps/help-steps.models';
import { chapterLook } from '../../data-access/help-guides';
import { HELP_SECTION_ORDER, HelpFeatureDetail } from '../../data-access/help-manual.models';
import {
  groupSteps,
  HelpBlockComponent,
  HelpImageOpened,
} from '../help-block/help-block.component';
import { HelpGuideArtComponent } from '../help-guide-art/help-guide-art.component';
import { HelpHeroComponent } from '../help-hero/help-hero.component';

/**
 * Open guide of the manual: a hero with its chapter, title, purpose and the illustration of its
 * chapter, then where the screen is, its blocks, an index and related guides.
 */
@Component({
  selector: 'app-help-article',
  imports: [
    RouterLink,
    GenericButtonStyle,
    HelpBlockComponent,
    HelpGuideArtComponent,
    HelpHeroComponent,
    HelpRichTextComponent,
    HelpStepImageComponent,
    HelpStepViewerComponent,
    TPipe,
  ],
  templateUrl: './help-article.component.html',
  styleUrl: './help-article.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HelpArticleComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly images = inject(HelpStepImageService);
  private readonly heading = viewChild.required<ElementRef<HTMLHeadingElement>>('heading');
  private focusedGuide: string | null = null;

  readonly guide = input.required<HelpFeatureDetail>();
  /** Route of the screen the guide describes, already scoped to the organization; null hides the button. */
  readonly screenPath = input<string | null>(null);

  /** Tint, icon and illustration of the guide: the ones its chapter title points to. */
  readonly look = computed(() => chapterLook(this.guide().group.title));

  /** The blocks present, in the order of the SDD; a missing one is left out of body and index. */
  readonly sections = computed(() =>
    HELP_SECTION_ORDER.flatMap(type => {
      const block = this.guide().blocks.find(candidate => candidate.type === type);
      return block?.items.length ? [{ block, id: `help-block-${type}` }] : [];
    }),
  );

  /**
   * Location steps (unlabelled items of the `UBICACION` block) that carry an image, shown under the
   * location strip. Those without one are already part of the strip.
   */
  readonly locationSteps = computed(() => {
    const block = this.guide().blocks.find(candidate => candidate.type === 'UBICACION');
    return (block?.items ?? []).filter(item => !item.label && item.image);
  });

  /** What the viewer pages through: the location and procedure steps that have an image. */
  readonly viewerSteps = computed<readonly HelpStep[]>(() => {
    const steps: HelpStep[] = [];
    this.locationSteps().forEach((item, position) => {
      if (!item.image) return;
      steps.push({
        kind: 'LOCATION',
        number: position + 1,
        text: item.richText ?? (item.text || item.image.alt),
        image: item.image,
      });
    });
    const procedure = this.guide().blocks.find(candidate => candidate.type === 'PROCEDIMIENTO');
    let number = 0;
    for (const group of groupSteps(procedure?.items ?? [])) {
      for (const item of group.steps) {
        number += 1;
        if (!item.image) continue;
        steps.push({
          kind: 'STEP',
          number,
          text: item.richText ?? item.text,
          ...(item.children.length ? { details: item.children } : {}),
          image: item.image,
        });
      }
    }
    return steps;
  });

  /** Keeps the screenshots of this guide in memory while the article lives (FR-029). */
  protected readonly holdImages = effect(onCleanup => {
    onCleanup(
      this.images.retain(this.viewerSteps().flatMap(step => (step.image ? [step.image.id] : []))),
    );
  });

  readonly viewerOpen = signal(false);
  readonly viewerIndex = signal(0);
  private viewerTrigger: HTMLElement | null = null;

  constructor() {
    // Opening a guide (or following a related one) moves the focus to its title, as the hand-written
    // guides do: the link that was clicked is gone once the article renders.
    afterRenderEffect(() => {
      const number = this.guide().number;
      if (number !== this.focusedGuide) {
        this.focusedGuide = number;
        this.heading().nativeElement.focus();
      }
    });
  }

  /** Opens the viewer on the clicked image; the control that asked gets the focus back on close. */
  openViewer(opened: HelpImageOpened): void {
    const index = this.viewerSteps().findIndex(step => step.image === opened.image);
    if (index < 0) return;
    this.viewerTrigger = opened.trigger;
    this.viewerIndex.set(index);
    this.viewerOpen.set(true);
  }

  protected openLocationImage(image: HelpStepImage, event: Event): void {
    this.openViewer({ image, trigger: event.currentTarget as HTMLElement });
  }

  protected restoreFocus(): void {
    this.viewerTrigger?.focus();
  }

  /** Moves the keyboard focus with the scroll, so the index works without a mouse. */
  jump(event: Event, id: string): void {
    event.preventDefault();
    const target = this.host.nativeElement.querySelector<HTMLElement>(`#${id}`);
    if (!target) return;
    const reduced = matchMedia('(prefers-reduced-motion: reduce)').matches;
    target.scrollIntoView({ behavior: reduced ? 'auto' : 'smooth' });
    target.focus({ preventScroll: true });
  }
}
