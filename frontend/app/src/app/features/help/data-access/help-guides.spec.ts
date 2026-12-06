import { describe, expect, it } from 'vitest';

import en from '../../../../assets/i18n/en.json';
import es from '../../../../assets/i18n/es.json';
import pt from '../../../../assets/i18n/pt.json';

import { Route } from '@angular/router';

import { ADMIN_ROUTES } from '../../admin/admin.routes';
import {
  HELP_GUIDES,
  HelpGuide,
  availableHelpGuides,
  chapterLook,
  guideAreas,
  guideIcon,
  guideScheme,
  guideSteps,
  guideTone,
  normalizeHelpSearch,
} from './help-guides';

describe('help guide availability', () => {
  it('shows no staff guides without the required capabilities', () => {
    expect(availableHelpGuides(() => false)).toEqual([]);
    expect(availableHelpGuides(capability => capability === 'listOwnCohorts')).toEqual([]);
  });

  it('requires Backoffice entry as well as the guide-specific permission', () => {
    const grants = new Set(['readUsers', 'createUsers']);
    expect(availableHelpGuides(capability => grants.has(capability))).toEqual([]);
    grants.add('openBackoffice');
    expect(
      availableHelpGuides(capability => grants.has(capability)).map(guide => guide.id),
    ).toEqual(['invite-user']);
  });

  it('combines both groups when the account has both sets of privileges', () => {
    const grants = new Set([
      'openBackoffice',
      'readUsers',
      'createUsers',
      'listOwnCohorts',
      'configureCohortParameters',
    ]);
    expect(
      availableHelpGuides(capability => grants.has(capability)).map(guide => guide.id),
    ).toEqual(['invite-students', 'invite-user']);
    grants.delete('createUsers');
    expect(
      availableHelpGuides(capability => grants.has(capability)).map(guide => guide.id),
    ).toEqual(['invite-students']);
  });

  it('offers the challenge guide only when challenge authoring is allowed', () => {
    const visible = availableHelpGuides(capability => capability === 'authorChallenges');
    expect(visible.map(guide => guide.id)).toEqual(['create-challenge']);
  });

  it('offers the community guides when course content can be read', () => {
    const visible = availableHelpGuides(capability => capability === 'readCourseContent');
    expect(visible.map(guide => guide.id)).toEqual([
      'community-search-feed',
      'community-ask-question',
      'community-interact-thread',
      'community-report-content',
    ]);
  });

  it('hides teacher guides (explore-course, invite-students) from accounts whose primary role is STUDENT', () => {
    const grants = new Set(['listOwnCohorts', 'readCourseContent', 'configureCohortParameters']);
    const guides = availableHelpGuides(capability => grants.has(capability), 'STUDENT');
    expect(guides.map(guide => guide.id)).not.toContain('explore-course');
    expect(guides.map(guide => guide.id)).not.toContain('invite-students');
    // But student community guides are still offered to STUDENT
    expect(guides.map(guide => guide.id)).toEqual([
      'community-search-feed',
      'community-ask-question',
      'community-interact-thread',
      'community-report-content',
    ]);
  });

  it('offers teacher guides (explore-course, invite-students) to staff with configureCohortParameters', () => {
    const grants = new Set(['listOwnCohorts', 'readCourseContent', 'configureCohortParameters']);
    const guides = availableHelpGuides(capability => grants.has(capability), 'PROFESSOR');
    expect(guides.map(guide => guide.id)).toContain('explore-course');
    expect(guides.map(guide => guide.id)).toContain('invite-students');
  });

  it('offers a Backoffice screen guide only with the entry and the permission of that screen', () => {
    const grants = new Set(['manageAlertThresholds']);
    expect(availableHelpGuides(capability => grants.has(capability))).toEqual([]);
    grants.add('openBackoffice');
    expect(
      availableHelpGuides(capability => grants.has(capability)).map(guide => guide.id),
    ).toEqual(['alerts']);
  });

  it('asks every screen guide for the Backoffice entry, but the system settings', () => {
    for (const guide of HELP_GUIDES.filter(item => item.screen && item.id !== 'system-settings')) {
      expect(guide.capabilities, guide.id).toContain('openBackoffice');
    }
  });

  it('offers the system settings guide to whoever may open that screen without the Backoffice', () => {
    // backofficeEntryGuard lets an account with openSystemSettings alone into /admin/settings.
    const grants = new Set(['openSystemSettings']);
    expect(
      availableHelpGuides(capability => grants.has(capability)).map(guide => guide.id),
    ).toEqual(['system-settings']);
  });

  it('keeps the policy and the areas of every screen guide', () => {
    // A change here must match the permission of the route the guide explains (ADMIN_ROUTES) and
    // the areas its dictionary entry lists.
    const policy = Object.fromEntries(
      HELP_GUIDES.filter(guide => guide.screen).map(guide => [
        guide.id,
        [...guide.capabilities, guide.screen!.areas],
      ]),
    );
    expect(policy).toEqual({
      'backoffice-home': ['openBackoffice', 'editGlobalConfig', 5],
      alerts: ['openBackoffice', 'manageAlertThresholds', 3],
      'data-monitor': ['openBackoffice', 'followSourcesFreshness', 3],
      'academic-summary': ['openBackoffice', 'viewAcademicSummary', 3],
      'teacher-panel': ['openBackoffice', 'openTeacherPanel', 3],
      'survey-kpis': ['openBackoffice', 'viewPlatformKpis', 3],
      'export-report': ['openBackoffice', 'useReportBuilder', 4],
      audit: ['openBackoffice', 'readAdministrativeAudit', 3],
      dashboards: ['openBackoffice', 'editGlobalConfig', 4],
      parameters: ['openBackoffice', 'readParameters', 3],
      'system-settings': ['openSystemSettings', 5],
      'llm-providers': ['openBackoffice', 'viewAiProviders', 2],
      'llm-models': ['openBackoffice', 'viewAiModels', 3],
      'ai-calibration': ['openBackoffice', 'viewAiCalibration', 4],
      'ai-usage-summary': ['openBackoffice', 'viewAiConsumption', 4],
      'ai-provider-balance': ['openBackoffice', 'viewAiConsumption', 3],
      'ai-features': ['openBackoffice', 'viewAiConsumption', 2],
      'ai-cost-trend': ['openBackoffice', 'viewAiConsumption', 2],
      'ai-course-usage': ['openBackoffice', 'viewAiConsumption', 2],
      'ai-credits': ['openBackoffice', 'viewAiConsumption', 3],
      'ai-systems': ['openBackoffice', 'viewAiConsumption', 3],
    });
  });

  it('links every screen guide to a route of the Backoffice', () => {
    const paths = (routes: readonly Route[], prefix: string): string[] =>
      routes.flatMap(route => {
        const path = route.path ? `${prefix}/${route.path}` : prefix;
        return [path, ...paths(route.children ?? [], path)];
      });
    const backoffice = new Set(paths(ADMIN_ROUTES, '/admin'));
    for (const guide of HELP_GUIDES.filter(item => item.screen)) {
      expect(backoffice.has(guide.screen!.route), guide.id).toBe(true);
    }
  });

  it('counts three steps for a guide that declares none, and the areas of a screen guide', () => {
    const byId = (id: string): HelpGuide => HELP_GUIDES.find(guide => guide.id === id)!;
    expect(guideSteps(byId('invite-user'))).toEqual([0, 1, 2]);
    expect(guideAreas(byId('invite-user'))).toEqual([]);
    expect(guideSteps(byId('alerts'))).toEqual([0, 1, 2, 3]);
    expect(guideAreas(byId('backoffice-home'))).toEqual([0, 1, 2, 3, 4]);
  });

  it('gives every guide a tone and an icon, from its category unless it sets its own', () => {
    for (const guide of HELP_GUIDES) {
      expect(['info', 'success', 'warning', 'danger'], guide.id).toContain(guideTone(guide));
      expect(guideIcon(guide), guide.id).toBeTruthy();
    }
    const byId = (id: string): HelpGuide => HELP_GUIDES.find(guide => guide.id === id)!;
    // No own tone or icon: the category decides.
    expect(guideTone(byId('review-grades'))).toBe(guideTone(byId('explore-course')));
    expect(guideIcon(byId('review-grades'))).toBe(guideIcon(byId('explore-course')));
    // An own tone wins over the category.
    expect(guideTone(byId('community-report-content'))).toBe('danger');
  });

  it('gives each community guide its own tone, icon and scheme', () => {
    const community = HELP_GUIDES.filter(guide => guide.category === 'community');
    expect(
      community.map(guide => [guide.id, guideTone(guide), guideIcon(guide), guide.scheme]),
    ).toEqual([
      ['community-search-feed', 'info', 'search', 'community-search-feed.svg'],
      ['community-ask-question', 'success', 'chat', 'community-ask-question.svg'],
      ['community-interact-thread', 'warning', 'users', 'community-interact-thread.svg'],
      ['community-report-content', 'danger', 'alert', 'community-report-content.svg'],
    ]);
    // Only the community guides have art of their own.
    expect(HELP_GUIDES.filter(guide => guide.scheme).length).toBe(community.length);
  });

  it('gives every guide a scheme: its own, or the one of its category', () => {
    const byId = (id: string): HelpGuide => HELP_GUIDES.find(guide => guide.id === id)!;
    for (const guide of HELP_GUIDES) {
      expect(guideScheme(guide), guide.id).toMatch(/\.svg$/);
    }
    expect(guideScheme(byId('community-ask-question'))).toBe('community-ask-question.svg');
    expect(guideScheme(byId('create-challenge'))).toBe('category-challenges.svg');
    // The guides of one category share its art.
    expect(guideScheme(byId('alerts'))).toBe('category-monitoring.svg');
    expect(guideScheme(byId('data-monitor'))).toBe(guideScheme(byId('alerts')));
    expect(guideScheme(byId('ai-credits'))).toBe(guideScheme(byId('ai-systems')));
  });

  it('normalizes accents, capitalization and surrounding whitespace', () => {
    expect(normalizeHelpSearch('  CALIFICACIÓN  ')).toBe('calificacion');
    expect(normalizeHelpSearch('Grades')).toBe('grades');
  });
});

