/**
 * Standalone chat mock server for local development of the `feature/chat` branch.
 *
 * Starts an HTTP + WebSocket server on port 8011 (or CHAT_MOCK_PORT env var).
 * Handles:
 *   - GET /api/users/me  — always returns the alumno (auto-login, no cookie needed)
 *   - POST /api/users/public/auth/login — accepts any password, returns session
 *   - GET /api/notifications/chat/*  — all chat REST endpoints
 *   - WS  /api/notifications/chat/ws — STOMP 1.2 over WebSocket
 *
 * Response bodies use snake_case; the Angular case-converter interceptor converts
 * them to camelCase, exactly like the real backend.
 *
 * Run with: npm run mock:chat
 */
import http from 'node:http';
import { randomUUID } from 'node:crypto';
import express from 'express';
import cookieParser from 'cookie-parser';
import { WebSocketServer } from 'ws';

const PORT = Number(process.env.CHAT_MOCK_PORT) || 8011;

// ─── Seed data ────────────────────────────────────────────────────────────────

const USERS = [
  {
    id: '00000000-0000-4000-8000-000000000001',
    email: 'usuario2@example.com',
    role: 'ADMIN',
    first_names: 'Admin',
    last_names: 'Demo',
  },
  {
    id: '00000000-0000-4000-8000-000000000002',
    email: 'usuario3@example.com',
    role: 'PROFESSOR',
    first_names: 'Profesor',
    last_names: 'Demo',
  },
  {
    id: '00000000-0000-4000-8000-000000000003',
    email: 'usuario4@example.com',
    role: 'GESTOR',
    first_names: 'Gestor',
    last_names: 'Demo',
  },
  {
    id: '00000000-0000-4000-8000-000000000004',
    email: 'usuario1@example.com',
    role: 'STUDENT',
    first_names: 'Alumno',
    last_names: 'Demo',
  },
  {
    id: '00000000-0000-4000-8000-000000000005',
    email: 'usuario5@example.com',
    role: 'STUDENT',
    first_names: 'Bruno',
    last_names: 'Demo',
  },
  {
    id: '00000000-0000-4000-8000-000000000006',
    email: 'usuario6@example.com',
    role: 'STUDENT',
    first_names: 'Sofia',
    last_names: 'Demo',
  },
  {
    id: '00000000-0000-4000-8000-000000000007',
    email: 'usuario7@example.com',
    role: 'STUDENT',
    first_names: 'Eduardo',
    last_names: 'Demo',
  },
];

const COHORT_ID = 'cohort-demo-001';
const COURSE_ID = COHORT_ID; // chat conversations use cohort id as their course_id
const CHAN_COURSE = 'chan-course-001'; // course group channel
const CONV_DM_BRUNO = 'conv-dm-bruno';
const CONV_DM_PROF = 'conv-dm-prof';
const CONV_GRP_AMIGOS = 'conv-grp-amigos';

