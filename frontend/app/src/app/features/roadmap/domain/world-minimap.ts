export interface MinimapPoint {
  id: string;
  kind: 'npc' | 'market' | 'challenge' | 'content' | 'portal' | 'castle' | 'reward';
  x: number;
  z: number;
  /** A literal content title or an i18n key; locked content never exposes its title. */
  title: string;
  locked: boolean;
  completed?: boolean;
}

export interface WorldMinimapSnapshot {
  player: { x: number; z: number; heading: number };
  sx: number;
  sz: number;
  points: MinimapPoint[];
  route: { x: number; z: number }[];
  targetId: string | null;
}
