/**
 * Mock of the result summary of a delivered THEORETICAL attempt, for local development ONLY.
 *
 * The attempt page (`/challenges/theoretical/attempts/:attemptId`) shows, once the attempt is
 * delivered, the recap of its items and then a summary of the challenge: verdict, grade, number,
 * time, what the attempt earned or cost (coins, XP, lives) and the items it consumed. That needs
 * answers from four services, and this module fakes them with the same wire as the real ones
 * (snake_case, same paths, same paging envelope, same `problem+json` errors with `code`):
 *
 * - Tema 04 (theoretical): `GET /api/theoretical-challenge/attempts/{id}/student-view` and `/result`.
 * - Tema 03 (Motor): `GET /api/engine-challenge/challenges/{challengeId}/intentos/{attemptId}`,
 *   `GET /api/engine-challenge/attempts/{attemptId}/summary` (the items: `reserved_items`,
 *   `consumed_item_ids`, the XP boost) and `GET /api/engine-challenge/attempts/me` (the title, and
 *   whether Accounting settled the attempt).
 * - Accounting: `GET /api/accounting/courses/{courseId}/accounts/me`, `.../me/items` (the
 *   inventory: names, sprites and charges) and `.../me/{coins,lives}-movements`.
 * - Roadmap: `GET /api/roadmap/challenges/{challengeId}/world` (it also says a course).
 *
 * The case is chosen by the attempt id, with no code change: `00000000-0000-4000-8000-0000000000NN`
 * (see `CASES` and the table in DEV_MODE.md). Only those test ids are answered here. Any other id
 * falls through (`next()`) to the module that registered the route after this one, so this mock
 * can sit before the others without hiding them.
 *
 * It models the asynchrony: Motor corrects, and Accounting writes its movements and settles the
 * items, some seconds after the first time the front asks, so the waiting states can be seen. Motor
 * names the consumed items only once Accounting settles, as the real one does. That first ask is
 * also the delivery time Motor reports, so reopening the page within 15 s still waits and later it
 * reads once. The ledgers honor `page`, `size`, `from` and `to` like Accounting. The clock of a case
 * restarts with `POST /api/theoretical-challenge/attempts/__mock/reset`, or restarting the mock.
 *
 * Run: `npm run mock:auth`, then `npm run dev:theory-attempt-result-mock` (see DEV_MODE.md).
 * Log in as usuario1@example.com / alumno123 (2FA code 000000). Nothing here is real student data.
 */

const THEORY = '/api/theoretical-challenge/attempts';
const ENGINE = '/api/engine-challenge';
const ACCOUNTING = '/api/accounting/courses';
const ROADMAP = '/api/roadmap';

const ID_PREFIX = '00000000-0000-4000-8000-0000000';
const CONTENT_ID = '2f1c9d6e-0a41-4a55-9d1e-5b6a7c8d9e01';
const SUBMITTED_AT = '2026-10-27T09:58:00Z';
const STARTED_AT = '2026-10-27T09:45:26Z';
const TITLE = 'Cuestionario de herencia y polimorfismo';
/**
 * Time limit Motor freezes on the attempt (`time_limit_minutes`). Real Motor does not send it yet;
 * the mock does, so the summary shows "de 20 min 0 s". Case 15 sends none.
 */
const TIME_LIMIT_MINUTES = 20;

/** Test id of an attempt: `NN` is the case. */
export const attemptIdOf = nn => `${ID_PREFIX}000${String(nn).padStart(2, '0')}`;
/** Test id of the challenge of a case. */
export const challengeIdOf = nn => `${ID_PREFIX}100${String(nn).padStart(2, '0')}`;
/** Test id of the course of a case. */
export const courseIdOf = nn => `${ID_PREFIX}200${String(nn).padStart(2, '0')}`;
/** Test id of the course roadmap's world names in case 24: not a cohort, so Accounting has no account. */
export const roadmapCourseIdOf = nn => `${ID_PREFIX}300${String(nn).padStart(2, '0')}`;

/** Case number of an id built by one of the helpers above, or null when it is not a test id. */
const caseOf = (id, group) => {
  const match = new RegExp(`^${ID_PREFIX}${group}(\\d{2})$`).exec(id ?? '');
  const nn = match ? Number(match[1]) : null;
  return nn !== null && CASES[nn] ? nn : null;
};
const caseOfAttempt = id => caseOf(id, '000');
const caseOfChallenge = id => caseOf(id, '100');
const caseOfCourse = id => caseOf(id, '200');
const caseOfRoadmapCourse = id => caseOf(id, '300');

/**
 * Items the student can enter with. `type` is Accounting's `item_type`, `effect` Motor's
 * `item_effect`; `before` and `after` are the charges left before and after a use; `shape` and
 * `variant` the icon chosen in Mercado. A case adds `consumed` (Motor lists it among the consumed
 * items) and, for a shield on a passed attempt, `kept` (Accounting keeps its charge).
 */
