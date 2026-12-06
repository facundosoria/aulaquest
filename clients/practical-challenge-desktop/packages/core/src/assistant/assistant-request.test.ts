import { describe, expect, it } from 'vitest';
import { AssistantError, assistantFailureFromProblem } from './assistant-errors';
import {
  AI_ASSISTANT_MAX_BODY_BYTES,
  AI_ASSISTANT_MAX_TOKENS,
  AI_ASSISTANT_MODEL,
  parseAssistantFrame,
} from './assistant-request';

const valid = () => ({
  step_id: 'step-1',
  turn_id: 'turn-1',
  body: {
    model: 'gpt-whatever',
    stream: false,
    messages: [
      { role: 'system', content: 'You are Copilot' },
      {
        role: 'user',
        content: [
          { type: 'text', text: 'How do ' },
          { type: 'text', text: 'I loop?' },
        ],
      },
    ],
    tools: [{ type: 'function', function: { name: 'read_file', parameters: { type: 'object' } } }],
    tool_choice: 'auto',
    max_tokens: 100,
    temperature: 0.2,
    stop: ['x'],
  },
});

const code = (fn: () => unknown): string | undefined => {
  try {
    fn();
  } catch (error) {
    return error instanceof AssistantError ? error.code : 'other';
  }
  return undefined;
};

describe('parseAssistantFrame', () => {
  it('accepts the documented shape, forces the model and joins text parts', () => {
    const parsed = parseAssistantFrame(valid());
    expect(parsed.stepId).toBe('step-1');
    expect(parsed.turnId).toBe('turn-1');
    expect(parsed.body.model).toBe(AI_ASSISTANT_MODEL);
    expect(parsed.body.messages[1]?.content).toBe('How do I loop?');
    expect(parsed.body.tools).toHaveLength(1);
    expect(parsed.body.stop).toEqual(['x']);
  });

  it('keeps assistant tool calls and tool results', () => {
    const request = valid();
    request.body.messages.push(
      {
        role: 'assistant',
        content: null,
        tool_calls: [
          { id: 'call_1', type: 'function', function: { name: 'read_file', arguments: '{}' } },
        ],
      } as never,
      { role: 'tool', tool_call_id: 'call_1', content: 'file' } as never,
    );
    const parsed = parseAssistantFrame(request);
    expect(parsed.body.messages[2]?.tool_calls?.[0]?.function.name).toBe('read_file');
    expect(parsed.body.messages[3]?.tool_call_id).toBe('call_1');
  });

  it.each([
    ['not an object', 'x'],
    ['array', []],
    ['extra frame key', { ...valid(), session_id: 's' }],
    ['token in frame', { ...valid(), authorization: 'Bearer x' }],
    ['no step id', { ...valid(), step_id: undefined }],
    ['bad step id', { ...valid(), step_id: 'a b' }],
    ['no body', { ...valid(), body: undefined }],
    ['extra body key', { ...valid(), body: { ...valid().body, user: 'x' } }],
    ['stream missing', { ...valid(), body: { ...valid().body, stream: undefined } }],
    ['empty messages', { ...valid(), body: { ...valid().body, messages: [] } }],
    [
      'unknown role',
      { ...valid(), body: { ...valid().body, messages: [{ role: 'god', content: 'x' }] } },
    ],
    [
      'extra message key',
      { ...valid(), body: { ...valid().body, messages: [{ role: 'user', content: 'x', x: 1 }] } },
    ],
    [
      'image part',
      {
        ...valid(),
        body: { ...valid().body, messages: [{ role: 'user', content: [{ type: 'image_url' }] }] },
      },
    ],
    [
      'null content alone',
      { ...valid(), body: { ...valid().body, messages: [{ role: 'user', content: null }] } },
    ],
    [
      'tool without id',
      { ...valid(), body: { ...valid().body, messages: [{ role: 'tool', content: 'x' }] } },
    ],
    ['bad tool', { ...valid(), body: { ...valid().body, tools: [{ type: 'x' }] } }],
    ['bad number', { ...valid(), body: { ...valid().body, temperature: 'hot' } }],
    ['stream without a turn id', { step_id: 'step-1', body: { ...valid().body, stream: true } }],
    ['unknown tool_choice mode', { ...valid(), body: { ...valid().body, tool_choice: 'any' } }],
    ['tool_choice number', { ...valid(), body: { ...valid().body, tool_choice: 1 } }],
    ['tool_choice null', { ...valid(), body: { ...valid().body, tool_choice: null } }],
    [
      'tool_choice of an undeclared function',
      {
        ...valid(),
        body: {
          ...valid().body,
          tool_choice: { type: 'function', function: { name: 'run_in_terminal' } },
        },
      },
    ],
    [
      'tool_choice with extra keys',
      {
        ...valid(),
        body: {
          ...valid().body,
          tool_choice: { type: 'function', function: { name: 'read_file' }, strict: false },
        },
      },
    ],
    [
      'tool_choice of another type',
      { ...valid(), body: { ...valid().body, tool_choice: { type: 'allowed_tools' } } },
    ],
    [
      'tool_choice function without tools',
      {
        ...valid(),
        body: {
          ...valid().body,
          tools: undefined,
          tool_choice: { type: 'function', function: { name: 'read_file' } },
        },
      },
    ],
    ['max_tokens zero', { ...valid(), body: { ...valid().body, max_tokens: 0 } }],
    ['max_tokens negative', { ...valid(), body: { ...valid().body, max_tokens: -1 } }],
    ['max_tokens huge', { ...valid(), body: { ...valid().body, max_tokens: 1e9 } }],
    [
      'max_tokens above the server budget',
      { ...valid(), body: { ...valid().body, max_tokens: AI_ASSISTANT_MAX_TOKENS + 1 } },
    ],
    ['max_tokens fraction', { ...valid(), body: { ...valid().body, max_tokens: 10.5 } }],
    ['max_tokens string', { ...valid(), body: { ...valid().body, max_tokens: '100' } }],
    ['bad stop', { ...valid(), body: { ...valid().body, stop: [1] } }],
  ])('rejects %s', (_name, request) => {
    expect(code(() => parseAssistantFrame(request))).toBe('invalid-request');
  });

  it('accepts a streamed step that names its turn, and a phase 2 step without one', () => {
    const streamed = valid();
    streamed.body.stream = true;
    expect(parseAssistantFrame(streamed).turnId).toBe('turn-1');
    const phaseTwo = { step_id: 'step-1', body: valid().body };
    expect(parseAssistantFrame(phaseTwo).turnId).toBeUndefined();
  });

  it.each(['none', 'auto', 'required'])('keeps the tool_choice mode %s', (mode) => {
    const request = valid();
    request.body.tool_choice = mode;
    expect(parseAssistantFrame(request).body.tool_choice).toBe(mode);
  });

  it('keeps a tool_choice that names a declared function, rebuilt without anything else', () => {
    const request = valid();
    (request.body as { tool_choice: unknown }).tool_choice = {
      type: 'function',
      function: { name: 'read_file' },
    };
    expect(parseAssistantFrame(request).body.tool_choice).toEqual({
      type: 'function',
      function: { name: 'read_file' },
    });
  });

  it('bounds max_tokens to a positive whole number up to the server budget', () => {
    for (const tokens of [1, 4096, AI_ASSISTANT_MAX_TOKENS]) {
      const request = valid();
      request.body.max_tokens = tokens;
      expect(parseAssistantFrame(request).body.max_tokens).toBe(tokens);
    }
    expect(AI_ASSISTANT_MAX_TOKENS).toBe(60_000);
  });

  it('measures the body limit in UTF-8 bytes, not in characters', () => {
    // Three bytes per character: under the limit in characters, over it in bytes.
    const characters = Math.ceil(AI_ASSISTANT_MAX_BODY_BYTES / 3) + 1024;
    expect(characters).toBeLessThan(AI_ASSISTANT_MAX_BODY_BYTES);
    const wide = valid();
    wide.body.messages[0] = { role: 'system', content: '\u20ac'.repeat(characters) };
    expect(code(() => parseAssistantFrame(wide))).toBe('too-large');
    const narrow = valid();
    narrow.body.messages[0] = { role: 'system', content: 'a'.repeat(characters) };
    expect(code(() => parseAssistantFrame(narrow))).toBeUndefined();
  });

  it('rejects a body above the limit as too large', () => {
    const request = valid();
    request.body.messages[0] = { role: 'system', content: 'a'.repeat(AI_ASSISTANT_MAX_BODY_BYTES) };
    expect(code(() => parseAssistantFrame(request))).toBe('too-large');
  });
});

