import {
  afterNextRender,
  booleanAttribute,
  ChangeDetectionStrategy,
  Component,
  computed,
  ElementRef,
  inject,
  input,
  viewChild,
} from '@angular/core';
import { Params, UrlTree } from '@angular/router';

import { GenericSubtitle, GenericTitle } from '@2026-p4-fe/ui';

import { I18nPort } from '../../i18n';
import { BackLinkComponent } from '../../../shared/ui/back-link/back-link.component';
import { BreadcrumbService } from '../breadcrumb/breadcrumb.service';

let nextInstanceId = 0;

/**
 * Root of a screen (T-06): the back link, the `h1` and the actions in one header that stays in view
 * under the top bar while the page scrolls, then the content. The back link goes to the parent
 * crumb by default, so every screen gets one in the same place; pass `backLink` only when the way
 * back needs something the crumb drops (a tab, filters). See `docs/design/navigation.md`.
 *
 * TODO(ui-kit#506): replace with GenericPageHeader once it covers backHidden, backWaiting,
 * titleHidden, focusTitle, the title transition, a [titleAside] slot and the sticky choice.
 */
@Component({
  selector: 'app-page',
  imports: [BackLinkComponent, GenericSubtitle, GenericTitle],
  template: `
    <section
      class="page"
      [attr.aria-labelledby]="titleInContent() ? null : titleId"
      [attr.aria-label]="titleInContent() ? title() : null"
    >
      <header class="head">
        @if (back(); as back) {
          <app-back-link
            [class.waiting]="backWaiting()"
            [attr.inert]="backWaiting() ? '' : null"
            [to]="back.to"
            [queryParams]="back.queryParams"
            [label]="back.label"
            [ariaLabel]="back.ariaLabel"
          />
        }
        @if (!titleInContent()) {
          <div class="title-row" [class.title-hidden]="titleHidden()">
            <div class="titles">
              <!-- titleAside: something about the title itself, such as its help, right after it. -->
              <div class="title-line">
                <generic-title
                  #pageTitle
                  tabindex="-1"
                  [attr.id]="titleId"
                  [level]="titleLevel()"
                  [class.tpi-sr-only]="titleHidden()"
                  [style.view-transition-name]="titleTransitionName()"
                >
                  {{ title() }}
                </generic-title>
                <ng-content select="[titleAside]" />
              </div>
              @if (subtitle()) {
                <generic-subtitle>{{ subtitle() }}</generic-subtitle>
              }
            </div>
            <div class="actions"><ng-content select="[actions]" /></div>
          </div>
        }
      </header>
      <ng-content />
    </section>
  `,
  styleUrl: './page.component.css',
  host: { '[class.viewport]': 'viewport()' },
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PageComponent {
  private readonly breadcrumb = inject(BreadcrumbService);
  private readonly i18n = inject(I18nPort);

  /** The title (an `h1` unless `titleLevel` says otherwise), already translated. */
  readonly title = input.required<string>();
  readonly subtitle = input<string>();
  /**
   * Heading level of the title. 1 for a screen of its own; 2 for a screen drawn inside a layout
   * that already owns the `h1` (the course header around the community tabs).
   */
  readonly titleLevel = input<1 | 2>(1);
  /** The projected content already supplies the screen's title. */
  readonly titleInContent = input(false, { transform: booleanAttribute });
  /** Let a projected editor occupy the remaining viewport height. */
  readonly viewport = input(false, { transform: booleanAttribute });
  /** Moves the focus to the title when the screen opens, so keyboard and screen reader users land on it. */
  readonly focusTitle = input(false, { transform: booleanAttribute });
  /** Name this title takes in a view transition, so it can morph into the next screen's. */
  readonly titleTransitionName = input<string | null>(null);
  /** Where back goes when the parent crumb is not enough; leave out to use the parent crumb. */
  readonly backLink = input<string | readonly unknown[] | UrlTree>();
  /** Name of the `backLink` destination ("Funcionalidades"); leave out for a plain "Back". */
  readonly backLabel = input<string>();
  /** Query `backLink` keeps (a tab, filters). Leave out when `backLink` is a `UrlTree`. */
  readonly backQueryParams = input<Params | null>(null);
  /**
   * Leaves the back link out, for a screen whose own actions already lead out of it (a wizard with
   * «Cancelar») and that needs the height for its work. The breadcrumb stays the way up.
   */
  readonly backHidden = input(false, { transform: booleanAttribute });
  /**
   * Keeps the back link in place so the page does not jump, but makes it invisible and inert
   * while an action is in progress (e.g. while opening a chest).
   */
  readonly backWaiting = input(false, { transform: booleanAttribute });
  /**
   * Leaves the title visible only to screen readers (`.tpi-sr-only`), for screens where the main
   * card already names the entity (e.g. an auction, a goal or an open chest) and a visible `h1`/`h2`
   * right below the back link would be redundant.
   */
  readonly titleHidden = input(false, { transform: booleanAttribute });

  protected readonly titleId = `app-page-title-${nextInstanceId++}`;
  private readonly titleElement = viewChild<unknown, ElementRef<HTMLElement>>('pageTitle', {
    read: ElementRef,
  });

  constructor() {
    afterNextRender(() => {
      if (this.focusTitle()) this.titleElement()?.nativeElement.focus();
    });
  }

  /** The link shows the destination's name; its accessible name says the action. */
  protected readonly back = computed(() => {
    this.i18n.lang();
    if (this.backHidden()) return null;
    const parent = this.breadcrumb.parent();
    const explicit = this.backLink();
    const to = explicit ?? parent?.path;
    if (to === undefined) return null;
    // An explicit destination is not the parent crumb, so the parent's name must not stand in for it.
    const name = explicit ? this.backLabel() : parent?.label;
    const backWord = this.i18n.t('common.actions.back');
    // A label that already starts with the back phrase (e.g. "Volver a los cofres") must not be
    // wrapped in "Volver a …" again, which would announce "Volver a Volver a los cofres".
    const alreadyPrefixed =
      !!name && name.trim().toLowerCase().startsWith(backWord.trim().toLowerCase());
    return {
      to,
      queryParams: explicit ? (this.backQueryParams() ?? null) : null,
      label: name ?? backWord,
      ariaLabel:
        name && !alreadyPrefixed ? this.i18n.t('common.actions.backTo', { name }) : undefined,
    };
  });
}
