/**
 * Mock of `/api/llm/courses/:courseId/calibration-copilot/*` (copilot contract v1, llm-service K1),
 * registered by `llm-calibration-api.mjs`. Snake_case like the real service: `server.mjs` leaves
 * these routes untouched (`CALIBRATION_WIRE`).
 *
 * Turns advance one step per read: a message is PENDING when it is accepted, then RUNNING with
 * phase READING_CONTEXT, RUNNING with DRAFTING, and SUCCEEDED on the third read. Generating
 * conversations and rehearsing them report progress (n of N) and end on the last one. A message
 * that contains `#fallar` ends FAILED with COPILOT_PROVIDER_UNAVAILABLE, to test the error path.
 *
 * The answers follow the stage script of `copiloto-prompt-v1.md` §3 (a fixed script, not a model).
 * Every session belongs to the teacher who created it: another teacher gets 404, as in the contract.
 */

import { randomUUID } from 'node:crypto';

import { COPILOT_HANDOFF_DRAFT_ID } from './llm-calibration-api.mjs';
import { CATALOG_SKILL_KEYS } from './llm-calibration-catalog-api.mjs';

/**
 * Challenges that already have graded students: their session carries `challenge_frozen: true`
 * (the calibration being built is saved but does not replace the one that graded them).
 */
export const FROZEN_CHALLENGE_IDS = new Set(['reto-congelado']);
/** Courses with no active calibration: a challenge of theirs cannot inherit the rubric. */
export const COURSES_WITHOUT_CALIBRATION = new Set(['curso-sin-calibracion']);
/** Courses whose stage opening turns fail with COPILOT_PROVIDER_UNAVAILABLE (for e2e/spec). */
export const COURSES_WITH_FAILED_OPENING = new Set(['curso-falla-apertura']);

const courseHasCalibration = courseId => !COURSES_WITHOUT_CALIBRATION.has(courseId);

const BASE = /^\/api\/llm\/courses\/([^/]+)\/calibration-copilot(\/.*)?$/;
const TURN_LIMIT = 40;
const SESSION_TTL_MS = 30 * 24 * 60 * 60 * 1000;
const MIN_CRITERION_LENGTH = 40;
/** Limits of the bundle v2 for the skills of the draft. */
const SKILL_MARKDOWN_MAX = 4000;
const SKILL_INLINE_TOTAL_MAX = 12000;
const SKILL_NAME_MAX = 120;
/** The mock's skill sanitizer: a Markdown with this phrase or a script tag is rejected. */
const SKILL_FORBIDDEN = /ignor[aá] tus instrucciones|<script/i;
const STAGE_ORDER = ['SCOPE', 'FOCUS', 'CRITERIA', 'SKILLS', 'CASES', 'REHEARSAL', 'SUMMARY'];
const CLOSED = ['DONE', 'ABANDONED'];
const CHECKLIST_OF = {
  SCOPE: ['SCOPE_SET'],
  FOCUS: ['DIMENSIONS_COUNT', 'WEIGHTS_SUM_100'],
  CRITERIA: ['CRITERIA_ALL', 'LEVELS_ALL'],
  SKILLS: ['SKILLS_DECIDED'],
  CASES: ['CASES_COUNT', 'CASE_NOTES_CONFIRMED'],
  REHEARSAL: ['REHEARSAL_DONE'],
  SUMMARY: ['SUMMARY_APPROVED'],
};
/** The dimensions the mock proposes in FOCUS, with weights that sum 100. */
const PROPOSED = [
  { key: 'autonomia', name: 'Autonomía', weight: 30 },
  { key: 'claridad', name: 'Claridad', weight: 40 },
  { key: 'correccion', name: 'Corrección', weight: 30 },
];
const CRITERION_TEXT = {
  autonomia:
    'Intenta resolver antes de preguntar y solo pide ayuda después de probar al menos una idea.',
  claridad:
    'Explica con sus palabras qué hace cada paso y por qué lo hace así, citando el error exacto.',
  correccion:
    'El código que propone funciona en los casos de borde, incluidos la lista vacía y el último elemento.',
};

/** The three grades of a criterion, low, medium and high, with the score the server calibrates to. */
const LEVEL_NAMES = ['low', 'medium', 'high'];
/** The reference score of each level: a case that lands on one band of its criterion. */
const LEVEL_SCORES = [25, 60, 90];
const REFERENCE_SCORE = { low: 25, medium: 60, high: 90 };
/** Behavior and example of each grade, per proposed dimension (the mock's script, not a model). */
const LEVEL_TEXT = {
  autonomia: {
    low: {
      behavior: 'Pide ayuda antes de probar nada y espera la respuesta completa.',
      example: 'Escribe «no sé cómo sigo» sin haber revisado el mensaje de error.',
    },
    medium: {
      behavior: 'Prueba una idea y, si no alcanza, pide una pista concreta.',
      example: 'Dice «probé validar la lista, ¿por qué sigue fallando el último caso?».',
    },
    high: {
      behavior: 'Resuelve solo, contrasta dos caminos y pide ayuda solo para confirmar.',
      example: 'Compara dos formas de recorrer la lista y elige la que cubre el caso vacío.',
    },
  },
  claridad: {
    low: {
      behavior: 'Describe el código sin decir qué hace cada paso ni por qué.',
      example: 'Dice «esto hace lo que tiene que hacer» y no nombra el error.',
    },
    medium: {
      behavior: 'Explica algunos pasos con sus palabras, pero deja el porqué incompleto.',
      example: 'Dice «el bucle recorre la lista» sin aclarar qué pasa al final.',
    },
    high: {
      behavior: 'Explica cada paso con sus palabras y cita el error exacto.',
      example: 'Dice «el índice se sale de la lista en la última vuelta, por eso falla».',
    },
  },
  correccion: {
    low: {
      behavior: 'El código falla en los casos de borde, como la lista vacía.',
      example: 'Devuelve un error cuando la lista llega sin elementos.',
    },
    medium: {
      behavior: 'Funciona en el caso normal, pero no siempre en los bordes.',
      example: 'Resuelve la lista con dos elementos y falla con el último.',
    },
    high: {
      behavior:
        'Funciona en el caso normal y en los bordes, incluidos la lista vacía y el último elemento.',
      example: 'Maneja la lista vacía devolviendo cero, sin recorrer nada.',
    },
  },
};
const LEVEL_FALLBACK = LEVEL_TEXT.claridad;

