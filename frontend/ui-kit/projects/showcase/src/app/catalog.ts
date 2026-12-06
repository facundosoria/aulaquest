import { COMPONENTS } from './components';

/** One routed showcase page and the sections it contains. */
export interface ShowcasePage {
  path: string;
  label: string;
  /** True for TPI-specific components, listed after the generic ones. */
  domain: boolean;
  sections: { id: string; label: string; components: string[] }[];
}

export const SHOWCASE_PAGES: ShowcasePage[] = [
  {
    path: 'foundations',
    label: 'Fundamentos',
    domain: false,
    sections: [
      { id: 'tokens', label: 'Superficies y acentos', components: ['generic-icon'] },
      {
        id: 'text',
        label: 'Texto',
        components: ['generic-subtitle', 'generic-text', 'generic-title'],
      },
    ],
  },
  {
    path: 'widget-tokens',
    label: 'Tokens Aula Quest',
    domain: false,
    sections: [{ id: 'widget-tokens', label: 'Paleta y tipografía', components: [] }],
  },
  {
    path: 'actions',
    label: 'Acciones',
    domain: false,
    sections: [{ id: 'buttons', label: 'Botones', components: ['generic-button', 'generic-icon'] }],
  },
  {
    path: 'status',
    label: 'Etiquetas',
    domain: false,
    sections: [{ id: 'badges', label: 'Badges', components: ['generic-badge', 'generic-icon'] }],
  },
  {
    path: 'feedback',
    label: 'Avisos y carga',
    domain: false,
    sections: [
      {
        id: 'alerts',
        label: 'Alertas y avisos',
        components: ['generic-button', 'generic-callout', 'generic-status-icon'],
      },
      {
        id: 'loading',
        label: 'Carga y progreso',
        components: [
          'generic-form-skeleton',
          'generic-progress',
          'generic-skeleton',
          'generic-spinner',
          'generic-steps-skeleton',
        ],
      },
    ],
  },
  {
    path: 'forms',
    label: 'Formularios',
    domain: false,
    sections: [
      {
        id: 'forms',
        label: 'Formularios',
        components: [
          'generic-checkbox',
          'generic-date-field',
          'generic-date-time-field',
          'generic-color-field',
          'generic-markdown-editor',
          'generic-mention-input',
          'generic-tag-input',
          'generic-input',
          'generic-otp-input',
          'generic-radio-group',
          'generic-search-field',
          'generic-select',
          'generic-label-info',
          'generic-chip-select',
          'generic-carousel',
          'generic-switch',
          'generic-textarea',
          'generic-time-field',
        ],
      },
      {
        id: 'checks',
        label: 'Casillas y opciones',
        components: ['generic-checkbox', 'generic-radio-group'],
      },
    ],
  },
  {
    path: 'selection',
    label: 'Selección',
    domain: false,
    sections: [
      {
        id: 'selection',
        label: 'Selección',
        components: [
          'generic-combobox',
          'generic-multiple-choice',
          'generic-icon-picker',
          'generic-option-cards',
          'generic-survey',
          'generic-switch',
          'generic-type-card',
        ],
      },
    ],
  },
  {
    path: 'navigation',
    label: 'Navegación',
    domain: false,
    sections: [
      {
        id: 'navigation',
        label: 'Navegación',
        components: [
          'generic-account-menu',
          'generic-avatar',
          'generic-back-link',
          'generic-breadcrumb',
          'generic-dropdown',
          'generic-link-card',
          'generic-segmented',
          'generic-navbar',
          'generic-page-header',
          'generic-sidebar',
          'generic-tabs',
          'generic-topbar',
          'generic-view-toggle',
        ],
      },
      {
        id: 'steps',
        label: 'Pasos y paginación',
        components: [
          'generic-pagination',
          'generic-stepper',
          'generic-steps-carousel',
          'generic-step-viewer',
        ],
      },
    ],
  },
  {
    path: 'containers',
    label: 'Contenedores',
    domain: false,
    sections: [
      {
        id: 'containers',
        label: 'Contenedores',
        components: [
          'generic-badge',
          'generic-button',
          'generic-card',
          'generic-content-card',
          'generic-data-list',
          'generic-disclosure',
          'generic-empty-state',
          'generic-item-icon',
          'generic-list-item',
          'generic-progress',
          'generic-stat',
          'generic-text',
        ],
      },
    ],
  },
  {
    path: 'overlays',
    label: 'Superposiciones',
    domain: false,
    sections: [
      {
        id: 'overlays',
        label: 'Superposiciones',
        components: [
          'generic-avatar',
          'generic-button',
          'generic-course-modal',
          'generic-confirm-modal',
          'generic-drawer',
          'generic-file-modal',
          'generic-icon',
          'generic-import-button',
          'generic-input',
          'generic-modal',
          'generic-popover',
          'generic-text',
          'generic-textarea',
          'generic-tooltip',
        ],
      },
      {
        id: 'tooltips',
        label: 'Tooltip',
        components: ['generic-button', 'generic-tooltip', 'genericIconButton'],
      },
    ],
  },
  {
    path: 'data',
    label: 'Datos',
    domain: false,
    sections: [
      {
        id: 'data',
        label: 'Datos',
        components: [
          'generic-cell-name',
          'generic-chart',
          'generic-countdown-timer',
          'generic-edit-view',
          'generic-filter',
          'generic-star-rating',
          'generic-table',
        ],
      },
    ],
  },
  {
    path: 'extras',
    label: 'Colaboración y datos',
    domain: false,
    sections: [
      {
        id: 'extras',
        label: 'Colaboración y datos',
        components: [
          'generic-copy-button',
          'generic-data-diff',
          'generic-citation-list',
          'generic-file-tree',
          'generic-palette-picker',
          'generic-reorder-list',
          'generic-timeline',
          'generic-user-mini-profile',
          'generic-profile-header',
        ],
      },
      {
        id: 'widgets',
        label: 'Widgets del home',
        components: [
          'generic-at-risk-students-widget',
          'generic-attendance-widget',
          'generic-backpack-widget',
          'generic-calendar-widget',
          'generic-course-attendance-widget',
          'generic-graded-work-widget',
          'generic-pending-challenges-widget',
          'generic-pending-corrections-widget',
          'generic-pending-surveys-widget',
          'generic-today-class-widget',
          'generic-to-resolve-widget',
          'generic-widget',
          'generic-widget-grid',
          'generic-widget-picker',
          'generic-widget-row',
        ],
      },
      {
        id: 'variants',
        label: 'Variantes nuevas',
        components: [
          'generic-button',
          'generic-stepper',
          'generic-section-card',
          'generic-progress',
        ],
      },
    ],
  },
  {
    path: 'technical',
    label: 'Contenido técnico',
    domain: false,
    sections: [
      {
        id: 'technical',
        label: 'Contenido técnico',
        components: ['generic-chat', 'generic-code-block', 'generic-math-block', 'generic-text'],
      },
      { id: 'markup', label: 'Texto con formato', components: ['generic-markup-view'] },
      { id: 'qr', label: 'Código QR', components: ['generic-qr-code'] },
    ],
  },
  {
    path: 'gamification',
    label: 'Gamificación',
    domain: true,
    sections: [
      {
        id: 'gamification',
        label: 'Gamificación',
        components: [
          'generic-avatar',
          'generic-badge-showcase',
          'generic-coin-counter',
          'generic-course-pill',
          'generic-insignia-icon',
          'generic-level-badge',
          'generic-mascot',
          'generic-streak-flame',
          'generic-ranking-leaderboard',
          'generic-xp-bar',
        ],
      },
    ],
  },
  {
    path: 'market-capabilities',
    label: 'Variantes del mercado',
    domain: true,
    sections: [
      {
        id: 'market-capabilities',
        label: 'Variantes reutilizables',
        components: [
          'generic-nav-tabs',
          'generic-filter-chips',
          'generic-section-card',
          'generic-status-label',
          'genericFitPage',
          'generic-market-hero',
        ],
      },
    ],
  },
  {
    path: 'economy',
    label: 'Economía e ítems',
    domain: true,
    sections: [
      {
        id: 'economy',
        label: 'Economía e ítems',
        components: [
          'generic-auction-card',
          'generic-button',
          'generic-coin-delta',
          'generic-goal-card',
          'generic-item-icon',
          'generic-item-slot',
          'generic-item-tile',
          'generic-offer-card',
          'generic-wallet',
        ],
      },
    ],
  },
  {
    path: 'learning',
    label: 'Aprendizaje',
    domain: true,
    sections: [
      {
        id: 'learning',
        label: 'Aprendizaje',
        components: [
          'generic-activity-kind-badge',
          'generic-activity-status-badge',
          'generic-course-card',
          'generic-course-header',
          'generic-course-meta-badges',
          'generic-course-outline',
          'generic-curriculum-graph',
          'generic-course-status-badge',
          'generic-grade-badge',
          'generic-lesson-header',
          'generic-rubric-panel',
        ],
      },
    ],
  },
];

/** A component the search can take the reader to. */
export interface SearchResult {
  selector: string;
  /** One line on when to use it. */
  when: string;
  /** Route of the page that shows it. */
  page: string;
  /** Id of the first section that shows it, used as the link fragment. */
  section: string;
}

const normalize = (text: string): string =>
  text
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase();

const SEARCH_INDEX: (SearchResult & { haystack: string })[] = [];
const seen = new Set<string>();
for (const page of SHOWCASE_PAGES) {
  for (const section of page.sections) {
    for (const selector of section.components) {
      const info = COMPONENTS[selector];
      if (seen.has(selector) || !info) continue;
      seen.add(selector);
      SEARCH_INDEX.push({
        selector,
        when: info.when,
        page: page.path,
        section: section.id,
        haystack: normalize(`${selector} ${info.when} ${page.label} ${section.label}`),
      });
    }
  }
}

/** Finds components whose name, "when to use it" line or group name contains every word of the query. */
export function searchComponents(query: string): SearchResult[] {
  const terms = normalize(query).split(/\s+/).filter(Boolean);
  if (!terms.length) return [];
  return SEARCH_INDEX.filter(entry => terms.every(term => entry.haystack.includes(term))).slice(
    0,
    8,
  );
}
