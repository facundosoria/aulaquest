/**
 * The groups a notice belongs to, in the order they are shown. A notice takes its short name,
 * colour and mute switch from its group.
 */
const NOTIFICATION_GROUPS = [
  { id: 'GRADES', codes: ['GRADES', 'COURSES'] },
  { id: 'CHALLENGES', codes: ['CHALLENGES'] },
  { id: 'ALERTS', codes: ['ALERTS'] },
  { id: 'BIENESTAR', codes: ['BIENESTAR', 'WELLBEING'] },
  { id: 'CHAT', codes: ['CHAT'] },
  { id: 'MARKET', codes: ['MARKET'] },
  { id: 'COMMUNITY', codes: ['COMMUNITY'] },
  { id: 'SYSTEM', codes: ['SYSTEM', 'ACCOUNT', 'OTHER'] },
] as const;

export type NotificationGroupId = (typeof NOTIFICATION_GROUPS)[number]['id'];

/** Mensajes is not a filter: the chat button counts the messages. */
export type NotificationFilterTabId = Exclude<NotificationGroupId, 'CHAT'>;

type NotificationFilterTab = Extract<
  (typeof NOTIFICATION_GROUPS)[number],
  { id: NotificationFilterTabId }
>;

/**
 * The tabs of the bell and the history, in the order they are shown. The message requests and
 * group invitations left in the bell are only listed without a filter.
 */
export const NOTIFICATION_FILTER_TABS: readonly NotificationFilterTab[] =
  NOTIFICATION_GROUPS.filter((group): group is NotificationFilterTab => group.id !== 'CHAT');

const TAB_BY_CODE = new Map<string, NotificationGroupId>(
  NOTIFICATION_GROUPS.flatMap(group => group.codes.map(code => [code, group.id] as const)),
);

/** Codes the API stores in Spanish, beside the English ones the filters send. */
const CATEGORY_ALIAS: Readonly<Record<string, NotificationGroupId>> = {
  NOTAS: 'GRADES',
  DESAFIOS: 'CHALLENGES',
  MENSAJES: 'CHAT',
  MESSAGES: 'CHAT',
  SUBASTAS: 'MARKET',
  AUCTIONS: 'MARKET',
  COMUNIDAD: 'COMMUNITY',
  SISTEMA: 'SYSTEM',
};

/** Group that owns a stored category code. Unknown codes stay under Sistema. */
export function tabForCategory(code: string | null | undefined): NotificationGroupId {
  const key = (code ?? '').toUpperCase().trim();
  return TAB_BY_CODE.get(key) ?? CATEGORY_ALIAS[key] ?? 'SYSTEM';
}

/** Like {@link tabForCategory} but returns `null` for unknown or absent codes instead of defaulting to `'SYSTEM'`. */
export function tabForCategoryOrNull(code: string | null | undefined): NotificationGroupId | null {
  const key = (code ?? '').toUpperCase().trim();
  return TAB_BY_CODE.get(key) ?? CATEGORY_ALIAS[key] ?? null;
}

/**
 * Calificaciones, Desafíos, Alertas, Bienestar, Mercado, Comunidad, Sistema.
 * Fixed category colours for borders/frames in any mode (Sistema adapts to light/dark).
 */
const TAB_ACCENT: Readonly<Record<NotificationGroupId, string>> = {
  GRADES: 'var(--tpi-primary)',
  CHALLENGES: 'var(--accent-secondary)',
  ALERTS: 'var(--tpi-danger)',
  BIENESTAR: 'var(--tpi-success)',
  CHAT: 'var(--tpi-primary)',
  MARKET: 'var(--tpi-warning)',
  COMMUNITY: 'var(--tpi-text-secondary)',
  SYSTEM: 'var(--tpi-text)',
};

/** Colour token of one group, a filter tab or Mensajes. */
export function tabAccent(id: NotificationGroupId): string {
  return TAB_ACCENT[id];
}

/** Colour token of a stored category, through the tab that owns it. */
export function categoryAccent(code: string | null | undefined): string {
  return TAB_ACCENT[tabForCategory(code)];
}

/** Whether the applied category filter is exactly one tab. */
export function activeFilterTab(categories: readonly string[]): NotificationFilterTabId | null {
  const selected = new Set(categories);
  return (
    NOTIFICATION_FILTER_TABS.find(
      tab => tab.codes.length === selected.size && tab.codes.every(code => selected.has(code)),
    )?.id ?? null
  );
}