describe('help guide translations', () => {
  function keys(value: unknown, prefix = ''): string[] {
    if (typeof value !== 'object' || value === null) return [prefix];
    return Object.entries(value).flatMap(([key, child]) => keys(child, `${prefix}.${key}`));
  }

  it('provides the same help content in every supported language', () => {
    expect(keys(en.helpCenter).sort()).toEqual(keys(es.helpCenter).sort());
    expect(keys(pt.helpCenter).sort()).toEqual(keys(es.helpCenter).sort());
  });

  it('provides every expanded challenge step, rule and option in every language', () => {
    for (const dictionary of [es.helpCenter, en.helpCenter, pt.helpCenter]) {
      const translated = new Set(keys(dictionary));
      const prefix = '.guides.create-challenge';
      for (const [section, count, fields] of [
        ['steps', 5, ['title', 'body']],
        ['sharedRules.steps', 8, ['title', 'body']],
        ['theoretical.steps', 4, ['title', 'body']],
        ['practical.steps', 7, ['title', 'body']],
        ['theoretical.options', 8, ['label', 'description']],
        ['practical.options', 4, ['label', 'description']],
      ] as const) {
        for (let index = 0; index < count; index++) {
          for (const field of fields) {
            expect(translated.has(`${prefix}.${section}.${index}.${field}`)).toBe(true);
          }
        }
      }
    }
  });

  it('provides the labels of the screen guides', () => {
    for (const dictionary of [es.helpCenter, en.helpCenter, pt.helpCenter]) {
      const translated = new Set(keys(dictionary));
      for (const label of ['purpose', 'location', 'open', 'areas', 'actions']) {
        expect(translated.has(`.screen.${label}`)).toBe(true);
      }
    }
  });

  it('provides every guide and step referenced by the catalog', () => {
    for (const dictionary of [es.helpCenter, en.helpCenter, pt.helpCenter]) {
      const translated = new Set(keys(dictionary));
      for (const guide of HELP_GUIDES) {
        expect(translated.has(`.categories.${guide.category}.title`)).toBe(true);
        const fields = [
          'title',
          'goal',
          'tip',
          ...(guide.id === 'create-challenge' ? [] : guideSteps(guide)).flatMap(step => [
            `steps.${step}.title`,
            `steps.${step}.body`,
          ]),
          ...(guide.screen ? ['location'] : []),
          ...guideAreas(guide).flatMap(area => [`areas.${area}.title`, `areas.${area}.body`]),
        ];
        for (const field of fields) {
          expect(translated.has(`.guides.${guide.id}.${field}`), `${guide.id}.${field}`).toBe(true);
        }
      }
    }
  });
});

describe('chapterLook', () => {
  it('takes the look of the category the chapter title names', () => {
    expect(chapterLook('Gestión de cursos y cohortes')).toEqual({
      tone: 'info',
      icon: 'book',
      scheme: 'category-courses.svg',
    });
    expect(chapterLook('Usuarios de la plataforma').scheme).toBe('category-users.svg');
  });

  it('picks the category named first, ignoring accents and case', () => {
    expect(chapterLook('Desafíos teóricos: elegir los modelos de IA').scheme).toBe(
      'category-challenges.svg',
    );
    expect(chapterLook('MONITOREO, reportes, configuración e inteligencia artificial').scheme).toBe(
      'category-monitoring.svg',
    );
  });

  it('matches whole words only', () => {
    // "materias" holds "ia" but is not about AI: it is a course word.
    expect(chapterLook('Materias del plan').scheme).toBe('category-courses.svg');
  });

  it('falls back to a neutral look without illustration when no word is known', () => {
    expect(chapterLook('Primeros pasos')).toEqual({ tone: 'info', icon: 'book', scheme: null });
  });
});
