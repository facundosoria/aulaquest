import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { LLM_PROVIDERS_HELP_TOPICS } from './help-topics';

export const LLM_PROVIDERS_HELP_SOURCES: Readonly<
  Record<keyof typeof LLM_PROVIDERS_HELP_TOPICS, HelpSources>
> = {
  global: [
    '2026-PIV-TPI-FE@821dc80:docs/llm-api-keys/README.md (lines 16, 68, 111, 118)',
    'defined by the module team, 2026-10-30',
  ],
  course: ['defined in admin.llm.providers.courseLede and admin.llm.providers.courseBudget'],
  mine: ['defined in admin.llm.providers.mineLede and admin.llm.providers.mineNote'],
  vault: [
    '2026-PIV-TPI-FE@821dc80:docs/llm-api-keys/README.md (lines 25-26, 42, 100)',
    'defined by the module team, 2026-10-30',
  ],
};