// All channels indexed by id
const CHANNELS = {
  [CHAN_COURSE]: {
    id: CHAN_COURSE,
    course_id: COURSE_ID,
    type: 'COURSE_GROUP',
    status: 'ACTIVE',
    members: [
      { user_id: '00000000-0000-4000-8000-000000000004', role: 'STUDENT' },
      { user_id: '00000000-0000-4000-8000-000000000005', role: 'STUDENT' },
      { user_id: '00000000-0000-4000-8000-000000000006', role: 'STUDENT' },
      { user_id: '00000000-0000-4000-8000-000000000007', role: 'STUDENT' },
      { user_id: '00000000-0000-4000-8000-000000000002', role: 'PROFESSOR' },
    ],
  },
  [CONV_DM_BRUNO]: {
    id: CONV_DM_BRUNO,
    kind: 'STUDENT_PAIR',
    course_id: COURSE_ID,
    access: 'OPEN',
    can_write: true,
    archive: {
      archive_effect: 'NONE',
      ai_interactions_preserved: false,
      pending_moderation_kept: false,
    },
    member_ids: ['00000000-0000-4000-8000-000000000004', '00000000-0000-4000-8000-000000000005'],
    members: [
      { user_id: '00000000-0000-4000-8000-000000000004', role: 'STUDENT' },
      { user_id: '00000000-0000-4000-8000-000000000005', role: 'STUDENT' },
    ],
    muted: false,
  },
  [CONV_DM_PROF]: {
    id: CONV_DM_PROF,
    kind: 'STUDENT_TEACHER',
    course_id: COURSE_ID,
    access: 'OPEN',
    can_write: true,
    archive: {
      archive_effect: 'NONE',
      ai_interactions_preserved: false,
      pending_moderation_kept: false,
    },
    member_ids: ['00000000-0000-4000-8000-000000000004', '00000000-0000-4000-8000-000000000002'],
    members: [
      { user_id: '00000000-0000-4000-8000-000000000004', role: 'STUDENT' },
      { user_id: '00000000-0000-4000-8000-000000000002', role: 'PROFESSOR' },
    ],
    muted: false,
  },
  [CONV_GRP_AMIGOS]: {
    id: CONV_GRP_AMIGOS,
    kind: 'FRIEND_GROUP',
    course_id: null,
    access: 'OPEN',
    can_write: true,
    archive: {
      archive_effect: 'NONE',
      ai_interactions_preserved: false,
      pending_moderation_kept: false,
    },
    member_ids: [
      '00000000-0000-4000-8000-000000000004',
      '00000000-0000-4000-8000-000000000005',
      '00000000-0000-4000-8000-000000000006',
    ],
    members: [
      { user_id: '00000000-0000-4000-8000-000000000004', role: 'STUDENT' },
      { user_id: '00000000-0000-4000-8000-000000000005', role: 'STUDENT' },
      { user_id: '00000000-0000-4000-8000-000000000006', role: 'STUDENT' },
    ],
    muted: false,
  },
};

