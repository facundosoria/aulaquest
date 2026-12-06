import type { Capability } from '../../services/permissions.service';
import type { NavIconName } from './navigation';

/**
 * Catalog of the Backoffice: its sections grouped by what the admin does in them. The shell rail
 * shows one item per group and the Backoffice shell shows the sections of the active group as tabs.
 */

export interface BackofficeSection {
  id: string;
  /** Translation key of the section's name. */
  labelKey: string;
  route: string;
  /** Capability the section's route requires; the section is hidden without it. */
  capability?: Capability;
  /** Prefix that keeps the section active, when it spans several routes. */
  match?: string;
}

export interface BackofficeGroup {
  id: string;
  /** Translation key of the group's name in the sidebar. */
  labelKey: string;
  /** Optional page heading key when the screen title expands the sidebar label (e.g. AI). */
  titleKey?: string;
  icon: NavIconName;
  sections: BackofficeSection[];
}

const NAV = 'admin.backoffice.sections';

/** Overview of the Backoffice. It is not part of any group: it is the way back to the dashboard. */
export const HOME_SECTION: BackofficeSection = {
  id: 'home',
  labelKey: 'admin.backoffice.nav.home',
  route: '/admin',
};

/** Sections of the Backoffice, grouped by what the admin does in them. */
export const GROUPS: readonly BackofficeGroup[] = [
  {
    id: 'accounts',
    labelKey: 'admin.backoffice.groups.accounts',
    icon: 'users',
    sections: [
      { id: 'users', labelKey: `${NAV}.users`, route: '/admin/users', capability: 'readUsers' },
      {
        id: 'whitelist',
        labelKey: `${NAV}.whitelist`,
        route: '/admin/whitelist',
        capability: 'manageWhitelist',
      },
      {
        id: 'organization',
        labelKey: `${NAV}.organization`,
        route: '/admin/organization',
        capability: 'readOrganizationEmailDomains',
      },
      {
        id: 'permissions',
        labelKey: `${NAV}.permissions`,
        route: '/admin/permissions',
        capability: 'readOrganizationPacks',
      },
    ],
  },
  {
    id: 'config',
    labelKey: 'admin.backoffice.groups.config',
    icon: 'sliders',
    sections: [
      {
        id: 'parameters',
        labelKey: `${NAV}.parameters`,
        route: '/admin/parameters',
        capability: 'readParameters',
      },
      {
        id: 'settings',
        labelKey: `${NAV}.settings`,
        route: '/admin/settings',
        // The screen serves both the SYS write and the organization Git grant; the page hides
        // the sections each one may not change.
        capability: 'openSystemSettings',
      },
    ],
  },
  {
    id: 'ai',
    labelKey: 'admin.backoffice.groups.ai',
    titleKey: 'admin.backoffice.groups.aiTitle',
    icon: 'bot',
    sections: [
      {
        id: 'providers',
        labelKey: `${NAV}.providers`,
        route: '/admin/llm/providers',
        capability: 'viewAiProviders',
      },
      {
        id: 'models',
        labelKey: `${NAV}.models`,
        route: '/admin/llm/models',
        capability: 'viewAiModels',
      },
      {
        // One tab, like the teacher's: the template, the test cases and the runs hang from it.
        id: 'calibration',
        labelKey: `${NAV}.calibration`,
        route: '/admin/llm/golden-set',
        match: '/admin/llm/golden-set',
        capability: 'viewAiCalibration',
      },
      {
        id: 'base-guide',
        labelKey: `${NAV}.baseGuide`,
        route: '/admin/llm/base-guide',
        capability: 'viewAiCalibration',
      },
      {
        id: 'student-keys',
        labelKey: `${NAV}.studentKeys`,
        route: '/admin/llm/student-keys',
        capability: 'viewAiModels',
      },
    ],
  },
  {
    // AI usage and cost (T07 llm-service). Its own group so its seven screens are the tabs, not a
    // second row of tabs nested inside "IA".
    id: 'ai-usage',
    labelKey: 'admin.backoffice.groups.aiUsage',
    icon: 'coin',
    sections: [
      {
        id: 'ai-summary',
        labelKey: `${NAV}.aiSummary`,
        route: '/admin/ai-consumption',
        capability: 'viewAiConsumption',
      },
      {
        id: 'ai-providers',
        labelKey: `${NAV}.aiProviders`,
        route: '/admin/ai-consumption/providers',
        capability: 'viewAiConsumption',
      },
      {
        id: 'ai-domains',
        labelKey: `${NAV}.aiDomains`,
        route: '/admin/ai-consumption/domains',
        capability: 'viewAiConsumption',
      },
      {
        id: 'ai-timeseries',
        labelKey: `${NAV}.aiTimeseries`,
        route: '/admin/ai-consumption/timeseries',
        capability: 'viewAiConsumption',
      },
      {
        id: 'ai-users',
        labelKey: `${NAV}.aiUsers`,
        route: '/admin/ai-consumption/users',
        capability: 'viewAiConsumption',
      },
      {
        id: 'ai-credits',
        labelKey: `${NAV}.aiCredits`,
        route: '/admin/ai-consumption/credits',
        capability: 'viewAiConsumption',
      },
      {
        id: 'ai-systems',
        labelKey: `${NAV}.aiSystems`,
        route: '/admin/ai-consumption/systems',
        capability: 'viewAiConsumption',
      },
    ],
  },
  {
    id: 'monitoring',
    labelKey: 'admin.backoffice.groups.monitoring',
    icon: 'eye',
    sections: [
      {
        id: 'alerts',
        labelKey: `${NAV}.alerts`,
        route: '/admin/alerts',
        capability: 'manageAlertThresholds',
      },
      {
        id: 'ingestion',
        labelKey: `${NAV}.ingestion`,
        route: '/admin/ingestion',
        capability: 'followSourcesFreshness',
      },
      {
        id: 'academic-summary',
        labelKey: `${NAV}.academicSummary`,
        route: '/admin/reports/academic-summary',
        capability: 'viewAcademicSummary',
      },
      {
        id: 'teacher-panel',
        labelKey: `${NAV}.teacherPanel`,
        route: '/admin/reports/teacher',
        // The panel of one course or the one of every course together: the same capability as the
        // `reports/teacher` route, so the menu never offers a screen the route would turn away.
        capability: 'openTeacherPanel',
      },
      {
        id: 'kpis',
        labelKey: `${NAV}.kpis`,
        route: '/admin/reports/kpis',
        capability: 'viewPlatformKpis',
      },
    ],
  },
  {
    id: 'reports',
    labelKey: 'admin.backoffice.groups.reports',
    icon: 'report',
    sections: [
      {
        id: 'report-builder',
        labelKey: `${NAV}.reportBuilder`,
        route: '/admin/reports/builder',
        capability: 'useReportBuilder',
      },
      {
        id: 'audit',
        labelKey: `${NAV}.audit`,
        route: '/admin/audit',
        capability: 'readAdministrativeAudit',
      },
      {
        id: 'dashboards',
        labelKey: `${NAV}.dashboards`,
        route: '/admin/dashboards',
        capability: 'editGlobalConfig',
      },
    ],
  },
];

