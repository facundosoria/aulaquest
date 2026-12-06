/**
 * Minimal dummy Users mock server for local development ONLY.
 *
 * It exists so students can exercise the full auth flow (login -> 2FA ->
 * session cookie -> navbar -> logout) plus the admin/whitelist/profile
 * screens before the real Users microservice (Tema 01 - Identidad y
 * Usuarios) is built or reachable. It is wired through `proxy.conf.json`
 * (`/api/users` -> http://localhost:8001), so Angular never needs to know
 * it exists — it always calls the paths in `core/config/api.config.ts`.
 *
 * Request/response bodies use snake_case keys on purpose: the app's
 * `caseConverterInterceptor` converts outgoing bodies to snake_case and
 * incoming ones back to camelCase automatically, including error bodies. A
 * problem+json therefore uses the same wire keys as the real service
 * (`request_id`, not `requestId`).
 *
 * State lives in memory only, seeded from db.json on startup: anything
 * created/deleted through the app (new admins, whitelist entries, role
 * changes, ...) resets on restart. db.json itself is never written back to.
 *
 * Seeded credentials (see db.json):
 *   usuario2@example.com       / admin123     (ADMIN)
 *   usuario3@example.com    / profesor123  (PROFESSOR)
 *   usuario4@example.com      / gestor123    (GESTOR)
 *   usuario1@example.com  / alumno123    (STUDENT)
 *
 * The 2FA code for every login is printed to this server's console. There's
 * also a fixed bypass code (000000) so you don't have to keep switching
 * terminals during a demo.
 *
 * Run with: npm run mock:auth
 */
import { readFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import { randomUUID } from 'node:crypto';
import express from 'express';
import cookieParser from 'cookie-parser';

import { registerAiConsumptionMock } from './ai-consumption-api.mjs';
import { registerCsatKpiMock } from './csat-kpi-api.mjs';
import { registerLlmKeysMock } from './llm-keys-api.mjs';
import { registerLlmCalibrationMock } from './llm-calibration-api.mjs';
import { registerEvaluatorNoticeMock } from './llm-evaluator-notice-api.mjs';
import { registerCourseCohortMock } from './course-cohort-mock-api.mjs';
import { registerPracticalLaunchMock } from './practical-launch-api.mjs';
import { registerPracticalAuthoringMock } from './practical-authoring-api.mjs';
import { registerCreateChallengePreview } from './create-challenge-preview.mjs';
import { registerPracticalRubricMock } from './practical-rubric-api.mjs';
import { registerPracticalReviewMock } from './practical-review-api.mjs';
import { registerTheoryCorrectionsMock } from './theory-corrections-api.mjs';
import { registerSqlAttemptMock } from './sql-attempt-api.mjs';
import { resolveMockPort } from './mock-port.mjs';
import { registerTrustedDevicesMock } from './trusted-devices-api.mjs';
import { registerCommunityMock } from './community-api.mjs';
import { registerMarketAuctionsMock } from './market-auctions-api.mjs';
import { registerTheoryAttemptResultMock } from './theory-attempt-result-api.mjs';
import { registerProfessorDemoMock } from './professor-demo-api.mjs';
import { registerHelpManualMock } from './help-manual-api.mjs';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const DB_PATH = path.join(__dirname, 'db.json');
// MOCK_SERVER_PORT (launch preview) or MOCK_AUTH_PORT (authoring preview) let a second mock run
// beside the default one; see mock-port.mjs. 8001 when neither is set.
const PORT = resolveMockPort();
// MOCK_FRONT_ORIGIN: where the front runs when it is not on the default port (provider link return).
const FRONT_ORIGIN = process.env.MOCK_FRONT_ORIGIN ?? 'http://localhost:4200';
const SESSION_COOKIE = 'tpi_session';
const BYPASS_2FA_CODE = '000000';
const SESSION_TTL_SECONDS = 60 * 60;

/** sessionToken -> userId. Reset on server restart. */
const sessions = new Map();
/** challengeId -> { userId, code, organizationSlug }. Reset on server restart. */
const challenges = new Map();
/** sessionToken -> organization slug, for the sessions opened from `/o/<slug>/login`. */
const sessionOrganizations = new Map();

let db;

async function loadDb() {
  const raw = await readFile(DB_PATH, 'utf-8');
  db = JSON.parse(raw);
  // ONBOARDING_EMAILS=a@x,b@y starts those users on their first login, so the onboarding wizard
  // can be walked again on every restart without registering a new account.
  const pending = (process.env.ONBOARDING_EMAILS ?? '')
    .split(',')
    .map(e => e.trim())
    .filter(Boolean);
  for (const user of db.users) {
    if (pending.includes(user.email)) {
      user.first_login = true;
      user.guided_tour_completed = false;
    }
  }
}

function saveUser(user) {
  const index = db.users.findIndex(u => u.id === user.id);
  if (index === -1) db.users.push(user);
  else db.users[index] = user;
}

function toMeResponse(user) {
  const { password: _password, ...rest } = user;
  // MOCK_MASCOT=ROBOT (or any kit mascot) gives the organization a mascot; without it there is none.
  const me = process.env.MOCK_MASCOT ? { ...rest, mascot: process.env.MOCK_MASCOT } : rest;
  // Organization capabilities need an organization: the calibration mock gives every user one.
  return CALIBRATION_MOCK ? { ...me, organization_id: 'org-mock' } : me;
}

function toAdminUser(user) {
  return {
    id: user.id,
    first_names: user.first_names,
    last_names: user.last_names,
    email: user.email,
    role: user.role,
    account_status: user.account_status,
    legajo: user.legajo,
    created_at: user.created_at,
  };
}

function sendProblem(res, status, slug, detail) {
  res.status(status).json({
    type: `https://tpi.utn.edu.ar/errors/${slug}`,
    title: slug,
    status,
    detail,
    instance: '',
    request_id: randomUUID(),
  });
}

function requireSession(req, res) {
  const sessionToken = req.cookies[SESSION_COOKIE];
  const userId = sessionToken ? sessions.get(sessionToken) : undefined;
  const user = userId ? db.users.find(u => u.id === userId) : undefined;
  if (!user) {
    sendProblem(res, 401, 'not-authenticated', 'No hay una sesión activa.');
    return null;
  }
  return user;
}

/** The organization a sign-in names (`organizationSlug` reaches the mock as `organization_slug`). */
function requestedOrganizationSlug(body) {
  const slug = body?.organization_slug;
  return db.organizations.some(organization => organization.slug === slug) ? slug : null;
}

/** The organization of this request's session, or null for a platform or legacy session. */
function sessionOrganization(req) {
  const slug = sessionOrganizations.get(req.cookies[SESSION_COOKIE]);
  return db.organizations.find(organization => organization.slug === slug) ?? null;
}

function issueSession(res, userId, organizationSlug = null) {
  const sessionToken = randomUUID();
  sessions.set(sessionToken, userId);
  if (organizationSlug) sessionOrganizations.set(sessionToken, organizationSlug);
  res.cookie(SESSION_COOKIE, sessionToken, {
    httpOnly: true,
    sameSite: 'lax',
    maxAge: SESSION_TTL_SECONDS * 1000,
  });
}

const app = express();
app.use(express.json());
app.use(cookieParser());

// Opt-in: `--sql-attempts` (npm run mock:sql), see mock-server/sql-attempt-api.mjs and DEV_MODE.md.
const SQL_ATTEMPTS_MOCK = process.argv.includes('--sql-attempts');
// Opt-in: `--calibration` (npm run mock:calibration): a demo cohort and an organization on every
// user, so Curso → IA → Calibración opens with no other backend.
const CALIBRATION_MOCK = process.argv.includes('--calibration');
// `--professor`: demo courses, students and teacher panel for the professor screens.
const PROFESSOR_MOCK = process.argv.includes('--professor');
if (SQL_ATTEMPTS_MOCK) {
  // The student of the mock signs in by themselves, so a screen opens from its URL with no login.
  app.use('/api', (req, res, next) => {
    const current = req.cookies[SESSION_COOKIE];
    const student = db.users.find(u => u.email === 'usuario1@example.com');
    if (student && !(current && sessions.has(current))) {
      const token = randomUUID();
      sessions.set(token, student.id);
      req.cookies[SESSION_COOKIE] = token;
      res.cookie(SESSION_COOKIE, token, {
        httpOnly: true,
        sameSite: 'lax',
        maxAge: SESSION_TTL_SECONDS * 1000,
      });
    }
    next();
  });
  registerSqlAttemptMock(app, { requireSession });
}

// Public environment of the practical IDE, with the same shape as the real backend: the image, the
// requirements the install script checks and the one-line commands of Windows and Linux. It is
// public, so it goes before the launch fixtures that require a session.
app.get('/api/practical-challenge/public/assessment/environment', (req, res) => {
  const requested = String(req.query.lang ?? '')
    .trim()
    .toUpperCase();
  const lang = ['ES', 'PT'].includes(requested) ? requested : 'EN';
  res.json({
    image_ref: `ghcr.io/example/tpi-preview@sha256:${'a'.repeat(64)}`,
    requirements: {
      minimum: { ram_gb: 8, disk_gb: 4, cpu_cores: 2 },
      recommended: { ram_gb: 16, disk_gb: 15, cpu_cores: 4 },
      docker_version: '24.0',
      windows_build: 19044,
    },
    install_commands: {
      windows: `irm 'https://preview.invalid/assessment/launch/install.ps1?lang=${lang}' | iex`,
      linux: `curl -fsSL 'https://preview.invalid/assessment/launch/install.sh?lang=${lang}' | bash`,
    },
    open_commands: {
      windows: `irm 'https://preview.invalid/assessment/launch/open.ps1?lang=${lang}' | iex`,
      linux: `curl -fsSL 'https://preview.invalid/assessment/launch/open.sh?lang=${lang}' | bash`,
    },
    toolchains: {
      java: { status: 'ready', image_ref: `ghcr.io/example/tpi-java@sha256:${'b'.repeat(64)}` },
      node: { status: 'ready', image_ref: `ghcr.io/example/tpi-node@sha256:${'c'.repeat(64)}` },
      csharp: {
        status: 'not-configured',
        missing_property: 'app.assessment.toolchains.csharp.image-ref',
      },
    },
  });
});

if (process.env.PRACTICAL_LAUNCH_MOCK === '1') {
  registerPracticalLaunchMock(app, requireSession);
}

// Users requests skip the front's case conversion (SKIP_CASE_CONVERSION, like the real
// camelCase users service), others don't. Accept both: bodies in as snake_case, out as camelCase.
const toSnake = key => key.replace(/[A-Z]/g, letter => `_${letter.toLowerCase()}`);
const toCamel = key => key.replace(/_([a-z0-9])/g, (_, letter) => letter.toUpperCase());
const deepKeys = (value, rename) =>
  Array.isArray(value)
    ? value.map(item => deepKeys(item, rename))
    : value && typeof value === 'object'
      ? Object.fromEntries(Object.entries(value).map(([k, v]) => [rename(k), deepKeys(v, rename)]))
      : value;
// The calibration routes mirror llm-service, which speaks its own wire casing (snake_case, dimension
// keys such as AUTONOMY and the case's `challengeContext`): the app sends and reads them untouched,
// so this middleware must not rename them in either direction. The evaluator models answer in
// snake_case too: the runs page reads them raw and the models page lets the front convert them.
const CALIBRATION_WIRE =
  /^\/api\/llm\/(admin\/(audit-events|calibration-verification-policy|calibration-limits|golden-sets|evaluator-models|institutional-calibration|rubric-authoring|rubric-templates\/[^/]+\/detailed-prompt)|rubric-templates|evaluator-skills|evaluator-skill-catalog|evaluator-skill-context|evaluation-presets|courses\/[^/]+\/(evaluator-skills|evaluator-skill-attachments|rubric-authoring|rubric-packs|shadow-runs|rubrics|golden-sets|calibrations|calibration-models|calibration-history|active-calibration|challenge-calibrations|challenge-calibration-assignments|pending-evaluations|golden-set-imports|calibration-drafts|calibration-verifications|calibration-limits|calibration-copilot|calibration\/challenges))(\/|$)/;
// The prompts of the grading plan carry free JSON (input and schema) that the front reads raw.
const PLAN_PROMPTS_WIRE = /\/grading-plan\/versions\/[^/]+\/prompts$/;
// The Sandbox grading profiles are mapped from their snake_case wire by the front (skipCaseConversion).
const SANDBOX_PROFILES_WIRE = /^\/api\/sandbox\/grading\/profiles$/;
app.use((req, res, next) => {
  if (
    process.env.PRACTICAL_REVIEW_MOCK === '1' &&
    /^\/api\/practical-challenge\/attempts\/attempt-review-demo(?:-[^/]+)?\/inline(?:\/result)?$/.test(
      req.path,
    )
  )
    return next();
  if (CALIBRATION_WIRE.test(req.path)) return next();
  if (PLAN_PROMPTS_WIRE.test(req.path)) return next();
  if (SANDBOX_PROFILES_WIRE.test(req.path)) return next();
  if (req.body && typeof req.body === 'object') req.body = deepKeys(req.body, toSnake);
  const json = res.json.bind(res);
  res.json = body => json(deepKeys(body, toCamel));
  next();
});

// Trusted devices (US 9766): hooks used by the login and the code check below.
const trustedDevices = registerTrustedDevicesMock(app, { requireSession, sendProblem });

// --- Auth: login -> 2FA -> session -------------------------------------

const handleMockLogin = (req, res) => {
  const { email, password } = req.body ?? {};
  const user = db.users.find(u => u.email === email && u.password === password);

  if (!user) {
    sendProblem(res, 401, 'invalid-credentials', 'Email o contraseña incorrectos.');
    return;
  }

  // A trusted-device cookie skips the code, unless a step-up flow forces it.
  const organizationSlug = requestedOrganizationSlug(req.body);
  if (req.body?.force_challenge !== true && trustedDevices.tryConsume(req, res, user)) {
    issueSession(res, user.id, organizationSlug);
    res.status(200).json({ expires_in: SESSION_TTL_SECONDS, trusted_device: true });
    return;
  }

  const challengeId = randomUUID();
  const code = String(Math.floor(100000 + Math.random() * 900000));
  challenges.set(challengeId, { userId: user.id, code, organizationSlug });

  console.log(`🔐 2FA code for ${user.email}: ${code}  (or use bypass ${BYPASS_2FA_CODE})`);
  res.status(200).json({
    challengeId,
    challenge_id: challengeId,
    message: 'Te enviamos un código por email.',
    remember_device_allowed: trustedDevices.rememberAllowed(),
  });
};
app.post('/api/users/public/auth/login', handleMockLogin);
if (process.env.CREATE_CHALLENGE_PREVIEW === '1' || CALIBRATION_MOCK) {
  app.post('/api/users/public/platform/login', handleMockLogin);
}

const handleMockVerify = (req, res) => {
  const { code } = req.body ?? {};
  const challenge_id = req.body?.challengeId ?? req.body?.challenge_id;
  const challenge = challenge_id ? challenges.get(challenge_id) : undefined;

  if (!challenge || (code !== challenge.code && code !== BYPASS_2FA_CODE)) {
    sendProblem(res, 401, 'invalid-code', 'El código de verificación es incorrecto o venció.');
    return;
  }

  challenges.delete(challenge_id);
  issueSession(res, challenge.userId, challenge.organizationSlug);
  const user = db.users.find(u => u.id === challenge.userId);
  const remembered = req.body?.remember_device === true && trustedDevices.register(req, res, user);
  res.status(200).json({ expires_in: SESSION_TTL_SECONDS, trusted_device: remembered });
};
app.post('/api/users/public/auth/2fa/verify', handleMockVerify);
if (process.env.CREATE_CHALLENGE_PREVIEW === '1' || CALIBRATION_MOCK) {
  app.post('/api/users/public/platform/2fa/verify', handleMockVerify);
}

const handleMockRefresh = (req, res) => {
  const user = requireSession(req, res);
  if (!user) return;
  issueSession(res, user.id, sessionOrganizations.get(req.cookies[SESSION_COOKIE]));
  res.status(200).json({ expires_in: SESSION_TTL_SECONDS });
};
app.post('/api/users/public/auth/refresh', handleMockRefresh);
if (process.env.CREATE_CHALLENGE_PREVIEW === '1' || CALIBRATION_MOCK) {
  app.post('/api/users/public/platform/refresh', handleMockRefresh);
}

app.post('/api/users/auth/logout', (req, res) => {
  const sessionToken = req.cookies[SESSION_COOKIE];
  if (sessionToken) sessions.delete(sessionToken);
  if (sessionToken) sessionOrganizations.delete(sessionToken);
  res.clearCookie(SESSION_COOKIE);
  res.status(204).end();
});

app.get('/api/users/me', (req, res) => {
  const user = requireSession(req, res);
  if (!user) return;
  const organization = sessionOrganization(req);
  res.status(200).json({
    ...toMeResponse(user),
    // Only an organization session names its organization; the legacy root login keeps none.
    ...(organization
      ? { organization_id: organization.id, organization_slug: organization.slug }
      : {}),
  });
});

// DEC-GL-11/14: the tour only closes the gate when a provider is linked too.
app.patch('/api/users/me/onboarding', (req, res) => {
  const user = requireSession(req, res);
  if (!user) return;
  if (req.body?.tour_ok !== true) {
    sendProblem(res, 400, 'validation', 'tour_ok must be true.');
    return;
  }
  user.guided_tour_completed = true;
  if (gitLinksOf(user).length > 0) user.first_login = false;
  res.status(204).end();
});

// --- Git provider linking (U8 development fixtures) -----------------------
// GET /me/git-links answers 200 even while onboarding is pending: the
// onboarding step shows the linked state and lets the person link another
// account. `start` loops back to this same front so the whole OAuth return can
// be exercised without GitHub; the `code` selects the outcome. To see the
// error cases, open the callback manually while logged in:
//   /vinculacion/callback?code=mismatch&state=dev.GITHUB
//   /vinculacion/callback?code=taken&state=dev.GITHUB
//   /vinculacion/callback?code=linked&state=dev.GITHUB
const GIT_LINK_SUCCESS_CODE = 'dev';
const GIT_LINK_MISMATCH_CODE = 'mismatch';
const GIT_LINK_TAKEN_CODE = 'taken';
const GIT_LINK_ALREADY_LINKED_CODE = 'linked';
/** userId -> [{ provider, username, linked_at }] */
const gitLinks = new Map();

function gitLinksOf(user) {
  return gitLinks.get(user.id) ?? [];
}

function maskEmail(email) {
  const [local, domain] = String(email ?? '').split('@');
  if (!local || !domain) return '***';
  return `${local[0]}***@${domain}`;
}

app.get('/api/users/me/git-links', (req, res) => {
  const user = requireSession(req, res);
  if (!user) return;
  res.status(200).json(gitLinksOf(user));
});

app.post('/api/users/me/git-links/:provider/start', (req, res) => {
  const user = requireSession(req, res);
  if (!user) return;
  const provider = req.params.provider;
  res.status(200).json({
    authorization_url: `${FRONT_ORIGIN}/vinculacion/callback?code=${GIT_LINK_SUCCESS_CODE}&state=${user.id}.${provider}`,
  });
});

app.post('/api/users/me/git-links/:provider/callback', (req, res) => {
  const user = requireSession(req, res);
  if (!user) return;
  const provider = req.params.provider;
  const code = String(req.body?.code ?? '');
  if (code === GIT_LINK_MISMATCH_CODE) {
    res.status(409).json({
      type: 'https://tpi.utn.edu.ar/errors/github-email-mismatch',
      title: 'github-email-mismatch',
      status: 409,
      detail: 'El mail verificado de tu GitHub no coincide con el de tu cuenta.',
      instance: '',
      request_id: randomUUID(),
      provider: 'GITHUB',
      provider_username: 'octocat-demo',
      provider_email: 'o***@gmail.com',
      account_email: maskEmail(user.email),
    });
    return;
  }
  if (code === GIT_LINK_TAKEN_CODE) {
    sendProblem(res, 409, 'provider-account-taken', 'Ese GitHub ya está usado por otra cuenta.');
    return;
  }
  if (code === GIT_LINK_ALREADY_LINKED_CODE) {
    sendProblem(
      res,
      409,
      'provider-already-linked',
      'Ya tenés una cuenta de GitHub vinculada a esta cuenta.',
    );
    return;
  }
  const username = provider === 'GITHUB' ? 'octocat-demo' : 'bitbucket-demo';
  const links = gitLinksOf(user);
  if (!links.some(link => link.provider === provider)) {
    links.push({ provider, username, linked_at: new Date().toISOString() });
    gitLinks.set(user.id, links);
  }
  if (provider === 'GITHUB') user.github_username = username;
  // DEC-GL-14: a successful link clears first_login (the tour may still be pending).
  user.first_login = false;
  res.status(200).json({ provider, username });
});

app.delete('/api/users/me/git-links/:provider', (req, res) => {
  const user = requireSession(req, res);
  if (!user) return;
  gitLinks.set(
    user.id,
    gitLinksOf(user).filter(link => link.provider !== req.params.provider),
  );
  res.status(204).end();
});

app.get('/api/users/public/legal/terms', (_req, res) => {
  res.status(200).json(db.terms);
});

// --- Organizations (multi-organization front, development fixtures) ----------
// `/o/<slug>/login` reads the public branding of its organization first; an unknown slug is a 404,
// which the front shows as "organization not found". The organization comes from db.json.
app.get('/api/users/public/organizations/:slug', (req, res) => {
  const organization = db.organizations.find(candidate => candidate.slug === req.params.slug);
  if (!organization) {
    sendProblem(res, 404, 'organization-not-found', 'La organización no existe.');
    return;
  }
  const { id: _id, ...publicOrganization } = organization;
  res.status(200).json(publicOrganization);
});

/**
 * Permission codes of the PROFESSOR pack, as `PERMISSION_CODES` in permissions.service.ts reads
 * them (the codes of the capabilities whose role rule includes PROFESSOR). Only organization
 * sessions get a snapshot; the other roles get an empty one.
 */
const PROFESSOR_PERMISSIONS = [
  'users.whitelist-requests.write',
  'llm.provider-credential.write',
  'practical-challenge.challenge.write',
  'practical-challenge.challenge.read',
  'practical-challenge.rubric.write',
  'practical-challenge.bugfix-baseline.read',
  'practical-challenge.bugfix-baseline.write',
  'practical-challenge.refactoring-baseline.read',
  'practical-challenge.refactoring-baseline.write',
  'practical-challenge.assessment-evidence.read',
  'engine-challenge.challenge.read',
  'engine-challenge.attempt.grade',
  'engine-challenge.course-attempt.read',
  'roadmap.challenge.read',
  'roadmap.graph.write',
  'roadmap.badges.read',
  'market.catalog-management.read',
  'market.offer.write',
  'market.goal.write',
  'market.goal-contributors.read',
  'notifications.ia-governance.read',
  'community.audit.read',
  'backoffice.alerts.write',
  'backoffice.reports.read',
  'backoffice.csat.read',
  'llm.budget.read',
  'engine-challenge.grade-roster.read',
  'practical-challenge.course-attempt-summary.read',
  'sandbox.grading-profile.read',
  'course.content.read',
  'course.attendances.read',
  'course.cohort.configure',
  'course.cohort.read',
  'accounting.cohort-economy.read',
];

/** What the course calibration asks of a professor (`--calibration` profile only). */
const CALIBRATION_PERMISSIONS = [
  'llm.calibrations.read',
  'llm.rubric.read',
  'llm.rubric.write',
  'llm.golden-set.read',
  'llm.golden-set.write',
  'llm.calibration.write',
];

/**
 * Permission codes of a STUDENT, only the ones the theoretical attempt routes ask for
 * (`answerTheoreticalAttempts` and `reviewOwnTheoreticalAttempts` in permissions.service.ts). Without
 * them the route guard sends the student home, so a test attempt could not be opened.
 */
const STUDENT_PERMISSIONS = [
  'theoretical-challenge.attempt.write',
  'theoretical-challenge.attempt.read',
  'engine-challenge.my-attempt.read',
];

// GET /me/capabilities: the snapshot of the organization session. A platform or legacy session
// answers 404 (as before this route existed), so the front falls back to the role table for it.
// With CREATE_CHALLENGE_PREVIEW=1 the preview registers its own handler (registerCreateChallengePreview
// below), which must answer instead: it is skipped here so the first registration does not shadow it.
if (process.env.CREATE_CHALLENGE_PREVIEW !== '1') {
  app.get('/api/users/me/capabilities', (req, res) => {
    const user = requireSession(req, res);
    if (!user) return;
    const organization = sessionOrganization(req);
    if (!organization) {
      sendProblem(
        res,
        404,
        'route-not-found',
        'Capacidades no disponibles fuera de una organización.',
      );
      return;
    }
    res.status(200).json({
      user_id: user.id,
      organization_id: organization.id,
      version: 1,
      permissions:
        user.role === 'PROFESSOR'
          ? [...PROFESSOR_PERMISSIONS, ...(CALIBRATION_MOCK ? CALIBRATION_PERMISSIONS : [])]
          : user.role === 'ADMIN' && CALIBRATION_MOCK
            ? CALIBRATION_PERMISSIONS.filter(code => code.endsWith('.read'))
            : user.role === 'STUDENT'
              ? STUDENT_PERMISSIONS
              : [],
    });
  });
}

// --- Public cohort invitations (development fixtures) --------------------
// Three fixed magic-link tokens cover the three classifications. Open
// http://localhost:4200/invitation#token=<token> while `npm run dev` and
// `npm run mock:auth` are running.
const INVITATION_TOKENS = new Map(
  [
    [
      'invite-new',
      {
        kind: 'NEW',
        email: 'usuario12@example.com',
        courseName: 'Programación IV',
        nextStep: 'REGISTER',
      },
    ],
    [
      'invite-existing',
      {
        kind: 'EXISTING',
        email: 'usuario1@example.com',
        courseName: 'Programación IV',
        nextStep: 'REDEEM',
      },
    ],
    [
      'invite-resume',
      {
        kind: 'RESUME',
        email: 'usuario13@example.com',
        courseName: 'Programación IV',
        nextStep: 'OTP',
      },
    ],
  ].map(([token, invitation]) => [
    token,
    { ...invitation, consumed: false, locked: false, otp: null, codeAttempts: 0 },
  ]),
);
const INVITATION_OTP_BYPASS = '000000';
const INVITATION_COURSE_CODE = 'PIV-2026';
const MAX_CODE_ATTEMPTS = 5;
const DUPLICATE_LEGAJO = '9999';

function invitationByToken(req, res) {
  const token = req.body?.token;
  const invitation = token ? INVITATION_TOKENS.get(token) : undefined;
  if (!invitation || invitation.consumed || invitation.locked) {
    sendProblem(res, 404, 'invalid-invitation', 'La invitación no es válida o ya venció.');
    return null;
  }
  return invitation;
}

function generateInvitationOtp(invitation) {
  invitation.otp = String(Math.floor(100000 + Math.random() * 900000));
  console.log(`🔐 invitation OTP generated (bypass ${INVITATION_OTP_BYPASS})`);
}

// POST peek: reads the invitation without consuming the token.
app.post('/api/users/public/invitations/peek', (req, res) => {
  const invitation = invitationByToken(req, res);
  if (!invitation) return;
  res.status(200).json({
    kind: invitation.kind,
    email: invitation.email,
    course_name: invitation.courseName,
    next_step: invitation.nextStep,
  });
});

// POST avatar-upload: answers a fake presigned url served by this same mock.
app.post('/api/users/public/invitations/avatar-upload', (req, res) => {
  const invitation = invitationByToken(req, res);
  if (!invitation) return;
  const { content_type: contentType, size } = req.body ?? {};
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(contentType)) {
    sendProblem(res, 400, 'validation', 'El tipo de imagen no está permitido.');
    return;
  }
  if (typeof size !== 'number' || size <= 0 || size > 5 * 1024 * 1024) {
    sendProblem(res, 400, 'validation', 'La imagen supera el tamaño máximo de 5 MB.');
    return;
  }
  const extension = contentType === 'image/jpeg' ? 'jpg' : contentType.split('/')[1];
  const key = `pending/invitation/${randomUUID()}/${randomUUID()}.${extension}`;
  res.status(200).json({
    url: `http://localhost:${PORT}/mock-storage/${key}`,
    key,
    expires_at: new Date(Date.now() + 10 * 60_000).toISOString(),
  });
});

