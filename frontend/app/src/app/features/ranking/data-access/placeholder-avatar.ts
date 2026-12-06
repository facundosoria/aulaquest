import { assembleAvatar, AvatarConfig } from '../../roadmap/data-access/avatar/avatar.models';

/**
 * Deterministic avatar for a row whose real avatar is not known: the same `seed` always gives the
 * same look, built from the catalog of the avatar editor. Used by the HTTP adapter until the profiles arrive with the ranking (T-24.3).
 */
export function placeholderAvatar(seed: string): AvatarConfig {
  // One hash per field: with 12 fields, splitting the 32 bits of a single hash at 3 bits per
  // field is no longer enough (the last fields would always come out of the same remainder).
  const hash = (s: string): number => {
    let h = 0;
    for (let i = 0; i < s.length; i++) h = (h * 31 + s.charCodeAt(i)) >>> 0;
    return h;
  };
  return assembleAvatar((field, options) => options[hash(`${seed}:${field}`) % options.length].id);
}
