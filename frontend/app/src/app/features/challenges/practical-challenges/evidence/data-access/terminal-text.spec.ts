import { cleanTerminalText, consoleText, devtoolsCommandText } from './terminal-text';

describe('cleanTerminalText', () => {
  it('drops the shell-integration mark that the backend stored with its control pictures', () => {
    expect(cleanTerminalText('␛]633;CEverything up-to-date\n')).toBe('Everything up-to-date\n');
  });

  it('drops the same mark written with the real escape character', () => {
    expect(cleanTerminalText('\u001b]633;Cdone')).toBe('done');
    expect(cleanTerminalText('\u001b]133;Bprompt')).toBe('prompt');
  });

  it('drops a whole terminated command, whichever way it ends', () => {
    expect(cleanTerminalText('\u001b]633;E;git push\u0007Everything up-to-date')).toBe(
      'Everything up-to-date',
    );
    expect(cleanTerminalText('␛]0;título␇salida')).toBe('salida');
    expect(cleanTerminalText('\u001b]8;;https://example.com\u001b\\enlace')).toBe('enlace');
  });

  it('keeps the output that follows a mark even when the mark has no terminator', () => {
    expect(cleanTerminalText('␛]633;D;0\nlisto')).toBe('\nlisto');
    expect(cleanTerminalText('␛]633;D\nlisto')).toBe('\nlisto');
  });

  it('removes colours and cursor movements but keeps the words', () => {
    expect(cleanTerminalText('\u001b[1;32mBUILD SUCCESS\u001b[0m')).toBe('BUILD SUCCESS');
    expect(cleanTerminalText('␛[2K␛[1Gcargando')).toBe('cargando');
  });

  it('removes stray escapes, bells and control characters', () => {
    expect(cleanTerminalText('a␛b␇c\u0007d\u0000e')).toBe('abcde');
  });

  it('keeps tabs and line breaks, and writes every line break as a single newline', () => {
    expect(cleanTerminalText('a\tb\r\nc\rd\ne')).toBe('a\tb\nc\nd\ne');
  });

  it('leaves plain text, and the empty text, as they are', () => {
    expect(cleanTerminalText('mvn -B verify')).toBe('mvn -B verify');
    expect(cleanTerminalText('')).toBe('');
  });
});

describe('consoleText', () => {
  it('writes one line per message with its level, origin and repetitions', () => {
    expect(
      consoleText([
        { level: 'error', message: 'boom', count: 3, sourcePath: 'main.js', line: 42 },
        { level: 'warn', message: 'careful', count: 1, sourcePath: 'app.js' },
        { level: 'info', message: 'started' },
        { message: 'no level' },
      ]),
    ).toBe(
      [
        '[error] main.js:42  boom (×3)',
        '[warn] app.js  careful',
        '[info] started',
        '[log] no level',
      ].join('\n'),
    );
  });

  it('cleans the control sequences of a message and has no text for no messages', () => {
    expect(consoleText([{ level: 'log', message: '\u001b[31mred\u001b[0m' }])).toBe('[log] red');
    expect(consoleText([])).toBe('');
  });
});

describe('devtoolsCommandText', () => {
  const none = 'No result recorded';

  it('writes the expression and its result', () => {
    expect(
      devtoolsCommandText(
        { expression: 'window.answer * 2', resultType: 'number', resultPreview: '42' },
        none,
      ),
    ).toBe('> window.answer * 2\n< 42');
  });

  it('falls back to the type when there is no preview', () => {
    expect(devtoolsCommandText({ expression: 'void 0', resultType: 'undefined' }, none)).toBe(
      '> void 0\n< undefined',
    );
  });

  it('marks an exception with the error text', () => {
    expect(
      devtoolsCommandText(
        { expression: 'x.y', resultPreview: 'ReferenceError: x is not defined', exception: true },
        none,
      ),
    ).toBe('> x.y\n✖ ReferenceError: x is not defined');
  });

  it('says so when the result never arrived', () => {
    expect(devtoolsCommandText({ expression: 'fetch("/")' }, none)).toBe(
      '> fetch("/")\nNo result recorded',
    );
  });

  it('keeps a cut expression as it came', () => {
    expect(devtoolsCommandText({ expression: 'a'.repeat(5), resultPreview: '1' }, none)).toBe(
      '> aaaaa\n< 1',
    );
  });
});
