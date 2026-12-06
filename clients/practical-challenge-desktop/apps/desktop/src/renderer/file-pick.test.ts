import { describe, expect, it, vi } from 'vitest';
import {
  BASE64_CHUNK_BYTES,
  browserFileChooser,
  encodeBase64,
  pickFile,
  type PickableFile,
} from './file-pick';

const fileOf = (
  name: string,
  bytes: Uint8Array,
): PickableFile & { read: ReturnType<typeof vi.fn> } => {
  const read = vi.fn(() => Promise.resolve(bytes.slice().buffer));
  return { name, size: bytes.byteLength, arrayBuffer: read, read };
};

describe('encodeBase64', () => {
  it.each([
    0,
    1,
    2,
    3,
    4,
    BASE64_CHUNK_BYTES - 1,
    BASE64_CHUNK_BYTES,
    BASE64_CHUNK_BYTES + 1,
    2 * BASE64_CHUNK_BYTES + 2,
    5 * BASE64_CHUNK_BYTES + 1,
  ])('matches Buffer for %i bytes', (size) => {
    const bytes = new Uint8Array(size).map((_v, index) => (index * 31 + 7) % 256);
    expect(encodeBase64(bytes)).toBe(Buffer.from(bytes).toString('base64'));
  });

  it('keeps the chunk a multiple of three so chunks join without padding', () => {
    expect(BASE64_CHUNK_BYTES % 3).toBe(0);
  });

  it('encodes every byte value', () => {
    const bytes = Uint8Array.from({ length: 256 }, (_v, index) => index);
    expect(encodeBase64(bytes)).toBe(Buffer.from(bytes).toString('base64'));
  });
});

describe('pickFile', () => {
  const rules = { accept: '.java', maxBytes: 100 };

  it('asks the chooser for the accepted extension', async () => {
    const chooseFile = vi.fn(() => Promise.resolve(undefined));
    await pickFile(rules, { chooseFile });
    expect(chooseFile).toHaveBeenCalledWith('.java');
  });

  it('answers canceled when the user picks nothing', async () => {
    expect(await pickFile(rules, { chooseFile: () => Promise.resolve(undefined) })).toEqual({
      kind: 'canceled',
    });
  });

  it('refuses a file over the limit BEFORE reading it', async () => {
    const file = fileOf('Big.java', new Uint8Array(101));
    expect(await pickFile(rules, { chooseFile: () => Promise.resolve(file) })).toEqual({
      kind: 'too-large',
    });
    expect(file.read).not.toHaveBeenCalled();
  });

  it('returns the name and the base64 of a file at the limit', async () => {
    const bytes = new Uint8Array(100).fill(200);
    const file = fileOf('Main.java', bytes);
    expect(await pickFile(rules, { chooseFile: () => Promise.resolve(file) })).toEqual({
      kind: 'file',
      name: 'Main.java',
      base64: Buffer.from(bytes).toString('base64'),
    });
  });

  it('checks the real size after reading, in case the file grew', async () => {
    const file: PickableFile = {
      name: 'Grew.java',
      size: 10,
      arrayBuffer: () => Promise.resolve(new ArrayBuffer(101)),
    };
    expect(await pickFile(rules, { chooseFile: () => Promise.resolve(file) })).toEqual({
      kind: 'too-large',
    });
  });

  it('answers unreadable when the chooser or the read fails', async () => {
    expect(await pickFile(rules, { chooseFile: () => Promise.reject(new Error('x')) })).toEqual({
      kind: 'unreadable',
    });
    const file: PickableFile = {
      name: 'A.java',
      size: 1,
      arrayBuffer: () => Promise.reject(new Error('read failed')),
    };
    expect(await pickFile(rules, { chooseFile: () => Promise.resolve(file) })).toEqual({
      kind: 'unreadable',
    });
  });
});

describe('browserFileChooser', () => {
  type Listener = () => void;
  const fakeDocument = () => {
    const listeners = new Map<string, Listener>();
    const events: string[] = [];
    const input = {
      type: '',
      accept: '',
      hidden: false,
      files: null as readonly PickableFile[] | null,
      addEventListener: (event: string, listener: Listener) => {
        listeners.set(event, listener);
      },
      removeEventListener: (event: string, listener: Listener) => {
        if (listeners.get(event) === listener) listeners.delete(event);
      },
      click: vi.fn(() => {
        events.push('click');
      }),
      remove: vi.fn(() => {
        events.push('remove');
      }),
    };
    const body = {
      appendChild: vi.fn(() => {
        events.push('append');
      }),
    };
    return { doc: { createElement: () => input, body }, input, body, listeners, events };
  };

  it('opens a hidden file input restricted to the accepted extension', () => {
    const { doc, input } = fakeDocument();
    void browserFileChooser(doc)('.zip');
    expect(input.type).toBe('file');
    expect(input.accept).toBe('.zip');
    expect(input.hidden).toBe(true);
    expect(input.click).toHaveBeenCalledOnce();
  });

  it('resolves with the chosen file', async () => {
    const { doc, input, listeners } = fakeDocument();
    const pending = browserFileChooser(doc)('.zip');
    const file = fileOf('p.zip', Uint8Array.of(1));
    input.files = [file];
    listeners.get('change')?.();
    expect(await pending).toBe(file);
  });

  it('resolves undefined on the cancel event and when no file came', async () => {
    const canceled = fakeDocument();
    const first = browserFileChooser(canceled.doc)('.zip');
    canceled.listeners.get('cancel')?.();
    expect(await first).toBeUndefined();

    const empty = fakeDocument();
    const second = browserFileChooser(empty.doc)('.zip');
    empty.input.files = [];
    empty.listeners.get('change')?.();
    expect(await second).toBeUndefined();
  });

  it('attaches the input to the body before clicking it', () => {
    const { doc, body, events } = fakeDocument();
    void browserFileChooser(doc)('.zip');
    expect(body.appendChild).toHaveBeenCalledOnce();
    expect(events).toEqual(['append', 'click']);
  });

  it('removes the input and its listeners after a change', async () => {
    const { doc, input, listeners } = fakeDocument();
    const pending = browserFileChooser(doc)('.zip');
    input.files = [fileOf('p.zip', Uint8Array.of(1))];
    listeners.get('change')?.();
    await pending;
    expect(input.remove).toHaveBeenCalledOnce();
    expect(listeners.size).toBe(0);
  });

  it('removes the input and its listeners after a cancel', async () => {
    const { doc, input, listeners } = fakeDocument();
    const pending = browserFileChooser(doc)('.zip');
    listeners.get('cancel')?.();
    await pending;
    expect(input.remove).toHaveBeenCalledOnce();
    expect(listeners.size).toBe(0);
  });

  it('creates a fresh input for every pick', () => {
    const created: object[] = [];
    const body = { appendChild: vi.fn() };
    const doc = {
      createElement: () => {
        const input = {
          type: '',
          accept: '',
          hidden: false,
          files: null,
          addEventListener: vi.fn(),
          removeEventListener: vi.fn(),
          click: vi.fn(),
          remove: vi.fn(),
        };
        created.push(input);
        return input;
      },
      body,
    };
    const choose = browserFileChooser(doc);
    void choose('.zip');
    void choose('.java');
    expect(created).toHaveLength(2);
    expect(created[0]).not.toBe(created[1]);
    expect(body.appendChild).toHaveBeenCalledTimes(2);
  });
});
