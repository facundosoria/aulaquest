import { randomUUID } from 'node:crypto';
import {
  ASSESSMENT_CONTRACT_HEADER,
  ASSESSMENT_CONTRACT_VERSION,
  AUTHORIZATION_HEADER,
  REQUEST_ID_HEADER,
  parseEquippedRobotSkin,
  parseRobotSkins,
  robotSkinPath,
  robotSkinRequestToWire,
  robotSkinsPath,
  ROBOT_SKIN_NOT_OWNED_CODE,
} from '@tpi/contracts';
import { RobotSkinsError, type RobotSkinsApi } from '../robot-skins-controller';
import { readJson } from './session-api-http';

interface HttpRobotSkinsDeps {
  readonly baseUrl: string;
  /** El token de la sesión, o `undefined` cuando la sesión no es la viva. */
  readonly token: (sessionId: string) => Promise<string | undefined>;
  readonly fetch?: typeof fetch;
  /**
   * Las skins son decoración y se piden en segundo plano. El tope cubre la cadena de Practical (dos pares
   * conectar + leer de 2 s + 3 s hacia Roadmap y Market), así que un backend lento pero sano no parece caído.
   * Por defecto 12 s; la extensión espera un poco más (14 s).
   */
  readonly timeoutMs?: number;
  readonly newRequestId?: () => string;
}

const DEFAULT_TIMEOUT_MS = 12_000;

/**
 * El motivo estable de un Problem Details: su `code` y, si el servidor todavía no lo manda, el último tramo de
 * su `type` (`.../errors/robot-skin-not-owned`), que Practical siempre envió.
 */
async function problemCode(response: Response): Promise<unknown> {
  const body = await readJson(response);
  if (typeof body !== 'object' || body === null) return undefined;
  const { code, type } = body as Record<string, unknown>;
  if (typeof code === 'string') return code;
  return typeof type === 'string' ? type.slice(type.lastIndexOf('/') + 1) : undefined;
}

/**
 * Transporte del proceso principal hacia Practical para las skins del robot. El token se lee al enviar
 * (la IDE nunca lo ve), no se siguen redirecciones y la IDE solo recibe una respuesta validada o un
 * {@link RobotSkinsError}: nunca un cuerpo del upstream.
 */
export function createHttpRobotSkins(deps: HttpRobotSkinsDeps): RobotSkinsApi {
  const doFetch = deps.fetch ?? fetch;
  const newRequestId = deps.newRequestId ?? randomUUID;

  async function call(sessionId: string, path: string, init: RequestInit): Promise<Response> {
    const token = await deps.token(sessionId);
    if (token === undefined) throw new RobotSkinsError('session-ended', 'The session is over.');
    try {
      return await doFetch(`${deps.baseUrl}${path}`, {
        ...init,
        redirect: 'error',
        signal: AbortSignal.timeout(deps.timeoutMs ?? DEFAULT_TIMEOUT_MS),
        headers: {
          Accept: 'application/json',
          [ASSESSMENT_CONTRACT_HEADER]: ASSESSMENT_CONTRACT_VERSION,
          [AUTHORIZATION_HEADER]: `Bearer ${token}`,
          [REQUEST_ID_HEADER]: newRequestId(),
          ...(init.body === undefined ? {} : { 'Content-Type': 'application/json' }),
        },
      });
    } catch {
      throw new RobotSkinsError('unavailable', 'The platform did not answer.');
    }
  }

  const unavailable = (): RobotSkinsError =>
    new RobotSkinsError('unavailable', 'The robot skins are unavailable right now.');

  return {
    async get(sessionId) {
      const response = await call(sessionId, robotSkinsPath(sessionId), { method: 'GET' });
      if (!response.ok) {
        await response.body?.cancel().catch(() => undefined);
        throw unavailable();
      }
      const view = parseRobotSkins(await readJson(response));
      if (view === undefined) throw unavailable();
      return view;
    },

    async equip(sessionId, skin) {
      const response = await call(sessionId, robotSkinPath(sessionId), {
        method: 'PUT',
        body: JSON.stringify(robotSkinRequestToWire(skin)),
      });
      if (response.status === 403) {
        const notOwned = (await problemCode(response)) === ROBOT_SKIN_NOT_OWNED_CODE;
        throw notOwned
          ? new RobotSkinsError('not-owned', 'The student does not own this skin.')
          : unavailable();
      }
      if (response.status === 400) {
        await response.body?.cancel().catch(() => undefined);
        throw new RobotSkinsError('invalid', 'The platform refused the skin.');
      }
      if (!response.ok) {
        await response.body?.cancel().catch(() => undefined);
        throw unavailable();
      }
      const equipped = parseEquippedRobotSkin(await readJson(response));
      if (equipped === undefined) throw unavailable();
      return equipped;
    },
  };
}
