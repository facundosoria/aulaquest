import type { GenericIconName } from '@2026-p4-fe/ui';

import { Capability } from '../../../core/services/permissions.service';
import { foldText } from '../../../core/utils/fold-text';

/** Groups of the help center; the Backoffice ones follow the groups of its menu. */
export type HelpCategory =
  | 'courses'
  | 'students'
  | 'challenges'
  | 'community'
  | 'users'
  | 'roles'
  | 'monitoring'
  | 'reports'
  | 'settings'
  | 'ai'
  | 'ai-usage';

/**
 * The screen a screen guide explains: where it lives, which the "open" link goes to, and how many
 * areas its "what you will find" list has.
 */
export interface HelpScreen {
  route: string;
  areas: number;
}

/** Tint of a guide in the list and the cards: the tones of the kit's `-bg` tokens. */
export type HelpTone = 'info' | 'success' | 'warning' | 'danger';

export interface HelpGuide {
  id: string;
  category: HelpCategory;
  /** Own tint; the category's when it does not say. */
  tone?: HelpTone;
  /** Own icon for the badge and the panel without art; the category's when it does not say. */
  icon?: GenericIconName;
  /** Own illustration, a file under `assets/help/schemes/`; the category's when it does not say. */
  scheme?: string;
  capabilities: readonly Capability[];
  /** Example view under the instructions, for the guides that have one. */
  preview?: 'course' | 'invitation' | 'grades' | 'challenge' | 'user' | 'role' | 'report';
  /** Numbered steps of the guide; three when it does not say. */
  steps?: number;
  /** Set on the guides that explain one screen of the Backoffice, rather than a task. */
  screen?: HelpScreen;
}

/** Steps of a guide that does not declare how many it has. */
export const DEFAULT_GUIDE_STEPS = 3;

/** The Backoffice screens are open to its staff only: every one of their guides asks for it too. */
const BACKOFFICE: Capability = 'openBackoffice';

/**
 * Each guide follows the same policy as the screens it describes. The screen guides are offered
 * inside an organization only, as the Backoffice screens are: a platform session has none.
 */