describe('assistantFailureFromProblem', () => {
  it.each([
    [400, 'ai-stream-not-available', 'stream-not-available'],
    [400, 'ai-request-invalid', 'invalid-request'],
    [413, 'ai-request-too-large', 'too-large'],
    [403, 'ai-policy-denied', 'policy-denied'],
    [409, 'ai-idempotency-conflict', 'conflict'],
    [429, 'ai-quota-exceeded', 'quota-exceeded'],
    [502, 'ai-upstream-error', 'upstream'],
    [401, undefined, 'session-ended'],
    [404, undefined, 'session-ended'],
    [410, undefined, 'session-ended'],
    [403, undefined, 'policy-denied'],
    [409, undefined, 'conflict'],
    [413, undefined, 'too-large'],
    [429, undefined, 'quota-exceeded'],
    [400, undefined, 'invalid-request'],
    [422, undefined, 'request-rejected'],
    [504, undefined, 'timeout'],
    [502, undefined, 'upstream'],
    [500, undefined, 'unavailable'],
  ])('%i %s -> %s', (status, problem, expected) => {
    expect(assistantFailureFromProblem(status, problem)).toBe(expected);
  });

  it('tells a turn that reached its cap apart from a policy denial', () => {
    expect(assistantFailureFromProblem(403, 'ai-policy-denied', 'TURN_CAP')).toBe('turn-limit');
    expect(assistantFailureFromProblem(403, 'ai-policy-denied', 'OTHER')).toBe('policy-denied');
    expect(assistantFailureFromProblem(403, 'ai-policy-denied', undefined)).toBe('policy-denied');
    expect(assistantFailureFromProblem(403, undefined, 'TURN_CAP')).toBe('policy-denied');
  });
});
