#!/usr/bin/env node
// Fake app side of the assistant protocol, for `verify-robot.mjs` only (never shipped in the image).
// It listens on `runner.sock` (state, chats and the scripted AI turn) and on `telemetry.sock` (every frame
// is appended to an NDJSON file and answered as captured), so the real `tpi.assistant` extension runs
// untouched inside a real IDE container. Protocol: docs/assistant-runner-protocol.md.
//
// Environment: TPI_ROBOT_DIR (socket folder, /run/tpi), TPI_ROBOT_OUT (where the logs go, /tmp/robot),
// TPI_ROBOT_POLICY (AGENT), TPI_ROBOT_STEP_MS (pause before each model answer, 1500). A JSON file
// `budget.json` in TPI_ROBOT_OUT ({"turnsUsed":1,"turnsMax":5,"stepsUsed":0}) is the attempt's consultation budget:
// it is read on every state poll, so a verification can change it while the IDE runs.
import net from 'node:net';
import { appendFileSync, mkdirSync, readFileSync, rmSync } from 'node:fs';
import { join } from 'node:path';

const DIR = process.env.TPI_ROBOT_DIR ?? '/run/tpi';
const OUT = process.env.TPI_ROBOT_OUT ?? '/tmp/robot';
const POLICY = process.env.TPI_ROBOT_POLICY ?? 'AGENT';
const STEP_MS = Number(process.env.TPI_ROBOT_STEP_MS ?? 1500);
const LONG_FILE =
  'src/main/java/ar/edu/utn/frc/tup/p4/assessment/evidence/application/AgentEditAnalyzerConfigurationProperties.java';
const SERVICE_FILE = 'src/main/java/demo/StudentService.java';

/** The 3-hunk patch of the fixture: `==` to `equals`, a verbose check to `isEmpty`, a division by zero. */
export const PATCH = [
  '@@ -14,3 +14,3 @@',
  '         for (int i = 0; i < students.size(); i++) {',
  '-            if (students.get(i).getLegajo() == legajo) {',
  '+            if (students.get(i).getLegajo().equals(legajo)) {',
  '                 return students.get(i);',
  '@@ -21,6 +21,3 @@',
  '     public boolean hasStudents() {',
  '-        if (students.size() > 0) {',
  '-            return true;',
  '-        }',
  '-        return false;',
  '+        return !students.isEmpty();',
  '     }',
  '@@ -33,3 +30,3 @@',
  '         }',
  '-        return total / students.size();',
  '+        return students.isEmpty() ? 0 : total / students.size();',
  '     }',
  '',
].join('\n');
export const REASONS = [
  'Strings are compared with equals, not with ==.',
  'isEmpty says the same thing in one line.',
  'An empty list made the average divide by zero.',
];

const calls = (id, name, args) => ({ id, name, arguments: JSON.stringify(args) });
/** The scripted turn: what the "model" asks for at step `n` (after `n` tool rounds), `null` ends the turn. */
export const SCRIPT = [
  { text: 'I will start by reading the service.', call: calls('call_1', 'read_file', { path: SERVICE_FILE }) },
  { text: '', call: calls('call_2', 'list_dir', { path: 'src', depth: 3 }) },
  { text: '', call: calls('call_3', 'search', { query: 'legajo' }) },
  { text: '', call: calls('call_4', 'read_file', { path: LONG_FILE }) },
  {
    text: 'Three small fixes in the service.',
    call: calls('call_5', 'apply_patch', { path: SERVICE_FILE, patch: PATCH, reasons: REASONS }),
  },
  null,
];

/** The budget the verification wants the attempt to have, or undefined (no budget). */
function budgetOf() {
  try {
    return JSON.parse(readFileSync(join(OUT, 'budget.json'), 'utf8')) ?? undefined;
  } catch {
    return undefined;
  }
}

const log = (file, value) => appendFileSync(join(OUT, file), `${JSON.stringify(value)}\n`);
const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** Tool rounds the model already did in the current user turn. */
function roundsOf(messages) {
  let lastUser = -1;
  messages.forEach((message, index) => {
    if (message.role === 'user') lastUser = index;
  });
  return messages.slice(lastUser + 1).filter((m) => m.role === 'assistant' && m.tool_calls?.length)
    .length;
}

