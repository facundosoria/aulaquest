import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  HostListener,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { GenericIcon } from '../icon/icon';
import { AppearanceService } from '../theme/appearance.service';
import { ThemeService } from '../theme/theme.service';
import { GenericNavItem } from './navbar.models';

/**
 * Application header: brand, navigation items, theme and appearance toggles, and a
 * hamburger menu on narrow viewports. Closes the mobile menu on any click outside.
 *
 * @deprecated Navigate with `generic-sidebar` and show notifications and the account in
 * `generic-topbar`. It will be removed in a future version.
 */
@Component({
  selector: 'generic-navbar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [GenericIcon],
  templateUrl: './navbar.html',
  styleUrl: './navbar.css',
})
export class GenericNavbar {
  private readonly host = inject(ElementRef);
  private readonly themeService = inject(ThemeService);
  private readonly appearanceService = inject(AppearanceService);

  /** Navigation entries. */
  readonly items = input<GenericNavItem[]>([]);
  /** Id of the entry marked as the current page. */
  readonly activeId = input<string | null>(null);
  /** Brand text shown beside the logo. Empty hides it. */
  readonly brandLabel = input('');
  /** Accessible label of the main navigation landmark. */
  readonly navLabel = input('Principal');
  /** Accessible label of the mobile navigation landmark. */
  readonly mobileNavLabel = input('Principal móvil');
  /** Accessible label of the theme button while the dark theme is active. */
  readonly lightThemeLabel = input('Cambiar a tema claro');
  /** Accessible label of the theme button while the light theme is active. */
  readonly darkThemeLabel = input('Cambiar a tema oscuro');
  /** Accessible label of the appearance button while the arcade appearance is active. */
  readonly soberAppearanceLabel = input('Cambiar a modo sobrio');
  /** Accessible label of the appearance button while the sober appearance is active. */
  readonly arcadeAppearanceLabel = input('Cambiar a modo arcade');
  /** Accessible label of the hamburger button while the mobile menu is open. */
  readonly closeMenuLabel = input('Cerrar menú');
  /** Accessible label of the hamburger button while the mobile menu is closed. */
  readonly openMenuLabel = input('Abrir menú');

  /** Emits the clicked navigation entry. */
  readonly itemClick = output<GenericNavItem>();

  /** Whether the mobile menu is expanded. */
  readonly mobileMenuOpen = signal(false);

  /** Whether the dark theme is active. */
  readonly isDarkMode = computed(() => this.themeService.theme() === 'dark');

  readonly themeIconLabel = computed(() =>
    this.isDarkMode() ? this.lightThemeLabel() : this.darkThemeLabel(),
  );

  /** Whether the arcade appearance is active. */
  readonly isArcade = computed(() => this.appearanceService.appearance() === 'arcade');

  readonly appearanceIconLabel = computed(() =>
    this.isArcade() ? this.soberAppearanceLabel() : this.arcadeAppearanceLabel(),
  );

  readonly hamburgerLabel = computed(() =>
    this.mobileMenuOpen() ? this.closeMenuLabel() : this.openMenuLabel(),
  );

  /** Expands or collapses the mobile menu. */
  toggleMobileMenu(): void {
    this.mobileMenuOpen.update(value => !value);
  }

  /** Switches between the light and the dark theme. */
  toggleTheme(): void {
    this.themeService.toggle();
  }

  /** Switches between the arcade and the sober appearance. */
  toggleAppearance(): void {
    this.appearanceService.toggle();
  }

  /** Emits `itemClick` and collapses the mobile menu. */
  select(item: GenericNavItem): void {
    this.itemClick.emit(item);
    this.mobileMenuOpen.set(false);
  }

  @HostListener('document:click', ['$event'])
  /** Collapses the mobile menu on any click outside the host. */
  onDocumentClick(event: Event): void {
    if (!this.host.nativeElement.contains(event.target as Node)) {
      this.mobileMenuOpen.set(false);
    }
  }
}