// The presigned url is cross-origin (it points at the mock port), so the browser
// sends a preflight before the PUT and needs CORS headers on both.
app.options('/mock-storage/*splat', (req, res) => {
  res.set({
    'Access-Control-Allow-Origin': req.get('Origin') ?? '*',
    'Access-Control-Allow-Methods': 'PUT, OPTIONS',
    'Access-Control-Allow-Headers': 'Content-Type',
  });
  res.status(204).end();
});

// PUT mock-storage: swallows the presigned upload bytes.
app.put('/mock-storage/*splat', (req, res) => {
  res.set('Access-Control-Allow-Origin', req.get('Origin') ?? '*');
  req.on('data', () => undefined);
  req.on('end', () => res.status(200).end());
});

// POST register: OTP_SENT for a new account, READY_FOR_CODE when the account
// already exists or only has to redeem the code.
app.post('/api/users/public/invitations/register', (req, res) => {
  const invitation = invitationByToken(req, res);
  if (!invitation) return;
  if (invitation.kind === 'EXISTING' || invitation.nextStep === 'REDEEM') {
    res.status(200).json({ status: 'READY_FOR_CODE' });
    return;
  }
  const {
    first_names: firstNames,
    last_names: lastNames,
    legajo,
    password,
    terms_version: termsVersion,
  } = req.body ?? {};
  if (!firstNames || !lastNames || !legajo || !password || !termsVersion) {
    sendProblem(res, 400, 'validation', 'Faltan datos obligatorios del registro.');
    return;
  }
  if (String(legajo).trim() === DUPLICATE_LEGAJO) {
    sendProblem(res, 409, 'duplicate-legajo', 'Ya existe una cuenta con ese legajo.');
    return;
  }
  generateInvitationOtp(invitation);
  res.status(200).json({ status: 'OTP_SENT' });
});

