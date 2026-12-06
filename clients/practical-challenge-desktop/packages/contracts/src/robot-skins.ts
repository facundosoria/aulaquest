import { z } from 'zod';
import { API_BASE_PATH } from './pairing';

/**
 * Skins del robot del IDE (contrato común de skins). La Desktop solo habla con Practical, con el token del
 * intento: lee la skin equipada y las que el alumno posee, y equipa una. Roadmap y Market quedan detrás.
 */

/** La azul es la skin libre por defecto; el resto son de pago. */
export const DEFAULT_ROBOT_SKIN = 'ROBOT_SKIN_BLUE';
export const ROBOT_SKIN_IDS = [
  DEFAULT_ROBOT_SKIN,
  'ROBOT_SKIN_RED',
  'ROBOT_SKIN_SILVER',
  'ROBOT_SKIN_GOLD',
] as const;

export type RobotSkinId = (typeof ROBOT_SKIN_IDS)[number];

const KNOWN = new Set<string>(ROBOT_SKIN_IDS);

/** Si `value` es una skin conocida. Un id desconocido nunca se acepta como skin. */
export const isRobotSkinId = (value: unknown): value is RobotSkinId =>
  typeof value === 'string' && KNOWN.has(value);

/** `GET`: la skin equipada y las de pago que posee. */
export const robotSkinsPath = (sessionId: string): string =>
  `${API_BASE_PATH}/assessment/sessions/${encodeURIComponent(sessionId)}/robot-skins`;
/** `PUT`: equipa una skin (body `{ skin_id }`). */
export const robotSkinPath = (sessionId: string): string =>
  `${API_BASE_PATH}/assessment/sessions/${encodeURIComponent(sessionId)}/robot-skin`;

/** Código estable de Practical cuando la skin no es del alumno (`403`). */
export const ROBOT_SKIN_NOT_OWNED_CODE = 'robot-skin-not-owned';

const robotSkinsWireSchema = z.object({
  equipped: z.string().catch(DEFAULT_ROBOT_SKIN),
  owned: z.array(z.unknown()).catch([]),
  default: z.string().optional().catch(undefined),
});

/** Lo que la Desktop usa: solo ids conocidos, la azul siempre disponible y nunca listada como "poseída". */
export interface RobotSkinsView {
  readonly equipped: RobotSkinId;
  readonly owned: readonly RobotSkinId[];
  readonly default: RobotSkinId;
}

/** Normaliza la respuesta de `GET`; `undefined` si no tiene la forma esperada. */
export function parseRobotSkins(body: unknown): RobotSkinsView | undefined {
  const parsed = robotSkinsWireSchema.safeParse(body);
  if (!parsed.success) return undefined;
  const owned = [...new Set(parsed.data.owned.filter(isRobotSkinId))].filter(
    (id) => id !== DEFAULT_ROBOT_SKIN,
  );
  const equipped = isRobotSkinId(parsed.data.equipped) ? parsed.data.equipped : DEFAULT_ROBOT_SKIN;
  return { equipped, owned, default: DEFAULT_ROBOT_SKIN };
}

const robotSkinEquippedSchema = z.object({ equipped: z.string() });

/** La skin que quedó equipada tras un `PUT` exitoso; `undefined` si la respuesta no es legible. */
export function parseEquippedRobotSkin(body: unknown): RobotSkinId | undefined {
  const parsed = robotSkinEquippedSchema.safeParse(body);
  return parsed.success && isRobotSkinId(parsed.data.equipped) ? parsed.data.equipped : undefined;
}

/** Cuerpo del `PUT`. */
export const robotSkinRequestToWire = (skin: RobotSkinId): { skin_id: RobotSkinId } => ({
  skin_id: skin,
});