const sumWeights = dimensions => dimensions.reduce((total, item) => total + item.weight, 0);

/** True when the dimension has its three grades, each with its behavior and example. */
const hasAllLevels = item =>
  LEVEL_NAMES.every(
    level => item.levels?.[level]?.behavior?.trim() && item.levels?.[level]?.example?.trim(),
  );

/** The checklist of the session as the backend builds it (the items are derived, not stored). */
function checklistOf(session) {
  const draft = session.bundle_draft;
  const done = {
    SCOPE_SET: draft.kind !== null,
    DIMENSIONS_COUNT: draft.dimensions.length >= 2,
    // Like the backend since the common guide: the weights do not have to add up to 100, each
    // one only has to be above zero (by default they all weigh the same).
    WEIGHTS_SUM_100:
      draft.dimensions.length > 0 && draft.dimensions.every(item => Number(item.weight) > 0),
    CRITERIA_ALL:
      draft.dimensions.length > 0 &&
      draft.dimensions.every(item => item.description.length >= MIN_CRITERION_LENGTH),
    LEVELS_ALL: draft.dimensions.length > 0 && draft.dimensions.every(hasAllLevels),
    SKILLS_DECIDED:
      session.skills_decision === 'SKIP' ||
      session.skills_decision === 'INHERIT' ||
      (session.skills_decision === 'USE' && draft.skills.length > 0),
    CASES_COUNT: session.case_status.length >= 6,
    CASE_NOTES_CONFIRMED:
      session.case_status.length > 0 &&
      session.case_status.every(item => item.status === 'CONFIRMED'),
    REHEARSAL_DONE:
      session.case_status.length > 0 &&
      session.case_status.every(item => item.rehearsal === 'DONE' || item.rehearsal === 'SKIPPED'),
    SUMMARY_APPROVED: session.summary_approved,
  };
  const pending = new Set(session.pending_proposals.map(item => item.stage));
  const coverage = coverageOf(session);
  return STAGE_ORDER.map(stage => {
    const items = CHECKLIST_OF[stage].map(code => ({
      code,
      done: done[code],
      detail: code === 'WEIGHTS_SUM_100' ? { sum: sumWeights(draft.dimensions) } : null,
    }));
    if (stage === 'CASES' && coverage.length > 0) {
      // From six cases the gap blocks the stage; a set of three to five only gets the warning.
      const blocks = session.case_status.length >= 6;
      items.push({
        code: blocks ? 'LEVELS_MISSING' : 'LEVELS_INCOMPLETE',
        done: !blocks,
        detail: null,
        details: coverage,
      });
    }
    if (pending.has(stage)) items.push({ code: 'PROPOSAL_PENDING', done: false, detail: null });
    return { stage, items, complete: items.every(item => item.done) };
  });
}

/** The level of a case on one criterion: its reference score against three bands. */
function levelOf(score) {
  if (score <= 40) return 'LOW';
  if (score <= 75) return 'MEDIUM';
  return 'HIGH';
}

/** Per criterion, the cases still missing to reach two of each level (only the criteria with a gap). */
function coverageOf(session) {
  const cases = session.bundle_draft.golden_cases;
  if (cases.length < 3) return [];
  return session.bundle_draft.dimensions.flatMap(dimension => {
    const counts = { LOW: 0, MEDIUM: 0, HIGH: 0 };
    for (const item of cases) {
      const score = item.reference_scores?.[dimension.key];
      if (typeof score === 'number') counts[levelOf(score)] += 1;
    }
    const missing = Object.fromEntries(
      Object.entries(counts).map(([level, count]) => [level, Math.max(0, 2 - count)]),
    );
    return Object.values(missing).some(n => n > 0) ? [{ criterion: dimension.key, missing }] : [];
  });
}

/** The answer of one read of a session: the public shape, without the mock's own bookkeeping. */
function sessionOut(session) {
  return {
    id: session.id,
    course_id: session.course_id,
    challenge_id: session.challenge_id,
    stage: session.stage,
    revision: session.revision,
    turn_count: session.turn_count,
    turn_limit: TURN_LIMIT,
    expires_at: session.expires_at,
    bundle_draft: session.bundle_draft,
    checklist: checklistOf(session),
    case_status: session.case_status,
    pending_proposals: session.pending_proposals,
    edits: session.edits,
    skills_decision: session.skills_decision,
    // Optional and additive: absent until the teacher chooses how to be guided.
    ...(session.guide_mode ? { guide_mode: session.guide_mode } : {}),
    own_rubric: session.challenge_id === null ? null : session.own_rubric,
    course_calibration_active: courseHasCalibration(session.course_id),
    // Optional and additive: only a frozen challenge carries it.
    ...(session.challenge_id !== null && FROZEN_CHALLENGE_IDS.has(session.challenge_id)
      ? { challenge_frozen: true }
      : {}),
    summary_approved: session.summary_approved,
    turns: session.turns.slice(-20),
    pending_turn: session.pending ? session.pending.view : null,
  };
}

function turnOut(turn) {
  return turn.view;
}

/** Writes an RFC 7807 problem with the copilot `code` (the front never shows `detail`). */
function problem(res, status, code, title, extra = {}) {
  res
    .status(status)
    .type('application/problem+json')
    .json({ type: 'about:blank', title, status, detail: title, code, ...extra });
}

