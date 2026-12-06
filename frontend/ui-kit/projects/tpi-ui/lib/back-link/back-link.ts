import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { RouterLink } from '@angular/router';
import { GenericIcon } from '../icon/icon';

/**
 * "Back" link shown above a page title to return to the parent list. It looks like a breadcrumb
 * crumb: secondary text that brightens on hover. Name the destination in the label
 * ("Volver a Cursos") so the link makes sense out of context.
 *
 * Pass `link` for in-app navigation (same values as `routerLink`, no page reload) or `href` for a
 * plain URL. A non-empty `link` wins; empty routes fall back to `href`. When neither destination
 * is provided, renders the anchor without an `href`.
 */
@Component({
  selector: 'generic-back-link',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon, NgTemplateOutlet, RouterLink],
  template: `
    @if (route() !== undefined) {
      <a class="tpi-back" [routerLink]="route()"><ng-container *ngTemplateOutlet="content" /></a>
    } @else {
      <a class="tpi-back" [attr.href]="destination()"
        ><ng-container *ngTemplateOutlet="content"
      /></a>
    }
    <ng-template #content><generic-icon name="arrow-left" [size]="16" />{{ label() }}</ng-template>
  `,
  styles: `
    :host {
      display: inline-block;
    }
    .tpi-back {
      margin-bottom: 0;
      /* A comfortable click area; the negative margin keeps the arrow on the page edge. */
      min-height: 32px;
      margin-left: -4px;
      padding: 0 8px 0 4px;
      gap: 4px;
      border-radius: var(--radius-control);
      font-family: var(--font-body);
      font-size: var(--fs-small);
      font-weight: 400;
      color: var(--text-secondary);
      text-decoration: none;
    }
    .tpi-back:hover {
      color: var(--text-primary);
      text-decoration: none;
    }
  `,
})
export class GenericBackLink {
  /** Plain URL, rendered as a native `href` (full page navigation). Ignored when a non-empty `link` is set. */
  readonly href = input<string>();
  /** In-app route, with the same values as `routerLink`: a path or a commands array. */
  readonly link = input<string | readonly unknown[]>();
  /** Visible and accessible link text. */
  readonly label = input.required<string>();

  protected readonly route = computed(() => {
    const link = this.link();
    return typeof link === 'string'
      ? link.trim()
        ? link
        : undefined
      : link?.length
        ? link
        : undefined;
  });
  protected readonly destination = computed(() => {
    const href = this.href();
    return href?.trim() ? href : null;
  });
}