// Messages per channel (newest-first for the page, but stored oldest-first here)
const MESSAGES = {
  [CHAN_COURSE]: [
    {
      id: 'msg-c-001',
      author_id: '00000000-0000-4000-8000-000000000002',
      author_role: 'PROFESSOR',
      content: '¡Bienvenidos al canal del curso! Acá coordinamos entregas y consultas.',
      created_at: '2026-10-20T10:00:00Z',
    },
    {
      id: 'msg-c-002',
      author_id: '00000000-0000-4000-8000-000000000004',
      author_role: 'STUDENT',
      content: 'Hola profe! Tengo una duda sobre el TP3, ¿podemos coordinarlo acá?',
      created_at: '2026-10-21T14:30:00Z',
    },
    {
      id: 'msg-c-003',
      author_id: '00000000-0000-4000-8000-000000000002',
      author_role: 'PROFESSOR',
      content: 'Sí, perfectamente. ¿Cuál es tu duda puntual?',
      created_at: '2026-10-21T14:35:00Z',
    },
    {
      id: 'msg-c-004',
      author_id: '00000000-0000-4000-8000-000000000005',
      author_role: 'STUDENT',
      content: 'Yo también tengo dudas con la parte de STOMP del TP3 😅',
      created_at: '2026-10-22T09:15:00Z',
    },
    {
      id: 'msg-c-005',
      author_id: '00000000-0000-4000-8000-000000000004',
      author_role: 'STUDENT',
      content: 'A mí también! En especial el reconnect con backoff.',
      created_at: '2026-10-22T09:20:00Z',
    },
    {
      id: 'msg-c-agent-001',
      author_id: '00000000-0000-4000-8000-000000000099',
      author_role: 'AGENT',
      author_type: 'AGENT',
      kind: 'TEXT',
      content:
        'El reconnect con backoff exponencial funciona así: ante una desconexión, el cliente espera un tiempo base (p.ej. 1 s), y lo duplica con cada intento fallido hasta un máximo (p.ej. 32 s). El objetivo es no saturar el servidor con reintentos simultáneos de muchos clientes. En STOMP la librería `@stomp/stompjs` lo gestiona automáticamente con `reconnectDelay`.',
      created_at: '2026-10-22T09:22:00Z',
      citations: [
        {
          document_id: 'doc-stomp-001',
          document_name: 'WebSockets y STOMP — Módulo 3',
          page_number: 12,
          chunk_index: 4,
          excerpt:
            'El backoff exponencial duplica el tiempo de espera en cada reintento (base × 2ⁿ), con un techo máximo para evitar esperas indefinidas. Esto distribuye los reconectos en el tiempo y protege el servidor de picos de carga.',
        },
        {
          document_id: 'doc-stomp-002',
          document_name: 'WebSockets y STOMP — Módulo 3',
          page_number: 15,
          chunk_index: 7,
          excerpt:
            'La propiedad `reconnectDelay` de @stomp/stompjs acepta un número de milisegundos o una función que devuelve el delay dinámicamente, lo que permite implementar estrategias de backoff personalizadas.',
        },
      ],
    },
    {
      id: 'msg-c-006',
      author_id: '00000000-0000-4000-8000-000000000002',
      author_role: 'PROFESSOR',
      content: 'Armamos un meet el jueves a las 18hs para ver esos temas juntos.',
      created_at: '2026-10-22T10:00:00Z',
    },
    {
      id: 'msg-c-007',
      author_id: '00000000-0000-4000-8000-000000000006',
      author_role: 'STUDENT',
      content: '👍',
      created_at: '2026-10-22T10:02:00Z',
    },
  ],
  [CONV_DM_BRUNO]: [
    {
      id: 'msg-b-001',
      author_id: '00000000-0000-4000-8000-000000000005',
      author_role: 'STUDENT',
      content: 'Ey, ¿ya terminaste la parte del frontend del chat?',
      created_at: '2026-10-23T11:00:00Z',
    },
    {
      id: 'msg-b-002',
      author_id: '00000000-0000-4000-8000-000000000004',
      author_role: 'STUDENT',
      content: 'Casi! Me falta conectar el STOMP, pero la UI ya está.',
      created_at: '2026-10-23T11:05:00Z',
    },
    {
      id: 'msg-b-003',
      author_id: '00000000-0000-4000-8000-000000000005',
      author_role: 'STUDENT',
      content: 'Genial 🚀. Yo avanzo con el backend de presencia hoy.',
      created_at: '2026-10-23T11:07:00Z',
    },
    {
      id: 'msg-b-004',
      author_id: '00000000-0000-4000-8000-000000000004',
      author_role: 'STUDENT',
      content: 'Dale, cualquier cosa avisame.',
      created_at: '2026-10-23T11:10:00Z',
    },
  ],
  [CONV_DM_PROF]: [
    {
      id: 'msg-p-001',
      author_id: '00000000-0000-4000-8000-000000000004',
      author_role: 'STUDENT',
      content: 'Profe, ¿podría revisar mi implementación del guard del chat?',
      created_at: '2026-10-22T15:00:00Z',
    },
    {
      id: 'msg-p-002',
      author_id: '00000000-0000-4000-8000-000000000002',
      author_role: 'PROFESSOR',
      content: 'Claro, mandame el link al PR y lo veo esta tarde.',
      created_at: '2026-10-22T16:30:00Z',
    },
    {
      id: 'msg-p-003',
      author_id: '00000000-0000-4000-8000-000000000004',
      author_role: 'STUDENT',
      content: '¡Gracias! Ya lo compartí por el canal del curso.',
      created_at: '2026-10-22T16:35:00Z',
    },
  ],
  [CONV_GRP_AMIGOS]: [
    {
      id: 'msg-a-001',
      author_id: '00000000-0000-4000-8000-000000000006',
      author_role: 'STUDENT',
      content: '¿Alguien para estudiar el sábado para el parcial?',
      created_at: '2026-10-22T18:00:00Z',
    },
    {
      id: 'msg-a-002',
      author_id: '00000000-0000-4000-8000-000000000004',
      author_role: 'STUDENT',
      content: 'Yo me apunto!',
      created_at: '2026-10-22T18:05:00Z',
    },
    {
      id: 'msg-a-003',
      author_id: '00000000-0000-4000-8000-000000000005',
      author_role: 'STUDENT',
      content: 'Yo también, ¿dónde?',
      created_at: '2026-10-22T18:10:00Z',
    },
    {
      id: 'msg-a-004',
      author_id: '00000000-0000-4000-8000-000000000006',
      author_role: 'STUDENT',
      content: 'Biblioteca central, 10hs.',
      created_at: '2026-10-22T18:15:00Z',
    },
  ],
};

