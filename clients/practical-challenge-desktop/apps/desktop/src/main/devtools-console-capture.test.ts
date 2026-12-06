import { runInNewContext } from 'node:vm';
import { describe, expect, it } from 'vitest';
import {
  DEVTOOLS_CONSOLE_MAX_EXPRESSION_CHARS,
  DEVTOOLS_CONSOLE_MAX_PER_MINUTE,
  DEVTOOLS_CONSOLE_RESULT_WAIT_MS,
} from '@tpi/contracts';
import {
  createDevtoolsConsoleCapture,
  DEVTOOLS_CONSOLE_MARK,
  DEVTOOLS_CONSOLE_PATCH,
  patchInstalled,
  type DevtoolsConsoleCommand,
} from './devtools-console-capture';

function setup() {
  const commands: DevtoolsConsoleCommand[] = [];
  const errors: string[] = [];
  let clock = Date.parse('2026-11-13T22:43:20.000Z');
  let timers: { at: number; run: () => void; live: boolean }[] = [];
  const capture = createDevtoolsConsoleCapture({
    emit: (command) => commands.push(command),
    onError: (message) => errors.push(message),
    now: () => new Date(clock),
    after: (run, ms) => {
      const timer = { at: clock + ms, run, live: true };
      timers.push(timer);
      return () => {
        timer.live = false;
      };
    },
  });
  const mark = (value: unknown): string => DEVTOOLS_CONSOLE_MARK + JSON.stringify(value);
  const evaluate = (id: number, expression: string, extra: object = {}): void => {
    capture.handleMessage(
      mark({ kind: 'evaluate', id, objectGroup: 'console', replMode: true, expression, ...extra }),
    );
  };
  const result = (id: number, extra: object = {}): void => {
    capture.handleMessage(mark({ kind: 'result', id, exception: false, ...extra }));
  };
  const advance = (ms: number): void => {
    clock += ms;
    const due = timers.filter((timer) => timer.live && timer.at <= clock);
    timers = timers.filter((timer) => !due.includes(timer));
    for (const timer of due) timer.run();
  };
  return { commands, errors, capture, mark, evaluate, result, advance };
}

describe('DEVTOOLS_CONSOLE_PATCH', () => {
  it('is a self-contained expression with the mark, and always calls the originals', () => {
    expect(DEVTOOLS_CONSOLE_PATCH).toContain(DEVTOOLS_CONSOLE_MARK);
    expect(DEVTOOLS_CONSOLE_PATCH).toContain('return send(message)');
    expect(DEVTOOLS_CONSOLE_PATCH).toContain('return dispatch(message)');
    expect(() => void runInNewContext(DEVTOOLS_CONSOLE_PATCH, { globalThis: {} })).not.toThrow();
  });

  it('answers no-host without a frontend host, and never throws', () => {
    expect(runInNewContext(DEVTOOLS_CONSOLE_PATCH, { globalThis: {} })).toBe('no-host');
  });

  it('reports only confirmed console evaluations and forwards every message', () => {
    const debug: string[] = [];
    const sent: string[] = [];
    const dispatched: unknown[] = [];
    const frontend = {
      InspectorFrontendHost: { sendMessageToBackend: (m: string) => void sent.push(m) },
      InspectorFrontendAPI: { dispatchMessage: (m: unknown) => void dispatched.push(m) },
    };
    expect(
      runInNewContext(DEVTOOLS_CONSOLE_PATCH, {
        globalThis: frontend,
        console: { debug: (m: string) => debug.push(m) },
      }),
    ).toBe('patched:2');
    const host = frontend.InspectorFrontendHost;
    const eager = JSON.stringify({
      id: 1,
      method: 'Runtime.evaluate',
      params: { expression: 'a', throwOnSideEffect: true },
    });
    const typed = JSON.stringify({
      id: 2,
      method: 'Runtime.evaluate',
      params: { expression: 'a', objectGroup: 'console', replMode: true },
    });
    host.sendMessageToBackend(eager);
    host.sendMessageToBackend('not json');
    host.sendMessageToBackend(typed);
    frontend.InspectorFrontendAPI.dispatchMessage(
      JSON.stringify({ id: 2, result: { result: { type: 'number', value: 1, description: '1' } } }),
    );
    expect(sent).toEqual([eager, 'not json', typed]);
    expect(dispatched).toHaveLength(1);
    expect(debug).toHaveLength(2);
    expect(debug[0]).toContain('"kind":"evaluate"');
    expect(debug[1]).toContain('"kind":"result"');
  });

  it('reads the install outcome', () => {
    expect(patchInstalled('patched:2')).toBe(true);
    expect(patchInstalled('no-host')).toBe(false);
    expect(patchInstalled(undefined)).toBe(false);
  });
});