// POST verify-otp: the mailed code or the fixed bypass.
app.post('/api/users/public/invitations/verify-otp', (req, res) => {
  const invitation = invitationByToken(req, res);
  if (!invitation) return;
  const code = String(req.body?.code ?? '');
  if (code === invitation.otp || code === INVITATION_OTP_BYPASS) {
    invitation.otp = null;
    res.status(200).json({ status: 'VERIFIED' });
    return;
  }
  sendProblem(res, 400, 'invalid-code', 'El código de verificación es incorrecto o venció.');
});

// POST resend-otp: regenerates the code without resetting attempts.
app.post('/api/users/public/invitations/resend-otp', (req, res) => {
  const invitation = invitationByToken(req, res);
  if (!invitation) return;
  generateInvitationOtp(invitation);
  res.status(200).json({ status: 'OTP_SENT' });
});

// POST redeem: PIV-2026 emits a real session for the mock user.
app.post('/api/users/public/invitations/redeem', (req, res) => {
  const token = req.body?.token;
  const invitation = token ? INVITATION_TOKENS.get(token) : undefined;
  if (!invitation || invitation.consumed) {
    sendProblem(res, 404, 'invalid-invitation', 'La invitación no es válida o ya venció.');
    return;
  }
  if (invitation.locked) {
    sendProblem(res, 409, 'invitation-locked', 'Se agotaron los intentos para ingresar el código.');
    return;
  }
  const code = String(req.body?.invitation_code ?? '').trim();
  if (code !== INVITATION_COURSE_CODE) {
    invitation.codeAttempts += 1;
    if (invitation.codeAttempts >= MAX_CODE_ATTEMPTS) {
      invitation.locked = true;
      sendProblem(
        res,
        409,
        'invitation-locked',
        'Se agotaron los intentos para ingresar el código.',
      );
      return;
    }
    sendProblem(
      res,
      400,
      'invalid-code',
      `Código incorrecto. Quedan ${MAX_CODE_ATTEMPTS - invitation.codeAttempts} intentos.`,
    );
    return;
  }

  let user = db.users.find(candidate => candidate.email === invitation.email);
  if (!user) {
    user = {
      id: randomUUID(),
      email: invitation.email,
      password: null,
      first_names: 'Alumno',
      last_names: 'Invitado',
      role: 'STUDENT',
      account_status: 'ACTIVE',
      must_change_password: false,
      first_login: true,
      guided_tour_completed: false,
      email_verified: true,
      legajo: null,
      created_at: new Date().toISOString(),
    };
    db.users.push(user);
  }
  invitation.consumed = true;
  issueSession(res, user.id);
  res.status(200).json({ expires_in: SESSION_TTL_SECONDS });
});

