/** Art available for achievement badges (insignias). Distinct from the market item sprites. */
export type InsigniaKind =
  'shield' | 'target' | 'heart' | 'trophy' | 'up' | 'crown' | 'flag' | 'bolt';

/**
 * 8×8 pixel maps from the mock's badge catalogue.
 * `a` base colour · `b` outline (base darkened) · `c` highlight (base lightened) · `d` gold accent.
 */
export const INSIGNIA_ART: Record<InsigniaKind, readonly string[]> = {
  shield: [
    'bbbbbbbb',
    'baaaaaab',
    'baaddaab',
    'baddddab',
    'baaddaab',
    '.baaaab.',
    '..baab..',
    '...bb...',
  ],
  target: [
    '..bbbb..',
    '.baaaab.',
    'bacccab.',
    'bacddcab',
    'bacddcab',
    'baccccab',
    '.baaaab.',
    '..bbbb..',
  ],
  heart: [
    '.bb..bb.',
    'baabbaab',
    'baacaaab',
    'baaaaaab',
    '.baaaab.',
    '..baab..',
    '...bb...',
    '........',
  ],
  trophy: [
    'bbbbbbbb',
    'baaccaab',
    'baaccaab',
    '.baaaab.',
    '..baab..',
    '...bb...',
    '..bbbb..',
    '.bddddb.',
  ],
  crown: [
    'b..bb..b',
    'bb.bb.bb',
    'baabbaab',
    'baaaaaab',
    'bacdcdab',
    'baaaaaab',
    'bbbbbbbb',
    '........',
  ],
  flag: [
    'bb......',
    'baaaab..',
    'baaaaab.',
    'baaaab..',
    'bb......',
    'b.......',
    'b.......',
    'bbb.....',
  ],
  bolt: [
    '....bbb.',
    '...bab..',
    '..bab...',
    '.baaaab.',
    '...bab..',
    '..bab...',
    '.bb.....',
    'b.......',
  ],
  up: [
    '...bb...',
    '..baab..',
    '.baaaab.',
    'baaaaaab',
    '..baab..',
    '..baab..',
    '..baab..',
    '..bbbb..',
  ],
};

/** Every insignia kind, in catalogue order (handy for icon pickers). */
export const INSIGNIA_KINDS = Object.keys(INSIGNIA_ART) as InsigniaKind[];
