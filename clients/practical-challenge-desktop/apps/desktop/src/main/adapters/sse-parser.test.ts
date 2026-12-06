import { describe, expect, it } from 'vitest';
import { createSseParser, SseLimitError } from './sse-parser';

function collect(
  chunks: string[],
  max = 1024,
  options: { end?: boolean; maxStream?: number } = {},
): [string, string][] {
  const events: [string, string][] = [];
  const parser = createSseParser(
    (event, data) => events.push([event, data]),
    max,
    options.maxStream,
  );
  for (const chunk of chunks) parser.push(chunk);
  if (options.end === true) parser.end();
  return events;
}

describe('SSE parser', () => {
  it('parses named events separated by blank lines', () => {
    expect(collect(['event: text_delta\ndata: {"a":1}\n\nevent: end\ndata: {}\n\n'])).toEqual([
      ['text_delta', '{"a":1}'],
      ['end', '{}'],
    ]);
  });

  it('survives chunks cut anywhere, including inside CRLF', () => {
    const text = 'event: usage\r\ndata: {"x":2}\r\n\r\n';
    for (let cut = 1; cut < text.length; cut += 1) {
      expect(collect([text.slice(0, cut), text.slice(cut)])).toEqual([['usage', '{"x":2}']]);
    }
  });

  it('joins several data lines, ignores comments, ids and unknown fields', () => {
    expect(collect([': keep-alive\nid: 7\nretry: 5\nevent: e\ndata: a\ndata: b\n\n'])).toEqual([
      ['e', 'a\nb'],
    ]);
  });

  it('defaults the event name to message and skips events without data', () => {
    expect(collect(['data: x\n\nevent: empty\n\n'])).toEqual([['message', 'x']]);
  });

  it('throws on an event or a line above the limit', () => {
    expect(() => collect(['data: ' + 'a'.repeat(100) + '\n\n'], 50)).toThrow(/too large/);
    expect(() => collect(['x'.repeat(100)], 50)).toThrow(/too large/);
    expect(() => collect(['x'.repeat(100)], 50)).toThrow(SseLimitError);
  });

  it('counts the limits in UTF-8 bytes, not in UTF-16 units', () => {
    // 20 characters that take 3 bytes each: 60 bytes of data, 20 UTF-16 units.
    const wide = '\u20ac'.repeat(20);
    expect(wide).toHaveLength(20);
    expect(collect([`data: ${wide}\n\n`], 100)).toEqual([['message', wide]]);
    expect(() => collect([`data: ${wide}\n\n`], 50)).toThrow(/event too large/);
    // An unterminated line is measured the same way.
    expect(() => collect([wide], 50)).toThrow(/line too large/);
    expect(collect(['x'.repeat(40)], 50)).toEqual([]);
    // Several data lines of one event add up, one byte per joining line end.
    expect(() => collect(['data: 1234\ndata: 1234\n\n'], 9)).toThrow(/event too large/);
    expect(collect(['data: 1234\ndata: 1234\n\n'], 10)).toEqual([['message', '1234\n1234']]);
  });

  it('does not lose a final event terminated by a lone carriage return', () => {
    const text = 'event: text_delta\rdata: {"a":1}\r\revent: end\rdata: {}\r\r';
    // Without `end` the last "\r" is still held: it could be the first half of "\r\n".
    expect(collect([text])).toEqual([['text_delta', '{"a":1}']]);
    expect(collect([text], 1024, { end: true })).toEqual([
      ['text_delta', '{"a":1}'],
      ['end', '{}'],
    ]);
    for (let cut = 1; cut < text.length; cut += 1) {
      expect(collect([text.slice(0, cut), text.slice(cut)], 1024, { end: true })).toHaveLength(2);
    }
  });

  it('drops an event that never got its blank line, and ending twice changes nothing', () => {
    const events: [string, string][] = [];
    const parser = createSseParser((event, data) => events.push([event, data]), 1024);
    parser.push('data: complete\n\ndata: incomplete\n');
    parser.end();
    parser.end();
    expect(events).toEqual([['message', 'complete']]);
  });

  it('has a total byte budget per stream', () => {
    const event = 'event: text_delta\ndata: 0123456789\n\n'; // 36 bytes
    expect(collect([event, event], 1024, { maxStream: 72 })).toHaveLength(2);
    expect(() => collect([event, event], 1024, { maxStream: 71 })).toThrow(/stream too large/);
    expect(() => collect([event, event, event], 1024, { maxStream: 100 })).toThrow(
      /stream too large/,
    );
    // Comments and keep-alives count too: a peer cannot stream them without bound.
    expect(() =>
      collect(
        Array.from({ length: 30 }, () => ': keep-alive\n'),
        1024,
        { maxStream: 200 },
      ),
    ).toThrow(SseLimitError);
    // In bytes as well.
    expect(() => collect(['data: \u20ac\u20ac\u20ac\n\n'], 1024, { maxStream: 16 })).toThrow(
      /stream too large/,
    );
  });
});
