import type { HelpSources } from '../../core/ui/help-hint/help-hint.models';
import type { ROADMAP_HELP_TOPICS } from './help-topics';

const OWNER = 'defined by the module team, 2026-11-01';

export const ROADMAP_HELP_SOURCES: Readonly<Record<keyof typeof ROADMAP_HELP_TOPICS, HelpSources>> =
  {
    nodeName: [
      '2026-PIV-TPI-FE:src/app/features/roadmap/embeds/section-nodes/roadmap-section-nodes.component.ts (titleOf reads node.name)',
      '2026-PIV-TPI-FE:docs/roadmap/e02-challenge-source.md (E-13)',
      '2026-PIV-TPI-FE:src/assets/i18n/es.json (entityEditor.scopeBody)',
      'defined by the module team, 2026-10-27',
    ],
    requirementsPicker: [
      '2026-PIV-TPI-FE:src/app/features/roadmap/pages/requirements-picker-page/requirements-picker-page.component.html (page-head, heading, subtitle)',
      '2026-PIV-TPI-FE:src/assets/i18n/es.json (requirementsPicker.subtitleNode, requirementsPicker.subtitleUnit)',
      OWNER,
    ],
    combineRequirements: [
      '2026-PIV-TPI-FE:src/app/features/roadmap/pages/requirements-picker-page/requirements-picker-page.component.html (openCombine, requirements-combine-hint)',
      '2026-PIV-TPI-FE:src/assets/i18n/es.json (requirementsPicker.groupHint, requirementsPicker.combine.hint)',
      OWNER,
    ],
    multipleRoadmaps: [
      '2026-PIV-TPI-FE:src/app/features/roadmap/pages/course-roadmaps-page/course-roadmaps-page.component.html (multiple.label, multiple.hint, multiple.needed)',
      '2026-PIV-TPI-FE:src/assets/i18n/es.json (courseRoadmaps.multiple.hint, courseRoadmaps.multiple.needed)',
      OWNER,
    ],
  };