const shield = {
  id: 'inst-shield',
  type: 'SHIELD',
  effect: 'ABSORB_FAILURE',
  name: 'Escudo de roble',
  max: 1,
  before: 1,
  after: 0,
  shape: 1,
  variant: null,
};
const xpBoost = {
  id: 'inst-xp',
  type: 'BOOST_XP',
  effect: 'BOOST_XP',
  name: 'Elixir de sabiduría',
  max: 1,
  before: 1,
  after: 0,
  shape: 2,
  variant: 'amethyst',
};
const coinBoost = {
  id: 'inst-coins',
  type: 'BOOST_COINS',
  effect: 'BOOST_COINS',
  name: 'Amuleto de monedas',
  max: 3,
  before: 3,
  after: 2,
  shape: 1,
  variant: 'amber',
};
const consumed = item => ({ ...item, consumed: true });

/** Motor's `submitted_at` of an old attempt: a date-time without a zone, as Motor sends it. */
const OLD_MOTOR_SUBMITTED_AT = SUBMITTED_AT.replace('Z', '');

/** Problem details the case answers with. `code` is mock-only, so the front falls back to the type. */
const problem = (status, slug, code, detail) => ({ status, slug, code, detail });
const FORBIDDEN = problem(
  403,
  'attempt-ownership-forbidden',
  'MOCK_FORBIDDEN',
  'El intento no es tuyo.',
);
const NOT_FOUND = problem(404, 'attempt-not-found', 'MOCK_NOT_FOUND', 'No existe el intento.');
const CONFLICT = problem(409, 'attempt-result-conflict', 'MOCK_CONFLICT', 'El resultado cambió.');
const SERVER_ERROR = problem(500, 'internal-error', 'MOCK_SERVER_ERROR', 'Falló el servicio.');
const ACCOUNT_NOT_FOUND = problem(
  404,
  'account-not-found',
  'MOCK_ACCOUNT_NOT_FOUND',
  'No hay cuenta del alumno en ese curso.',
);

/**
 * Cases, by number. Fields:
 * - `total`/`correct`: questions and questions with every point; the grade is `correct / total * 100`.
 * - `status`: the status of the attempt in Tema 04 (`GRADED`, or `UNDER_REVIEW` for a deferred correction).
 * - `verdict`: Motor's verdict (`PASSED`, `FAILED`, or null).
 * - `attemptNumber`: null for recovery and LLM attempts.
 * - `motor`: when Motor completes (`ms` after the first ask), or `pendingManual`, or an `error`
 *   (its summary fails too, same service). `coins` overrides the coins Motor reports (by default
 *   the ledger's); `xpBonus` is the XP the consumed XP boost added; `timeLimitMinutes` overrides
 *   the attempt's limit (`null`: no limit).
 * - `items`: what the student entered with (see the items above). Motor reserves them all and, once
 *   Accounting settles, lists the `consumed` ones.
 * - `ledger`: when Accounting writes (`ms` after the first ask), what it holds, or `never`.
 *   `coinsMs`, `livesMs`, `itemsMs` delay one part on its own (`itemsMs` is when Accounting settles
 *   the items); `itemsNever` keeps the items unsettled; `newerMovements` adds that many coins
 *   entries of other attempts after this one.
 * - `reopened`: an attempt delivered days ago (fixed `submitted_at`), so the front reads it once.
 * - `worldCourseMismatch`: roadmap's world names another course (`roadmapCourseIdOf`), for which
 *   Accounting answers 404 in every route, like a course id that is not the cohort.
 * - `inventoryOmits`: the inventory leaves the consumed items out, so the front names them by effect.
 * - `coinsError`, `livesError`, `inventoryError`, `summaryError`: that route fails.
 *   `resultError`, `viewError`: the attempt does not load.
 */
