import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericIcon,
  GenericIconName,
  GenericListItem,
  GenericSearchField,
  GenericSectionCard,
  GenericSegmentedOption,
  GenericSegmented,
  GenericText,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import {
  AGENT_TOOLS,
  AgentTool,
  AgentToolGroupId,
  AgentToolScope,
  filterAgentTools,
} from '../../data-access/agent-tools.catalog';
import { AGENT_SCOPE_BADGES } from '../agent-scope-badge';

/** What the agent is refused even when asked, in the order the catalog lists it. */
const CANNOT_KEYS = [
  'publish',
  'edit',
  'visible',
  'market',
  'grade',
  'files',
  'settings',
  'accounts',
];

/** Decorative icon of each group; the group name next to it carries the meaning. */
const GROUP_ICONS: Readonly<Record<AgentToolGroupId, GenericIconName>> = {
  course: 'book',
  courseDrafts: 'edit',
  cohortSummaries: 'trending-up',
  courseImport: 'upload',
  questionBank: 'quiz',
  challenges: 'swords',
  rubrics: 'sliders',
  market: 'store',
};

/**
 * The tools an agent can call through the MCP server, searchable and filtered by scope, and the
 * things it can never do. Every group is a card with all its tools in view.
 */
@Component({
  selector: 'app-agent-tool-catalog',
  standalone: true,
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericEmptyState,
    GenericIcon,
    GenericListItem,
    GenericSearchField,
    GenericSectionCard,
    GenericSegmented,
    GenericText,
    GenericTitle,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './agent-tool-catalog.component.html',
  styleUrl: './agent-tool-catalog.component.css',
})
export class AgentToolCatalogComponent {
  private readonly i18n = inject(I18nPort);

  /** The catalog; the deployed tools by default. */
  readonly tools = input<readonly AgentTool[]>(AGENT_TOOLS);

  protected readonly query = signal('');
  protected readonly scope = signal<AgentToolScope | ''>('');
  protected readonly badges = AGENT_SCOPE_BADGES;
  protected readonly cannotKeys = CANNOT_KEYS;
  protected readonly groupIcons = GROUP_ICONS;

  protected readonly total = computed(() => this.tools().length);

  protected readonly scopeOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const count = (scope: AgentToolScope): number =>
      this.tools().filter(tool => tool.scope === scope).length;
    return [
      {
        value: '',
        label: this.i18n.t('profile.agentAccess.install.tools.all'),
        count: this.total(),
      },
      {
        value: 'agent.read',
        label: this.i18n.t(AGENT_SCOPE_BADGES['agent.read'].labelKey),
        count: count('agent.read'),
      },
      {
        value: 'agent.draft',
        label: this.i18n.t(AGENT_SCOPE_BADGES['agent.draft'].labelKey),
        count: count('agent.draft'),
      },
    ];
  });

  protected readonly groups = computed(() => {
    this.i18n.lang();
    return filterAgentTools(this.tools(), this.scope(), this.query(), tool =>
      this.i18n.t(tool.descriptionKey),
    );
  });

  /** The filtered groups with how many of their tools write and how many read. */
  protected readonly cards = computed(() =>
    this.groups().map(group => {
      const drafts = group.tools.filter(tool => tool.scope === 'agent.draft').length;
      return { ...group, drafts, reads: group.tools.length - drafts };
    }),
  );

  protected readonly shown = computed(() =>
    this.groups().reduce((sum, group) => sum + group.tools.length, 0),
  );

  protected selectScope(value: string): void {
    this.scope.set(value === 'agent.read' || value === 'agent.draft' ? value : '');
  }

  protected clearFilters(): void {
    this.query.set('');
    this.scope.set('');
  }
}
