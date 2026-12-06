import { DOCUMENT } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { GenericBadge } from '../badge/badge';
import { GenericIcon } from '../icon/icon';
import { GenericIconName } from '../icon/icon-names';
import { GenericTooltip } from '../tooltip/tooltip';

let nextCitationListId = 0;

/** Supported document types for citations. */
export type CitationDocumentType = 'pdf' | 'repo' | 'slide' | 'web' | 'text';

/** A single citation or source reference. */
export interface GenericCitation {
  readonly id: string;
  readonly title: string;
  readonly excerpt?: string;
  readonly url?: string;
  readonly documentType?: CitationDocumentType;
  readonly pageNumber?: number;
}

/** Pause before hover closes to prevent flicker. */
const HOVER_CLOSE_DELAY_MS = 150;

/**
 * GenericCitationList
 *
 * Displays reference citations or sources backing AI answers or documentation.
 * Supports popover, accordion and chips modes with full keyboard accessibility.
 */
@Component({
  selector: 'generic-citation-list',
  standalone: true,
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, GenericBadge, GenericTooltip],
  templateUrl: './citation-list.html',
  styleUrl: './citation-list.css',
})
export class GenericCitationList {
  private readonly document = inject(DOCUMENT);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly destroyRef = inject(DestroyRef);

  /** Array of citations backing an AI response or document. */
  readonly citations = input.required<readonly GenericCitation[]>();

  /** Label for the toggle trigger. Default: 'Fuentes consultadas'. */
  readonly label = input<string>('Fuentes consultadas');

  /** Presentation mode: 'popover' | 'accordion' | 'chips'. Default 'popover'. */
  readonly mode = input<'popover' | 'accordion' | 'chips'>('popover');

  /** Emits when a citation is selected or clicked. */
  readonly citationClick = output<GenericCitation>();

  private readonly triggerButton = viewChild<ElementRef<HTMLButtonElement>>('triggerBtn');

  protected readonly contentId = `generic-citation-list-${++nextCitationListId}`;
  protected readonly hovered = signal(false);
  protected readonly pinned = signal(false);

  /** Whether the popover or accordion is currently expanded. */
  readonly isOpen = computed<boolean>(() => {
    if (this.mode() === 'chips') return true;
    return this.pinned() || this.hovered();
  });

  private closeTimer: ReturnType<typeof setTimeout> | undefined;

  constructor() {
    this.destroyRef.onDestroy(() => {
      clearTimeout(this.closeTimer);
    });

    // Close on Escape when open in popover mode
    effect(onCleanup => {
      if (this.mode() !== 'popover' || !this.isOpen()) return;

      const onKeydown = (event: KeyboardEvent): void => {
        if (event.key !== 'Escape') return;
        // The key still reaches any modal or drawer: the popover is dismissed alongside it, and
        // focus moves only when it was inside the popover.
        const focusInside = this.host.nativeElement.contains(event.target as Node);
        this.close();
        if (focusInside) this.triggerButton()?.nativeElement.focus();
      };

      const onPointerDown = (event: Event): void => {
        if (!this.host.nativeElement.contains(event.target as Node)) this.close();
      };

      this.document.addEventListener('keydown', onKeydown);
      this.document.addEventListener('pointerdown', onPointerDown);
      onCleanup(() => {
        this.document.removeEventListener('keydown', onKeydown);
        this.document.removeEventListener('pointerdown', onPointerDown);
      });
    });
  }

  onMouseEnter(): void {
    if (this.mode() !== 'popover') return;
    clearTimeout(this.closeTimer);
    if (typeof matchMedia === 'function' && !matchMedia('(hover: hover)').matches) {
      return;
    }
    this.hovered.set(true);
  }

  onMouseLeave(): void {
    if (this.mode() !== 'popover') return;
    clearTimeout(this.closeTimer);
    this.closeTimer = setTimeout(() => this.hovered.set(false), HOVER_CLOSE_DELAY_MS);
  }

  /** Closes the popover when keyboard focus moves outside the component (e.g. Tab away). */
  onFocusOut(event: FocusEvent): void {
    if (this.mode() !== 'popover') return;
    const next = event.relatedTarget as Node | null;
    if (next && !this.host.nativeElement.contains(next)) this.close();
  }

  toggle(): void {
    if (this.pinned()) {
      this.close();
    } else {
      this.pinned.set(true);
    }
  }

  close(): void {
    clearTimeout(this.closeTimer);
    this.pinned.set(false);
    this.hovered.set(false);
  }

  onCitationClick(citation: GenericCitation, event?: Event): void {
    if (!citation.url && event) {
      event.preventDefault();
    }
    this.citationClick.emit(citation);
  }

  iconFor(docType?: CitationDocumentType): GenericIconName {
    switch (docType) {
      case 'pdf':
        return 'pdf';
      case 'repo':
        return 'github';
      case 'slide':
        return 'book';
      case 'web':
        return 'website';
      case 'text':
        return 'scroll';
      default:
        return 'link';
    }
  }
}
