import { isRobotSkinId, type RobotSkinId, type RobotSkinsView } from '@tpi/contracts';

/** Por qué falló un pedido de skins: la IDE solo ve estos códigos, nunca un cuerpo del upstream. */
export type RobotSkinsErrorCode = 'invalid' | 'not-owned' | 'unavailable' | 'session-ended';

export class RobotSkinsError extends Error {
  constructor(
    readonly code: RobotSkinsErrorCode,
    message: string,
  ) {
    super(message);
    this.name = 'RobotSkinsError';
  }
}

/** Puerto hacia Practical: lee y cambia la skin del alumno de la sesión. */
export interface RobotSkinsApi {
  get(sessionId: string): Promise<RobotSkinsView>;
  equip(sessionId: string, skin: RobotSkinId): Promise<RobotSkinId>;
}

/** Lo que responde un pedido `robot-skins`: la vista completa (get) o la skin que quedó (equip). */
export type RobotSkinsResult = RobotSkinsView | { readonly equipped: RobotSkinId };

/** La operación `robot-skins` del bridge del Runner. La IDE nunca nombra la sesión ni el alumno. */
export interface RobotSkinsBridgeHandler {
  handle(sessionId: string, request: unknown): Promise<RobotSkinsResult>;
}

type RobotSkinsRequest =
  { readonly action: 'get' } | { readonly action: 'equip'; readonly skinId: RobotSkinId };

const REQUEST_KEYS = new Set(['action', 'skinId']);

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const invalid = (why: string): RobotSkinsError =>
  new RobotSkinsError('invalid', `The robot skins request was refused: ${why}.`);

/** Validación estricta del frame de la IDE: claves, acciones y skins desconocidas se rechazan. */
export function parseRobotSkinsRequest(value: unknown): RobotSkinsRequest {
  if (!isRecord(value)) throw invalid('not an object');
  for (const key of Object.keys(value)) if (!REQUEST_KEYS.has(key)) throw invalid('unknown key');
  if (value['action'] === 'get') {
    if ('skinId' in value) throw invalid('unexpected field');
    return { action: 'get' };
  }
  if (value['action'] === 'equip') {
    const skinId = value['skinId'];
    if (!isRobotSkinId(skinId)) throw invalid('unknown skin');
    return { action: 'equip', skinId };
  }
  throw invalid('unknown action');
}

/** Lado del proceso principal de las skins del robot: valida el pedido y lo reenvía a Practical. */
export function createRobotSkinsController(deps: {
  readonly api: RobotSkinsApi;
}): RobotSkinsBridgeHandler {
  return {
    async handle(sessionId, request) {
      const parsed = parseRobotSkinsRequest(request);
      if (parsed.action === 'get') return deps.api.get(sessionId);
      return { equipped: await deps.api.equip(sessionId, parsed.skinId) };
    },
  };
}