export const CASES = {
  1: {
    title: 'Aprobado: monedas, XP y un ítem consumido (boost de XP)',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 2,
    motor: { ms: 2000, experience: 120, xpBonus: 20 },
    items: [consumed(xpBoost)],
    ledger: { ms: 4000, coins: 50 },
  },
  2: {
    title: 'Desaprobado: perdió una vida',
    total: 4,
    correct: 1,
    status: 'GRADED',
    verdict: 'FAILED',
    attemptNumber: 1,
    motor: { ms: 2000, experience: 0 },
    items: [],
    ledger: { ms: 4000, lifeLost: true },
  },
  3: {
    title: 'Desaprobado: el escudo se consumió y protegió la vida',
    total: 4,
    correct: 0,
    status: 'GRADED',
    verdict: 'FAILED',
    attemptNumber: 3,
    motor: { ms: 2000, experience: 0 },
    items: [consumed(shield)],
    ledger: { ms: 4000 },
  },
  4: {
    title: 'Desaprobado sin vida en juego: a los 15 s dice que no se pudo confirmar',
    total: 4,
    correct: 1,
    status: 'GRADED',
    verdict: 'FAILED',
    attemptNumber: 1,
    motor: { ms: 2000, experience: 0 },
    items: [],
    ledger: { ms: 0 },
  },
  5: {
    title: 'Nota parcial: aprobado justo, un ítem perdió una carga',
    total: 4,
    correct: 2,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 2000, experience: 40 },
    items: [consumed(coinBoost)],
    ledger: { ms: 4000, coins: 20 },
  },
  6: {
    title: 'Corrección diferida: sin nota todavía',
    total: 4,
    correct: 0,
    status: 'UNDER_REVIEW',
    verdict: null,
    attemptNumber: 1,
    motor: { pendingManual: true },
    items: [],
    ledger: { never: true },
  },
  7: {
    title: 'Los movimientos nunca llegan: se queda en "calculando" y termina en el aviso de demora',
    total: 4,
    correct: 4,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    // Motor announces coins that never reach the ledger, so the front never shows 0.
    motor: { ms: 2000, experience: 150, coins: 80 },
    items: [],
    ledger: { never: true },
  },
  8: {
    title: 'Liquidación lenta: Motor tarda 4 s y Accounting 9 s',
    total: 4,
    correct: 4,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 4000, experience: 150, xpBonus: 25 },
    items: [consumed(xpBoost)],
    ledger: { ms: 9000, coins: 80 },
  },
  9: {
    title: 'Falla el resumen de Motor (500): la columna de ítems dice que no pudo leerlos',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 2000, experience: 120 },
    items: [consumed(xpBoost)],
    ledger: { ms: 4000, coins: 50 },
    summaryError: SERVER_ERROR,
  },
  10: {
    title: 'Motor responde 403',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { error: FORBIDDEN },
    items: [],
    ledger: { never: true },
  },
  11: {
    title: 'Motor responde 404',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { error: NOT_FOUND },
    items: [],
    ledger: { never: true },
  },
  12: {
    title: 'Motor responde 409',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { error: CONFLICT },
    items: [],
    ledger: { never: true },
  },
  13: {
    title: 'Motor responde 500',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { error: SERVER_ERROR },
    items: [],
    ledger: { never: true },
  },
  14: {
    title: 'Accounting responde 500 en coins-movements',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 2000, experience: 120 },
    items: [],
    ledger: { ms: 4000, coins: 50 },
    coinsError: SERVER_ERROR,
  },
  15: {
    title: 'Intento de recuperatorio: attempt_number null y sin límite de tiempo',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: null,
    motor: { ms: 2000, experience: 120, timeLimitMinutes: null },
    items: [],
    ledger: { ms: 4000, coins: 50 },
  },
  16: {
    title: 'No carga el resultado (500): error de carga de la pantalla',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 2000, experience: 120 },
    items: [],
    ledger: { ms: 4000, coins: 50 },
    resultError: SERVER_ERROR,
  },
  17: {
    title: 'No existe el intento (404 en student-view)',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { error: NOT_FOUND },
    items: [],
    ledger: { never: true },
    viewError: NOT_FOUND,
  },
  18: {
    title: 'Muchas preguntas: 8 de 10 correctas, aprobado, sin ítems',
    total: 10,
    correct: 8,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 4,
    motor: { ms: 2000, experience: 200 },
    items: [],
    ledger: { ms: 4000, coins: 120 },
  },
  19: {
    title: 'Cuatro ítems consumidos: dos agotados, uno con carga y uno con nombre largo',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 2,
    motor: { ms: 2000, experience: 120, xpBonus: 20 },
    items: [
      consumed(xpBoost),
      consumed(coinBoost),
      consumed({
        ...coinBoost,
        id: 'inst-coins-guild',
        name: 'Amuleto de la fortuna del gremio de mercaderes del puerto',
        max: 2,
        before: 2,
        after: 1,
        shape: 3,
        variant: 'emerald',
      }),
      // An effect the recap does not know: drawn as a chest, named by the inventory.
      consumed({
        id: 'inst-streak',
        type: 'STREAK_FREEZE',
        effect: 'STREAK_FREEZE',
        name: 'Congelador de racha',
        max: 1,
        before: 1,
        after: 0,
        shape: 1,
        variant: null,
      }),
    ],
    ledger: { ms: 4000, coins: 50 },
  },
  20: {
    title: 'Intento viejo reabierto, con 120 movimientos más nuevos: se lee una vez, sin esperar',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 2,
    reopened: true,
    motor: { ms: 0, experience: 120, xpBonus: 20 },
    items: [consumed(xpBoost)],
    ledger: { ms: 0, coins: 50, newerMovements: 120 },
  },
  21: {
    title:
      'Motor nombra el escudo recién cuando Accounting liquida (3 s): el resumen lo lee y protege la vida',
    total: 4,
    correct: 0,
    status: 'GRADED',
    verdict: 'FAILED',
    attemptNumber: 3,
    motor: { ms: 1000, experience: 0 },
    items: [consumed(shield)],
    ledger: { ms: 1000, itemsMs: 3000 },
  },
  22: {
    title: 'Las monedas llegan después de los ítems: espera las monedas',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 1000, experience: 120, xpBonus: 20 },
    items: [consumed(xpBoost)],
    ledger: { itemsMs: 2000, coinsMs: 6000, coins: 50 },
  },
  23: {
    title:
      'Desaprobado con la vida descontada a los 20 s: primero sin confirmar, al reabrir "Perdiste una vida"',
    total: 4,
    correct: 1,
    status: 'GRADED',
    verdict: 'FAILED',
    attemptNumber: 1,
    motor: { ms: 1000, experience: 0 },
    items: [],
    ledger: { livesMs: 20_000, lifeLost: true },
  },
  24: {
    title:
      'Roadmap nombra otro curso: con ?courseId= lee la cohorte; sin él, la de Motor (nunca la de roadmap)',
    total: 4,
    correct: 4,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    worldCourseMismatch: true,
    motor: { ms: 1000, experience: 150 },
    items: [],
    ledger: { ms: 2000, coins: 50 },
  },
  25: {
    title: 'Falla solo lives-movements (500): las monedas y los ítems igual se ven',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 1000, experience: 120, xpBonus: 20 },
    items: [consumed(xpBoost)],
    ledger: { ms: 2000, coins: 50 },
    livesError: SERVER_ERROR,
  },
  26: {
    title: 'Aprobado con escudo: Motor lo lista consumido, pero se conservó y no aparece',
    total: 4,
    correct: 4,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 1000, experience: 150 },
    items: [{ ...consumed(shield), kept: true }],
    ledger: { ms: 2000, coins: 50 },
  },
  27: {
    title: 'Accounting nunca liquida los ítems: a los 15 s dice que todavía se están confirmando',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 1000, experience: 120 },
    items: [consumed(xpBoost)],
    ledger: { ms: 2000, coins: 50, itemsNever: true },
  },
  28: {
    title: 'El inventario no trae el ítem gastado: se nombra y se dibuja por su efecto',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 1000, experience: 120, xpBonus: 20 },
    items: [consumed(xpBoost)],
    ledger: { ms: 2000, coins: 50 },
    inventoryOmits: true,
  },
  29: {
    title: 'Falla el inventario (500): el ítem se ve por su efecto, sin las cargas',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    motor: { ms: 1000, experience: 120 },
    items: [consumed(coinBoost)],
    ledger: { ms: 2000, coins: 20 },
    inventoryError: SERVER_ERROR,
  },
  30: {
    title: 'Abierto en arcade: se entrega en la página y muestra el recap del boost de XP',
    total: 4,
    correct: 3,
    status: 'GRADED',
    verdict: 'PASSED',
    attemptNumber: 1,
    openUntilSubmit: true,
    motor: { ms: 2000, experience: 120, xpBonus: 20 },
    items: [consumed(xpBoost)],
    ledger: { ms: 3000, coins: 50 },
  },
};