// ─── Session store ────────────────────────────────────────────────────────────

const SESSION_COOKIE = 'tpi_session';
const SESSION_TTL_MS = 60 * 60 * 1000;
/** sessionToken → userId */
const sessions = new Map();

function issueSession(res, userId) {
  const token = randomUUID();
  sessions.set(token, userId);
  res.cookie(SESSION_COOKIE, token, { httpOnly: true, sameSite: 'lax', maxAge: SESSION_TTL_MS });
  return token;
}

function resolveUser(req) {
  const token = req.cookies?.[SESSION_COOKIE];
  const userId = token ? sessions.get(token) : undefined;
  return userId ? (USERS.find(u => u.id === userId) ?? null) : null;
}

/** Auto-login middleware: creates a session for alumno when none exists. */
function autoLogin(req, res, next) {
  if (!resolveUser(req)) {
    const alumno = USERS.find(u => u.email === 'usuario1@example.com');
    issueSession(res, alumno.id);
    req.autoLoggedIn = true;
  }
  next();
}

// ─── Case helpers ─────────────────────────────────────────────────────────────

const toSnake = k => k.replace(/[A-Z]/g, l => `_${l.toLowerCase()}`);
const toCamel = k => k.replace(/_([a-z0-9])/g, (_, l) => l.toUpperCase());
const deepKeys = (v, rename) =>
  Array.isArray(v)
    ? v.map(i => deepKeys(i, rename))
    : v && typeof v === 'object'
      ? Object.fromEntries(Object.entries(v).map(([k, val]) => [rename(k), deepKeys(val, rename)]))
      : v;

// ─── Express app ─────────────────────────────────────────────────────────────

const app = express();
app.use(express.json());
app.use(cookieParser());
app.use(autoLogin);
app.use((req, res, next) => {
  if (req.body && typeof req.body === 'object') req.body = deepKeys(req.body, toSnake);
  const json = res.json.bind(res);
  res.json = body => json(deepKeys(body, toCamel));
  next();
});

// ── Auth ──────────────────────────────────────────────────────────────────────

// ── Auth refresh (interceptor calls this on 401 to renew the session) ────────

app.post('/api/users/public/auth/refresh', (req, res) => {
  const user = resolveUser(req) ?? USERS.find(u => u.email === 'usuario1@example.com');
  issueSession(res, user.id);
  res.json({ expires_in: 3600 });
});

app.post('/api/users/public/auth/login', (req, res) => {
  const { email } = req.body ?? {};
  const user = USERS.find(u => u.email === email);
  if (!user) return res.status(401).json({ error: 'Credenciales inválidas.' });
  issueSession(res, user.id);
  res.json({ expires_in: 3600 });
});

app.get('/api/users/me', (req, res) => {
  const user = resolveUser(req) ?? USERS.find(u => u.email === 'usuario1@example.com');
  res.json({
    id: user.id,
    first_names: user.first_names,
    last_names: user.last_names,
    email: user.email,
    role: user.role,
    account_status: 'ACTIVE',
    must_change_password: false,
    first_login: false,
    guided_tour_completed: true,
    git_link_required: false,
    email_verified: true,
    terms_reacceptance_required: false,
    newer_terms_available: false,
  });
});

// ── Courses – cohorts (needed by ChatPanelDataService) ───────────────────────

const MOCK_COHORT = {
  id: COHORT_ID,
  course_id: COHORT_ID,
  course_base_name: 'Programación IV',
  status: 'ACTIVE',
  start_date: '2026-03-01',
  end_date: '2026-12-15',
};

