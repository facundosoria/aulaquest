import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  ViewEncapsulation,
  afterRenderEffect,
  computed,
  inject,
  input,
} from '@angular/core';

import DOMPurify from 'dompurify';

import { I18nPort } from '../../../../../core/i18n';
import { renderMarkdown } from './markdown-renderer';

interface MermaidRenderResult {
  svg: string;
}

interface MermaidApi {
  initialize(config: Record<string, unknown>): void;
  render(id: string, text: string): Promise<MermaidRenderResult>;
}

let diagramCounter = 0;

/**
 * Presentational viewer of a Markdown statement. The Markdown is sanitized by
 * `renderMarkdown`; Mermaid fences are rendered lazily into SVG, which is
 * sanitized again before reaching the DOM. A diagram that cannot be rendered
 * falls back to its source without affecting the rest of the statement.
 */
@Component({
  selector: 'app-markdown-viewer',
  template: `
    <div class="md" [innerHTML]="html()"></div>
  `,
  styleUrl: './markdown-viewer.component.css',
  // The HTML is injected through innerHTML, so scoped styles would not match it.
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MarkdownViewerComponent {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly destroyRef = inject(DestroyRef);
  private readonly i18n = inject(I18nPort);

  /**
   * Markdown text to display.
   */
  readonly source = input.required<string>();

  private readonly rendered = computed(() => renderMarkdown(this.source()));

  /**
   * Sanitized HTML of the Markdown text.
   */
  readonly html = computed(() => this.rendered().html);

  private runId = 0;
  private mermaid: MermaidApi | undefined;

  constructor() {
    this.destroyRef.onDestroy(() => this.runId++);
    afterRenderEffect(() => {
      const diagrams = this.rendered().diagrams;
      const runId = ++this.runId;
      if (diagrams.length > 0) {
        void this.renderDiagrams(diagrams, runId);
      }
    });
  }

  private async renderDiagrams(diagrams: readonly string[], runId: number): Promise<void> {
    const figures = this.host.nativeElement.querySelectorAll<HTMLElement>('figure.md-diagram');
    figures.forEach((figure, index) => {
      figure.setAttribute(
        'aria-label',
        this.i18n.t('markdownViewer.diagramLabel', { index: index + 1 }),
      );
    });

    let mermaid: MermaidApi | undefined;
    try {
      mermaid = await this.loadMermaid();
    } catch {
      mermaid = undefined;
    }

    for (const [index, figure] of Array.from(figures).entries()) {
      const diagram = diagrams[index];
      if (diagram === undefined) {
        continue;
      }
      let svg: string | undefined;
      try {
        if (mermaid) {
          svg = (await mermaid.render(`md-diagram-${++diagramCounter}`, diagram)).svg;
        }
      } catch {
        svg = undefined;
      }
      if (runId !== this.runId) {
        return; // The source changed while rendering: discard the stale result.
      }
      if (svg === undefined) {
        this.showFallback(figure, diagram);
      } else {
        figure.innerHTML = DOMPurify.sanitize(svg, {
          USE_PROFILES: { svg: true, svgFilters: true },
        });
        this.exposeDiagramSemantics(figure, index);
      }
    }
  }

  private async loadMermaid(): Promise<MermaidApi> {
    if (!this.mermaid) {
      const mermaidModule = (await import('mermaid')) as unknown as { default: MermaidApi };
      const mermaid = mermaidModule.default;
      mermaid.initialize({
        startOnLoad: false,
        securityLevel: 'strict',
        theme: 'neutral',
        htmlLabels: false,
        flowchart: { htmlLabels: false },
      });
      this.mermaid = mermaid;
    }
    return this.mermaid;
  }

  /**
   * Names the figure after the title the author wrote with `accTitle` and describes it with
   * `accDescr`, which Mermaid renders as `<title>` and `<desc>` inside the SVG. The figure keeps
   * its own role on purpose: `role="img"` would hide those descendants from assistive technology.
   * Without an author title the ordinal label stays as the name.
   * @param figure wrapper that now holds the SVG
   * @param index position of the diagram in the statement
   */
  private exposeDiagramSemantics(figure: HTMLElement, index: number): void {
    const title = figure.querySelector('svg > title');
    const description = figure.querySelector('svg > desc');
    if (title?.textContent?.trim()) {
      title.id ||= `md-diagram-title-${index}-${diagramCounter}`;
      figure.setAttribute('aria-labelledby', title.id);
      figure.removeAttribute('aria-label');
    }
    if (description?.textContent?.trim()) {
      description.id ||= `md-diagram-desc-${index}-${diagramCounter}`;
      figure.setAttribute('aria-describedby', description.id);
    }
  }

  private showFallback(figure: HTMLElement, diagram: string): void {
    const pre = document.createElement('pre');
    pre.textContent = diagram;
    const message = document.createElement('figcaption');
    message.textContent = this.i18n.t('markdownViewer.diagramError');
    figure.replaceChildren(pre, message);
  }
}
