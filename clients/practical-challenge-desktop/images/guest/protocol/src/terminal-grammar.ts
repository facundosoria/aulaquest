/**
 * Authoritative terminal command grammar parser and validator.
 * PLAN-TERMINAL-ACOTADA §3, §4, §9.
 */

export const MAX_TERMINAL_LINE_BYTES = 512;
export const MAX_TERMINAL_TOKENS = 16;
export const MAX_FQN_BYTES = 256;
export const MAX_METHOD_BYTES = 128;
export const MAX_PATH_BYTES = 1024;

export type TerminalErrorCode =
  'comando-no-permitido' | 'sintaxis-no-permitida' | 'argumento-invalido';

export type TerminalParseSuccess = {
  ok: true;
  command: string;
  subcommand?: string;
  args: Record<string, unknown>;
  argv: string[];
  canonical: string;
};

export type TerminalParseFailure = {
  ok: false;
  code: TerminalErrorCode;
  canonical: string;
};

export type TerminalParseResult = TerminalParseSuccess | TerminalParseFailure;

const FQN_REGEX = /^[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*)*$/;
const METHOD_REGEX = /^[A-Za-z_$][A-Za-z0-9_$]*$/;

const FORBIDDEN_METAS = new Set([
  '|',
  ';',
  '&',
  '>',
  '<',
  '`',
  '(',
  ')',
  '{',
  '}',
  '*',
  '?',
  '~',
  '\\',
  '"',
  '!',
]);

const TOP_LEVEL_WHITELIST = new Set([
  'help',
  'clear',
  'history',
  'tpi-run',
  'ls',
  'tree',
  'cat',
  'git',
  'mvn',
  'npm',
]);

const NPM_PACKAGE_SPEC =
  /^(@[a-z0-9~-][a-z0-9._~-]*\/)?[a-z0-9~-][a-z0-9._~-]*(@[A-Za-z0-9.^~=-]+)?$/;
const NPM_SCRIPT_NAME = /^[a-zA-Z0-9][a-zA-Z0-9:._-]{0,63}$/;

/**
 * Escapes non-printable, control, or bidi bytes in a raw line formatted as \xNN,
 * truncating to 512 bytes UTF-8 first.
 */
export function escapeRawLineForRejection(rawLine: string): string {
  const buf = Buffer.from(rawLine, 'utf8');
  const truncatedBuf = buf.subarray(0, MAX_TERMINAL_LINE_BYTES);

  let result = '';
  let i = 0;
  while (i < truncatedBuf.length) {
    const byte = truncatedBuf[i] ?? 0;

    // ASCII printable range: 0x20 (' ') to 0x7e ('~')
    if (byte >= 0x20 && byte <= 0x7e) {
      result += String.fromCharCode(byte);
      i++;
      continue;
    }

    // Check if it's UTF-8 sequence for bidi characters
    // U+202A - U+202E: E2 80 AA - E2 80 AE
    // U+2066 - U+2069: E2 81 A6 - E2 81 A9
    if (byte === 0xe2 && i + 2 < truncatedBuf.length) {
      const b2 = truncatedBuf[i + 1] ?? 0;
      const b3 = truncatedBuf[i + 2] ?? 0;
      if ((b2 === 0x80 && b3 >= 0xaa && b3 <= 0xae) || (b2 === 0x81 && b3 >= 0xa6 && b3 <= 0xa9)) {
        result += `\\x${byte.toString(16).padStart(2, '0')}\\x${b2.toString(16).padStart(2, '0')}\\x${b3.toString(16).padStart(2, '0')}`;
        i += 3;
        continue;
      }
    }

    // Control characters (C0, DEL, C1) or other invalid byte
    result += `\\x${byte.toString(16).padStart(2, '0')}`;
    i++;
  }

  return result;
}

/**
 * Validates a relative workspace path:
 * - max 1024 bytes
 * - not absolute
 * - no '..' traversing outside root
 * - no '\0'
 * - no '.git', 'lost+found', or '.tpi-provisioned' segments
 */
function validateWorkspaceRelativePath(p: string): boolean {
  const buf = Buffer.from(p, 'utf8');
  if (buf.length === 0 || buf.length > MAX_PATH_BYTES) {
    return false;
  }
  if (p.startsWith('/') || p.includes('\\') || p.includes('\0')) {
    return false;
  }
  // Check traversal
  const segments = p.split('/');
  let depth = 0;
  for (const seg of segments) {
    if (seg === '' || seg === '.') {
      continue;
    }
    if (seg === '..') {
      depth--;
      if (depth < 0) return false;
      continue;
    }
    if (seg === '.git' || seg === 'lost+found' || seg === '.tpi-provisioned') {
      return false;
    }
    depth++;
  }
  return true;
}

