import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  computed,
  contentChildren,
  type TemplateRef,
  effect,
  inject,
  booleanAttribute,
  input,
  output,
} from '@angular/core';

import { GenericCodeBlock } from '../code-block/code-block';
import { GenericMarkupFence, type GenericMarkupFenceContext } from './markup-fence';
import { renderMarkup } from './markup-pipeline';
import type {
  GenericMarkupFallback,
  GenericMarkupFormat,
  GenericMarkupHeadingLevel,
  GenericMarkupImages,
  GenericMarkupLineBreaks,
} from './markup-view.models';

/**
 * Shows text written in a markup language (Markdown or HTML) with its formatting, safely: the
 * source never reaches the page as HTML. It is parsed into a tree, filtered by an allowlist and
 * drawn by this component's template, so scripts, event handlers, styles, frames, forms and
 * `javascript:` links cannot get through. Images become links unless `images="show"` allows
 * their origin, external links open in a new tab with `noopener`, and code blocks are
 * `generic-code-block` unless a `genericMarkupFence` template draws their language.
 *
 * @example
 * ```html
 * <generic-markup-view [source]="post().body" />
 * <generic-markup-view [source]="statement" format="html" [topHeadingLevel]="3" />
 * ```
 */
@Component({
  selector: 'generic-markup-view',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet, GenericCodeBlock],
  templateUrl: './markup-view.html',
  styleUrl: './markup-view.css',
})
export class GenericMarkupView {
  private readonly document = inject(DOCUMENT);

  /** The text as stored. Empty or missing shows nothing. */
  readonly source = input<string | null | undefined>('');
  /** Language of `source`. `text` shows it as typed, keeping its line breaks. */
  readonly format = input<GenericMarkupFormat>('markdown');
  /**
   * Level of a top-level heading: one below the heading this text sits under, so the page keeps
   * one `h1` and skips no level (2 under the page title, 3 under a section heading).
   */
  readonly topHeadingLevel = input<GenericMarkupHeadingLevel>(2);
  /**
   * Markdown only. `hard` shows each newline as a line break, as a chat post reads; `soft` lets
   * lines wrapped by hand flow as one paragraph, as a written document reads.
   */
  readonly lineBreaks = input<GenericMarkupLineBreaks>('hard');
  /** Added to the text of every link that opens in a new tab. */
  readonly newTabLabel = input('(abre en otra pestaña)');
  /** Accessible name of the scrollable region around each table. */
  readonly tableLabel = input('Tabla');
  /** Heading of the footnotes section of a Markdown text. */
  readonly footnotesLabel = input('Notas');
  /**
   * Gives every heading a generated, unique `id` and a link to it, so a section can be shared
   * or reached from a table of contents. Off by default.
   */
  readonly headingAnchors = input(false, { transform: booleanAttribute });
  /** Accessible name of a heading's anchor link; receives the heading text. */
  readonly anchorLabel = input((heading: string) => `Enlace a la sección: ${heading}`);
  /** Shows the copy button of each code block. */
  readonly codeCopyButton = input(true, { transform: booleanAttribute });
  /**
   * `show` loads images, but only from the page's own origin and `imageSources`; any other image
   * stays a link. `link` (default) never loads one.
   */
  readonly images = input<GenericMarkupImages>('link');
  /** Origins (`https://cdn.example.com`) images may also load from. Paths are ignored. */
  readonly imageSources = input<readonly string[]>([]);
  /** Templates that draw a fenced block of a language in place of `generic-code-block`. */
  private readonly fenceTemplates = contentChildren(GenericMarkupFence);
  protected readonly fences = computed(() => {
    const map = new Map<string, TemplateRef<GenericMarkupFenceContext>>();
    for (const fence of this.fenceTemplates()) {
      const language = fence.language().trim().toLowerCase();
      if (language && !map.has(language)) map.set(language, fence.template);
    }
    return map;
  });
  /**
   * Emits why a source is shown as plain text instead of formatted: past the length or cost
   * limits, or unreadable. The host can tell the reader the formatting was left out.
   */
  readonly fallback = output<GenericMarkupFallback>();

  protected readonly rendered = computed(() =>
    renderMarkup(this.source(), {
      format: this.format(),
      topHeadingLevel: this.topHeadingLevel(),
      lineBreaks: this.lineBreaks(),
      // Server rendering may have no base URI; the pipeline then resolves links on a placeholder.
      baseUrl: this.document.baseURI ?? '',
      footnotesLabel: this.footnotesLabel(),
      headingAnchors: this.headingAnchors(),
      images: this.images(),
      imageSources: this.imageSources(),
    }),
  );

  /** Path and query of the page, so an anchor link keeps working under a `<base href>`. */
  protected readonly pagePath = computed(() => {
    const location = this.document.defaultView?.location;
    return location ? location.pathname + location.search : '';
  });

  constructor() {
    effect(() => {
      const doc = this.rendered();
      if (doc.kind === 'plain' && doc.fallback) this.fallback.emit(doc.fallback);
    });
  }
}