export const HELP_GUIDES: readonly HelpGuide[] = [
  {
    id: 'explore-course',
    category: 'courses',
    capabilities: ['listOwnCohorts', 'readCourseContent', 'configureCohortParameters'],
    preview: 'course',
  },
  {
    id: 'invite-students',
    category: 'students',
    capabilities: ['listOwnCohorts', 'configureCohortParameters'],
    preview: 'invitation',
  },
  {
    id: 'review-grades',
    category: 'courses',
    capabilities: ['listOwnCohorts', 'correctAttempts'],
    preview: 'grades',
  },
  {
    id: 'create-challenge',
    category: 'challenges',
    capabilities: ['authorChallenges'],
    preview: 'challenge',
  },
  {
    id: 'community-search-feed',
    category: 'community',
    capabilities: ['readCourseContent'],
    steps: 5,
    tone: 'info',
    icon: 'search',
    scheme: 'community-search-feed.svg',
  },
  {
    id: 'community-ask-question',
    category: 'community',
    capabilities: ['readCourseContent'],
    steps: 5,
    tone: 'success',
    // ponytail: the mock draws Lucide "message-circle", which the kit lacks; "chat" is the nearest.
    icon: 'chat',
    scheme: 'community-ask-question.svg',
  },
  {
    id: 'community-interact-thread',
    category: 'community',
    capabilities: ['readCourseContent'],
    steps: 4,
    tone: 'warning',
    icon: 'users',
    scheme: 'community-interact-thread.svg',
  },
  {
    id: 'community-report-content',
    category: 'community',
    capabilities: ['readCourseContent'],
    steps: 4,
    tone: 'danger',
    // ponytail: the mock draws Lucide "triangle-alert", which the kit lacks; "alert" is the nearest.
    icon: 'alert',
    scheme: 'community-report-content.svg',
  },
  {
    id: 'invite-user',
    category: 'users',
    capabilities: [BACKOFFICE, 'readUsers', 'createUsers'],
    preview: 'user',
  },
  {
    id: 'change-role',
    category: 'roles',
    capabilities: [BACKOFFICE, 'readUsers', 'manageUserRoles'],
    preview: 'role',
  },
  // Backoffice screens, grouped like its menu. Each one asks for the same permission as the screen
  // it explains, so a guide is never offered for a screen the account cannot open.
  {
    id: 'backoffice-home',
    category: 'monitoring',
    // A GESTOR also opens /admin, but sees the manager overview, not the ADMIN one this guide
    // explains (alerts, data, the attention queue): so the guide asks for the ADMIN permission.
    capabilities: [BACKOFFICE, 'editGlobalConfig'],
    screen: { route: '/admin', areas: 5 },
  },
  {
    id: 'alerts',
    category: 'monitoring',
    capabilities: [BACKOFFICE, 'manageAlertThresholds'],
    steps: 4,
    screen: { route: '/admin/alerts', areas: 3 },
  },
  {
    id: 'data-monitor',
    category: 'monitoring',
    capabilities: [BACKOFFICE, 'followSourcesFreshness'],
    screen: { route: '/admin/ingestion', areas: 3 },
  },
  {
    id: 'academic-summary',
    category: 'monitoring',
    capabilities: [BACKOFFICE, 'viewAcademicSummary'],
    screen: { route: '/admin/reports/academic-summary', areas: 3 },
  },
  {
    id: 'teacher-panel',
    category: 'monitoring',
    capabilities: [BACKOFFICE, 'openTeacherPanel'],
    steps: 4,
    screen: { route: '/admin/reports/teacher', areas: 3 },
  },
  {
    id: 'survey-kpis',
    category: 'monitoring',
    capabilities: [BACKOFFICE, 'viewPlatformKpis'],
    screen: { route: '/admin/reports/kpis', areas: 3 },
  },
  {
    id: 'export-report',
    category: 'reports',
    capabilities: [BACKOFFICE, 'useReportBuilder'],
    preview: 'report',
    steps: 4,
    screen: { route: '/admin/reports/builder', areas: 4 },
  },
  {
    id: 'audit',
    category: 'reports',
    capabilities: [BACKOFFICE, 'readAdministrativeAudit'],
    steps: 4,
    screen: { route: '/admin/audit', areas: 3 },
  },
  {
    id: 'dashboards',
    category: 'reports',
    capabilities: [BACKOFFICE, 'editGlobalConfig'],
    screen: { route: '/admin/dashboards', areas: 4 },
  },
  {
    id: 'parameters',
    category: 'settings',
    capabilities: [BACKOFFICE, 'readParameters'],
    steps: 4,
    screen: { route: '/admin/parameters', areas: 3 },
  },
  {
    id: 'system-settings',
    category: 'settings',
    // The one Backoffice screen `backofficeEntryGuard` opens without `openBackoffice`: an account
    // with `openSystemSettings` alone enters it, so its guide does not ask for the entry either.
    capabilities: ['openSystemSettings'],
    screen: { route: '/admin/settings', areas: 5 },
  },
  {
    id: 'llm-providers',
    category: 'ai',
    capabilities: [BACKOFFICE, 'viewAiProviders'],
    screen: { route: '/admin/llm/providers', areas: 2 },
  },
  {
    id: 'llm-models',
    category: 'ai',
    capabilities: [BACKOFFICE, 'viewAiModels'],
    screen: { route: '/admin/llm/models', areas: 3 },
  },
  {
    id: 'ai-calibration',
    category: 'ai',
    capabilities: [BACKOFFICE, 'viewAiCalibration'],
    screen: { route: '/admin/llm/golden-set', areas: 4 },
  },
  {
    id: 'ai-usage-summary',
    category: 'ai-usage',
    capabilities: [BACKOFFICE, 'viewAiConsumption'],
    screen: { route: '/admin/ai-consumption', areas: 4 },
  },
  {
    id: 'ai-provider-balance',
    category: 'ai-usage',
    capabilities: [BACKOFFICE, 'viewAiConsumption'],
    screen: { route: '/admin/ai-consumption/providers', areas: 3 },
  },
  {
    id: 'ai-features',
    category: 'ai-usage',
    capabilities: [BACKOFFICE, 'viewAiConsumption'],
    screen: { route: '/admin/ai-consumption/domains', areas: 2 },
  },
  {
    id: 'ai-cost-trend',
    category: 'ai-usage',
    capabilities: [BACKOFFICE, 'viewAiConsumption'],
    screen: { route: '/admin/ai-consumption/timeseries', areas: 2 },
  },
  {
    id: 'ai-course-usage',
    category: 'ai-usage',
    capabilities: [BACKOFFICE, 'viewAiConsumption'],
    screen: { route: '/admin/ai-consumption/users', areas: 2 },
  },
  {
    id: 'ai-credits',
    category: 'ai-usage',
    capabilities: [BACKOFFICE, 'viewAiConsumption'],
    screen: { route: '/admin/ai-consumption/credits', areas: 3 },
  },
  {
    id: 'ai-systems',
    category: 'ai-usage',
    capabilities: [BACKOFFICE, 'viewAiConsumption'],
    screen: { route: '/admin/ai-consumption/systems', areas: 3 },
  },
];

/**
 * Teacher help guide IDs that explain teacher operations and must not be offered to an account
 * whose primary role is STUDENT (even though STUDENT holds `course.cohort.configure` for TA duties).
 */
export const TEACHER_HELP_GUIDE_IDS: ReadonlySet<string> = new Set<string>([
  'explore-course',
  'invite-students',
]);

export function availableHelpGuides(
  can: (capability: Capability) => boolean,
  role?: string | null,
): readonly HelpGuide[] {
  const isStudent = role?.toUpperCase() === 'STUDENT';
  return HELP_GUIDES.filter(guide => {
    if (isStudent && TEACHER_HELP_GUIDE_IDS.has(guide.id)) {
      return false;
    }
    return guide.capabilities.every(can);
  });
}

