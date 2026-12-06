/** How a scope reads as a badge: the same in the token table and in the tool catalog. */
export interface AgentScopeBadge {
  readonly tone: 'neutral' | 'gold';
  readonly appearance: 'outline' | 'soft';
  readonly labelKey: string;
}

/**
 * "Lectura" is a quiet neutral outline; "Escritura" waits for the professor's review, so it takes
 * the gold "attention" tint of the status map.
 */
export const AGENT_SCOPE_BADGES: Readonly<Record<'agent.read' | 'agent.draft', AgentScopeBadge>> = {
  'agent.read': {
    tone: 'neutral',
    appearance: 'outline',
    labelKey: 'profile.agentAccess.scopes.agent.read.label',
  },
  'agent.draft': {
    tone: 'gold',
    appearance: 'soft',
    labelKey: 'profile.agentAccess.scopes.agent.draft.label',
  },
};

/** The badge of a scope, or `null` for one this screen has no label for (shown as raw text). */
export function agentScopeBadge(scope: string): AgentScopeBadge | null {
  return scope === 'agent.read' || scope === 'agent.draft' ? AGENT_SCOPE_BADGES[scope] : null;
}