// Participants endpoint used by chat to build the roster.
// Fields must match CohortParticipant in cohort-participant.models.ts (after snake→camel conversion).
const COHORT_PARTICIPANTS = [
  {
    id: 'enroll-004',
    user_id: '00000000-0000-4000-8000-000000000004',
    first_name: 'Alumno',
    last_name: 'Demo',
    email: 'usuario1@example.com',
    role: 'STUDENT',
    status: 'VALIDATED',
  },
  {
    id: 'enroll-005',
    user_id: '00000000-0000-4000-8000-000000000005',
    first_name: 'Bruno',
    last_name: 'Demo',
    email: 'usuario5@example.com',
    role: 'STUDENT',
    status: 'VALIDATED',
  },
  {
    id: 'enroll-006',
    user_id: '00000000-0000-4000-8000-000000000006',
    first_name: 'Sofia',
    last_name: 'Demo',
    email: 'usuario6@example.com',
    role: 'STUDENT',
    status: 'VALIDATED',
  },
  {
    id: 'enroll-007',
    user_id: '00000000-0000-4000-8000-000000000007',
    first_name: 'Eduardo',
    last_name: 'Demo',
    email: 'usuario7@example.com',
    role: 'STUDENT',
    status: 'VALIDATED',
  },
  {
    id: 'enroll-002',
    user_id: '00000000-0000-4000-8000-000000000002',
    first_name: 'Profesor',
    last_name: 'Demo',
    email: 'usuario3@example.com',
    role: 'PROFESSOR',
    status: 'VALIDATED',
  },
];

app.get('/api/course/course-cohorts/me', (_req, res) => {
  res.json({ content: [MOCK_COHORT], page: 0, size: 100, total_elements: 1, total_pages: 1 });
});

app.get('/api/course/course-cohorts/:cohortId/participants', (req, res) => {
  res.json({
    content: COHORT_PARTICIPANTS,
    page: 0,
    size: 100,
    total_elements: COHORT_PARTICIPANTS.length,
    total_pages: 1,
  });
});

app.get('/api/course/course-cohorts/:cohortId', (_req, res) => {
  res.json(MOCK_COHORT);
});

// ── Chat – channels ───────────────────────────────────────────────────────────

app.get('/api/notifications/chat/channels', (_req, res) => {
  res.json([{ id: CHAN_COURSE, name: 'Programación IV — General' }]);
});

app.get('/api/notifications/chat/conversations', (_req, res) => {
  res.json([CHANNELS[CONV_DM_BRUNO], CHANNELS[CONV_DM_PROF], CHANNELS[CONV_GRP_AMIGOS]]);
});

app.get('/api/notifications/chat/courses/:courseId/channel', (_req, res) => {
  res.json(CHANNELS[CHAN_COURSE]);
});

app.get('/api/notifications/chat/conversations/:id/access', (req, res) => {
  const conv = CHANNELS[req.params.id];
  if (!conv) return res.status(404).json({ error: 'Not found' });
  res.json(conv);
});

// ── Chat – messages ───────────────────────────────────────────────────────────

app.get('/api/notifications/chat/channels/:id/messages', (req, res) => {
  const msgs = [...(MESSAGES[req.params.id] ?? [])].reverse();
  res.json({ messages: msgs, next_cursor: null });
});

app.post('/api/notifications/chat/messages', (req, res) => {
  const { room_id, author_id, body } = req.body ?? {};
  const msg = {
    id: randomUUID(),
    room_id: room_id ?? '',
    author_id: author_id ?? '',
    body: body ?? '',
    blocked: false,
  };
  // Store the message
  const msgs = MESSAGES[room_id];
  if (msgs) {
    msgs.push({
      id: msg.id,
      author_id: msg.author_id,
      author_role: 'STUDENT',
      content: msg.body,
      created_at: new Date().toISOString(),
    });
  }
  broadcastToChannel(room_id, {
    message_id: msg.id,
    channel_id: room_id,
    author_id: msg.author_id,
    body: msg.body,
    created_at: new Date().toISOString(),
    author_role: 'STUDENT',
  });
  res.status(201).json(msg);
});

// ── Chat – unread ─────────────────────────────────────────────────────────────

app.get('/api/notifications/chat/unread', (_req, res) => {
  res.json({ total: 2, channels: [{ channel_id: CONV_DM_BRUNO, unread_count: 2 }] });
});