app.get('/api/users/profile/:id', (req, res) => {
  const user = db.users.find(u => u.id === req.params.id);
  if (!user) {
    sendProblem(res, 404, 'route-not-found', 'Perfil no encontrado.');
    return;
  }
  res.status(200).json({
    id: user.id,
    first_names: user.first_names,
    last_names: user.last_names,
    github_username: user.github_username,
    avatar_ref: user.avatar_ref ?? null,
  });
});

// --- Admin: user directory ----------------------------------------------

app.get('/api/users', (req, res) => {
  if (!requireSession(req, res)) return;
  res.status(200).json(db.users.map(toAdminUser));
});

app.post('/api/users', (req, res) => {
  if (!requireSession(req, res)) return;
  const { first_names, last_names, email, password } = req.body ?? {};
  const user = {
    id: randomUUID(),
    email,
    password,
    first_names,
    last_names,
    role: 'ADMIN',
    account_status: 'ACTIVE',
    must_change_password: true,
    first_login: false,
    guided_tour_completed: true,
    email_verified: true,
    created_at: new Date().toISOString(),
  };
  saveUser(user);
  res.status(201).json(toAdminUser(user));
});

app.delete('/api/users/:id', (req, res) => {
  if (!requireSession(req, res)) return;
  const remainingAdmins = db.users.filter(u => u.role === 'ADMIN' && u.id !== req.params.id);
  const target = db.users.find(u => u.id === req.params.id);
  if (target?.role === 'ADMIN' && remainingAdmins.length === 0) {
    sendProblem(res, 409, 'last-admin', 'No se puede eliminar al último administrador.');
    return;
  }
  db.users = db.users.filter(u => u.id !== req.params.id);
  res.status(204).end();
});

