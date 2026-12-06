import { describe, expect, it } from 'vitest';

import en from '../../../../assets/i18n/en.json';
import es from '../../../../assets/i18n/es.json';
import pt from '../../../../assets/i18n/pt.json';
import {
  AGENT_TOOL_GROUP_IDS,
  AGENT_TOOLS,
  AgentTool,
  filterAgentTools,
  normalizeSearch,
  toolKey,
} from './agent-tools.catalog';

/**
 * `@McpTool` names of tpi-mcp at the deployed commit 3358286 that need only `agent.read`
 * (ReadTools and the read half of MarketTools).
 */
const READ = [
  'get_challenge',
  'get_cohort',
  'get_cohort_summary',
  'get_course_import',
  'get_course_structure',
  'get_criteria_catalog',
  'get_criteria_presets',
  'get_grade_summary',
  'get_item',
  'get_pending_corrections_summary',
  'get_rubric',
  'get_technology_catalog',
  'get_theoretical_content',
  'list_bank_categories',
  'list_challenges',
  'list_contents',
  'list_course_bases',
  'list_course_imports',
  'list_evaluation_profiles',
  'list_market_items',
  'list_market_templates',
  'list_my_cohorts',
  'list_sections',
  'search_items',
  'validate_rubric',
];

/** Mirrors DraftTools and the write half of MarketTools: these tools need `agent.draft`. */
const DRAFT = [
  'clone_cohort_draft',
  'compose_theoretical_quiz',
  'create_auction_draft',
  'create_chest_draft',
  'create_cohort_draft',
  'create_goal_draft',
  'create_hidden_section',
  'create_item',
  'create_items',
  'create_link_content',
  'create_market_offer_draft',
  'create_theoretical_challenge',
  'import_course',
  'validate_course_import',
];

const DEPLOYED = [...READ, ...DRAFT].sort();

function lookup(dictionary: unknown, key: string): unknown {
  return key
    .split('.')
    .reduce<unknown>(
      (node, part) =>
        node && typeof node === 'object' ? (node as Record<string, unknown>)[part] : undefined,
      dictionary,
    );
}

const describeFromSpanish = (tool: AgentTool): string => String(lookup(es, tool.descriptionKey));

describe('agent tool catalog', () => {
  it('lists exactly the 39 deployed tools, 25 to read and 14 to draft', () => {
    expect(AGENT_TOOLS.map(tool => tool.name).sort()).toEqual(DEPLOYED);
    expect(DEPLOYED).toHaveLength(39);
    expect(
      AGENT_TOOLS.filter(tool => tool.scope === 'agent.read')
        .map(tool => tool.name)
        .sort(),
    ).toEqual(READ);
    expect(
      AGENT_TOOLS.filter(tool => tool.scope === 'agent.draft')
        .map(tool => tool.name)
        .sort(),
    ).toEqual(DRAFT);
  });

  it('describes every tool and names every group in es, en and pt', () => {
    for (const dictionary of [es, en, pt]) {
      for (const tool of AGENT_TOOLS) {
        expect(typeof lookup(dictionary, tool.descriptionKey), tool.descriptionKey).toBe('string');
      }
      for (const id of AGENT_TOOL_GROUP_IDS) {
        const key = `profile.agentAccess.install.tools.groups.${id}`;
        expect(typeof lookup(dictionary, key), key).toBe('string');
      }
    }
  });

  it('turns a tool name into its i18n key segment', () => {
    expect(toolKey('list_course_bases')).toBe('listCourseBases');
    expect(toolKey('get_item')).toBe('getItem');
  });

  it('ignores case and accents when searching', () => {
    expect(normalizeSearch('Creá RÚBRICA')).toBe('crea rubrica');
  });

  it('keeps every group, in catalog order, without a filter', () => {
    const groups = filterAgentTools(AGENT_TOOLS, '', '', describeFromSpanish);
    expect(groups.map(group => group.id)).toEqual([...AGENT_TOOL_GROUP_IDS]);
    expect(groups.reduce((sum, group) => sum + group.tools.length, 0)).toBe(AGENT_TOOLS.length);
  });

  it('filters by scope and drops the groups left empty', () => {
    const groups = filterAgentTools(AGENT_TOOLS, 'agent.draft', '', describeFromSpanish);
    expect(groups.reduce((sum, group) => sum + group.tools.length, 0)).toBe(DRAFT.length);
    expect(groups.map(group => group.id)).not.toContain('rubrics');
  });

  it('searches the name and the translated description', () => {
    const byName = filterAgentTools(AGENT_TOOLS, '', 'get_rubric', describeFromSpanish);
    expect(byName.flatMap(group => group.tools).map(tool => tool.name)).toEqual(['get_rubric']);

    const byText = filterAgentTools(AGENT_TOOLS, 'agent.draft', 'pregunta', describeFromSpanish);
    expect(byText.flatMap(group => group.tools).map(tool => tool.name)).toEqual([
      'create_item',
      'create_items',
      'create_theoretical_challenge',
      'compose_theoretical_quiz',
    ]);
  });

  it('keeps the market tools together in their own group', () => {
    const market = filterAgentTools(AGENT_TOOLS, '', '', describeFromSpanish).find(
      group => group.id === 'market',
    );
    expect(market?.tools.map(tool => tool.name)).toEqual([
      'list_market_templates',
      'list_market_items',
      'create_market_offer_draft',
      'create_chest_draft',
      'create_goal_draft',
      'create_auction_draft',
    ]);
  });

  it('returns no group when nothing matches', () => {
    expect(filterAgentTools(AGENT_TOOLS, '', 'zzz', describeFromSpanish)).toEqual([]);
  });
});