// ── Chat – read ───────────────────────────────────────────────────────────────

app.post('/api/notifications/chat/channels/:id/read', (_req, res) => {
  res.json({ total: 0, channels: [] });
});

// ── Chat – mute ───────────────────────────────────────────────────────────────

app.put('/api/notifications/chat/channels/:id/mute', (req, res) => {
  const conv = CHANNELS[req.params.id];
  if (conv) conv.muted = req.body?.muted ?? false;
  res.json({ channel_id: req.params.id, muted: req.body?.muted ?? false });
});

// ── Chat – directory ──────────────────────────────────────────────────────────

app.post('/api/notifications/chat/directory', (_req, res) => {
  res.json([
    {
      kind: 'STUDENT_PAIR',
      course_id: COURSE_ID,
      peer_id: '00000000-0000-4000-8000-000000000005',
      access: 'OPEN',
    },
    {
      kind: 'STUDENT_PAIR',
      course_id: COURSE_ID,
      peer_id: '00000000-0000-4000-8000-000000000006',
      access: 'OPEN',
    },
    {
      kind: 'STUDENT_TEACHER',
      course_id: COURSE_ID,
      peer_id: '00000000-0000-4000-8000-000000000002',
      access: 'OPEN',
    },
  ]);
});

// ── Chat – open conversation ──────────────────────────────────────────────────

app.post('/api/notifications/chat/conversations', (req, res) => {
  const peer = req.body?.peer?.user_id ?? req.body?.peer?.userId ?? '';
  const existing = Object.values(CHANNELS).find(c => c.member_ids?.includes(peer));
  if (existing) return res.json(existing);
  const conv = {
    id: `conv-new-${randomUUID().slice(0, 8)}`,
    kind: 'STUDENT_PAIR',
    course_id: COURSE_ID,
    access: 'OPEN',
    can_write: true,
    archive: {
      archive_effect: 'NONE',
      ai_interactions_preserved: false,
      pending_moderation_kept: false,
    },
    member_ids: ['00000000-0000-4000-8000-000000000004', peer],
    members: [
      { user_id: '00000000-0000-4000-8000-000000000004', role: 'STUDENT' },
      { user_id: peer, role: 'STUDENT' },
    ],
    muted: false,
  };
  CHANNELS[conv.id] = conv;
  MESSAGES[conv.id] = [];
  res.status(201).json(conv);
});

// ── Chat – rooms clear ────────────────────────────────────────────────────────

app.post('/api/notifications/chat/rooms/:id/clear', (_req, res) => res.status(204).end());

// ── Chat – message requests ───────────────────────────────────────────────────

app.get('/api/notifications/chat/requests', (_req, res) => {
  res.json({ content: [], total_elements: 0 });
});

app.post('/api/notifications/chat/requests/:id/accept', (_req, res) =>
  res.status(404).json({ error: 'Not found' }),
);
app.post('/api/notifications/chat/requests/:id/decline', (_req, res) => res.status(204).end());

// ── Chat – group invitations ──────────────────────────────────────────────────

app.get('/api/notifications/chat/groups/invitations', (_req, res) => res.json([]));
app.post('/api/notifications/chat/groups/invitations/:id/accept', (_req, res) =>
  res.status(404).json({ error: 'Not found' }),
);
app.post('/api/notifications/chat/groups/invitations/:id/decline', (_req, res) =>
  res.status(204).end(),
);

// ── Presence stubs ────────────────────────────────────────────────────────────

// GET /api/notifications/chat/presence?userIds=id1,id2,...
app.get('/api/notifications/chat/presence', (_req, res) => {
  res.json({
    online_user_ids: [
      '00000000-0000-4000-8000-000000000002',
      '00000000-0000-4000-8000-000000000005',
    ],
  });
});

// GET /api/notifications/chat/channels/:channelId/presence/count
app.get('/api/notifications/chat/channels/:channelId/presence/count', (_req, res) => {
  res.json({ count: 2 });
});

// GET /api/notifications/chat/blocks — blocked users list (empty in mock)
app.get('/api/notifications/chat/blocks', (_req, res) => {
  res.json([]);
});