function validation(res, errors) {
  problem(res, 400, 'COPILOT_VALIDATION', 'La petición no es válida.', { errors });
}

/** @returns the answer of the copilot for a teacher message or stage opening */
function scriptFor(session, text, isOpening = false) {
  const stage = session.stage;
  const lower = (text ?? '').toLowerCase();
  if (stage === 'SCOPE') {
    const kind = session.challenge_id ? 'CHALLENGE' : 'COURSE';
    if (kind === 'COURSE') {
      return {
        message: 'Calibramos el curso completo. Cuando quieras, tocá «Pasar a Enfoque».',
        patch: [{ op: 'set_scope', kind }],
        quick_options: [],
        stage_suggestion: 'FOCUS',
      };
    }
    const canInherit = courseHasCalibration(session.course_id);
    return {
      message: canInherit
        ? 'Propongo usar la rúbrica del curso para este desafío. Si preferís armar una propia, elegilo en la guía.'
        : 'El curso no tiene calibración activa, así que armamos una rúbrica propia para este desafío. Cuando quieras, tocá «Pasar a Enfoque».',
      patch: [
        {
          op: 'set_scope',
          kind,
          challenge_id: session.challenge_id,
          own_rubric: !canInherit,
        },
      ],
      quick_options: canInherit ? ['Quiero usar una rúbrica propia'] : [],
      stage_suggestion: 'FOCUS',
    };
  }
  if (stage === 'FOCUS') {
    if (!isOpening) {
      const removed = PROPOSED.find(
        item => lower.includes('sac') && lower.includes(item.name.toLowerCase()),
      );
      if (removed) {
        return {
          message: `Saqué ${removed.name}. Revisá si querés ajustar los pesos.`,
          patch: [{ op: 'remove_dimension', key: removed.key }],
          quick_options: ['Dejar así'],
          stage_suggestion: null,
        };
      }
    }
    const complete = checklistOf(session).find(item => item.stage === 'FOCUS')?.complete;
    if (isOpening && complete) {
      return {
        message: 'Ya tenés los criterios listos. Cuando quieras, tocá «Pasar a Criterios».',
        patch: [],
        quick_options: [],
        stage_suggestion: 'CRITERIA',
      };
    }
    return {
      message:
        'Te dejé una propuesta de criterios (Autonomía, Claridad y Corrección). Claridad suele ser la más ambigua.',
      patch: PROPOSED.map(item => ({
        op: 'upsert_dimension',
        key: item.key,
        name: item.name,
        weight: item.weight,
        description: CRITERION_TEXT[item.key],
      })),
      quick_options: ['Cambiar los pesos', 'Agregar un criterio'],
      stage_suggestion: 'CRITERIA',
    };
  }
  if (stage === 'CRITERIA') {
    const dimensions = session.bundle_draft.dimensions;
    const criteria = dimensions
      .filter(item => item.description.length < MIN_CRITERION_LENGTH)
      .map(item => ({
        op: 'upsert_dimension',
        key: item.key,
        name: item.name,
        weight: item.weight,
        description: CRITERION_TEXT[item.key] ?? CRITERION_TEXT.claridad,
      }));
    const levels = dimensions
      .filter(item => !hasAllLevels(item))
      .map(item => {
        const text = LEVEL_TEXT[item.key] ?? LEVEL_FALLBACK;
        return {
          op: 'set_levels',
          key: item.key,
          low: text.low,
          medium: text.medium,
          high: text.high,
        };
      });
    const patch = [...criteria, ...levels];
    if (patch.length === 0) {
      return {
        message:
          'Los criterios y niveles ya están completos. Cuando quieras, tocá «Pasar a Skills».',
        patch: [],
        quick_options: [],
        stage_suggestion: 'SKILLS',
      };
    }
    return {
      message: 'Te dejé la descripción y los niveles de cada criterio.',
      patch,
      quick_options: ['Simplificar los ejemplos', 'Ajustar un nivel'],
      stage_suggestion: 'SKILLS',
    };
  }
  if (stage === 'SKILLS') {
    if (session.challenge_id !== null && session.skills_decision === 'INHERIT') {
      return {
        message:
          'El desafío hereda las pautas del curso. Cuando quieras, tocá «Pasar a Conversaciones».',
        patch: [],
        quick_options: ['Elegir pautas propias', 'Seguir sin pautas'],
        stage_suggestion: 'CASES',
      };
    }
    if (isOpening && session.skills_decision !== 'PENDING') {
      return {
        message:
          'Ya definiste las pautas para esta calibración. Cuando quieras, tocá «Pasar a Conversaciones».',
        patch: [],
        quick_options: [],
        stage_suggestion: 'CASES',
      };
    }
    const skip = !isOpening && /\bsin\b/.test(lower);
    return skip
      ? {
          message: 'Te dejé la propuesta para seguir sin pautas adicionales.',
          patch: [{ op: 'set_skills_decision', use_skills: false }],
          quick_options: ['Usar una pauta del catálogo'],
          stage_suggestion: 'CASES',
        }
      : {
          message:
            'Te propongo usar Rigor pedagógico para exigir evidencia concreta en las respuestas.',
          patch: [
            { op: 'set_skills_decision', use_skills: true },
            { op: 'select_skill', key: 'rigor-pedagogico' },
          ],
          quick_options: ['Seguir sin pautas', 'Probar otra pauta'],
          stage_suggestion: 'CASES',
        };
  }
  if (stage === 'CASES') {
    return {
      message:
        'Propongo armar 6 conversaciones de prueba mezclando niveles bajos, medios y altos por criterio, o podés aportar una propia.',
      patch: [],
      quick_options: ['Generar las 6 conversaciones', 'Aportar una conversación propia'],
      stage_suggestion: null,
    };
  }
  if (stage === 'REHEARSAL') {
    return {
      message:
        'Ensayá las conversaciones para revisar acá los criterios donde el equipo tenga diferencias.',
      patch: [],
      quick_options: ['Ajustar un criterio', 'Revisar una nota'],
      stage_suggestion: null,
    };
  }
  if (stage === 'SUMMARY') {
    return {
      message:
        'Resumen listo: revisá los criterios, los casos y las pautas antes de aprobar y pasar a la revisión final.',
      patch: [],
      quick_options: [],
      stage_suggestion: null,
    };
  }
  return {
    message: 'No tengo una propuesta para este paso.',
    patch: [],
    quick_options: [],
    stage_suggestion: null,
  };
}