app.patch('/api/users/:id/role', (req, res) => {
  if (!requireSession(req, res)) return;
  const user = db.users.find(u => u.id === req.params.id);
  if (!user) {
    sendProblem(res, 404, 'route-not-found', 'Usuario no encontrado.');
    return;
  }
  const [role] = req.body?.roles ?? [];
  if (role) user.role = role;
  res.status(200).json(toAdminUser(user));
});

// --- Whitelist ------------------------------------------------------------

app.get('/api/users/whitelist', (req, res) => {
  if (!requireSession(req, res)) return;
  const rawPage = req.query.page ?? '0';
  const rawSize = req.query.size ?? '10';
  const page = Number(rawPage);
  const size = Number(rawSize);
  if (
    typeof rawPage !== 'string' ||
    !/^[+-]?\d+$/.test(rawPage) ||
    !Number.isInteger(page) ||
    page < 0 ||
    page * 10 > 2147483647
  ) {
    sendProblem(
      res.type('application/problem+json'),
      400,
      'validation',
      'Page must be a valid non-negative page index.',
    );
    return;
  }
  if (typeof rawSize !== 'string' || !/^[+-]?\d+$/.test(rawSize) || size < 1 || size > 100) {
    sendProblem(
      res.type('application/problem+json'),
      400,
      'validation',
      'Page size must be between 1 and 100.',
    );
    return;
  }
  if (req.query.email !== undefined && typeof req.query.email !== 'string') {
    sendProblem(res.type('application/problem+json'), 400, 'validation', 'Repeated email filter.');
    return;
  }
  // Like the backend: a literal contains over the whole whitelist, before counting and paging.
  const email = (req.query.email ?? '').trim().toLowerCase();
  // Role narrows like the backend: one or more roles, comma-separated or repeated.
  const roles = [req.query.role ?? []]
    .flat()
    .flatMap(value => String(value).split(','))
    .map(value => value.trim())
    .filter(Boolean);
  const matching = db.whitelist.filter(
    entry =>
      (!email || String(entry.email).toLowerCase().includes(email)) &&
      (!roles.length || roles.includes(entry.role)),
  );
  const totalElements = matching.length;
  const totalPages = Math.ceil(totalElements / size);
  if (page > 0 && page >= totalPages) {
    sendProblem(
      res.type('application/problem+json'),
      400,
      'validation',
      'Requested page is out of range.',
    );
    return;
  }
  // This development-only fixture is already in memory; the production API pages in MySQL.
  const sortKey = req.query.sort === 'email' ? 'email' : 'created_at';
  const direction = req.query.direction === 'asc' ? 1 : -1;
  const ordered = [...matching].sort((left, right) => {
    const byKey =
      sortKey === 'email'
        ? String(left.email).localeCompare(String(right.email))
        : Date.parse(left.created_at) - Date.parse(right.created_at);
    return direction * (byKey || left.id.localeCompare(right.id));
  });
  res.status(200).json({
    content: ordered.slice(page * size, (page + 1) * size).map(entry => ({
      id: entry.id,
      email: entry.email,
      role: entry.role,
      createdAt: entry.created_at,
    })),
    page,
    size,
    totalElements,
    totalPages,
  });
});