// GET /api/notifications/unread-count — unread notifications badge
app.get('/api/notifications/unread-count', (_req, res) => {
  res.json({ count: 0 });
});

// GET /api/users/notes — user notes (empty in mock)
app.get('/api/users/notes', (_req, res) => {
  res.json([]);
});

// Dashboard stubs — prevent "Unhandled application error" toasts
app.get('/api/course/enrollments/me', (_req, res) => {
  res.json([]);
});
app.get('/api/course/course-cohorts/:cohortId/attendance/me', (_req, res) => {
  res.json({ attended: 0, total: 0 });
});
app.get('/api/engine-challenge/attempts/me', (_req, res) => {
  res.json({ content: [], total_elements: 0, total_pages: 0, number: 0, size: 10 });
});

// ── Stub: endpoints the app loads but the chat mock doesn't implement ────────
app.get('/api/notifications/external-invitations', (_req, res) => res.json([]));
app.get('/api/notifications/bell', (_req, res) => res.json({ count: 0, items: [] }));
app.get('/api/notifications/wellbeing', (_req, res) => res.json([]));
app.get('/api/notifications/chat/directory/people', (_req, res) => res.json([]));
app.get('/api/users/me/activity', (_req, res) => res.json([]));
app.get('/api/users/preferences', (_req, res) => res.json({}));

// Catch-all for any other /api/notifications path
app.use((req, res, next) => {
  if (req.path.startsWith('/api/notifications/')) {
    res.status(404).json({ error: `Not implemented in chat mock: ${req.path}` });
  } else {
    next();
  }
});

// ─── STOMP WebSocket ──────────────────────────────────────────────────────────

const NULL_BYTE = '\x00';
const LF = '\n';

function stompFrame(command, headers = {}, body = '') {
  let frame = `${command}${LF}`;
  for (const [k, v] of Object.entries(headers)) frame += `${k}:${v}${LF}`;
  frame += LF + body + NULL_BYTE;
  return frame;
}

/**
 * channelId → Set<{ ws, subId }>
 * Tracks which sockets subscribed to which channel destinations.
 */
const channelSubscribers = new Map();

function broadcastToChannel(channelId, payload) {
  const subs = channelSubscribers.get(channelId);
  if (!subs || subs.size === 0) return;
  const body = JSON.stringify(payload);
  for (const { ws: sock, subId, destination } of subs) {
    if (sock.readyState !== sock.OPEN) continue;
    sock.send(
      stompFrame(
        'MESSAGE',
        {
          subscription: subId,
          destination,
          'message-id': randomUUID(),
          'content-type': 'application/json',
        },
        body,
      ),
    );
  }
}

