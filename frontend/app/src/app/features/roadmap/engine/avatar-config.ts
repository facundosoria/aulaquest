/**
 * Modular 3D character configuration.
 *
 * Canonical definition and sanitization logic live in `features/harbor/data-access/avatar-config`.
 * Re-exported here with backwards-compatible aliases to prevent desynchronization between
 * the avatar editor and harbor views.
 */
export {
  MODULAR_CONFIG_KEY,
  VALID_CLASSES,
  VALID_CLASSES as VALID_CHARACTER_CLASSES,
  type CharacterClass,
  type AvatarModularConfig,
  type StoredModularConfig,
  type StoredModularConfig as AvatarSavedModular,
  sanitizeModularConfig,
  sanitizeModularConfig as sanitizeConfigModular,
  readModularConfig,
  readModularConfig as readConfigModular,
} from '../../harbor/data-access/avatar-config';
