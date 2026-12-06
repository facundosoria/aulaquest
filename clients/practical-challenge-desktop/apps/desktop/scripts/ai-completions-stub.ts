import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http';
import { pathToFileURL } from 'node:url';

/**
 * Development stub of `POST /api/practical-challenge/assessment/sessions/{sessionId}/ai/completions`
 * (contract 3.6), for working on the assistant path without practical or llm. Profile `dev` only.
 *
 *  - `stream: false` (phase 2): a fixed `chat.completion` JSON;
 *  - `stream: true` (phase 3): SSE with `text_delta`, one `tool_call` (`read_file`, allowed) while the
 *    conversation has no tool result yet, `usage` and `end`; once a `role: "tool"` message is present it
 *    answers a final text with `finish_reason: stop`;
 *  - `POST .../{step_id}/cancel` answers 202;
 *  - the same `Idempotency-Key` with another body is `409 ai-idempotency-conflict`; `Authorization` and
 *    the `X-Assessment-Contract` major (1) are required.
 *
 * Run: `npx esbuild apps/desktop/scripts/ai-completions-stub.ts --bundle --platform=node --format=esm
 * --outfile=out/ai-stub.mjs && node out/ai-stub.mjs [port]` and point `API_GATEWAY_URL` at it. The default
 * port is {@link AI_STUB_DEFAULT_PORT}, not the 8089 of the mock server, so both can run side by side.
 */

/** Default port of the stub. The mock server (`mock-server/src/main.ts`) owns 8089. */
export const AI_STUB_DEFAULT_PORT = 8099;

export interface AiStubOptions {
  /** Called with every accepted step, to assert in tests. */
  readonly onStep?: (step: { sessionId: string; stepId: string; body: unknown }) => void;
  /** Delay between SSE events, in milliseconds. Default 0. */
  readonly eventDelayMs?: number;
}

const COMPLETIONS_PATH =
  /^\/api\/practical-challenge\/assessment\/sessions\/([^/]+)\/ai\/completions(?:\/([^/]+)\/cancel)?$/;

function problem(res: ServerResponse, status: number, code: string): void {
  res.writeHead(status, { 'Content-Type': 'application/problem+json' });
  res.end(JSON.stringify({ type: 'about:blank', title: code, status, code }));
}

async function readBody(req: IncomingMessage): Promise<string> {
  const chunks: Buffer[] = [];
  for await (const chunk of req) chunks.push(chunk as Buffer);
  return Buffer.concat(chunks).toString('utf8');
}

const sleep = (ms: number): Promise<void> =>
  ms <= 0 ? Promise.resolve() : new Promise((resolve) => setTimeout(resolve, ms));

export function createAiCompletionsStub(options: AiStubOptions = {}): Server {
  const seen = new Map<string, string>();
  return createServer((req, res) => {
    void (async () => {
      const match = COMPLETIONS_PATH.exec(req.url ?? '');
      if (req.method !== 'POST' || match === null) {
        problem(res, 404, 'not-found');
        return;
      }
      const contract = /^(\d+)\./.exec(String(req.headers['x-assessment-contract'] ?? ''));
      if (contract?.[1] !== '1') {
        problem(res, 400, 'unsupported-contract-version');
        return;
      }
      if (!/^Bearer .+/.test(req.headers.authorization ?? '')) {
        problem(res, 401, 'unauthorized');
        return;
      }
      const sessionId = decodeURIComponent(match[1] ?? '');
      if (match[2] !== undefined) {
        res.writeHead(202);
        res.end();
        return;
      }
      const raw = await readBody(req);
      let body: {
        stream?: unknown;
        messages?: { role?: string }[];
      };
      try {
        body = JSON.parse(raw) as typeof body;
      } catch {
        problem(res, 400, 'ai-request-invalid');
        return;
      }
      if (!Array.isArray(body.messages) || body.messages.length === 0) {
        problem(res, 400, 'ai-request-invalid');
        return;
      }
      const stepId = String(req.headers['idempotency-key'] ?? 'step_stub');
      const previous = seen.get(stepId);
      if (previous !== undefined && previous !== raw) {
        problem(res, 409, 'ai-idempotency-conflict');
        return;
      }
      seen.set(stepId, raw);
      options.onStep?.({ sessionId, stepId, body });
      const afterTool = body.messages.some((message) => message.role === 'tool');

      if (body.stream !== true) {
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(
          JSON.stringify({
            id: stepId,
            object: 'chat.completion',
            created: 1762650000,
            model: 'tpi-assistant',
            choices: [
              {
                index: 0,
                message: {
                  role: 'assistant',
                  content: 'You can use entrySet() to iterate the map and sum the values.',
                },
                finish_reason: 'stop',
              },
            ],
            usage: { prompt_tokens: 812, completion_tokens: 96, total_tokens: 908 },
          }),
        );
        return;
      }

      res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache' });
      const event = async (name: string, data: unknown): Promise<void> => {
        res.write(`event: ${name}\ndata: ${JSON.stringify(data)}\n\n`);
        await sleep(options.eventDelayMs ?? 0);
      };
      await event('text_delta', {
        step_id: stepId,
        text: afterTool ? 'Done: I read the file. ' : 'Let me read the file first. ',
      });
      if (!afterTool) {
        await event('tool_call', {
          step_id: stepId,
          tool_call: {
            id: 'call_1',
            name: 'read_file',
            arguments: JSON.stringify({ path: 'src/Main.java' }),
          },
          allowed: true,
        });
      }
      await event('usage', { step_id: stepId, prompt_tokens: 812, completion_tokens: 96 });
      await event('end', { step_id: stepId, finish_reason: afterTool ? 'stop' : 'tool_calls' });
      res.end();
    })().catch(() => {
      if (!res.headersSent) problem(res, 500, 'stub-error');
      else res.end();
    });
  });
}

if (process.argv[1] !== undefined && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const port = Number(process.argv[2] ?? AI_STUB_DEFAULT_PORT);
  createAiCompletionsStub().listen(port, '127.0.0.1', () => {
    console.log(`ai-completions stub listening on http://127.0.0.1:${String(port)}`);
  });
}