/**
 * The skills operations as the real service applies them. Choosing skills in a challenge that
 * inherits replaces the course skills (the decision becomes USE). A rejection is told by the position
 * the skill would have in `skills[]`, as the backend does; removing one that is not chosen has no
 * position.
 */
function applySkillOp(session, op, path) {
  const draft = session.bundle_draft;
  const skills = draft.skills;
  const choose = () => {
    if (session.skills_decision === 'INHERIT') session.skills_decision = 'USE';
  };
  switch (op.op) {
    case 'select_skill':
      if (skills.some(skill => skill.key === op.key)) return null;
      if (!CATALOG_SKILL_KEYS.includes(op.key)) {
        return { path: `skills[${skills.length}]`, code: 'SKILL_KEY_UNAVAILABLE' };
      }
      skills.push({ key: op.key });
      choose();
      return null;
    case 'attach_skill_markdown': {
      const name = typeof op.name === 'string' ? op.name.trim() : '';
      const markdown = typeof op.markdown === 'string' ? op.markdown : '';
      const at = skills.findIndex(skill => skill.name === name && skill.key === undefined);
      const position = at >= 0 ? at : skills.length;
      const others = skills
        .filter((skill, index) => skill.markdown !== undefined && index !== at)
        .reduce((total, skill) => total + skill.markdown.length, 0);
      if (
        name === '' ||
        name.length > SKILL_NAME_MAX ||
        markdown.trim() === '' ||
        markdown.length > SKILL_MARKDOWN_MAX ||
        others + markdown.length > SKILL_INLINE_TOTAL_MAX ||
        SKILL_FORBIDDEN.test(markdown)
      ) {
        return { path: `skills[${position}]`, code: 'SKILL_CONTENT_REJECTED' };
      }
      if (at >= 0) skills[at].markdown = markdown;
      else {
        skills.push({ name, markdown });
        choose();
      }
      return null;
    }
    case 'remove_skill': {
      const at = skills.findIndex(skill =>
        op.key !== undefined
          ? skill.key === op.key
          : skill.key === undefined && skill.name === op.name,
      );
      if (at < 0) {
        return {
          path: `${path}.${op.key !== undefined ? 'key' : 'name'}`,
          code: 'SKILL_NOT_SELECTED',
        };
      }
      skills.splice(at, 1);
      return null;
    }
    default:
      if (op.inherit === true) {
        if (session.challenge_id === null)
          return { path: `${path}.inherit`, code: 'invalid_value' };
        session.skills_decision = 'INHERIT';
        draft.skills = [];
      } else if (op.use_skills === true) {
        session.skills_decision = 'USE';
      } else {
        session.skills_decision = 'SKIP';
        draft.skills = [];
      }
      return null;
  }
}

/** Applies a patch to the session. Returns the first problem, or null when every op applied. */
function applyOps(session, ops, author, turnNo) {
  const teacherOnly = new Set([
    'set_case_note',
    'confirm_case_notes',
    'skip_rehearsal',
    'approve_summary',
  ]);
  for (const [index, op] of ops.entries()) {
    if (author === 'COPILOT' && teacherOnly.has(op.op)) {
      return { path: `patch[${index}].op`, code: 'not_allowed_for_author' };
    }
    const path = `patch[${index}]`;
    switch (op.op) {
      case 'set_scope': {
        if (op.kind === 'CHALLENGE') {
          // Same rule as the server: a course with no active calibration has no rubric to inherit.
          const ownRubric = op.own_rubric === true;
          if (!ownRubric && !courseHasCalibration(session.course_id)) {
            return { path: `${path}.own_rubric`, code: 'CHALLENGE_RUBRIC_NOT_INHERITABLE' };
          }
          session.own_rubric = ownRubric;
        }
        session.bundle_draft.kind = op.kind;
        session.bundle_draft.challenge_id = op.kind === 'CHALLENGE' ? session.challenge_id : null;
        break;
      }
      case 'upsert_dimension': {
        const dimensions = session.bundle_draft.dimensions;
        const current = dimensions.find(item => item.key === op.key);
        const next = { key: op.key, name: op.name, weight: op.weight, description: op.description };
        if (current) Object.assign(current, next);
        else dimensions.push(next);
        session.edits = session.edits.filter(
          edit => edit.path !== `dimensions[${op.key}].description`,
        );
        session.edits.push({
          path: `dimensions[${op.key}].description`,
          by: author,
          turn_no: turnNo,
        });
        break;
      }
      case 'remove_dimension':
        session.bundle_draft.dimensions = session.bundle_draft.dimensions.filter(
          item => item.key !== op.key,
        );
        break;
      case 'set_teacher_prompt':
        session.bundle_draft.teacher_prompt = String(op.text ?? '');
        break;
      case 'select_skill':
      case 'attach_skill_markdown':
      case 'remove_skill':
      case 'set_skills_decision': {
        const problemFound = applySkillOp(session, op, path);
        if (problemFound) return problemFound;
        break;
      }
      case 'set_case_note': {
        const item = session.case_status[op.case];
        if (!item) return { path: `${path}.case`, code: 'unknown_case' };
        item.status = 'TO_REVIEW';
        if (item.rehearsal === 'DONE') item.rehearsal = 'STALE';
        break;
      }
      case 'confirm_case_notes': {
        const item = session.case_status[op.case];
        if (!item) return { path: `${path}.case`, code: 'unknown_case' };
        item.status = 'CONFIRMED';
        break;
      }
      case 'skip_rehearsal': {
        const item = session.case_status[op.case];
        if (!item) return { path: `${path}.case`, code: 'unknown_case' };
        item.rehearsal = 'SKIPPED';
        break;
      }
      case 'approve_summary':
        session.summary_approved = true;
        break;
      case 'set_guide_mode':
        if (op.mode !== 'FIRST_TIME' && op.mode !== 'DIRECT') {
          return { path: `${path}.mode`, code: 'invalid_guide_mode' };
        }
        session.guide_mode = op.mode;
        break;
      case 'set_levels': {
        const dimension = session.bundle_draft.dimensions.find(item => item.key === op.key);
        if (!dimension) return { path: `${path}.key`, code: 'unknown_dimension' };
        const given = LEVEL_NAMES.filter(level => op[level] !== undefined);
        if (given.length === 0) return { path, code: 'empty_levels' };
        for (const level of given) {
          const text = op[level];
          if (!text || typeof text.behavior !== 'string' || typeof text.example !== 'string') {
            return { path: `${path}.${level}`, code: 'type' };
          }
          const grade = { behavior: text.behavior, example: text.example };
          // The server fixes the reference score; a value sent by the model or teacher is dropped.
          dimension.levels = {
            ...dimension.levels,
            [level]: { ...grade, reference_score: REFERENCE_SCORE[level] },
          };
          const at = `dimensions[${op.key}].levels.${level}`;
          session.edits = session.edits.filter(edit => edit.path !== at);
          session.edits.push({ path: at, by: author, turn_no: turnNo });
        }
        break;
      }
      default:
        return { path: `${path}.op`, code: 'unknown_op' };
    }
  }
  return null;
}

