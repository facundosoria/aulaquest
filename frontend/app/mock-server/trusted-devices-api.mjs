/**
 * Trusted-devices mock of users-service (US 9766). Local development ONLY.
 *
 * Mirrors the HTTP contract the backend implements:
 *   GET    /api/users/auth/trusted-devices       -> { max_devices, trimmed, items }
 *   DELETE /api/users/auth/trusted-devices/{id}  -> 204, or 404 `trusted-device-not-found`
 *   DELETE /api/users/auth/trusted-devices       -> 204 (every device, idempotent)
 *   PATCH  /api/users/auth/trusted-devices/{id}  { name } -> 200 with the item; trimmed, null or
 *          blank clears the name, at most 40 characters and no control characters (else 400)
 *
 * The login and the code check of server.mjs call the hooks this returns:
 *   - `rememberAllowed()`  -> `remember_device_allowed` of the login challenge
 *   - `tryConsume(...)`    -> a valid cookie skips the second factor (rotates the token)
 *   - `register(...)`      -> `remember_device` after a verified code
 *
 * One HttpOnly cookie per user, `fu_td_<first 12 hex of sha256(userId)>`, Path `/api/users/`,
 * so two people can trust the same browser independently. The cookie is NOT cleared on logout.
 * Rotation is not replay-protected here: the real service revokes everything when a rotated
 * token comes back.
 *
 * The maximum (0 = off, 10 = hard cap, default 5) comes from `TRUSTED_DEVICE_MAX` at startup, and
 * can be changed at runtime to see the trimming and the "turned off" states:
 *   PUT /api/users/__mock/trusted-devices/max   { "value": 2 }
 */
import { createHash, randomBytes, randomUUID } from 'node:crypto';

export const DEFAULT_MAX_DEVICES = 5;
export const HARD_MAX_DEVICES = 10;
const COOKIE_PATH = '/api/users/';
const TTL_MS = 10 * 24 * 60 * 60 * 1000;
export const MAX_NAME_LENGTH = 40;
const CONTROL_CHARACTERS = /[\u0000-\u001f\u007f-\u009f]/;
const TOKEN_PATTERN = /^[A-Za-z0-9_-]{43}$/;

export const cookieNameFor = userId =>
  `fu_td_${createHash('sha256').update(String(userId)).digest('hex').slice(0, 12)}`;

const validMax = value => Number.isInteger(value) && value >= 0 && value <= HARD_MAX_DEVICES;

/** Short labels from the user agent, as the real service shows them. */
function describeAgent(userAgent = '') {
  const device = /Android/i.test(userAgent)
    ? 'Android'
    : /iPhone|iPad/i.test(userAgent)
      ? 'iOS'
      : /Windows/i.test(userAgent)
        ? 'Windows'
        : /Mac OS X|Macintosh/i.test(userAgent)
          ? 'macOS'
          : /Linux/i.test(userAgent)
            ? 'Linux'
            : 'Dispositivo desconocido';
  const browser = /Edg\//.test(userAgent)
    ? 'Edge'
    : /Firefox\//.test(userAgent)
      ? 'Firefox'
      : /Chrome\//.test(userAgent)
        ? 'Chrome'
        : /Safari\//.test(userAgent)
          ? 'Safari'
          : 'Navegador desconocido';
  return { device, browser };
}

