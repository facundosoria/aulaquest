/**
 * Incremental Server-Sent Events parser (WHATWG "event stream" format, the subset the platform
 * uses): `event:` and `data:` fields, events separated by a blank line, `:` comment lines ignored,
 * CRLF, LF or CR. `data:` lines of one event are joined with `\n`.
 *
 * Every limit is in UTF-8 bytes, the unit the peer sends. An event whose accumulated data exceeds
 * `maxEventBytes`, or a stream that sends more than `maxStreamBytes` in total, throws
 * {@link SseLimitError}, so a hostile or broken peer cannot make the app buffer or relay without
 * bound.
 */
export interface SseParser {
  push(text: string): void;
  /**
   * The stream ended: the text still held is read as its last line. Only a lone `\r` is ever held
   * (it could have been the first half of `\r\n`), so an event that ends with it is not lost. An
   * event with no blank line after it stays incomplete and is dropped, as the format says.
   */
  end(): void;
}

/** A limit of the parser was passed: the stream cannot be trusted any further. */
export class SseLimitError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'SseLimitError';
  }
}

const utf8Bytes = (text: string): number => Buffer.byteLength(text, 'utf8');

export function createSseParser(
  onEvent: (event: string, data: string) => void,
  maxEventBytes: number,
  maxStreamBytes: number = Number.POSITIVE_INFINITY,
): SseParser {
  let buffer = '';
  let event = 'message';
  let data: string[] = [];
  let dataBytes = 0;
  let streamBytes = 0;

  function dispatch(): void {
    if (data.length > 0) onEvent(event, data.join('\n'));
    event = 'message';
    data = [];
    dataBytes = 0;
  }

  function line(text: string): void {
    if (text === '') {
      dispatch();
      return;
    }
    if (text.startsWith(':')) return;
    const colon = text.indexOf(':');
    const field = colon === -1 ? text : text.slice(0, colon);
    let value = colon === -1 ? '' : text.slice(colon + 1);
    if (value.startsWith(' ')) value = value.slice(1);
    if (field === 'event') {
      event = value;
    } else if (field === 'data') {
      dataBytes += utf8Bytes(value) + 1;
      if (dataBytes > maxEventBytes) throw new SseLimitError('SSE event too large');
      data.push(value);
    }
    // `id` and `retry` are not used by the platform.
  }

  function drain(atEnd: boolean): void {
    for (;;) {
      const match = /\r\n|\n|\r/.exec(buffer);
      if (match === null) {
        if (utf8Bytes(buffer) > maxEventBytes) throw new SseLimitError('SSE line too large');
        return;
      }
      // A lone "\r" at the very end may be the first half of "\r\n": wait for more text, unless
      // the stream is over and nothing else will come.
      if (!atEnd && match[0] === '\r' && match.index === buffer.length - 1) return;
      const current = buffer.slice(0, match.index);
      buffer = buffer.slice(match.index + match[0].length);
      line(current);
    }
  }

  return {
    push(text) {
      streamBytes += utf8Bytes(text);
      if (streamBytes > maxStreamBytes) throw new SseLimitError('SSE stream too large');
      buffer += text;
      drain(false);
    },
    end() {
      drain(true);
      buffer = '';
    },
  };
}
