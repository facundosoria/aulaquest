/** The scenes whose signs are a plaque: the art of the board stretched in place, the title on top. */
const PLAQUE_SCENES: ReadonlySet<string> = new Set(['DESERT', 'CYBERPUNK', 'CEMETERY', 'SNOW']);

/**
 * Whether the signs of a scene are a plaque, which the sign marks on its host so the skins of its
 * title and its buttons can read it.
 * @param scene the key of the scene, or null when there is none
 * @returns true for the desert, the city, the cemetery and the snow
 */
export const isPlaqueScene = (scene: string | null): boolean =>
  scene !== null && PLAQUE_SCENES.has(scene);
