/** The same nearby destination drives the HUD and its keyboard shortcuts. */
export interface WorldInteractionTarget {
  kind: 'npc' | 'tower' | 'attachment' | 'market' | 'chest' | 'portal' | 'castle' | 'boundary';
  id: string;
}
