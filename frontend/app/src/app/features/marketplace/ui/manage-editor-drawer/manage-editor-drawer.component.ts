import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { ActivatedRoute, Router, RouterOutlet } from '@angular/router';
import { GenericDrawer, GenericFilterChips, type GenericFilterChipOption } from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { injectManageMarketLink } from '../../data-access/manage-market-link';

export type PublishKind = 'item' | 'chest' | 'auction' | 'goal';

/** The things the store publishes, in the order of the panel's chips, with the route of each form. */
export const PUBLISH_KINDS: readonly { id: PublishKind; labelKey: string; path: string[] }[] = [
  { id: 'item', labelKey: 'marketplace.manage.startItem', path: ['publish'] },
  { id: 'chest', labelKey: 'marketplace.manage.startChest', path: ['publish', 'chest'] },
  { id: 'auction', labelKey: 'marketplace.manage.startAuction', path: ['publish', 'auction'] },
  { id: 'goal', labelKey: 'marketplace.manage.startGoal', path: ['publish', 'goal'] },
];

/**
 * Shared publish drawer that wraps a router outlet. Hosts the embedded form child routes
 * for catalog items, auctions, goals, and chests across marketplace management screens.
 */
@Component({
  selector: 'app-manage-editor-drawer',
  standalone: true,
  imports: [GenericDrawer, GenericFilterChips, OverlayFocusDirective, RouterOutlet, TPipe],
  template: `
    <generic-drawer
      confirmClose
      [open]="editorOpen()"
      [title]="editorTitle()"
      [closeLabel]="'common.actions.close' | t"
      width="min(48rem, 100vw)"
      [style.--editor-fill]="editorFill()"
      (closeRequested)="closeEditor()"
    >
      @if (showKindChips() && editorKind(); as kind) {
        <generic-filter-chips
          class="kind-chips"
          appearance="pill"
          [label]="'marketplace.manage.publishKindAria' | t"
          [multiple]="false"
          [options]="kindOptions()"
          [value]="[kind]"
          (valueChange)="onKindChange($event)"
        />
      }
      <router-outlet (activate)="onEditorActivate()" (deactivate)="onEditorDeactivate()" />
    </generic-drawer>
  `,
  styleUrl: './manage-editor-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ManageEditorDrawerComponent {
  private readonly i18n = inject(I18nPort);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);
  private readonly link = injectManageMarketLink();

  readonly courseId = input.required<string>();
  readonly closeLink = input<readonly unknown[] | undefined>(undefined);
  /**
   * Shows the chips that switch between the things the store publishes. Their routes live under
   * the catalog, so only the catalog shows them; a section's drawer creates its own kind only.
   */
  readonly showKindChips = input(true);

  readonly closed = output<void>();

  /** Title of the panel: the active child route names it (`data.editorTitleKey`). */
  readonly editorTitle = signal('');

  /** Whether the drawer panel is currently open. */
  readonly editorOpen = signal(false);

  /** What the open panel publishes (item, chest, auction, goal); unset while editing. */
  readonly editorKind = signal<PublishKind | undefined>(undefined);

  /**
   * Height the form in the panel takes to leave no scroll behind it: the screen minus the panel's
   * header and padding, and the type chips when there are some. The form pins its buttons to the
   * bottom of that height.
   */
  readonly editorFill = computed(() =>
    this.showKindChips() && this.editorKind() ? 'calc(100dvh - 7.6rem)' : 'calc(100dvh - 4.8rem)',
  );

  protected readonly kindOptions = computed((): GenericFilterChipOption[] => {
    this.i18n.lang();
    return PUBLISH_KINDS.map(kind => ({
      value: kind.id,
      label: this.i18n.t(kind.labelKey),
    }));
  });

  private leafData(): Record<string, unknown> {
    let current: ActivatedRoute = this.route;
    while (current.firstChild) {
      current = current.firstChild;
    }
    return current.snapshot.data;
  }

  /** The chips move between the things that can be published; the form guards unsaved work. */
  protected onKindChange(values: string[]): void {
    const kind = PUBLISH_KINDS.find(candidate => candidate.id === values[0]);
    if (!kind || kind.id === this.editorKind()) return;
    void this.router.navigate(this.link(this.courseId(), ...kind.path));
  }

  protected onEditorActivate(): void {
    const data = this.leafData();
    const kind: unknown = data['editorKind'];
    this.editorKind.set(PUBLISH_KINDS.find(candidate => candidate.id === kind)?.id);
    const key: unknown = data['editorTitleKey'];
    this.editorTitle.set(typeof key === 'string' ? this.i18n.t(key) : '');
    this.editorOpen.set(true);
  }

  protected onEditorDeactivate(): void {
    this.editorOpen.set(false);
    this.editorKind.set(undefined);
    this.closed.emit();
  }

  /**
   * The panel asked to close (X, Escape, the backdrop): go back to the section. The form guards
   * its own unsaved work, so a dirty form asks first and the panel stays until it answers.
   */
  protected closeEditor(): void {
    const explicit = this.closeLink();
    if (explicit) {
      void this.router.navigate(explicit);
      return;
    }
    const data = this.leafData();
    const returnTo = data['returnTo'];
    if (typeof returnTo === 'string') {
      void this.router.navigate(
        returnTo ? this.link(this.courseId(), returnTo) : this.link(this.courseId()),
      );
      return;
    }
    void this.router.navigate(this.link(this.courseId()));
  }
}
