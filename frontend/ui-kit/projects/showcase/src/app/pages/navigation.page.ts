import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import {
  AppearanceService,
  GenericAccountMenu,
  GenericAppShell,
  GenericAvatar,
  GenericBackLink,
  GenericBreadcrumb,
  GenericButton,
  GenericDropdown,
  GenericHelpGuide,
  GenericIconName,
  GenericLinkCard,
  GenericNavbar,
  GenericPagination,
  GenericSegmented,
  GenericSelect,
  GenericShellItem,
  GenericSidebar,
  GenericStepper,
  GenericStepsCarousel,
  GenericTabs,
  GenericTopbar,
  GenericViewToggle,
  ThemeService,
  ViewMode,
} from '@2026-p4-fe/ui/public-api';

/** Showcase page: Navegación. */
import { KitUses } from '../kit-uses';

import { EventLine } from '../event-line';

@Component({
  selector: 'tpi-showcase-navigation',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [
    EventLine,
    KitUses,
    GenericAccountMenu,
    GenericAppShell,
    GenericAvatar,
    GenericBackLink,
    GenericLinkCard,
    GenericBreadcrumb,
    GenericButton,
    GenericDropdown,
    GenericNavbar,
    GenericPagination,
    GenericSegmented,
    GenericSelect,
    GenericSidebar,
    GenericStepper,
    GenericStepsCarousel,
    GenericTabs,
    GenericTopbar,
    GenericViewToggle,
  ],
  templateUrl: './navigation.page.html',
})
export class NavigationPage {
  readonly navigationEvent = signal('');
  readonly stepsEvent = signal('');
  readonly segment = signal('all');

  readonly view = signal<ViewMode>('cards');

  readonly tab = signal('catalog');
  readonly subTab = signal('published');

  readonly page = signal(0);
  readonly pageSize = signal(10);

  readonly accountOpen = signal(false);
  /** Topbar demo: opening each counter's button clears it. */
  readonly unreadNotifications = signal(3);
  readonly unreadMessages = signal(120);
  readonly topbarAccountOpen = signal(false);
  readonly appearance = inject(AppearanceService);
  readonly theme = inject(ThemeService);
  readonly demoUser = { name: 'Manuel Sosa', role: 'Estudiante', initials: 'MS' };

  readonly navItem = signal('courses');

  readonly shellExpanded = signal(false);
  readonly shellAccountOpen = signal(false);
  readonly shellLanguage = signal('es');
  readonly shellUser = { name: 'Profesor1 T.', role: 'Profesor', initials: 'PT' };
  readonly profileLinks: { id: string; label: string; icon: GenericIconName }[] = [
    { id: 'profile', label: 'Mi perfil', icon: 'user' },
    { id: 'character', label: 'Mi personaje', icon: 'swords' },
    { id: 'ai-keys', label: 'Mis keys de IA', icon: 'key' },
    { id: 'git', label: 'Mis credenciales de Git', icon: 'terminal' },
  ];
  readonly shellActive = signal('courses');
  readonly shellItems: GenericShellItem[] = [
    { id: 'courses', label: 'Mis cursos', icon: 'book', href: '#navigation' },
    { id: 'store', label: 'Tienda', icon: 'store', href: '#navigation' },
    { id: 'wallet', label: 'Billetera', icon: 'bag', href: '#navigation' },
    { id: 'backpack', label: 'Mochila', icon: 'backpack', href: '#navigation' },
  ];
  readonly shellSecondary: GenericShellItem[] = [
    { id: 'help', label: 'Ayuda', icon: 'chat', href: '#navigation' },
  ];

  readonly helpGuide: GenericHelpGuide = {
    title: 'Publicar una oferta',
    purpose: 'Vendé un ítem en la tienda paso a paso.',
    breadcrumbs: ['Tienda', 'Ofertas'],
    locationSteps: [{ text: 'Abrí la sección Tienda.', bold: 'Tienda' }],
    steps: [
      {
        text: 'Completá el formulario y elegí el ítem que querés vender.',
        bold: 'Nueva oferta',
        image: {
          src: 'data:image/svg+xml,%3Csvg xmlns=%22http://www.w3.org/2000/svg%22 width=%22640%22 height=%22360%22%3E%3Crect width=%22640%22 height=%22360%22 fill=%22%23202a44%22/%3E%3Crect x=%2280%22 y=%2260%22 width=%22480%22 height=%22240%22 rx=%2212%22 fill=%22%232d3b5e%22/%3E%3Crect x=%22120%22 y=%22100%22 width=%22200%22 height=%2216%22 rx=%228%22 fill=%22%23637fb8%22/%3E%3Crect x=%22120%22 y=%22150%22 width=%22400%22 height=%2260%22 rx=%228%22 fill=%22%23182236%22/%3E%3Crect x=%22120%22 y=%22240%22 width=%22140%22 height=%2236%22 rx=%228%22 fill=%22%233d8bfd%22/%3E%3C/svg%3E',
          alt: 'Formulario de nueva oferta',
          highlights: [{ x: 18, y: 55, width: 64, height: 18 }],
        },
      },
      { text: 'Revisá los datos y publicá la oferta.', bold: 'Publicar' },
    ],
    note: 'Podés pausar la oferta desde la misma sección.',
    suggestions: ['¿Cómo edito una oferta?', '¿Cómo la pauso?'],
    screen: 'store',
  };
}