app.post('/api/users/whitelist', (req, res) => {
  if (!requireSession(req, res)) return;
  const entry = {
    id: randomUUID(),
    email: req.body?.email,
    role: req.body?.role,
    created_at: new Date().toISOString(),
  };
  db.whitelist.push(entry);
  res.status(201).json(entry);
});

app.delete('/api/users/whitelist/:id', (req, res) => {
  if (!requireSession(req, res)) return;
  db.whitelist = db.whitelist.filter(entry => entry.id !== req.params.id);
  res.status(204).end();
});

app.get('/api/users/whitelist/requests', (req, res) => {
  if (!requireSession(req, res)) return;
  res.status(200).json(db.whitelistRequests);
});

const WHITELIST_REQUEST_STATUSES = ['PENDING', 'APPROVED', 'REJECTED', 'EXPIRED'];

/** `status=PENDING,EXPIRED` as the backend reads it: trimmed, empties ignored, deduplicated. */
function requestStatusFilter(raw) {
  if (raw === undefined) return [];
  if (typeof raw !== 'string') return null;
  const tokens = [
    ...new Set(
      raw
        .split(',')
        .map(token => token.trim())
        .filter(Boolean),
    ),
  ];
  return tokens.every(token => WHITELIST_REQUEST_STATUSES.includes(token)) ? tokens : null;
}

function filteredWhitelistRequests(req, res) {
  const statuses = requestStatusFilter(req.query.status);
  if (statuses === null) {
    sendProblem(res.type('application/problem+json'), 400, 'validation', 'Unknown status.');
    return null;
  }
  const email = typeof req.query.email === 'string' ? req.query.email.trim().toLowerCase() : '';
  return db.whitelistRequests.filter(
    request =>
      (statuses.length === 0 || statuses.includes(request.status)) &&
      (!email || String(request.email).toLowerCase().includes(email)),
  );
}

// Per-status counts of the whole review queue, so screens do not download it to count it.
app.get('/api/users/whitelist/requests/summary', (req, res) => {
  if (!requireSession(req, res)) return;
  if ('page' in req.query || 'size' in req.query || 'sort' in req.query) {
    sendProblem(
      res.type('application/problem+json'),
      400,
      'validation',
      'Summary takes no paging.',
    );
    return;
  }
  const rows = filteredWhitelistRequests(req, res);
  if (!rows) return;
  const count = status => rows.filter(request => request.status === status).length;
  res.status(200).json({
    total_elements: rows.length,
    pending: count('PENDING'),
    approved: count('APPROVED'),
    rejected: count('REJECTED'),
    expired: count('EXPIRED'),
  });
});

// One filtered page of the review queue, newest first (default size 20, maximum 100).
app.get('/api/users/whitelist/requests/paged', (req, res) => {
  if (!requireSession(req, res)) return;
  const page = Number(req.query.page ?? '0');
  const size = Number(req.query.size ?? '20');
  if (!Number.isInteger(page) || page < 0 || !Number.isInteger(size) || size < 1 || size > 100) {
    sendProblem(res.type('application/problem+json'), 400, 'validation', 'Invalid page or size.');
    return;
  }
  const rows = filteredWhitelistRequests(req, res);
  if (!rows) return;
  const totalPages = Math.ceil(rows.length / size);
  if (page > 0 && page >= totalPages) {
    sendProblem(res.type('application/problem+json'), 400, 'validation', 'Page out of range.');
    return;
  }
  const ordered = [...rows].sort(
    (left, right) => (Date.parse(right.created_at) || 0) - (Date.parse(left.created_at) || 0),
  );
  res.status(200).json({
    content: ordered.slice(page * size, (page + 1) * size),
    page,
    size,
    total_elements: rows.length,
    total_pages: totalPages,
  });
});

app.post('/api/users/whitelist/requests', (req, res) => {
  const user = requireSession(req, res);
  if (!user) return;
  const request = {
    id: randomUUID(),
    email: req.body?.email,
    requested_by: user.id,
    status: 'PENDING',
    reason: req.body?.reason,
    created_at: new Date().toISOString(),
  };
  db.whitelistRequests.push(request);
  res.status(201).json(request);
});

app.patch('/api/users/whitelist/requests/:id', (req, res) => {
  if (!requireSession(req, res)) return;
  const request = db.whitelistRequests.find(r => r.id === req.params.id);
  if (!request) {
    sendProblem(res, 404, 'route-not-found', 'Solicitud no encontrada.');
    return;
  }
  request.status = req.body?.approve ? 'APPROVED' : 'REJECTED';
  request.rejection_reason = req.body?.approve ? undefined : req.body?.rejection_reason;
  request.reviewed_at = new Date().toISOString();
  res.status(200).json(request);
});

await loadDb();

// Before every other cohort route: Express keeps the first match (see professor-demo-api.mjs).
if (PROFESSOR_MOCK) registerProfessorDemoMock(app, { requireSession, db });
// Help Center: the structured manual of llm-service (see help-manual-api.mjs).
registerHelpManualMock(app, { requireSession });

// --- Cohort membership of an organization session (development fixtures) ---------
// Registered before the community mock, whose `/membership` answers STUDENT for everyone. Only an
// organization session is answered here, as the professor who can write the cohort, so the practical
// editor's course rule opens. Other sessions fall through to the older routes. The cohort itself
// (`/course-cohorts/me`, `/:cohortId`) is already answered by the community mock.
app.get('/api/course/course-cohorts/:cohortId/membership', (req, res, next) => {
  if (!sessionOrganization(req)) return next();
  if (!requireSession(req, res)) return;
  res.status(200).json({
    course_cohort_id: req.params.cohortId,
    role: 'PROFESSOR',
    can_read: true,
    can_write: true,
  });
});