export const SECTIONS: readonly BackofficeSection[] = [
  HOME_SECTION,
  ...GROUPS.flatMap(group => group.sections),
];

/**
 * Screens that hang from a section: where they live (a segment starting with a colon takes any value),
 * the section they belong to and the translation key of the name of the screen, which receives the
 * value of that segment as `name`. With `paramLabelPrefix`, the value is a code with a translated
 * name under that prefix (in camelCase) and the screen receives that name instead of the raw code.
 */
export const SUB_SCREENS: readonly {
  segments: readonly string[];
  sectionId: string;
  labelKey: string;
  paramLabelPrefix?: string;
  /** The value is a course id: the screen receives the name of that course, never the id. */
  paramIsCourse?: boolean;
}[] = [
  {
    segments: ['admin', 'parameters', ':key', 'history'],
    sectionId: 'parameters',
    labelKey: 'admin.backoffice.screens.parameterHistory',
  },
  {
    segments: ['admin', 'llm', 'golden-set', 'create'],
    sectionId: 'calibration',
    labelKey: 'calibrationFlow.routes.create',
  },
  {
    segments: ['admin', 'llm', 'golden-set', 'launch'],
    sectionId: 'calibration',
    labelKey: 'calibrationFlow.launch.title',
  },
  {
    segments: ['admin', 'llm', 'golden-set', 'review', ':rubricId'],
    sectionId: 'calibration',
    labelKey: 'calibrationFlow.routes.review',
  },
  {
    segments: ['admin', 'llm', 'golden-set', 'history'],
    sectionId: 'calibration',
    labelKey: 'courses.routes.calibrationHistory.title',
  },
  {
    segments: ['admin', 'llm', 'golden-set', 'runs', ':runId'],
    sectionId: 'calibration',
    labelKey: 'courses.routes.calibrationRun.title',
  },
  {
    segments: ['admin', 'ai-consumption', 'users', 'course', ':courseId'],
    sectionId: 'ai-users',
    labelKey: 'admin.backoffice.screens.course',
    paramIsCourse: true,
  },
  {
    segments: ['admin', 'ai-consumption', 'domains', ':domain'],
    sectionId: 'ai-domains',
    labelKey: 'admin.backoffice.screens.aiDomain',
    paramLabelPrefix: 'admin.aiConsumption.domains',
  },
  {
    segments: ['admin', 'reports', 'teacher', ':courseId'],
    sectionId: 'teacher-panel',
    labelKey: 'admin.backoffice.screens.course',
    paramIsCourse: true,
  },
  {
    segments: ['admin', 'users', 'new'],
    sectionId: 'users',
    labelKey: 'admin.backoffice.screens.userCreate',
  },
  {
    segments: ['admin', 'users', ':id', 'role'],
    sectionId: 'users',
    labelKey: 'admin.backoffice.screens.userRole',
  },
  {
    segments: ['admin', 'users', ':id', 'access'],
    sectionId: 'users',
    labelKey: 'organization.permissions.accountTitle',
  },
];

/**
 * Decodes a URL segment; a badly encoded one (for example `%E0%A4%A`) is returned as it came,
 * because `decodeURIComponent` throws on it and the breadcrumb must not break the layout.
 *
 * @param segment URL segment as it arrived.
 * @returns the decoded segment, or the raw one when it cannot be decoded.
 */
function safeDecode(segment: string): string {
  try {
    return decodeURIComponent(segment);
  } catch {
    return segment;
  }
}

/**
 * Matches a path against the location of a screen.
 *
 * @param path path of the current URL, without query or fragment.
 * @param segments location of the screen; a segment starting with a colon takes any value.
 * @returns the value of the colon segment ('' when there is none), or null when it does not match.
 */
export function matchScreen(path: string, segments: readonly string[]): string | null {
  const parts = path.split('/').filter(part => part !== '');
  if (parts.length !== segments.length) {
    return null;
  }
  let param = '';
  for (let index = 0; index < segments.length; index++) {
    if (segments[index].startsWith(':')) {
      param = safeDecode(parts[index]);
    } else if (segments[index] !== parts[index]) {
      return null;
    }
  }
  return param;
}