describe('createDevtoolsConsoleCapture', () => {
  it('ignores messages without the mark and malformed ones', () => {
    const { capture, commands, errors } = setup();
    capture.handleMessage('hello');
    capture.handleMessage(`${DEVTOOLS_CONSOLE_MARK}{not json`);
    capture.handleMessage(`${DEVTOOLS_CONSOLE_MARK}42`);
    expect(commands).toEqual([]);
    expect(errors).toHaveLength(1);
  });

  it('ignores the eager preview: no object group, throwOnSideEffect', () => {
    const { capture, commands, mark, advance } = setup();
    capture.handleMessage(
      mark({ kind: 'evaluate', id: 85, throwOnSideEffect: true, expression: 'window.answer * 2' }),
    );
    capture.handleMessage(
      mark({
        kind: 'evaluate',
        id: 86,
        objectGroup: 'console',
        throwOnSideEffect: true,
        expression: 'x',
      }),
    );
    capture.handleMessage(mark({ kind: 'result', id: 85, type: 'number', value: 42 }));
    advance(DEVTOOLS_CONSOLE_RESULT_WAIT_MS + 1);
    expect(commands).toEqual([]);
  });

  it('pairs the expression with its result by id', () => {
    const { evaluate, result, commands } = setup();
    evaluate(88, 'window.answer * 2');
    evaluate(89, 'document.title');
    result(89, { type: 'string', value: 'spike' });
    result(88, { type: 'number', description: '42', value: 42 });
    expect(commands).toEqual([
      {
        observedAt: '2026-11-13T22:43:20.000Z',
        expression: 'document.title',
        resultType: 'string',
        resultPreview: 'spike',
        exception: false,
      },
      {
        observedAt: '2026-11-13T22:43:20.000Z',
        expression: 'window.answer * 2',
        resultType: 'number',
        resultPreview: '42',
        exception: false,
      },
    ]);
  });

  it('uses the value of primitives without description, including null', () => {
    const { evaluate, result, commands } = setup();
    evaluate(1, 'null');
    result(1, { type: 'object', value: null });
    evaluate(2, 'true');
    result(2, { type: 'boolean', value: true });
    evaluate(3, 'void 0');
    result(3, { type: 'undefined' });
    expect(commands.map((c) => [c.resultType, c.resultPreview])).toEqual([
      ['object', 'null'],
      ['boolean', 'true'],
      ['undefined', undefined],
    ]);
  });

  it('reports an exception with its text, and drops a result type it does not know', () => {
    const { evaluate, result, commands } = setup();
    evaluate(5, 'throw new Error("x")');
    result(5, {
      type: 'object',
      description: 'Error: x\n    at <anonymous>:1:7',
      exception: true,
      exceptionText: 'Uncaught Error: x\n    at <anonymous>:1:7',
    });
    evaluate(6, 'x');
    result(6, { type: 'weird', description: 'w' });
    expect(commands[0]).toMatchObject({
      expression: 'throw new Error("x")',
      resultType: 'object',
      resultPreview: 'Uncaught Error: x',
      exception: true,
    });
    expect(commands[1]?.resultType).toBeUndefined();
    expect(commands[1]?.resultPreview).toBe('w');
  });

  it('emits without result after the wait, and ignores a late result', () => {
    const { evaluate, result, commands, advance } = setup();
    evaluate(7, 'fetch("/slow")');
    advance(DEVTOOLS_CONSOLE_RESULT_WAIT_MS - 1);
    expect(commands).toEqual([]);
    advance(1);
    expect(commands).toEqual([
      { observedAt: '2026-11-13T22:43:20.000Z', expression: 'fetch("/slow")' },
    ]);
    expect(commands[0]).not.toHaveProperty('exception');
    result(7, { type: 'object', description: 'Promise' });
    expect(commands).toHaveLength(1);
  });

  it('caps at 60 per minute and reports the discarded ones once, in the next event', () => {
    const { evaluate, result, commands, advance } = setup();
    for (let id = 1; id <= DEVTOOLS_CONSOLE_MAX_PER_MINUTE + 5; id += 1) {
      evaluate(id, String(id));
      result(id, { type: 'number', value: id });
    }
    expect(commands).toHaveLength(DEVTOOLS_CONSOLE_MAX_PER_MINUTE);
    expect(commands.some((c) => c.droppedBefore !== undefined)).toBe(false);
    advance(60_000);
    evaluate(500, '500');
    result(500, { type: 'number', value: 500 });
    evaluate(501, '501');
    result(501, { type: 'number', value: 501 });
    expect(commands).toHaveLength(DEVTOOLS_CONSOLE_MAX_PER_MINUTE + 2);
    expect(commands.at(-2)?.droppedBefore).toBe(5);
    expect(commands.at(-1)?.droppedBefore).toBeUndefined();
  });

  it('cuts a long expression after redacting and says so', () => {
    const { evaluate, result, commands } = setup();
    evaluate(1, `"${'a '.repeat(2000)}"`);
    result(1, { type: 'string', value: 'ok' });
    evaluate(2, 'short()');
    result(2, { type: 'undefined' });
    expect(commands[0]?.expression).toHaveLength(DEVTOOLS_CONSOLE_MAX_EXPRESSION_CHARS);
    expect(commands[0]?.truncated).toBe(true);
    expect(commands[1]).not.toHaveProperty('truncated');
  });

  it('redacts secrets in the expression and in the result preview, and keeps the first line only', () => {
    const { evaluate, result, commands } = setup();
    evaluate(
      1,
      'fetch("/api", { headers: { Authorization: "Bearer abc.def.ghi" } }); password = "hunter2"',
    );
    result(1, {
      type: 'string',
      value: 'first line token=supersecretvalue\nsecond line',
    });
    const [command] = commands;
    expect(command?.expression).not.toContain('abc.def.ghi');
    expect(command?.expression).not.toContain('hunter2');
    expect(command?.expression).toContain('[REDACTED]');
    expect(command?.resultPreview).not.toContain('supersecretvalue');
    expect(command?.resultPreview).not.toContain('second line');
  });

  it('reports what is pending without result on reset, and nothing afterwards', () => {
    const { evaluate, capture, commands, advance } = setup();
    evaluate(1, 'a');
    capture.reset();
    advance(DEVTOOLS_CONSOLE_RESULT_WAIT_MS + 1);
    expect(commands).toHaveLength(1);
  });

  it('survives a failing emit', () => {
    const errors: string[] = [];
    const capture = createDevtoolsConsoleCapture({
      emit: () => {
        throw new Error('boom');
      },
      onError: (message) => errors.push(message),
      after: () => () => undefined,
    });
    capture.handleMessage(
      `${DEVTOOLS_CONSOLE_MARK}${JSON.stringify({ kind: 'evaluate', id: 1, objectGroup: 'console', expression: 'a' })}`,
    );
    capture.handleMessage(`${DEVTOOLS_CONSOLE_MARK}${JSON.stringify({ kind: 'result', id: 1 })}`);
    expect(errors).toHaveLength(1);
  });
});