async function answerAi(socket, request) {
  const { body } = request;
  log('ai-requests.ndjson', { at: Date.now(), step_id: request.step_id, stream: body.stream, bytes: JSON.stringify(body).length, tool_choice: body.tool_choice });
  await sleep(STEP_MS);
  const rounds = roundsOf(body.messages ?? []);
  const step = body.tool_choice === 'none' ? null : (SCRIPT[rounds] ?? null);
  const stepId = `step_${request.step_id}`;
  const finish = step?.call ? 'tool_calls' : 'stop';
  const text = step ? step.text : 'I proposed the three fixes; review them one by one.';
  const usage = { prompt_tokens: 800 + 40 * rounds, completion_tokens: 60 };
  if (body.stream === true) {
    const send = (event) => socket.write(`${JSON.stringify({ t: 'ai-delta', event })}\n`);
    if (text) send({ type: 'text_delta', stepId, text });
    if (step?.call) send({ type: 'tool_call', stepId, toolCall: step.call, allowed: true });
    send({ type: 'usage', stepId, promptTokens: usage.prompt_tokens, completionTokens: usage.completion_tokens });
    send({ type: 'end', stepId, finishReason: finish });
    socket.write(`${JSON.stringify({ t: 'ai-end' })}\n`);
  } else {
    const message = { role: 'assistant', content: text || null };
    if (step?.call) {
      message.tool_calls = [{ id: step.call.id, type: 'function', function: { name: step.call.name, arguments: step.call.arguments } }];
    }
    socket.write(`${JSON.stringify({ t: 'ai-response', response: { id: stepId, object: 'chat.completion', created: 0, model: 'tpi-assistant', choices: [{ index: 0, message, finish_reason: finish }], usage } })}\n`);
  }
  socket.end();
}

function handleRunner(socket, frame) {
  switch (frame.t) {
    case 'tutor':
      socket.end(`${JSON.stringify({ t: 'tutor-state', state: { sessionId: 'robot-verify', online: true, status: 'disabled', aiPolicy: POLICY, attemptMode: 'PRACTICE', ...(budgetOf() ? { aiBudget: budgetOf() } : {}) } })}\n`);
      return;
    case 'chats':
      socket.end(`${JSON.stringify(frame.request?.action === 'load' ? { t: 'chats-state', result: { conversation: null } } : { t: 'chats-state', result: { items: [], persistent: false } })}\n`);
      return;
    case 'robot-skins':
      socket.end(`${JSON.stringify({ t: 'robot-skins-state', result: frame.request?.action === 'equip' ? { equipped: frame.request.skinId } : { equipped: 'ROBOT_SKIN_BLUE', owned: ['ROBOT_SKIN_RED', 'ROBOT_SKIN_SILVER', 'ROBOT_SKIN_GOLD'], default: 'ROBOT_SKIN_BLUE' } })}
`);
      return;
    case 'ai':
      void answerAi(socket, frame.request);
      return;
    default:
      socket.end(`${JSON.stringify({ t: 'error', code: 'ai-invalid-request', message: 'Unknown frame.' })}\n`);
  }
}

function serve(name, onFrame) {
  const path = join(DIR, name);
  rmSync(path, { force: true });
  net
    .createServer((socket) => {
      let pending = '';
      let handled = false;
      socket.setEncoding('utf8');
      socket.on('error', () => {});
      socket.on('data', (chunk) => {
        pending += chunk;
        const newline = pending.indexOf('\n');
        if (newline < 0 || handled) return;
        handled = true;
        let frame;
        try {
          frame = JSON.parse(pending.slice(0, newline));
        } catch {
          socket.end();
          return;
        }
        onFrame(socket, frame);
      });
    })
    .listen(path, () => console.log(`robot-fake-runner: listening on ${path}`));
}

if (process.argv[1]?.endsWith('robot-fake-runner.mjs')) {
  mkdirSync(OUT, { recursive: true });
  mkdirSync(DIR, { recursive: true });
  serve('runner.sock', handleRunner);
  serve('telemetry.sock', (socket, frame) => {
    log('telemetry.ndjson', { at: Date.now(), frame });
    socket.end(`${JSON.stringify({ t: 'captured', requestId: frame.requestId, eventIds: [] })}\n`);
  });
}