interface Token {
  raw: string; // original token representation (e.g. "'foo bar'" or "foo")
  value: string; // unquoted string value
  quoted: boolean;
}

/**
 * Pure parser and validator of terminal command lines.
 */
export function parseTerminalLine(line: string): TerminalParseResult {
  const lineBuf = Buffer.from(line, 'utf8');
  if (lineBuf.length > MAX_TERMINAL_LINE_BYTES) {
    return {
      ok: false,
      code: 'sintaxis-no-permitida',
      canonical: escapeRawLineForRejection(line),
    };
  }

  // Install accepts npm's bounded package-spec alphabet as a single argv item.
  // No shell is involved; every character is checked before it reaches the runner.
  if (/^(?:tpi-run +install|npm +install)(?: +|$)/.test(line)) {
    const parts = line.trim().split(/ +/);
    const npmAlias = parts[0] === 'npm';
    const flag = !npmAlias && parts[2] === '--toolchain';
    const toolchain = flag ? parts[3] : undefined;
    const spec = parts[flag ? 4 : 2];
    if (
      (flag && toolchain !== 'node') ||
      (npmAlias && spec === undefined) ||
      parts.length > (flag ? 5 : 3) ||
      (spec !== undefined && !NPM_PACKAGE_SPEC.test(spec)) ||
      parts.length > MAX_TERMINAL_TOKENS
    ) {
      return { ok: false, code: 'argumento-invalido', canonical: escapeRawLineForRejection(line) };
    }
    const argv = npmAlias
      ? ['npm', 'install', ...(spec ? [spec] : [])]
      : ['tpi-run', 'install', ...(flag ? ['--toolchain', 'node'] : []), ...(spec ? [spec] : [])];
    return {
      ok: true,
      command: npmAlias ? 'npm' : 'tpi-run',
      subcommand: 'install',
      args: { ...(flag || npmAlias ? { toolchain: 'node' } : {}), ...(spec ? { spec } : {}) },
      argv,
      canonical: argv.join(' '),
    };
  }

  // Pre-scan for forbidden characters:
  // Control characters (C0, C1, DEL), tabs, \r, \n, forbidden metacharacters, and bidi chars
  for (let i = 0; i < line.length; i++) {
    const ch = line[i] ?? '';
    const code = line.charCodeAt(i);

    // C0 controls, DEL (0x7f)
    if (code <= 0x1f || code === 0x7f) {
      return {
        ok: false,
        code: 'sintaxis-no-permitida',
        canonical: escapeRawLineForRejection(line),
      };
    }

    // C1 controls: 0x80 - 0x9f
    if (code >= 0x80 && code <= 0x9f) {
      return {
        ok: false,
        code: 'sintaxis-no-permitida',
        canonical: escapeRawLineForRejection(line),
      };
    }

    // Bidi characters (U+202A–U+202E, U+2066–U+2069)
    if ((code >= 0x202a && code <= 0x202e) || (code >= 0x2066 && code <= 0x2069)) {
      return {
        ok: false,
        code: 'sintaxis-no-permitida',
        canonical: escapeRawLineForRejection(line),
      };
    }

    // Forbidden metacharacters
    if (FORBIDDEN_METAS.has(ch)) {
      return {
        ok: false,
        code: 'sintaxis-no-permitida',
        canonical: escapeRawLineForRejection(line),
      };
    }
  }

  // Tokenize
  const tokens: Token[] = [];
  let idx = 0;
  const len = line.length;

  while (idx < len) {
    // Skip spaces
    while (idx < len && line[idx] === ' ') {
      idx++;
    }
    if (idx >= len) break;

    const char = line[idx] ?? '';
    if (char === "'") {
      // Quoted token
      idx++; // skip open quote
      let value = '';
      let closed = false;
      while (idx < len) {
        const curr = line[idx] ?? '';
        if (curr === "'") {
          closed = true;
          idx++;
          break;
        }
        value += curr;
        idx++;
      }
      if (!closed || value.length === 0) {
        return {
          ok: false,
          code: 'sintaxis-no-permitida',
          canonical: escapeRawLineForRejection(line),
        };
      }
      tokens.push({
        raw: `'${value}'`,
        value,
        quoted: true,
      });
    } else {
      // Bare token
      let value = '';
      while (idx < len && line[idx] !== ' ') {
        const c = line[idx] ?? '';
        if (c === "'") {
          // Mixed quotes not allowed
          return {
            ok: false,
            code: 'sintaxis-no-permitida',
            canonical: escapeRawLineForRejection(line),
          };
        }
        value += c;
        idx++;
      }

      tokens.push({
        raw: value,
        value,
        quoted: false,
      });
    }
  }

  if (tokens.length === 0) {
    return {
      ok: false,
      code: 'sintaxis-no-permitida',
      canonical: escapeRawLineForRejection(line),
    };
  }

  if (tokens.length > MAX_TERMINAL_TOKENS) {
    return {
      ok: false,
      code: 'sintaxis-no-permitida',
      canonical: escapeRawLineForRejection(line),
    };
  }

  // Validate bare tokens against bare regex:
  // bare := 1*( ALNUM / "." / "_" / "-" / "/" / "#" / "=" / "$" / letra-unicode )
  for (const [index, token] of tokens.entries()) {
    if (!token.quoted) {
      const npmScript = tokens[0]?.value === 'npm' && tokens[1]?.value === 'run' && index === 2;
      if (!(npmScript ? /^[A-Za-z0-9:._-]+$/ : /^[\p{L}\p{N}._/#=$-]+$/u).test(token.value)) {
        return {
          ok: false,
          code: 'sintaxis-no-permitida',
          canonical: escapeRawLineForRejection(line),
        };
      }
    }
  }

  const firstToken = tokens[0];
  if (!firstToken || firstToken.quoted || !/^[a-z-]+$/.test(firstToken.value)) {
    return {
      ok: false,
      code: 'comando-no-permitido',
      canonical: escapeRawLineForRejection(line),
    };
  }

  const rootCommand = firstToken.value;
  if (!TOP_LEVEL_WHITELIST.has(rootCommand)) {
    return {
      ok: false,
      code: 'comando-no-permitido',
      canonical: escapeRawLineForRejection(line),
    };
  }

  // Parse according to whitelist grammar (§3)
  return validateCommandSemantics(rootCommand, tokens, line);
}

function formatCanonical(tokens: { quoted: boolean; value: string }[]): string {
  return tokens
    .map((t) => (t.quoted || t.value.includes(' ') ? `'${t.value}'` : t.value))
    .join(' ');
}

function validateCommandSemantics(
  command: string,
  tokens: Token[],
  originalLine: string,
): TerminalParseResult {
  const rejection = (code: TerminalErrorCode): TerminalParseFailure => ({
    ok: false,
    code,
    canonical: escapeRawLineForRejection(originalLine),
  });

  switch (command) {
    case 'mvn': {
      const values = tokens.slice(1).map((token) => token.value);
      if (tokens.slice(1).some((token) => token.quoted)) return rejection('argumento-invalido');
      const quiet = values.includes('-q');
      const testOption = values.find((value) => value.startsWith('-Dtest='));
      const goals = values.filter((value) => !value.startsWith('-'));
      if (
        values.filter((value) => value === '-q').length > 1 ||
        values.filter((value) => value.startsWith('-Dtest=')).length > 1 ||
        values.some(
          (value) => value.startsWith('-') && value !== '-q' && !value.startsWith('-Dtest='),
        ) ||
        goals.length === 0 ||
        goals.length > 2 ||
        goals.some((goal) => !['clean', 'compile', 'test', 'package'].includes(goal)) ||
        (goals.length === 2 && (goals[0] !== 'clean' || goals[1] === 'clean')) ||
        (testOption !== undefined &&
          (!goals.includes('test') ||
            !FQN_REGEX.test(testOption.slice(7)) ||
            Buffer.byteLength(testOption.slice(7)) > MAX_FQN_BYTES))
      )
        return rejection('argumento-invalido');
      const subcommand = goals.includes('test') ? 'test' : 'build';
      return {
        ok: true,
        command,
        subcommand,
        args: {
          toolchain: 'maven',
          goals,
          quiet,
          ...(testOption ? { class: testOption.slice(7) } : {}),
        },
        argv: ['mvn', ...values],
        canonical: ['mvn', ...values].join(' '),
      };
    }

    case 'npm': {
      const sub = tokens[1]?.value;
      const script = tokens[2]?.value;
      if (tokens.slice(1).some((token) => token.quoted)) return rejection('argumento-invalido');
      if ((sub === 'test' || sub === 'start' || sub === 'ci') && tokens.length === 2) {
        return {
          ok: true,
          command,
          subcommand: sub === 'start' ? 'run' : sub === 'ci' ? 'install' : 'test',
          args: { toolchain: 'node', ...(sub === 'ci' ? { ci: true } : {}) },
          argv: ['npm', sub],
          canonical: `npm ${sub}`,
        };
      }
      if (
        sub === 'run' &&
        tokens.length === 3 &&
        script &&
        NPM_SCRIPT_NAME.test(script) &&
        !['preinstall', 'install', 'postinstall'].includes(script)
      ) {
        return {
          ok: true,
          command,
          subcommand: script === 'start' ? 'run' : script === 'test' ? 'test' : 'build',
          args: { toolchain: 'node', script },
          argv: ['npm', 'run', script],
          canonical: `npm run ${script}`,
        };
      }
      return rejection('argumento-invalido');
    }
    case 'help': {
      if (tokens.length === 1) {
        return {
          ok: true,
          command: 'help',
          args: {},
          argv: ['help'],
          canonical: 'help',
        };
      }
      if (tokens.length === 2) {
        const sub = tokens[1];
        if (!sub || sub.quoted || !TOP_LEVEL_WHITELIST.has(sub.value)) {
          return rejection('argumento-invalido');
        }
        return {
          ok: true,
          command: 'help',
          args: { command: sub.value },
          argv: ['help', sub.value],
          canonical: `help ${sub.value}`,
        };
      }
      return rejection('argumento-invalido');
    }

    case 'clear':
    case 'history': {
      if (tokens.length !== 1) {
        return rejection('argumento-invalido');
      }
      return {
        ok: true,
        command,
        args: {},
        argv: [command],
        canonical: command,
      };
    }

    case 'tpi-run': {
      const sub = tokens[1]?.value;
      if (sub !== 'build' && sub !== 'test' && sub !== 'run')
        return rejection('argumento-invalido');
      let toolchain: 'maven' | 'node' | undefined;
      let fqn: string | undefined;
      let method: string | undefined;
      const seen = new Set<string>();
      for (let i = 2; i < tokens.length;) {
        const flag = tokens[i]?.value;
        const value = tokens[i + 1]?.value;
        if (
          !flag ||
          !value ||
          seen.has(flag) ||
          !['--toolchain', '--class', '--method'].includes(flag)
        )
          return rejection('argumento-invalido');
        seen.add(flag);
        if (flag === '--toolchain') {
          if (value !== 'maven' && value !== 'node') return rejection('argumento-invalido');
          toolchain = value;
        } else if (flag === '--class') {
          if (sub !== 'test' || Buffer.byteLength(value) > MAX_FQN_BYTES || !FQN_REGEX.test(value))
            return rejection('argumento-invalido');
          fqn = value;
        } else {
          if (
            sub !== 'test' ||
            Buffer.byteLength(value) > MAX_METHOD_BYTES ||
            !METHOD_REGEX.test(value)
          )
            return rejection('argumento-invalido');
          method = value;
        }
        i += 2;
      }
      if ((method && !fqn) || (toolchain === 'node' && (fqn || method)))
        return rejection('argumento-invalido');
      const argv = ['tpi-run', sub];
      const args: Record<string, unknown> = {};
      if (toolchain) {
        argv.push('--toolchain', toolchain);
        args['toolchain'] = toolchain;
      }
      if (fqn) {
        argv.push('--class', fqn);
        args['class'] = fqn;
      }
      if (method) {
        argv.push('--method', method);
        args['method'] = method;
      }
      return {
        ok: true,
        command: 'tpi-run',
        subcommand: sub,
        args,
        argv,
        canonical: argv.join(' '),
      };
    }

    case 'ls': {
      if (tokens.length === 1) {
        return {
          ok: true,
          command: 'ls',
          args: {},
          argv: ['ls'],
          canonical: 'ls',
        };
      }
      if (tokens.length === 2) {
        const pathTok = tokens[1];
        if (!pathTok || pathTok.value.startsWith('-')) {
          return rejection('argumento-invalido');
        }
        if (!validateWorkspaceRelativePath(pathTok.value)) {
          return rejection('argumento-invalido');
        }
        return {
          ok: true,
          command: 'ls',
          args: { path: pathTok.value },
          argv: ['ls', pathTok.value],
          canonical: formatCanonical([{ quoted: false, value: 'ls' }, pathTok]),
        };
      }
      return rejection('argumento-invalido');
    }

    case 'tree': {
      let pathVal: string | undefined;
      let pathTok: Token | undefined;
      let depth = 3;
      const seenFlags = new Set<string>();

      let i = 1;
      while (i < tokens.length) {
        const tok = tokens[i];
        if (!tok) return rejection('argumento-invalido');

        if (tok.value.startsWith('-')) {
          if (tok.value === '--depth') {
            if (seenFlags.has('--depth')) return rejection('argumento-invalido');
            seenFlags.add('--depth');
            if (i + 1 >= tokens.length) return rejection('argumento-invalido');
            const dStr = tokens[i + 1]?.value;
            if (!dStr || !/^[1-5]$/.test(dStr)) {
              return rejection('argumento-invalido');
            }
            depth = parseInt(dStr, 10);
            i += 2;
          } else {
            return rejection('argumento-invalido');
          }
        } else {
          if (pathVal !== undefined) {
            return rejection('argumento-invalido');
          }
          if (!validateWorkspaceRelativePath(tok.value)) {
            return rejection('argumento-invalido');
          }
          pathVal = tok.value;
          pathTok = tok;
          i++;
        }
      }

      const args: Record<string, unknown> = {};
      const canonicalTokens: { quoted: boolean; value: string }[] = [
        { quoted: false, value: 'tree' },
      ];
      const argv = ['tree'];

      if (pathVal !== undefined && pathTok) {
        args['path'] = pathVal;
        canonicalTokens.push(pathTok);
        argv.push(pathVal);
      }
      if (seenFlags.has('--depth')) {
        args['depth'] = depth;
        canonicalTokens.push({ quoted: false, value: '--depth' });
        canonicalTokens.push({ quoted: false, value: depth.toString() });
        argv.push('--depth', depth.toString());
      } else {
        args['depth'] = 3;
      }

      return {
        ok: true,
        command: 'tree',
        args,
        argv,
        canonical: formatCanonical(canonicalTokens),
      };
    }

    case 'cat': {
      if (tokens.length !== 2) {
        return rejection('argumento-invalido');
      }
      const fileTok = tokens[1];
      if (!fileTok || fileTok.value.startsWith('-')) {
        return rejection('argumento-invalido');
      }
      if (!validateWorkspaceRelativePath(fileTok.value)) {
        return rejection('argumento-invalido');
      }
      return {
        ok: true,
        command: 'cat',
        args: { path: fileTok.value },
        argv: ['cat', fileTok.value],
        canonical: formatCanonical([{ quoted: false, value: 'cat' }, fileTok]),
      };
    }

    case 'git': {
      if (tokens.length < 2) {
        return rejection('argumento-invalido');
      }
      const sub = tokens[1]?.value;
      if (sub === 'status') {
        if (tokens.length !== 2) {
          return rejection('argumento-invalido');
        }
        return {
          ok: true,
          command: 'git',
          subcommand: 'status',
          args: {},
          argv: ['git', 'status'],
          canonical: 'git status',
        };
      }
      if (sub === 'commit') {
        if (tokens.length !== 2) {
          return rejection('argumento-invalido');
        }
        return {
          ok: true,
          command: 'git',
          subcommand: 'commit',
          args: {},
          argv: ['git', 'commit'],
          canonical: 'git commit',
        };
      }
      if (sub === 'diff') {
        if (tokens.length === 2) {
          return {
            ok: true,
            command: 'git',
            subcommand: 'diff',
            args: {},
            argv: ['git', 'diff'],
            canonical: 'git diff',
          };
        }
        if (tokens.length === 3) {
          const pathTok = tokens[2];
          if (!pathTok || pathTok.value.startsWith('-')) {
            return rejection('argumento-invalido');
          }
          if (!validateWorkspaceRelativePath(pathTok.value)) {
            return rejection('argumento-invalido');
          }
          return {
            ok: true,
            command: 'git',
            subcommand: 'diff',
            args: { path: pathTok.value },
            argv: ['git', 'diff', pathTok.value],
            canonical: formatCanonical([
              { quoted: false, value: 'git' },
              { quoted: false, value: 'diff' },
              pathTok,
            ]),
          };
        }
        return rejection('argumento-invalido');
      }
      if (sub === 'log') {
        if (tokens.length === 2) {
          return {
            ok: true,
            command: 'git',
            subcommand: 'log',
            args: { n: 10 },
            argv: ['git', 'log'],
            canonical: 'git log',
          };
        }
        if (tokens.length === 4) {
          if (tokens[2]?.value !== '-n') {
            return rejection('argumento-invalido');
          }
          const numStr = tokens[3]?.value;
          if (!numStr || !/^[1-9][0-9]?$/.test(numStr)) {
            return rejection('argumento-invalido');
          }
          const parsed = parseInt(numStr, 10);
          if (parsed < 1 || parsed > 50) {
            return rejection('argumento-invalido');
          }

          return {
            ok: true,
            command: 'git',
            subcommand: 'log',
            args: { n: parsed },
            argv: ['git', 'log', '-n', numStr],
            canonical: `git log -n ${numStr}`,
          };
        }
        return rejection('argumento-invalido');
      }

      return rejection('argumento-invalido');
    }

    default:
      return rejection('comando-no-permitido');
  }
}