/**
 * Tint, icon and illustration a guide takes from its category when it sets none of its own. The
 * community guides all have their own illustration, so their category has none.
 */
const CATEGORY_LOOK: Readonly<
  Record<HelpCategory, { tone: HelpTone; icon: GenericIconName; scheme?: string }>
> = {
  courses: { tone: 'info', icon: 'book', scheme: 'category-courses.svg' },
  students: { tone: 'success', icon: 'users', scheme: 'category-students.svg' },
  challenges: { tone: 'warning', icon: 'trophy', scheme: 'category-challenges.svg' },
  community: { tone: 'info', icon: 'chat' },
  users: { tone: 'success', icon: 'user', scheme: 'category-users.svg' },
  roles: { tone: 'warning', icon: 'key', scheme: 'category-roles.svg' },
  monitoring: { tone: 'info', icon: 'trending-up', scheme: 'category-monitoring.svg' },
  reports: { tone: 'info', icon: 'survey', scheme: 'category-reports.svg' },
  settings: { tone: 'warning', icon: 'sliders', scheme: 'category-settings.svg' },
  ai: { tone: 'info', icon: 'bot', scheme: 'category-ai.svg' },
  'ai-usage': { tone: 'success', icon: 'calculator', scheme: 'category-ai-usage.svg' },
};

/** Tint of a guide: its own, or the one of its category. */
export function guideTone(guide: HelpGuide): HelpTone {
  return guide.tone ?? CATEGORY_LOOK[guide.category].tone;
}

/** Illustration of a guide: its own, or the one of its category; none when neither has art. */
export function guideScheme(guide: HelpGuide): string | null {
  return guide.scheme ?? CATEGORY_LOOK[guide.category].scheme ?? null;
}

/** Icon of a guide: its own, or the one of its category. */
export function guideIcon(guide: HelpGuide): GenericIconName {
  return guide.icon ?? CATEGORY_LOOK[guide.category].icon;
}

/** Tint, icon and illustration of a guide, as the list and the hero draw them. */
export interface HelpGuideLook {
  readonly tone: HelpTone;
  readonly icon: GenericIconName;
  readonly scheme: string | null;
}

/**
 * Words of a manual chapter title that point to a category, checked on the folded title. A chapter
 * of the manual is free text written per audience, so its category is a guess, never a contract.
 */
const CHAPTER_KEYWORDS: readonly (readonly [HelpCategory, RegExp])[] = [
  ['ai-usage', /\b(creditos?|consumo|uso de (la )?ia)\b/],
  ['challenges', /\b(desafios?|examen(es)?|evaluacion(es)?|ejercicios?)\b/],
  ['courses', /\b(cursos?|cohortes?|materias?|clases?|asistencias?|contenidos?)\b/],
  ['students', /\b(estudiantes?|alumnos?|inscripcion(es)?|invitacion(es)?)\b/],
  ['community', /\b(comunidad|foros?|publicacion(es)?)\b/],
  ['users', /\b(usuarios?|cuentas?|perfil(es)?)\b/],
  ['roles', /\b(roles?|permisos?)\b/],
  ['monitoring', /\b(monitoreo|alertas?|panel(es)?|tablero)\b/],
  ['reports', /\b(reportes?|informes?|estadisticas?)\b/],
  ['settings', /\b(configuracion(es)?|ajustes?|parametros?)\b/],
  ['ai', /\b(inteligencia artificial|ia|asistentes?|modelos?|llm)\b/],
];

/** Look of a manual chapter whose title names no known category. */
const NEUTRAL_LOOK: HelpGuideLook = { tone: 'info', icon: 'book', scheme: null };

/**
 * Look of a manual chapter: the one of the category its title names first, so "Desafíos: elegir
 * los modelos de IA" is a challenge chapter, not an AI one. A title with no known word gets a
 * neutral tint and icon, without illustration.
 */
export function chapterLook(title: string): HelpGuideLook {
  const folded = foldText(title);
  let found: { readonly category: HelpCategory; readonly at: number } | null = null;
  for (const [category, pattern] of CHAPTER_KEYWORDS) {
    const at = folded.search(pattern);
    if (at >= 0 && (!found || at < found.at)) found = { category, at };
  }
  if (!found) return NEUTRAL_LOOK;
  const look = CATEGORY_LOOK[found.category];
  return { tone: look.tone, icon: look.icon, scheme: look.scheme ?? null };
}

/** Indexes of the numbered steps of a guide, from 0. */
export function guideSteps(guide: HelpGuide): readonly number[] {
  return indexes(guide.steps ?? DEFAULT_GUIDE_STEPS);
}

/** Indexes of the "what you will find" areas of a screen guide; none for a task guide. */
export function guideAreas(guide: HelpGuide): readonly number[] {
  return indexes(guide.screen?.areas ?? 0);
}

function indexes(count: number): readonly number[] {
  return Array.from({ length: count }, (_, index) => index);
}

/** Accent-insensitive search, the way every local search of the app compares texts. */
export function normalizeHelpSearch(value: string): string {
  return foldText(value);
}
