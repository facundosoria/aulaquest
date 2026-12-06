import { Directive, TemplateRef, inject, input } from '@angular/core';

/** Context of a `genericMarkupFence` template. */
export interface GenericMarkupFenceContext {
  /** The code of the fence, as text. */
  $implicit: string;
  /** The language written in the fence, as the author typed it. */
  language: string;
}

/**
 * Marks a template that `generic-markup-view` uses to draw the fenced blocks of one language
 * (for example a diagram) instead of `generic-code-block`. The code reaches the template as text.
 *
 * @example
 * ```html
 * <generic-markup-view [source]="statement()">
 *   <ng-template genericMarkupFence="mermaid" let-code>
 *     <app-mermaid-diagram [source]="code" />
 *   </ng-template>
 * </generic-markup-view>
 * ```
 */
@Directive({ selector: 'ng-template[genericMarkupFence]' })
export class GenericMarkupFence {
  /** Language of the fences this template draws; compared without case. */
  readonly language = input.required<string>({ alias: 'genericMarkupFence' });
  readonly template = inject<TemplateRef<GenericMarkupFenceContext>>(TemplateRef);

  /**
   * Type guard used by Angular in strict templates mode to infer context properties
   * (e.g. `let-code`) on `ng-template[genericMarkupFence]`.
   */
  static ngTemplateContextGuard(
    _directive: GenericMarkupFence,
    _context: unknown,
  ): _context is GenericMarkupFenceContext {
    // Evaluates _context in value space to satisfy @typescript-eslint/no-unused-vars (as in nav-tabs and reorder-list)
    void _context;
    return true;
  }
}