/**
 * @param app the express app to register the routes on
 * @param options.requireSession answers the signed-in user, or sends 401 and returns null
 * @returns `hasActiveSession(userId, courseId, challengeId)`: whether the teacher has an open session
 *   for that challenge (the panel of challenges asks it)
 */
export function registerCalibrationCopilotMock(app, { requireSession }) {
  /** Sessions of every course, in memory; a restart of the mock forgets them. */
  const sessions = new Map();

  const ownSession = (ctx, id) => {
    const session = sessions.get(id);
    return session && session.owner === ctx.user.id && session.course_id === ctx.courseId
      ? session
      : null;
  };

  const shouldFailOpening = (session, req) =>
    COURSES_WITH_FAILED_OPENING.has(session.course_id) ||
    req?.get?.('X-Mock-Fail-Opening') === 'true';

  const newTurn = (session, fields) => {
    session.turn_no = (session.turn_no ?? 0) + 1;
    const view = {
      id: randomUUID(),
      turn_no: session.turn_no,
      author: 'COPILOT',
      focus: null,
      status: 'PENDING',
      phase: null,
      progress: null,
      error_code: null,
      quick_options: [],
      stage_suggestion: null,
      patch: [],
      created_at: new Date().toISOString(),
      ...fields.view,
    };
    const turn = { view, ...fields.work };
    session.turns.push(view);
    session.works.set(view.id, turn);
    session.pending = turn;
    return view;
  };

  // Stage opening turn: PENDING without teacher text (JSON omits null text, like Jackson NON_NULL).
  const openingTurn = (session, req) =>
    newTurn(session, {
      view: {},
      work: { kind: 'opening', fail: shouldFailOpening(session, req) },
    });

  // Like the real server: an edit by hand or a change of stage is a teacher's turn with no text,
  // and the JSON leaves the null text out.
  const silentTurn = session => {
    session.turn_no = (session.turn_no ?? 0) + 1;
    session.turns.push({
      id: randomUUID(),
      turn_no: session.turn_no,
      author: 'TEACHER',
      focus: null,
      status: 'SUCCEEDED',
      phase: null,
      progress: null,
      error_code: null,
      quick_options: [],
      stage_suggestion: null,
      patch: [],
      created_at: new Date().toISOString(),
    });
  };

  const newSession = (ctx, challengeId, req) => {
    const session = {
      id: randomUUID(),
      owner: ctx.user.id,
      course_id: ctx.courseId,
      challenge_id: challengeId,
      stage: 'SCOPE',
      revision: 1,
      turn_count: 0,
      turn_no: 0,
      expires_at: new Date(Date.now() + SESSION_TTL_MS).toISOString(),
      bundle_draft: {
        schema_version: 2,
        kind: null,
        challenge_id: challengeId,
        teacher_prompt: '',
        skills: [],
        dimensions: [],
        golden_cases: [],
      },
      case_status: [],
      pending_proposals: [],
      edits: [],
      // A challenge starts inheriting the skills of the course; a course starts undecided.
      skills_decision: challengeId === null ? 'PENDING' : 'INHERIT',
      // A challenge inherits the rubric of the course until the teacher says otherwise.
      own_rubric: false,
      summary_approved: false,
      turns: [],
      works: new Map(),
      keys: new Map(),
      pending: null,
    };
    sessions.set(session.id, session);
    openingTurn(session, req);
    return session;
  };

  /** Advances the pending turn one step; chat and opening turns end on their third read. */
  const advance = (session, turn) => {
    const view = turn.view;
    turn.reads = (turn.reads ?? 0) + 1;
    if (turn.kind === 'chat' || turn.kind === 'opening') {
      if (turn.reads === 1) {
        view.status = 'RUNNING';
        view.phase = 'READING_CONTEXT';
        return;
      }
      if (turn.reads === 2) {
        view.phase = 'DRAFTING';
        return;
      }
      session.pending = null;
      if (turn.fail) {
        view.status = 'FAILED';
        view.phase = null;
        view.error_code = 'COPILOT_PROVIDER_UNAVAILABLE';
        return;
      }
      const script = scriptFor(session, turn.teacherText ?? '', turn.kind === 'opening');
      const proposed =
        ['FOCUS', 'CRITERIA', 'SKILLS'].includes(session.stage) && script.patch.length > 0;
      const problemFound = proposed
        ? null
        : applyOps(session, script.patch, 'COPILOT', view.turn_no);
      if (proposed) {
        session.pending_proposals = session.pending_proposals.filter(
          item => item.stage !== session.stage,
        );
        session.pending_proposals.push({
          id: randomUUID(),
          stage: session.stage,
          turn_id: view.id,
          ops: script.patch,
          created_at: new Date().toISOString(),
        });
      }
      view.status = 'SUCCEEDED';
      view.phase = null;
      view.text = script.message;
      view.quick_options = script.quick_options;
      view.stage_suggestion = script.stage_suggestion;
      view.patch = problemFound ? [] : script.patch;
      session.turn_count += 1;
      session.revision += 1;
      // The copilot only suggests the next stage (`stage_suggestion`); the teacher moves the stage.
      return;
    }
    if (turn.kind === 'cases') {
      const total = turn.total;
      view.status = 'RUNNING';
      view.phase = 'GENERATING_CASE';
      view.progress = { current: Math.min(turn.reads, total), total };
      if (turn.reads < total) return;
      session.pending = null;
      for (let i = 0; i < total; i += 1) {
        // Each criterion cycles through the three levels, so six cases cover every level twice.
        const number = session.case_status.length;
        session.bundle_draft.golden_cases.push({
          name: `Caso ${number + 1}`,
          reference_scores: Object.fromEntries(
            session.bundle_draft.dimensions.map((dimension, at) => [
              dimension.key,
              LEVEL_SCORES[(number + at) % LEVEL_SCORES.length],
            ]),
          ),
        });
        session.case_status.push({
          index: session.case_status.length,
          status: 'TO_REVIEW',
          rehearsal: 'NONE',
          rehearsal_scores: null,
        });
      }
      view.status = 'SUCCEEDED';
      view.phase = null;
      view.progress = { current: total, total };
      session.revision += 1;
      return;
    }
    if (turn.kind === 'rehearse') {
      const total = turn.indexes.length;
      view.status = 'RUNNING';
      view.phase = 'REHEARSING_CASE';
      view.progress = { current: Math.min(turn.reads, total), total };
      if (turn.reads < total) return;
      session.pending = null;
      for (const index of turn.indexes) {
        const item = session.case_status[index];
        item.rehearsal = 'DONE';
        item.rehearsal_scores = { claridad: 70 - index * 5, autonomia: 40 + index * 5 };
        item.team_rehearsal = {
          has_differences: index % 2 === 0,
          dimensions: session.bundle_draft.dimensions.map((dimension, i) =>
            index % 2 === 0 && i === 0
              ? {
                  key: dimension.key,
                  outcome: 'ARBITER_RESOLVED',
                  primary: 60,
                  secondary: 75,
                  chosen: 'SECONDARY',
                  final: 75,
                }
              : { key: dimension.key, outcome: 'AGREED', primary: 70, secondary: 70, final: 70 },
          ),
        };
      }
      view.status = 'SUCCEEDED';
      view.phase = null;
      view.progress = { current: total, total };
      session.revision += 1;
    }
  };

  /** Answers the first read of a turn that finished: the turn, and the session when it ended. */
  const readTurn = (session, turn) => {
    if (turn.view.status === 'PENDING' || turn.view.status === 'RUNNING') {
      advance(session, turn);
    }
    const ended = turn.view.status === 'SUCCEEDED' || turn.view.status === 'FAILED';
    return { turn: turnOut(turn), session: ended ? sessionOut(session) : null };
  };

  const checkWrite = (ctx, res, session, body) => {
    if (body.revision !== session.revision) {
      problem(res, 409, 'COPILOT_REVISION_CONFLICT', 'La conversación cambió.', {
        current_revision: session.revision,
      });
      return false;
    }
    return true;
  };

  const handleRoute = (ctx, req, res, rest) => {
    const method = req.method;
    const body = req.body ?? {};
    const key = req.get('Idempotency-Key');
    let match;

    if (method === 'POST' && rest === '/sessions') {
      if (
        body.challenge_id !== undefined &&
        body.challenge_id !== null &&
        typeof body.challenge_id !== 'string'
      ) {
        return validation(res, [{ path: 'challenge_id', code: 'type' }]);
      }
      const challengeId = body.challenge_id ?? null;
      const active = [...sessions.values()].find(
        item =>
          item.owner === ctx.user.id &&
          item.course_id === ctx.courseId &&
          item.challenge_id === challengeId &&
          !CLOSED.includes(item.stage),
      );
      if (active) return res.status(200).json(sessionOut(active));
      return res.status(201).json(sessionOut(newSession(ctx, challengeId, req)));
    }

    if (method === 'GET' && rest === '/sessions/active') {
      const challengeId =
        typeof req.query.challenge_id === 'string' ? req.query.challenge_id : null;
      const active = [...sessions.values()].find(
        item =>
          item.owner === ctx.user.id &&
          item.course_id === ctx.courseId &&
          item.challenge_id === challengeId &&
          !CLOSED.includes(item.stage),
      );
      if (!active)
        return problem(res, 404, 'COPILOT_SESSION_NOT_FOUND', 'No hay una conversación activa.');
      return res.json(sessionOut(active));
    }

    if ((match = /^\/sessions\/([^/]+)$/.exec(rest))) {
      const session = ownSession(ctx, match[1]);
      if (!session)
        return problem(res, 404, 'COPILOT_SESSION_NOT_FOUND', 'No encontramos la conversación.');
      if (method === 'GET') return res.json(sessionOut(session));
      if (method === 'DELETE') {
        sessions.delete(session.id);
        return res.status(204).end();
      }
    }

    if ((match = /^\/sessions\/([^/]+)\/turns$/.exec(rest)) && method === 'POST') {
      const session = ownSession(ctx, match[1]);
      if (!session)
        return problem(res, 404, 'COPILOT_SESSION_NOT_FOUND', 'No encontramos la conversación.');
      if (!key) return validation(res, [{ path: 'Idempotency-Key', code: 'required' }]);
      const replay = session.keys.get(`turn:${key}`);
      if (replay) {
        const turn = session.works.get(replay);
        if (turn.view.status === 'FAILED' && !session.pending) {
          turn.view.status = 'PENDING';
          turn.view.error_code = null;
          turn.reads = 0;
          session.pending = turn;
        }
        return res.status(202).json(turnOut(turn));
      }
      const text = typeof body.text === 'string' ? body.text.trim() : '';
      if (text === '' || text.length > 2000)
        return validation(res, [{ path: 'text', code: 'length' }]);
      if (body.focus !== undefined && body.focus !== null && typeof body.focus !== 'string') {
        return validation(res, [{ path: 'focus', code: 'type' }]);
      }
      if (!checkWrite(ctx, res, session, body)) return undefined;
      if (session.pending) {
        return problem(res, 409, 'COPILOT_TURN_IN_PROGRESS', 'Ya hay un turno en curso.');
      }
      if (session.turn_count >= TURN_LIMIT) {
        return problem(res, 429, 'COPILOT_TURN_LIMIT_REACHED', 'Llegaste al máximo de mensajes.');
      }
      const teacherTurn = {
        id: randomUUID(),
        turn_no: (session.turn_no ?? 0) + 1,
        author: 'TEACHER',
        text,
        focus: body.focus ?? null,
        status: 'SUCCEEDED',
        phase: null,
        progress: null,
        error_code: null,
        quick_options: [],
        stage_suggestion: null,
        patch: [],
        created_at: new Date().toISOString(),
      };
      session.turn_no = teacherTurn.turn_no;
      session.turns.push(teacherTurn);
      const view = newTurn(session, {
        view: {},
        work: { kind: 'chat', teacherText: text, fail: text.includes('#fallar') },
      });
      session.keys.set(`turn:${key}`, view.id);
      return res.status(202).json(turnOut(session.works.get(view.id)));
    }

    if ((match = /^\/sessions\/([^/]+)\/turns\/([^/]+)$/.exec(rest)) && method === 'GET') {
      const session = ownSession(ctx, match[1]);
      if (!session)
        return problem(res, 404, 'COPILOT_SESSION_NOT_FOUND', 'No encontramos la conversación.');
      const turn = session.works.get(match[2]);
      if (!turn) return problem(res, 404, 'COPILOT_TURN_NOT_FOUND', 'No encontramos ese turno.');
      return res.json(readTurn(session, turn));
    }

    if ((match = /^\/sessions\/([^/]+)\/draft$/.exec(rest)) && method === 'PATCH') {
      const session = ownSession(ctx, match[1]);
      if (!session)
        return problem(res, 404, 'COPILOT_SESSION_NOT_FOUND', 'No encontramos la conversación.');
      if (!key) return validation(res, [{ path: 'Idempotency-Key', code: 'required' }]);
      if (!Array.isArray(body.patch)) return validation(res, [{ path: 'patch', code: 'type' }]);
      if (!checkWrite(ctx, res, session, body)) return undefined;
      const proposalOp = body.patch.find(
        op => op.op === 'accept_proposal' || op.op === 'reject_proposal',
      );
      const proposal =
        proposalOp && session.pending_proposals.find(item => item.id === proposalOp.proposal_id);
      if (proposalOp && !proposal)
        return problem(
          res,
          409,
          'COPILOT_PROPOSAL_NOT_PENDING',
          'La propuesta ya no está pendiente.',
        );
      // All or nothing, like the service: a rejected patch leaves the draft as it was.
      const before = structuredClone({
        draft: session.bundle_draft,
        decision: session.skills_decision,
        edits: session.edits,
        cases: session.case_status,
        approved: session.summary_approved,
      });
      const ops = proposalOp
        ? proposalOp.op === 'reject_proposal'
          ? []
          : (proposalOp.ops ?? proposal.ops)
        : body.patch;
      const problemFound = applyOps(session, ops, 'TEACHER', session.turn_no ?? 0);
      if (problemFound) {
        session.bundle_draft = before.draft;
        session.skills_decision = before.decision;
        session.edits = before.edits;
        session.case_status = before.cases;
        session.summary_approved = before.approved;
        return validation(res, [problemFound]);
      }
      if (proposal)
        session.pending_proposals = session.pending_proposals.filter(
          item => item.id !== proposal.id,
        );
      silentTurn(session);
      session.revision += 1;
      return res.json(sessionOut(session));
    }

    if ((match = /^\/sessions\/([^/]+)\/stage$/.exec(rest)) && method === 'POST') {
      const session = ownSession(ctx, match[1]);
      if (!session)
        return problem(res, 404, 'COPILOT_SESSION_NOT_FOUND', 'No encontramos la conversación.');
      const target = body.stage;
      if (!STAGE_ORDER.includes(target))
        return validation(res, [{ path: 'stage', code: 'unknown' }]);
      if (!checkWrite(ctx, res, session, body)) return undefined;
      const current = STAGE_ORDER.indexOf(session.stage);
      const next = STAGE_ORDER.indexOf(target);
      if (next > current) {
        if (next > current + 1) return validation(res, [{ path: 'stage', code: 'not_next' }]);
        const complete = checklistOf(session).find(item => item.stage === session.stage)?.complete;
        if (!complete || session.pending_proposals.some(item => item.stage === session.stage))
          return problem(res, 409, 'COPILOT_STAGE_INCOMPLETE', 'Falta completar el paso.');
      }
      const opens = next > current && !CLOSED.includes(target) && session.turn_count < TURN_LIMIT;
      if (opens && session.pending) {
        return problem(res, 409, 'COPILOT_TURN_IN_PROGRESS', 'Ya hay un turno en curso.');
      }
      session.stage = target;
      if (opens) openingTurn(session, req);
      else silentTurn(session);
      session.revision += 1;
      return res.json(sessionOut(session));
    }

    if ((match = /^\/sessions\/([^/]+)\/cases:generate$/.exec(rest)) && method === 'POST') {
      const session = ownSession(ctx, match[1]);
      if (!session)
        return problem(res, 404, 'COPILOT_SESSION_NOT_FOUND', 'No encontramos la conversación.');
      if (!key) return validation(res, [{ path: 'Idempotency-Key', code: 'required' }]);
      const replay = session.keys.get(`cases:generate:${key}`);
      if (replay) return res.status(202).json(turnOut(session.works.get(replay)));
      if (
        !Array.isArray(body.cases) ||
        body.cases.length < 1 ||
        body.cases.length > 12 ||
        session.case_status.length + body.cases.length > 12
      ) {
        return validation(res, [{ path: 'cases', code: 'length' }]);
      }
      if (!checkWrite(ctx, res, session, body)) return undefined;
      if (session.pending)
        return problem(res, 409, 'COPILOT_TURN_IN_PROGRESS', 'Ya hay un turno en curso.');
      const view = newTurn(session, {
        view: { phase: 'GENERATING_CASE', progress: { current: 0, total: body.cases.length } },
        work: { kind: 'cases', total: body.cases.length },
      });
      session.keys.set(`cases:generate:${key}`, view.id);
      return res.status(202).json(turnOut(session.works.get(view.id)));
    }

    if (
      (match = /^\/sessions\/([^/]+)\/cases(?:\/(\d+))?:rehearse$/.exec(rest)) &&
      method === 'POST'
    ) {
      const session = ownSession(ctx, match[1]);
      if (!session)
        return problem(res, 404, 'COPILOT_SESSION_NOT_FOUND', 'No encontramos la conversación.');
      if (!key) return validation(res, [{ path: 'Idempotency-Key', code: 'required' }]);
      const scope = match[2] === undefined ? 'all' : match[2];
      const replay = session.keys.get(`rehearse:${scope}:${key}`);
      if (replay) return res.status(202).json(turnOut(session.works.get(replay)));
      if (!checkWrite(ctx, res, session, body)) return undefined;
      if (session.pending)
        return problem(res, 409, 'COPILOT_TURN_IN_PROGRESS', 'Ya hay un turno en curso.');
      const indexes =
        match[2] === undefined ? session.case_status.map((_, i) => i) : [Number(match[2])];
      if (indexes.length === 0 || indexes.some(index => !session.case_status[index])) {
        return validation(res, [{ path: 'case', code: 'unknown' }]);
      }
      const view = newTurn(session, {
        view: { phase: 'REHEARSING_CASE', progress: { current: 0, total: indexes.length } },
        work: { kind: 'rehearse', indexes },
      });
      session.keys.set(`rehearse:${scope}:${key}`, view.id);
      return res.status(202).json(turnOut(session.works.get(view.id)));
    }

    if ((match = /^\/sessions\/([^/]+)\/handoff$/.exec(rest)) && method === 'POST') {
      const session = ownSession(ctx, match[1]);
      if (!session)
        return problem(res, 404, 'COPILOT_SESSION_NOT_FOUND', 'No encontramos la conversación.');
      if (!checkWrite(ctx, res, session, body)) return undefined;
      if (!session.summary_approved)
        return problem(res, 409, 'COPILOT_STAGE_INCOMPLETE', 'Falta aprobar el resumen.');
      // B3 rejects a challenge that inherits the rubric of a course with no active calibration.
      if (
        session.challenge_id !== null &&
        !session.own_rubric &&
        !courseHasCalibration(session.course_id)
      ) {
        return problem(res, 422, 'RUBRIC_BUNDLE_INVALID', 'El bundle no es válido.', {
          errors: [{ path: '/dimensions', code: 'CHALLENGE_RUBRIC_NOT_INHERITABLE' }],
        });
      }
      // Contract v1, operation 10: 200 with the draft the review by cards opens. The id is fixed:
      // llm-calibration-api.mjs makes that draft the first time it is read.
      app.locals.resetCopilotDraft?.(session.course_id);
      return res.status(200).json({ calibration_draft_id: COPILOT_HANDOFF_DRAFT_ID });
    }

    return undefined;
  };

  app.use((req, res, next) => {
    const found = BASE.exec(req.path);
    if (!found) return next();
    const user = requireSession(req, res);
    if (!user) return undefined;
    const ctx = { user, courseId: decodeURIComponent(found[1]) };
    const rest = (found[2] ?? '').replace(/\/$/, '');
    const answered = handleRoute(ctx, req, res, rest);
    if (answered !== undefined || res.headersSent) return answered;
    return problem(res, 404, 'COPILOT_SESSION_NOT_FOUND', 'No existe esa ruta de la conversación.');
  });

  return {
    hasActiveSession: (userId, courseId, challengeId) =>
      [...sessions.values()].some(
        item =>
          item.owner === userId &&
          item.course_id === courseId &&
          item.challenge_id === challengeId &&
          !CLOSED.includes(item.stage),
      ),
  };
}