/** Problem+json like the real services: the type names the kind, `code` the cause. */
function sendProblem(res, { status, slug, code, detail }) {
  res.status(status).json({
    type: `https://tpi.utn.edu.ar/errors/${slug}`,
    title: slug,
    status,
    detail,
    code,
    instance: '',
    request_id: '00000000-0000-4000-8000-00000000ffff',
  });
}

const gradeOf = spec => Math.round((spec.correct / spec.total) * 100);

/** The graded questions of a case: the first `correct` have every point, the rest none. */
function itemsOf(spec) {
  const possible = Math.round(100 / spec.total);
  return Array.from({ length: spec.total }, (_, index) => ({
    item_version_id: 101 + index,
    points_obtained: spec.status === 'UNDER_REVIEW' ? null : index < spec.correct ? possible : 0,
    points_possible: possible,
  }));
}

/**
 * One page of the paging envelope the ledgers use, like Accounting: newest first, only the rows
 * from `from` on (inclusive) and before `to` (exclusive), cut by `page` and `size`.
 */
function pageOf(content, query) {
  const size = Number(query.size ?? 20);
  const page = Number(query.page ?? 0);
  const from = query.from ? Date.parse(String(query.from)) : null;
  const to = query.to ? Date.parse(String(query.to)) : null;
  const rows = content
    .filter(row => from === null || Date.parse(row.created_datetime) >= from)
    .filter(row => to === null || Date.parse(row.created_datetime) < to)
    .sort((a, b) => Date.parse(b.created_datetime) - Date.parse(a.created_datetime));
  return {
    content: rows.slice(page * size, (page + 1) * size),
    page,
    size,
    total_elements: rows.length,
    total_pages: Math.ceil(rows.length / size),
  };
}

/** Milliseconds that passed since the front first asked about an attempt (the clock of the case). */
function createClock(now) {
  const firstAsk = new Map();
  const start = attemptId => {
    if (!firstAsk.has(attemptId)) firstAsk.set(attemptId, now());
    return firstAsk.get(attemptId);
  };
  return {
    start,
    elapsed(attemptId) {
      return now() - start(attemptId);
    },
    restart(attemptId) {
      firstAsk.set(attemptId, now());
    },
    reset() {
      firstAsk.clear();
    },
  };
}

