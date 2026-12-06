import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { GenericButtonStyle, GenericIcon, GenericIconButton, GenericTooltip } from '@2026-p4-fe/ui';

import { TPipe } from '../../../core/i18n/t.pipe';
import { AgentCitation } from '../../agent/agent.models';

let nextSourcesId = 0;

/** Pause before a hover closes, so crossing the gap to the opened sources does not flicker them. */
const HOVER_CLOSE_DELAY_MS = 150;

/** Pause before the tooltip may show again after a click, covering the layout jump it causes. */
const TOOLTIP_RELEASE_DELAY_MS = 400;

/**
 * Sources the agent cites under its answer:
 * A compact toggle button (chevron) that reveals cited excerpts on hover (unless `openOnHover` is
 * off) or on click (pinned).
 * Shared by the course channel and the forums.
 */
@Component({
  selector: 'app-agent-sources',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericButtonStyle, GenericIcon, GenericIconButton, GenericTooltip, TPipe],
  templateUrl: './agent-sources.component.html',
  styleUrl: './agent-sources.component.css',
})
export class AgentSourcesComponent {
  /** Sources of the answer, in the order the agent used them. */
  readonly citations = input.required<readonly AgentCitation[]>();
  /** Whether hovering the sources opens them. Off, only a click (or key) opens them. */
  readonly openOnHover = input(true);
  /**
   * Each source folds to its name and page and opens its own excerpt on click, and the toggle goes
   * under the last source once open. Off, every excerpt is shown as soon as the sources open.
   */
  readonly collapsibleExcerpts = input(false);

  private readonly toggle = viewChild<ElementRef<HTMLElement>>('toggle');
  private readonly document = inject(DOCUMENT);
  private readonly injector = inject(Injector);
  private closeTimer: ReturnType<typeof setTimeout> | undefined;
  private tooltipTimer: ReturnType<typeof setTimeout> | undefined;

  protected readonly hovered = signal(false);
  protected readonly pinned = signal(false);
  /** After a pointer click the tooltip stays away until the pointer leaves the toggle. */
  protected readonly tooltipSuppressed = signal(false);

  /** Whether the source excerpts are currently displayed. */
  readonly isOpen = computed(() => this.pinned() || this.hovered());

  /**
   * Sources whose excerpt is shown; each opens on its own. Keyed by what the source is, not by its
   * position, so a new list of citations never shows another source's excerpt as open.
   */
  private readonly expanded = signal<ReadonlySet<string>>(new Set());

  /** A short fingerprint of a text (djb2): enough to tell excerpts apart without keeping them whole. */
  private static hash(text: string): string {
    let value = 5381;
    for (let i = 0; i < text.length; i++) value = ((value << 5) + value + text.charCodeAt(i)) | 0;
    return (value >>> 0).toString(36);
  }

  private static sourceKey(citation: AgentCitation): string {
    return [
      citation.documentId ?? citation.documentName,
      citation.pageNumber,
      citation.chunkIndex,
      AgentSourcesComponent.hash(citation.excerpt ?? ''),
    ]
      .map(part => part ?? '')
      .join('|');
  }

  /** The key of each source, worked out once per list of citations and not on every render. */
  protected readonly sourceKeys = computed(() => {
    const seen = new Map<string, number>();
    return this.citations().map(citation => {
      const key = AgentSourcesComponent.sourceKey(citation);
      const occurrence = seen.get(key) ?? 0;
      seen.set(key, occurrence + 1);
      // Two identical citations are still two sources: the n-th copy gets its own key.
      return occurrence === 0 ? key : `${key}#${occurrence}`;
    });
  });

  protected isExpanded(key: string): boolean {
    return this.expanded().has(key);
  }

  protected excerptId(index: number): string {
    return `${this.contentId}-excerpt-${index}`;
  }

  protected toggleSource(key: string): void {
    this.expanded.update(current => {
      const next = new Set(current);
      if (!next.delete(key)) next.add(key);
      return next;
    });
  }

  protected readonly contentId = `agent-sources-content-${++nextSourcesId}`;

  constructor() {
    // Opened sources that are no longer in the list are forgotten.
    effect(() => {
      const present = new Set(this.sourceKeys());
      untracked(() =>
        this.expanded.update(current => {
          const kept = [...current].filter(key => present.has(key));
          return kept.length === current.size ? current : new Set(kept);
        }),
      );
    });

    inject(DestroyRef).onDestroy(() => {
      clearTimeout(this.closeTimer);
      clearTimeout(this.tooltipTimer);
    });

    // Escape is listened to only while the sources are open, and first (capture): it closes them
    // without also closing the panel or dialog they sit in.
    effect(onCleanup => {
      if (!this.isOpen()) {
        return;
      }
      const onKeydown = (event: KeyboardEvent): void => {
        if (event.key === 'Escape') {
          event.stopPropagation();
          this.close();
        }
      };
      this.document.addEventListener('keydown', onKeydown, true);
      onCleanup(() => this.document.removeEventListener('keydown', onKeydown, true));
    });
  }

  onMouseEnter(): void {
    clearTimeout(this.closeTimer);
    if (!this.openOnHover()) {
      return;
    }
    // Touch screens emulate mouseenter on tap: there only the click (pin) opens the sources.
    if (typeof matchMedia === 'function' && !matchMedia('(hover: hover)').matches) {
      return;
    }
    this.hovered.set(true);
  }

  onMouseLeave(): void {
    clearTimeout(this.closeTimer);
    this.closeTimer = setTimeout(() => this.hovered.set(false), HOVER_CLOSE_DELAY_MS);
  }

  /**
   * Lets the tooltip come back once the pointer has left the toggle. A little later, not at once:
   * opening or closing moves the toggle under the pointer, and the enter/leave events of that jump
   * would flash the tooltip.
   */
  releaseTooltip(): void {
    clearTimeout(this.tooltipTimer);
    this.tooltipTimer = setTimeout(
      () => this.tooltipSuppressed.set(false),
      TOOLTIP_RELEASE_DELAY_MS,
    );
  }

  /** Toggles pinned open/closed on click/tap/keyboard Enter/Space. */
  togglePin(event?: MouseEvent): void {
    // A pointer click (detail > 0) leaves the toggle focused, and the tooltip also opens on focus,
    // so it would stay over the answer. Dropping the focus hides it; keyboard activation (detail
    // 0) keeps the focus and its tooltip.
    if (event && event.detail > 0 && event.currentTarget instanceof HTMLElement) {
      clearTimeout(this.tooltipTimer);
      this.tooltipSuppressed.set(true);
      event.currentTarget.blur();
    }
    if (this.pinned()) {
      this.close();
    } else {
      this.pinned.set(true);
      this.revealContent();
    }
  }

  /**
   * Brings what opened into view: inside a scrolling parent the excerpts open below the visible area
   * and would otherwise look like nothing happened. With collapsible excerpts the toggle is under
   * the last one, so that is what is scrolled to; otherwise it is the content.
   */
  private revealContent(): void {
    afterNextRender(
      () => {
        const target = this.collapsibleExcerpts()
          ? this.toggle()?.nativeElement
          : this.document.getElementById(this.contentId);
        target?.scrollIntoView?.({ block: 'nearest' });
      },
      { injector: this.injector },
    );
  }

  private close(): void {
    clearTimeout(this.closeTimer);
    this.pinned.set(false);
    this.hovered.set(false);
  }
}
