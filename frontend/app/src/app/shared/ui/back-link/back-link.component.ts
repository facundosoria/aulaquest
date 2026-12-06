import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NavigationEnd, Params, Router, RouterLink, UrlTree } from '@angular/router';
import { filter, map } from 'rxjs';

import { GenericIcon } from '@2026-p4-fe/ui';

import {
  organizationPathPrefix,
  scopeOrganizationPath,
} from '../../../core/organization/organization-route.util';

/** Scopes a leading-slash path to the active organization, skipping platform and already-scoped paths. */
function scopeIfAppPath(prefix: string, path: string): string {
  if (
    !prefix ||
    !path.startsWith('/') ||
    path.startsWith('/o/') ||
    path === '/platform' ||
    path.startsWith('/platform/')
  ) {
    return path;
  }
  return scopeOrganizationPath(prefix, path);
}

/**
 * The one back link of the app, drawn by `<app-page>` above the title: an arrow and the name of the
 * destination in the font of the active appearance, drawn as a small outlined button so it is found
 * at a glance. The visible text is the destination ("Funcionalidades"); the accessible name says the
 * action ("Volver a Funcionalidades") and contains the visible text (WCAG 2.5.3). See
 * `docs/design/navigation.md`.
 *
 * It exists because `GenericBackLink` of the kit takes no `queryParams` (ui-kit issue pending), so a
 * link that keeps a tab or filters could not use it. Once the kit accepts them this becomes a thin
 * wrapper of it, or is replaced.
 */
@Component({
  selector: 'app-back-link',
  imports: [GenericIcon, RouterLink],
  template: `
    <a
      class="back"
      [routerLink]="resolvedTo()"
      [queryParams]="queryParams()"
      [fragment]="fragment()"
      [attr.aria-label]="ariaLabel() || null"
    >
      <generic-icon class="arrow" name="arrow-left" [size]="16" />
      {{ label() }}
    </a>
  `,
  styles: `
    :host {
      display: block;
      /* In a grid the link keeps its own width and sits at the start, not centered. */
      justify-self: start;

      /* A button now, not a line of text: it needs room before the title under it. */
      margin-block-end: var(--space-2);
    }

    /* An outlined button (the kit ghost look): it stands out from the muted text around the title,
       so the way back is found without searching for it. */
    .back {
      display: inline-flex;
      align-items: center;
      gap: var(--space-2);
      min-height: 2rem;
      padding: var(--space-1) var(--space-3);
      font-family: var(--font-ui);
      font-size: var(--fs-small);
      font-weight: 600;
      color: var(--text-primary);
      text-decoration: none;
      background: var(--tpi-surface);
      border: var(--border-width) solid var(--tpi-border);
      border-radius: var(--radius-control);
    }

    .back:hover {
      background: var(--bg-surface-alt);
      border-color: var(--border-highlight);
    }

    .back:focus-visible {
      outline: 2px solid var(--tpi-primary);
      outline-offset: 2px;
    }

    /* Pressing it sinks a little, as the kit buttons do: the screen heard the click. */
    @media (prefers-reduced-motion: no-preference) {
      .back {
        transition:
          transform 160ms ease-out,
          background-color var(--duration-fast) ease,
          border-color var(--duration-fast) ease;
      }

      .back:active {
        transform: scale(0.97);
      }

      /* The arrow leans toward where the link goes, only with a real pointer. */
      .arrow {
        transition: transform 160ms ease-out;
      }

      @media (hover: hover) and (pointer: fine) {
        .back:hover .arrow {
          transform: translateX(-2px);
        }
      }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BackLinkComponent {
  private readonly router = inject(Router);
  private readonly currentUrl = toSignal(
    this.router.events.pipe(
      filter((event): event is NavigationEnd => event instanceof NavigationEnd),
      map(event => event.urlAfterRedirects),
    ),
    { initialValue: this.router.url },
  );

  /** Where it goes: a path, router commands or a ready `UrlTree` (which can carry its own query). */
  readonly to = input.required<string | readonly unknown[] | UrlTree>();
  /** Visible text, already translated: the name of the destination. */
  readonly label = input.required<string>();
  /** Accessible name when it says more than `label` ("Volver a Funcionalidades"); must contain it. */
  readonly ariaLabel = input<string>();
  /** Query to keep on the way back (a tab, filters). Leave out when `to` is a `UrlTree`. */
  readonly queryParams = input<Params | null>(null);
  /** Fragment (e.g. `#section-1`) to keep on the way back. */
  readonly fragment = input<string>();

  /**
   * Scopes app-root targets to the active `/o/:slug` organization prefix and parses string
   * destinations carrying a query or fragment into a `UrlTree` so `RouterLink` preserves them.
   */
  protected readonly resolvedTo = computed<string | readonly unknown[] | UrlTree>(() => {
    const target = this.to();
    const prefix = organizationPathPrefix(this.currentUrl());
    if (typeof target === 'string') {
      const scoped = prefix ? scopeIfAppPath(prefix, target) : target;
      return scoped.includes('?') || scoped.includes('#') ? this.router.parseUrl(scoped) : scoped;
    }
    if (Array.isArray(target)) {
      const commands = target as readonly unknown[];
      if (!prefix) return commands;
      const [first, ...rest] = commands;
      return typeof first === 'string' ? [scopeIfAppPath(prefix, first), ...rest] : commands;
    }
    if (!prefix) return target;
    const serialized = this.router.serializeUrl(target as UrlTree);
    const scoped = scopeIfAppPath(prefix, serialized);
    return scoped === serialized ? target : this.router.parseUrl(scoped);
  });
}