// A roster of 25 students in two groups, so the gradebook has several pages to walk.
const MOCK_ROSTER = Array.from({ length: 25 }, (_, index) => {
  const n = index + 1;
  const pad = String(n).padStart(2, '0');
  const firstName = `Alumno ${pad}`;
  const lastName = `Apellido ${pad}`;
  return {
    id: `participant-${pad}`,
    user_id: `00000000-0000-4000-8000-0000000030${pad}`,
    first_name: firstName,
    last_name: lastName,
    full_name: `${firstName} ${lastName}`,
    email: `alumno${pad}@frc.utn.edu.ar`,
    role: 'STUDENT',
    status: n % 5 === 0 ? 'PENDING' : 'VALIDATED',
    group_id: n % 2 === 0 ? 'group-b' : 'group-a',
    group_name: n % 2 === 0 ? 'Grupo B' : 'Grupo A',
    student_number: String(412000 + n),
  };
});

// Courses pages and filters the roster: status, group_id and search narrow it, and focus_user_id
// answers on which page and position a student landed (it ignores page).
app.get('/api/course/course-cohorts/:cohortId/participants', (req, res, next) => {
  if (!sessionOrganization(req)) return next();
  if (!requireSession(req, res)) return;
  const { status, group_id: groupId, search, focus_user_id: focusUserId } = req.query;
  const size = Math.max(1, Number(req.query.size) || 10);
  const needle = typeof search === 'string' ? search.trim().toLowerCase() : '';
  const rows = MOCK_ROSTER.filter(
    row =>
      (!status || row.status === status) &&
      (!groupId || row.group_id === groupId) &&
      (!needle ||
        row.full_name.toLowerCase().includes(needle) ||
        row.student_number.includes(needle)),
  ).sort(
    (a, b) => a.last_name.localeCompare(b.last_name) || a.first_name.localeCompare(b.first_name),
  );
  const index = focusUserId ? rows.findIndex(row => row.user_id === focusUserId) : -1;
  const page = focusUserId
    ? Math.max(0, Math.floor(index / size))
    : Math.max(0, Number(req.query.page) || 0);
  const body = {
    content: rows.slice(page * size, (page + 1) * size),
    page,
    size,
    total_elements: rows.length,
    total_pages: Math.ceil(rows.length / size),
  };
  if (focusUserId) {
    body.focus =
      index >= 0
        ? { found: true, page, index: index % size }
        : { found: false, page: null, index: null };
  }
  res.status(200).json(body);
});

// The bell's history, empty: the unread badge is answered by the authoring mock.
app.get('/api/notifications', (req, res) => {
  if (!requireSession(req, res)) return;
  res.status(200).json({
    items: [],
    page: 0,
    size: 20,
    total: 0,
    total_pages: 0,
    has_next: false,
  });
});

if (process.env.CREATE_CHALLENGE_PREVIEW === '1') {
  registerCreateChallengePreview(app, { requireSession });
}

// --- Result of a theoretical attempt (test attempts), for the student's summary ------

// Test attempts of the result summary (ids 00000000-0000-4000-8000-0000000000NN): before the other
// modules, because Express keeps the first route and these paths (accounts/me, lives-movements,
// items, attempts/me, the attempt summary, theoretical attempts) are also mocked by them. Any other
// id falls through.
registerTheoryAttemptResultMock(app, { requireSession });

// --- AI usage (llm-service of Tema 07), for the Backoffice screens ------

// The calibration demo cohort goes first: the community mock answers any cohort id as a student.
if (CALIBRATION_MOCK) registerCourseCohortMock(app, { requireSession });
registerCommunityMock(app, { requireSession });
registerAiConsumptionMock(app, {
  requireSession,
  userName: id => {
    const user = db.users.find(candidate => candidate.id === id);
    return user
      ? [user.first_names, user.last_names].filter(Boolean).join(' ') || undefined
      : undefined;
  },
});
registerCsatKpiMock(app, { requireSession });
registerLlmKeysMock(app, { requireSession });
registerLlmCalibrationMock(app, { requireSession });
registerEvaluatorNoticeMock(app, { requireSession });
registerMarketAuctionsMock(app);
// Opt-in: PRACTICAL_AUTHORING_MOCK=1 (see mock-server/practical-authoring-api.md).
if (process.env.PRACTICAL_AUTHORING_MOCK === '1') {
  registerPracticalAuthoringMock(app, { requireSession });
}
// Always on (routes only): rubric tab preview, see mock-server/practical-rubric-api.mjs and PROXY.md.
registerPracticalRubricMock(app, { requireSession });

// Opt-in: PRACTICAL_REVIEW_MOCK=1 provides a corrected attempt for the practical review screen.
if (process.env.PRACTICAL_REVIEW_MOCK === '1') {
  registerPracticalReviewMock(app, { requireSession });
}

// Opt-in: THEORY_CORRECTIONS_MOCK=1 (see mock-server/theory-corrections-api.mjs).
if (process.env.THEORY_CORRECTIONS_MOCK === '1') {
  registerTheoryCorrectionsMock(app, { requireSession });
}

const COMMUNITY_PORT = 8102;
try {
  const commServer = app.listen(COMMUNITY_PORT, () => {
    console.log(`💬 Community mock running at http://localhost:${COMMUNITY_PORT}`);
  });
  commServer.on('error', err => {
    if (err.code !== 'EADDRINUSE') console.warn('Community server warning:', err.message);
  });
} catch {}

app.listen(PORT, () => {
  console.log(`🔐 Dummy users mock server running at http://localhost:${PORT}`);
  console.log('   usuario2@example.com / admin123 · usuario3@example.com / profesor123');
  console.log('   usuario4@example.com / gestor123 · usuario1@example.com / alumno123');
  console.log(`   2FA bypass code: ${BYPASS_2FA_CODE}`);
  console.log('   Invitation links (front on :4200):');
  console.log('     NEW      http://localhost:4200/invitation#token=invite-new');
  console.log('     EXISTING http://localhost:4200/invitation#token=invite-existing');
  console.log('     RESUME   http://localhost:4200/invitation#token=invite-resume');
  console.log(
    `   Invitation OTP bypass: ${INVITATION_OTP_BYPASS} · course code: ${INVITATION_COURSE_CODE} · duplicate legajo: ${DUPLICATE_LEGAJO}`,
  );
  console.log(
    `   Git-link dev codes: '${GIT_LINK_SUCCESS_CODE}' links · open /vinculacion/callback?code=${GIT_LINK_MISMATCH_CODE}&state=dev.GITHUB, ?code=${GIT_LINK_TAKEN_CODE} or ?code=${GIT_LINK_ALREADY_LINKED_CODE} to see the errors`,
  );
});
