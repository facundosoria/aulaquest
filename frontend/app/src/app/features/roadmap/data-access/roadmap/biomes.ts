// Visual biome of a section, chosen by the teacher (editor.ts). These are the names the backend
// stores; the editor and the 3D world map them to their own biome ids (see editor-mappers.ts), and
// the models of each biome live under src/assets/roadmap/world/Hexagon/Assets/gltf/decoration/.
// 'pirate' is backend-driven (PIRATE_ISLAND) and offered by the editor;
// it round-trips through saved sections.
export type Biome =
  | 'Desert'
  | 'Forest'
  | 'Sandstone'
  | 'Snow'
  | 'Nether'
  | 'Space'
  | 'Japan'
  | 'Cyberpunk'
  | 'Zombie'
  | 'Cemetery'
  | 'pirate';
