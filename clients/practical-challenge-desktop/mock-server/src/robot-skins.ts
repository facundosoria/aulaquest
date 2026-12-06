/**
 * The robot skins the mock student has, from `MOCK_ROBOT_SKINS`, so the skin of the IDE robot and its picker can be
 * tried by hand without a backend. Format `owned:red,gold|equipped:red` (names: `blue`, `red`, `silver`, `gold`; both
 * parts optional). Unset or unreadable: the student owns nothing and wears the blue one. `PUT` only equips what is owned.
 */
const IDS = {
  blue: 'ROBOT_SKIN_BLUE',
  red: 'ROBOT_SKIN_RED',
  silver: 'ROBOT_SKIN_SILVER',
  gold: 'ROBOT_SKIN_GOLD',
} as const;

export type MockRobotSkinId = (typeof IDS)[keyof typeof IDS];

export interface MockRobotSkins {
  owned: MockRobotSkinId[];
  equipped: MockRobotSkinId;
}

const idOf = (name: string): MockRobotSkinId | undefined =>
  Object.hasOwn(IDS, name) ? IDS[name as keyof typeof IDS] : undefined;

export function mockRobotSkins(raw: string | undefined): MockRobotSkins {
  const state: MockRobotSkins = { owned: [], equipped: IDS.blue };
  for (const part of (raw ?? '').split('|')) {
    const [key, value = ''] = part.trim().split(':');
    const ids = value
      .split(',')
      .map((name) => idOf(name.trim().toLowerCase()))
      .filter((id): id is MockRobotSkinId => id !== undefined);
    if (key === 'owned') {
      state.owned = [...new Set(ids)].filter((id) => id !== IDS.blue);
    } else if (key === 'equipped' && ids[0] !== undefined) {
      state.equipped = ids[0];
    }
  }
  return state;
}

export const isMockRobotSkin = (value: unknown): value is MockRobotSkinId =>
  typeof value === 'string' && (Object.values(IDS) as string[]).includes(value);

/** Whether the student may wear `id`: the blue one is free, the rest must be owned. */
export const mayWear = (state: MockRobotSkins, id: MockRobotSkinId): boolean =>
  id === IDS.blue || state.owned.includes(id);