/** When the case's attempt was delivered: days ago when reopened, else the first ask. */
const deliveredAt = (spec, clock, attemptId) =>
  spec.reopened ? Date.parse(SUBMITTED_AT) : clock.start(attemptId);

/** The items Motor says Accounting reserved for the attempt, with their effect. */
const reservedOf = spec =>
  spec.items.map(item => ({ item_instance_id: item.id, item_effect: item.effect }));

export function registerTheoryAttemptResultMock(app, { requireSession, now = Date.now }) {
  const clock = createClock(now);
  /** Attempts of `openUntilSubmit` cases the student already handed in on the page. */
  const handedIn = new Set();
  /** Whether the case's attempt is still open: only `openUntilSubmit` ones before their submit. */
  const isOpen = (spec, attemptId) => !!spec.openUntilSubmit && !handedIn.has(attemptId);

  /** The result of the case as `/result` and `/submit` give it. */
  const resultOf = (spec, attemptId) => {
    if (isOpen(spec, attemptId)) {
      return {
        attempt_id: attemptId,
        status: 'OPEN',
        submitted: false,
        correction: null,
        grade: null,
        grade_scale: 100,
        submitted_at: null,
        manually_adjusted: false,
        items: [],
      };
    }
    const underReview = spec.status === 'UNDER_REVIEW';
    return {
      attempt_id: attemptId,
      status: spec.status,
      submitted: true,
      correction: underReview ? 'DEFERRED' : 'IMMEDIATE',
      grade: underReview ? null : gradeOf(spec),
      grade_scale: 100,
      submitted_at: spec.openUntilSubmit
        ? new Date(clock.start(attemptId)).toISOString()
        : SUBMITTED_AT,
      manually_adjusted: false,
      items: itemsOf(spec),
    };
  };

  /** Whether Accounting already wrote one part (`coins`, `lives`, `items`) of the case. */
  const writtenIn = (spec, attemptId, kind) =>
    !spec.ledger.never &&
    !(kind === 'items' && spec.ledger.itemsNever) &&
    clock.elapsed(attemptId) >= (spec.ledger[`${kind}Ms`] ?? spec.ledger.ms ?? 0);

  /** Whether Motor finished the correction of the case. */
  const corrected = (spec, attemptId) =>
    !spec.motor.error && !spec.motor.pendingManual && clock.elapsed(attemptId) >= spec.motor.ms;

  /** The items Motor lists as consumed: none until Accounting settles the attempt. */
  const consumedOf = (spec, attemptId) =>
    writtenIn(spec, attemptId, 'items')
      ? spec.items.filter(item => item.consumed).map(item => item.id)
      : [];

  /** Motor's account of the XP: the boost's bonus once the consumed boost is known. */
  const experienceBreakdownOf = (spec, attemptId) => {
    const boosted = spec.motor.xpBonus && consumedOf(spec, attemptId).some(id => id === xpBoost.id);
    return {
      total_awarded: spec.motor.experience,
      rows:
        spec.motor.experience > 0
          ? [
              {
                row_id: 'base',
                xp_awarded: spec.motor.experience - (boosted ? spec.motor.xpBonus : 0),
              },
            ]
          : [],
      modifiers: boosted
        ? [
            {
              type: 'ITEM_XP_BOOST',
              effect: 'BOOST_XP',
              multiplier: 1.2,
              bonus_xp: spec.motor.xpBonus,
            },
          ]
        : [],
    };
  };

  // ---- Tema 04: the attempt itself ---------------------------------------------------------
  app.get(`${THEORY}/:attemptId/student-view`, (req, res, next) => {
    const nn = caseOfAttempt(req.params.attemptId);
    if (nn === null) return next();
    if (!requireSession(req, res)) return;
    const spec = CASES[nn];
    if (spec.viewError) return sendProblem(res, spec.viewError);
    res.json({
      content_id: CONTENT_ID,
      challenge_id: challengeIdOf(nn),
      presentation_mode: spec.openUntilSubmit ? 'ARCADE' : 'CLASSIC',
      navigation: 'FREE',
      questions: itemsOf(spec).map((item, index) => ({
        item_version_id: item.item_version_id,
        statement: `Pregunta ${index + 1}: ¿qué pasa cuando una subclase redefine un método?`,
        type: 'TRUE_FALSE',
        points: item.points_possible,
        payload: {},
      })),
      draft: null,
    });
  });

  app.get(`${THEORY}/:attemptId/result`, (req, res, next) => {
    const nn = caseOfAttempt(req.params.attemptId);
    if (nn === null) return next();
    if (!requireSession(req, res)) return;
    const spec = CASES[nn];
    if (spec.resultError) return sendProblem(res, spec.resultError);
    res.json(resultOf(spec, req.params.attemptId));
  });

  // An `openUntilSubmit` case takes its draft, telemetry and delivery like Tema 04; the case's
  // clock starts at the delivery, so Motor and Accounting settle it seconds after the student
  // hands it in and the page shows the items recap.
  app.put(`${THEORY}/:attemptId/draft`, (req, res, next) => {
    const nn = caseOfAttempt(req.params.attemptId);
    if (nn === null || !CASES[nn].openUntilSubmit) return next();
    if (!requireSession(req, res)) return;
    res.json({ saved_at: new Date(now()).toISOString() });
  });

  app.post(`${THEORY}/:attemptId/telemetry`, (req, res, next) => {
    const nn = caseOfAttempt(req.params.attemptId);
    if (nn === null) return next();
    if (!requireSession(req, res)) return;
    res.json({ accepted: Array.isArray(req.body?.events) ? req.body.events.length : 0 });
  });

  app.post(`${THEORY}/:attemptId/submit`, (req, res, next) => {
    const nn = caseOfAttempt(req.params.attemptId);
    if (nn === null || !CASES[nn].openUntilSubmit) return next();
    if (!requireSession(req, res)) return;
    const { attemptId } = req.params;
    if (!handedIn.has(attemptId)) {
      handedIn.add(attemptId);
      clock.restart(attemptId);
    }
    res.json(resultOf(CASES[nn], attemptId));
  });

  app.post(`${THEORY}/__mock/reset`, (_req, res) => {
    clock.reset();
    handedIn.clear();
    res.status(204).end();
  });

  // ---- Tema 03 (Motor): the title, the attempt and its summary ----------------------------------
  app.get(`${ENGINE}/attempts/me`, (req, res, next) => {
    // The page asks for the newest attempts and looks its own up in them (the title, and whether
    // Accounting settled it): answer when the student opens a test attempt, which the referer path
    // names; otherwise let the next module answer.
    const referer = String(req.headers.referer ?? '');
    const attemptId = /attempts\/([0-9a-f-]{36})/.exec(referer)?.[1] ?? null;
    const nn = caseOfAttempt(attemptId);
    if (nn === null) return next();
    if (!requireSession(req, res)) return;
    const spec = CASES[nn];
    const settled = writtenIn(spec, attemptId, 'items');
    res.json({
      ...pageOf(
        [
          {
            challenge_id: challengeIdOf(nn),
            course_id: courseIdOf(nn),
            title: TITLE,
            type: 'THEORETICAL',
            created_datetime: new Date(deliveredAt(spec, clock, attemptId)).toISOString(),
            detail: {
              attempt_id: attemptId,
              attempt_number: spec.attemptNumber,
              status: corrected(spec, attemptId) ? 'COMPLETED' : 'SUBMITTED',
              accounting_settlement: settled
                ? { settled_at: new Date(now()).toISOString(), status: 'SETTLED' }
                : null,
              accounting_rejection: null,
            },
          },
        ],
        req.query,
      ),
    });
  });

  app.get(`${ENGINE}/attempts/:attemptId/summary`, (req, res, next) => {
    const nn = caseOfAttempt(req.params.attemptId);
    if (nn === null) return next();
    if (!requireSession(req, res)) return;
    const spec = CASES[nn];
    const { attemptId } = req.params;
    clock.start(attemptId);
    const error = spec.summaryError ?? spec.motor.error;
    if (error) return sendProblem(res, error);
    const done = corrected(spec, attemptId);
    res.json({
      feedback_state: 'NOT_PRACTICAL',
      summary_items: [],
      result: {
        verdict: done ? spec.verdict : null,
        reserved_items: reservedOf(spec),
        consumed_item_ids: consumedOf(spec, attemptId),
        experience: done ? spec.motor.experience : null,
        coins: done ? (spec.motor.coins ?? spec.ledger.coins ?? 0) : null,
        experience_breakdown: done ? experienceBreakdownOf(spec, attemptId) : null,
      },
    });
  });

  // Motor's authoritative lives state: pending until Accounting writes the lives of the case.
  app.get(`${ENGINE}/attempts/:attemptId/life-outcome`, (req, res, next) => {
    const nn = caseOfAttempt(req.params.attemptId);
    if (nn === null) return next();
    if (!requireSession(req, res)) return;
    const spec = CASES[nn];
    const { attemptId } = req.params;
    clock.start(attemptId);
    const confirmed = corrected(spec, attemptId) && writtenIn(spec, attemptId, 'lives');
    const lifeLost = !!spec.ledger.lifeLost;
    res.json({
      attempt_id: attemptId,
      status: confirmed ? (lifeLost ? 'CONFIRMED_LOSS' : 'CONFIRMED_NO_LOSS') : 'PENDING',
      life_delta: confirmed ? (lifeLost ? -1 : 0) : null,
      result_revision: null,
      confirmed_at: confirmed ? new Date(now()).toISOString() : null,
    });
  });

  app.get(`${ENGINE}/challenges/:challengeId/intentos/:attemptId`, (req, res, next) => {
    const nn = caseOfAttempt(req.params.attemptId);
    if (nn === null) return next();
    if (!requireSession(req, res)) return;
    const spec = CASES[nn];
    const { attemptId } = req.params;
    const delivered = deliveredAt(spec, clock, attemptId);
    const base = {
      attempt_id: attemptId,
      challenge_id: req.params.challengeId,
      course_id: courseIdOf(nn),
      student_id: '00000000-0000-4000-8000-000000000004',
      attempt_number: spec.attemptNumber,
      started_at: STARTED_AT,
      time_limit_minutes:
        spec.motor.timeLimitMinutes === undefined
          ? TIME_LIMIT_MINUTES
          : spec.motor.timeLimitMinutes,
      // The old attempt carries Motor's own form (no zone); the others are stamped when first asked.
      submitted_at: spec.reopened ? OLD_MOTOR_SUBMITTED_AT : new Date(delivered).toISOString(),
      closure_reason: null,
      // Motor reports the reserved items at once, and the consumed ones once Accounting settles.
      reserved_items: reservedOf(spec),
      consumed_item_ids: consumedOf(spec, attemptId),
    };
    if (spec.motor.error) return sendProblem(res, spec.motor.error);
    const pending = {
      completed_at: null,
      resolution_duration_seconds: null,
      score: null,
      verdict: null,
      coins: null,
      experience: null,
      experience_breakdown: null,
    };
    if (spec.motor.pendingManual)
      return res.json({ ...base, ...pending, status: 'PENDING_MANUAL' });
    // While Motor corrects, the score, the verdict, the coins and the experience are still null.
    if (!corrected(spec, attemptId)) return res.json({ ...base, ...pending, status: 'EVALUATING' });
    res.json({
      ...base,
      status: 'COMPLETED',
      completed_at: SUBMITTED_AT,
      resolution_duration_seconds: 754,
      score: gradeOf(spec),
      verdict: spec.verdict,
      coins: spec.motor.coins ?? spec.ledger.coins ?? 0,
      experience: spec.motor.experience,
      experience_breakdown: experienceBreakdownOf(spec, attemptId),
    });
  });

  // ---- Accounting: the account, the inventory and the two ledgers of the course -----------------
  /** The case of an Accounting request, or why it is not answered with data. */
  const accountOf = (req, res, errorOf) => {
    if (caseOfRoadmapCourse(req.params.courseId) !== null) {
      if (requireSession(req, res)) sendProblem(res, ACCOUNT_NOT_FOUND);
      return false;
    }
    const nn = caseOfCourse(req.params.courseId);
    if (nn === null) return null;
    if (!requireSession(req, res)) return false;
    const spec = CASES[nn];
    const error = errorOf(spec);
    if (error) {
      sendProblem(res, error);
      return false;
    }
    const attemptId = attemptIdOf(nn);
    const at = new Date(deliveredAt(spec, clock, attemptId)).toISOString();
    return { nn, spec, attemptId, at };
  };

  // The account of the course: the hearts of the summary need the most lives the student can have.
  app.get(`${ACCOUNTING}/:courseId/accounts/me`, (req, res, next) => {
    const account = accountOf(req, res, () => null);
    if (account === null) return next();
    if (account === false) return;
    const { spec, attemptId } = account;
    const lost = spec.ledger.lifeLost && writtenIn(spec, attemptId, 'lives');
    res.json({
      available_balance: 130 + (spec.ledger.coins ?? 0),
      total_balance: 130 + (spec.ledger.coins ?? 0),
      reserved_balance: 0,
      current_lives: lost ? 2 : 3,
      max_lives: 3,
      reserved_lives: 0,
      total_lives_lost: lost ? 1 : 0,
      is_active: true,
    });
  });

  // The inventory: the name, the sprite and the charges of every item, used ones included.
  app.get(`${ACCOUNTING}/:courseId/accounts/me/items`, (req, res, next) => {
    const account = accountOf(req, res, spec => spec.inventoryError);
    if (account === null) return next();
    if (account === false) return;
    const { spec, attemptId } = account;
    const settled = writtenIn(spec, attemptId, 'items');
    const own = spec.items
      .filter(item => !(spec.inventoryOmits && item.consumed))
      .map(item => {
        // Reserved while the attempt runs; afterwards the charges it has left.
        const spent = settled && item.consumed && !item.kept;
        const remaining = spent ? item.after : item.before;
        return {
          item_instance_id: item.id,
          item_name: item.name,
          item_type: item.type,
          status: !settled ? 'RESERVED' : remaining === 0 ? 'CONSUMED' : 'AVAILABLE',
          created_datetime: '2026-10-20T10:00:00Z',
          catalog_item_id: `catalog-${item.type.toLowerCase()}`,
          item_effect: item.effect,
          applicable_challenge_scope: 'ALL',
          max_charges: item.max,
          remaining_uses: remaining,
          duration_minutes: item.duration_minutes ?? null,
          expires_at: item.expires_at ?? null,
          equipped_row: null,
          icon_shape: item.shape,
          icon_variant: item.variant,
        };
      });
    res.json({
      items: [
        ...own,
        // An item the attempt did not touch.
        {
          item_instance_id: 'inst-noise',
          item_name: 'Escudo de roble',
          item_type: 'SHIELD',
          status: 'AVAILABLE',
          created_datetime: '2026-09-02T10:00:00Z',
          catalog_item_id: 'catalog-shield',
          item_effect: 'ABSORB_FAILURE',
          applicable_challenge_scope: 'ALL',
          max_charges: 1,
          remaining_uses: 1,
          duration_minutes: null,
          expires_at: null,
          equipped_row: null,
          icon_shape: null,
          icon_variant: null,
        },
      ],
    });
  });

  app.get(`${ACCOUNTING}/:courseId/accounts/me/items-movements`, (req, res, next) => {
    const account = accountOf(req, res, () => null);
    if (account === null) return next();
    if (account === false) return;
    const { spec, attemptId, at } = account;
    const content = writtenIn(spec, attemptId, 'items')
      ? spec.items
          .filter(item => item.consumed && !item.kept)
          .map(item => ({
            id: `item-${attemptId}-${item.id}`,
            item_instance_id: item.id,
            item_name: item.name,
            item_type: item.type,
            max_charges: item.max,
            movement_type: 'RESOLVED',
            charge_spent: true,
            challenge_id: attemptId,
            created_datetime: at,
          }))
      : [];
    res.json(pageOf(content, req.query));
  });

  app.get(`${ACCOUNTING}/:courseId/accounts/me/coins-movements`, (req, res, next) => {
    const account = accountOf(req, res, spec => spec.coinsError);
    if (account === null) return next();
    if (account === false) return;
    const { spec, attemptId, at } = account;
    const written = writtenIn(spec, attemptId, 'coins');
    // Rewards of later attempts, one minute apart: they push this attempt's entry to a later page.
    const newer = Array.from({ length: spec.ledger.newerMovements ?? 0 }, (_, index) => ({
      id: `coin-newer-${index}`,
      amount: 10,
      balance_after: 130,
      movement_type: 'CHALLENGE_CREDIT',
      source_reference_id: `00000000-0000-4000-8000-0000000a${String(index).padStart(4, '0')}`,
      description: 'Recompensa de un intento posterior',
      created_datetime: new Date(Date.parse(at) + (index + 1) * 60_000).toISOString(),
      reversion_of_id: null,
      reversed_by_entry_id: null,
    }));
    const content = [
      ...newer,
      ...(written && spec.ledger.coins
        ? [
            {
              id: `coin-${attemptId}`,
              amount: spec.ledger.coins,
              balance_after: 130 + spec.ledger.coins,
              movement_type: 'CHALLENGE_CREDIT',
              source_reference_id: attemptId,
              description: 'Recompensa por desafío',
              created_datetime: at,
              reversion_of_id: null,
              reversed_by_entry_id: null,
            },
          ]
        : []),
      {
        id: 'coin-noise',
        amount: 30,
        balance_after: 130,
        movement_type: 'CHALLENGE_CREDIT',
        source_reference_id: '00000000-0000-4000-8000-00000000aaaa',
        description: 'Recompensa de otro intento',
        created_datetime: '2026-10-20T10:00:00Z',
        reversion_of_id: null,
        reversed_by_entry_id: null,
      },
    ];
    res.json(pageOf(content, req.query));
  });

  app.get(`${ACCOUNTING}/:courseId/accounts/me/lives-movements`, (req, res, next) => {
    const account = accountOf(req, res, spec => spec.livesError);
    if (account === null) return next();
    if (account === false) return;
    const { spec, attemptId, at } = account;
    const written = writtenIn(spec, attemptId, 'lives');
    const base = {
      description: null,
      reversion_of_id: null,
      reversed_by_entry_id: null,
    };
    const content = [
      ...(written && spec.ledger.lifeLost
        ? [
            {
              ...base,
              id: `life-${attemptId}`,
              quantity: -1,
              lives_after: 2,
              movement_type: 'CHALLENGE_DEDUCT',
              source_reference_id: attemptId,
              created_datetime: at,
            },
          ]
        : []),
      {
        ...base,
        id: 'life-initial',
        quantity: 3,
        lives_after: 3,
        movement_type: 'INITIAL_CREDIT',
        source_reference_id: null,
        created_datetime: '2026-09-01T10:00:00Z',
      },
    ];
    res.json(pageOf(content, req.query));
  });

  // ---- Roadmap: the world of the challenge, which also says a course ----------------------------
  app.get(`${ROADMAP}/challenges/:challengeId/world`, (req, res, next) => {
    const nn = caseOfChallenge(req.params.challengeId);
    if (nn === null) return next();
    if (!requireSession(req, res)) return;
    res.json({
      data: {
        challenge_id: req.params.challengeId,
        section_id: '00000000-0000-4000-8000-00000000cccc',
        course_id: CASES[nn].worldCourseMismatch ? roadmapCourseIdOf(nn) : courseIdOf(nn),
        world: 'MEADOW',
      },
      message: 'OK',
      success: true,
      timestamp: SUBMITTED_AT,
    });
  });
}