function handleStompSocket(ws) {
  const subscriptions = new Map(); // subId → { channelId, destination }

  ws.on('message', raw => {
    const text = typeof raw === 'string' ? raw : raw.toString('utf8');
    if (!text || text === LF || text === '\r\n') return; // heartbeat

    // Parse frame
    const frames = text.split(NULL_BYTE);
    for (const chunk of frames) {
      const cleaned = chunk.replace(/^[\r\n]+/, '');
      if (!cleaned) continue;

      let split = cleaned.indexOf('\r\n\r\n');
      let delimLen = 4;
      if (split === -1) {
        split = cleaned.indexOf('\n\n');
        delimLen = 2;
      }
      if (split === -1) continue;

      const headerLines = cleaned.substring(0, split).split(/\r?\n/);
      const command = headerLines[0].trim();
      const headers = {};
      for (let i = 1; i < headerLines.length; i++) {
        const col = headerLines[i].indexOf(':');
        if (col !== -1)
          headers[headerLines[i].slice(0, col).trim()] = headerLines[i].slice(col + 1).trim();
      }
      const body = cleaned.substring(split + delimLen).replace(/\x00$/, '');

      if (command === 'CONNECT') {
        ws.send(
          stompFrame('CONNECTED', { version: '1.2', 'heart-beat': '0,0', server: 'ChatMock/1.0' }),
        );
      } else if (command === 'SUBSCRIBE') {
        const subId = headers['id'];
        const dest = headers['destination'] ?? '';
        // Extract channelId from destination like /topic/channels.{channelId}
        const match = dest.match(/channels[./]([^/\s]+)/);
        const channelId = match?.[1] ?? dest;
        subscriptions.set(subId, { channelId, destination: dest });
        if (!channelSubscribers.has(channelId)) channelSubscribers.set(channelId, new Set());
        channelSubscribers.get(channelId).add({ ws, subId, destination: dest });
      } else if (command === 'UNSUBSCRIBE') {
        const subId = headers['id'];
        const sub = subscriptions.get(subId);
        if (sub) {
          const subs = channelSubscribers.get(sub.channelId);
          if (subs)
            for (const entry of subs) {
              if (entry.subId === subId) {
                subs.delete(entry);
                break;
              }
            }
          subscriptions.delete(subId);
        }
      } else if (command === 'SEND') {
        const dest = headers['destination'] ?? '';
        const match = dest.match(/channels[./]([^/\s]+)/);
        const channelId = match?.[1];
        if (channelId && body) {
          try {
            const parsed = JSON.parse(body);
            broadcastToChannel(channelId, {
              message_id: randomUUID(),
              channel_id: channelId,
              author_id: parsed.author_id ?? '00000000-0000-4000-8000-000000000004',
              body: parsed.body ?? parsed.content ?? '',
              created_at: new Date().toISOString(),
              author_role: 'STUDENT',
            });
          } catch {
            /* malformed body */
          }
        }
      } else if (command === 'DISCONNECT') {
        ws.close();
      }
    }
  });

  ws.on('close', () => {
    // Clean up all subscriptions for this socket
    for (const subs of channelSubscribers.values()) {
      for (const entry of subs) {
        if (entry.ws === ws) subs.delete(entry);
      }
    }
  });
}

// ─── HTTP server + WS ─────────────────────────────────────────────────────────

const httpServer = http.createServer(app);

const wss = new WebSocketServer({ noServer: true });
wss.on('connection', handleStompSocket);

httpServer.on('upgrade', (req, socket, head) => {
  if (req.url?.startsWith('/api/notifications/chat/ws')) {
    wss.handleUpgrade(req, socket, head, ws => wss.emit('connection', ws, req));
  } else {
    socket.destroy();
  }
});

// ─── Periodic live-message simulation ─────────────────────────────────────────

let liveTickIndex = 0;
const LIVE_MESSAGES = [
  {
    channelId: CHAN_COURSE,
    authorId: '00000000-0000-4000-8000-000000000005',
    body: '¿Alguien ya probó el mock del chat?',
  },
  {
    channelId: CONV_DM_BRUNO,
    authorId: '00000000-0000-4000-8000-000000000005',
    body: 'Todo funciona desde el mock 🎉',
  },
  {
    channelId: CHAN_COURSE,
    authorId: '00000000-0000-4000-8000-000000000006',
    body: 'El canal del curso funciona bien!',
  },
  {
    channelId: CONV_GRP_AMIGOS,
    authorId: '00000000-0000-4000-8000-000000000006',
    body: '¿Confirmamos el sábado a las 10?',
  },
];

setInterval(() => {
  if (wss.clients.size === 0) return;
  const tick = LIVE_MESSAGES[liveTickIndex % LIVE_MESSAGES.length];
  liveTickIndex++;
  broadcastToChannel(tick.channelId, {
    message_id: randomUUID(),
    channel_id: tick.channelId,
    author_id: tick.authorId,
    body: tick.body,
    created_at: new Date().toISOString(),
    author_role: 'STUDENT',
  });
}, 15_000);

// ─── Start ────────────────────────────────────────────────────────────────────

httpServer.listen(PORT, () => {
  console.log(`💬 Chat mock server running at http://localhost:${PORT}`);
  console.log('   Auto-login: usuario1@example.com (STUDENT)');
  console.log('   WebSocket: ws://localhost:' + PORT + '/api/notifications/chat/ws');
  console.log('   Mock channels: ' + Object.keys(CHANNELS).join(', '));
});