export function registerTrustedDevicesMock(app, { requireSession, sendProblem, maxDevices }) {
  const initial = Number(maxDevices ?? process.env.TRUSTED_DEVICE_MAX ?? DEFAULT_MAX_DEVICES);
  const state = { max: validMax(initial) ? initial : DEFAULT_MAX_DEVICES };
  /** userId -> [{ id, token, device, browser, ipAddress, country, city, createdAt, lastUsedAt }] */
  const byUser = new Map();

  const devicesOf = userId => {
    if (!byUser.has(userId)) byUser.set(userId, []);
    return byUser.get(userId);
  };
  const newestFirst = list => [...list].sort((a, b) => b.lastUsedAt - a.lastUsedAt);
  const newToken = () => randomBytes(32).toString('base64url');

  /** Keeps the `limit` most recently used devices; returns how many it removed. */
  function trimTo(userId, limit) {
    const kept = newestFirst(devicesOf(userId)).slice(0, limit);
    const removed = devicesOf(userId).length - kept.length;
    byUser.set(userId, kept);
    return removed;
  }

  const cookieOptions = () => ({
    httpOnly: true,
    sameSite: 'strict',
    path: COOKIE_PATH,
    maxAge: TTL_MS,
  });
  const clearCookie = (res, userId) =>
    res.clearCookie(cookieNameFor(userId), {
      path: COOKIE_PATH,
      sameSite: 'strict',
      httpOnly: true,
    });

  /** The device the cookie of this user points to, or null (clearing a malformed cookie). */
  function deviceOfCookie(req, res, userId) {
    const token = req.cookies?.[cookieNameFor(userId)];
    if (token === undefined) return null;
    if (!TOKEN_PATTERN.test(token)) {
      clearCookie(res, userId);
      return null;
    }
    return devicesOf(userId).find(device => device.token === token) ?? null;
  }

  function rotate(res, userId, device) {
    device.token = newToken();
    device.lastUsedAt = Date.now();
    res.cookie(cookieNameFor(userId), device.token, cookieOptions());
  }

  const describeRequest = req => ({
    ...describeAgent(req.get?.('user-agent') ?? req.headers?.['user-agent']),
    ipAddress: req.ip ?? null,
    country: null,
    city: null,
  });

  const toItem = (device, current) => ({
    id: device.id,
    name: device.name ?? null,
    device: device.device,
    browser: device.browser,
    ip_address: device.ipAddress,
    country: device.country,
    city: device.city,
    created_at: new Date(device.createdAt).toISOString(),
    last_used_at: new Date(device.lastUsedAt).toISOString(),
    current,
  });

  const hooks = {
    /** `remember_device_allowed`: false when the administrator turned the function off. */
    rememberAllowed: () => state.max > 0,

    /** Login: true when the cookie is valid and the second factor can be skipped. */
    tryConsume(req, res, user) {
      if (state.max === 0) {
        byUser.delete(user.id);
        return false;
      }
      const device = deviceOfCookie(req, res, user.id);
      const rank = device ? newestFirst(devicesOf(user.id)).indexOf(device) : -1;
      const expired = device && Date.now() - device.lastUsedAt > TTL_MS;
      if (!device || expired || rank >= state.max) {
        if (device)
          byUser.set(
            user.id,
            devicesOf(user.id).filter(other => other !== device),
          );
        if (req.cookies?.[cookieNameFor(user.id)] !== undefined) clearCookie(res, user.id);
        return false;
      }
      rotate(res, user.id, device);
      return true;
    },

    /** Code check: true only when the device was really remembered. */
    register(req, res, user, { recovery = false } = {}) {
      if (state.max === 0 || recovery) return false;
      const known = deviceOfCookie(req, res, user.id);
      if (known) {
        rotate(res, user.id, known);
        return true;
      }
      trimTo(user.id, state.max - 1);
      const token = newToken();
      const now = Date.now();
      devicesOf(user.id).push({
        id: randomUUID(),
        token,
        ...describeRequest(req),
        createdAt: now,
        lastUsedAt: now,
      });
      res.cookie(cookieNameFor(user.id), token, cookieOptions());
      return true;
    },

    /** Password change, deactivation and the like: nothing stays trusted. */
    revokeAll: userId => byUser.delete(userId),
    setMax(value) {
      if (!validMax(value)) return false;
      state.max = value;
      return true;
    },
    max: () => state.max,
  };

  app.get('/api/users/auth/trusted-devices', (req, res) => {
    const user = requireSession(req, res);
    if (!user) return;
    if (state.max === 0) byUser.delete(user.id);
    const trimmed = state.max === 0 ? 0 : trimTo(user.id, state.max);
    const current = deviceOfCookie(req, res, user.id);
    res.status(200).json({
      max_devices: state.max,
      trimmed,
      items: newestFirst(devicesOf(user.id)).map(device => toItem(device, device === current)),
    });
  });

  app.patch('/api/users/auth/trusted-devices/:id', (req, res) => {
    const user = requireSession(req, res);
    if (!user) return;
    const device = devicesOf(user.id).find(other => other.id === req.params.id);
    if (!device) {
      sendProblem(res, 404, 'trusted-device-not-found', 'No existe ese dispositivo de confianza.');
      return;
    }
    const raw = req.body?.name;
    const name = typeof raw === 'string' ? raw.trim() : raw;
    const valid =
      name === undefined ||
      name === null ||
      (typeof name === 'string' &&
        name.length <= MAX_NAME_LENGTH &&
        !CONTROL_CHARACTERS.test(name));
    if (!valid) {
      sendProblem(res, 400, 'validation', `name must have at most ${MAX_NAME_LENGTH} characters.`);
      return;
    }
    device.name = name ? name : null;
    res.status(200).json(toItem(device, device === deviceOfCookie(req, res, user.id)));
  });

  app.delete('/api/users/auth/trusted-devices/:id', (req, res) => {
    const user = requireSession(req, res);
    if (!user) return;
    const device = devicesOf(user.id).find(other => other.id === req.params.id);
    if (!device) {
      sendProblem(res, 404, 'trusted-device-not-found', 'No existe ese dispositivo de confianza.');
      return;
    }
    if (device === deviceOfCookie(req, res, user.id)) clearCookie(res, user.id);
    byUser.set(
      user.id,
      devicesOf(user.id).filter(other => other !== device),
    );
    res.status(204).end();
  });

  app.delete('/api/users/auth/trusted-devices', (req, res) => {
    const user = requireSession(req, res);
    if (!user) return;
    byUser.delete(user.id);
    clearCookie(res, user.id);
    res.status(204).end();
  });

  app.put('/api/users/__mock/trusted-devices/max', (req, res) => {
    if (!hooks.setMax(req.body?.value)) {
      sendProblem(
        res,
        400,
        'validation',
        `value must be an integer from 0 to ${HARD_MAX_DEVICES}.`,
      );
      return;
    }
    res.status(200).json({ max_devices: state.max });
  });

  return hooks;
}
