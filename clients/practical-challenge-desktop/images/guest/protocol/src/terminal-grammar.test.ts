import { describe, it, expect } from 'vitest';
import cases from '../terminal-grammar.cases.json';
import { parseTerminalLine, escapeRawLineForRejection } from './terminal-grammar';

describe('Terminal Grammar Parser & Validator (PLAN §3, §4, §9)', () => {
  describe('Maven and npm aliases', () => {
    it.each([
      ['mvn compile', 'build', 'maven'],
      ['mvn test', 'test', 'maven'],
      ['mvn -q clean package', 'build', 'maven'],
      ['mvn clean test -Dtest=com.example.MyTest', 'test', 'maven'],
      ['npm test', 'test', 'node'],
      ['npm start', 'run', 'node'],
      ['npm run build:app', 'build', 'node'],
      ['npm ci', 'install', 'node'],
      ['npm install @types/node@^22', 'install', 'node'],
    ])('accepts %s', (line, subcommand, toolchain) => {
      expect(parseTerminalLine(line)).toMatchObject({ ok: true, subcommand, args: { toolchain } });
    });

    it.each([
      'mvn exec:java',
      'mvn org.codehaus:plugin:run',
      'mvn test -DskipTests',
      'mvn -Dtest=../../Other test',
      'mvn clean clean',
      'mvn package test',
      'mvn test -Dtest=Foo#bar',
      'mvn -q -q test',
      'npm exec foo',
      'npm config get registry',
      'npm publish',
      'npm run ../bad',
      'npm run preinstall',
      'npm run build -- --flag',
      'npm install',
      'npm install lodash --prefix /tmp',
      'npm install pkg@1|cat',
      'npm test; cat /etc/passwd',
      'npm run $(id)',
      'npx vitest',
    ])('rejects %s', (line) => {
      expect(parseTerminalLine(line).ok).toBe(false);
    });
  });
  describe('tpi-run run grammar', () => {
    it('accepts run without arguments and rejects extra arguments or unknown subcommands', () => {
      expect(parseTerminalLine('tpi-run run')).toMatchObject({
        ok: true,
        subcommand: 'run',
        argv: ['tpi-run', 'run'],
      });
      expect(parseTerminalLine('tpi-run run x')).toMatchObject({
        ok: false,
        code: 'argumento-invalido',
      });
      expect(parseTerminalLine('tpi-run unknown')).toMatchObject({
        ok: false,
        code: 'argumento-invalido',
      });
    });
  });

  describe('canonical rejection escaping', () => {
    it('escapes control characters and non-printable bytes into \\xNN', () => {
      expect(escapeRawLineForRejection('hello\x00world')).toBe('hello\\x00world');
      expect(escapeRawLineForRejection('cat \u202epom.xml')).toBe('cat \\xe2\\x80\\xaepom.xml');
    });

    it('truncates line to 512 bytes before escaping', () => {
      const longInput = 'a'.repeat(600);
      const escaped = escapeRawLineForRejection(longInput);
      expect(escaped).toBe('a'.repeat(512));
    });
  });

  describe('shared test cases (terminal-grammar.cases.json)', () => {
    for (const testCase of cases) {
      it(testCase.description, () => {
        const result = parseTerminalLine(testCase.input);
        expect(result).toEqual(testCase.expected);
      });
    }
  });

  describe('additional syntax & grammar edge cases', () => {
    it('rejects forbidden characters like backticks, ampersand, quotes, etc.', () => {
      const forbiddenChars = [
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
      ];
      for (const ch of forbiddenChars) {
        const res = parseTerminalLine(`ls ${ch}`);
        expect(res.ok).toBe(false);
        if (!res.ok) {
          expect(res.code).toBe('sintaxis-no-permitida');
        }
      }
    });

    it('rejects tabs, carriage returns, and newlines', () => {
      expect(parseTerminalLine('ls\tfoo')).toEqual({
        ok: false,
        code: 'sintaxis-no-permitida',
        canonical: 'ls\\x09foo',
      });
      expect(parseTerminalLine('ls\nfoo')).toEqual({
        ok: false,
        code: 'sintaxis-no-permitida',
        canonical: 'ls\\x0afoo',
      });
      expect(parseTerminalLine('ls\rfoo')).toEqual({
        ok: false,
        code: 'sintaxis-no-permitida',
        canonical: 'ls\\x0dfoo',
      });
    });

    it('rejects empty input or whitespace only as syntax error or command error', () => {
      const resEmpty = parseTerminalLine('');
      expect(resEmpty.ok).toBe(false);
      if (!resEmpty.ok) {
        expect(resEmpty.code).toBe('sintaxis-no-permitida');
      }

      const resWs = parseTerminalLine('   ');
      expect(resWs.ok).toBe(false);
      if (!resWs.ok) {
        expect(resWs.code).toBe('sintaxis-no-permitida');
      }
    });

    it('validates tree with default depth 3 and optional path', () => {
      const res = parseTerminalLine('tree');
      expect(res).toEqual({
        ok: true,
        command: 'tree',
        args: { depth: 3 },
        argv: ['tree'],
        canonical: 'tree',
      });
    });

    it('rejects tree with invalid depth outside 1..5', () => {
      expect(parseTerminalLine('tree --depth 0')).toEqual({
        ok: false,
        code: 'argumento-invalido',
        canonical: 'tree --depth 0',
      });
      expect(parseTerminalLine('tree --depth 6')).toEqual({
        ok: false,
        code: 'argumento-invalido',
        canonical: 'tree --depth 6',
      });
      expect(parseTerminalLine('tree --depth abc')).toEqual({
        ok: false,
        code: 'argumento-invalido',
        canonical: 'tree --depth abc',
      });
    });

    it('validates git commit with no arguments', () => {
      const res = parseTerminalLine('git commit');
      expect(res).toEqual({
        ok: true,
        command: 'git',
        subcommand: 'commit',
        args: {},
        argv: ['git', 'commit'],
        canonical: 'git commit',
      });
    });

    it('rejects git commit with any arguments', () => {
      expect(parseTerminalLine("git commit -m 'msg'")).toEqual({
        ok: false,
        code: 'argumento-invalido',
        canonical: "git commit -m 'msg'",
      });
      expect(parseTerminalLine('git commit --amend')).toEqual({
        ok: false,
        code: 'argumento-invalido',
        canonical: 'git commit --amend',
      });
    });

    it('validates git log with default limit 10', () => {
      const res = parseTerminalLine('git log');
      expect(res).toEqual({
        ok: true,
        command: 'git',
        subcommand: 'log',
        args: { n: 10 },
        argv: ['git', 'log'],
        canonical: 'git log',
      });
    });

    it('rejects git log with invalid limit outside 1..50', () => {
      expect(parseTerminalLine('git log -n 0')).toEqual({
        ok: false,
        code: 'argumento-invalido',
        canonical: 'git log -n 0',
      });
      expect(parseTerminalLine('git log -n 51')).toEqual({
        ok: false,
        code: 'argumento-invalido',
        canonical: 'git log -n 51',
      });
    });

    it('rejects cat without path argument', () => {
      expect(parseTerminalLine('cat')).toEqual({
        ok: false,
        code: 'argumento-invalido',
        canonical: 'cat',
      });
    });

    it('validates FQN with inner classes ($)', () => {
      const res = parseTerminalLine('tpi-run test --class com.example.MyClass$Inner');
      expect(res).toEqual({
        ok: true,
        command: 'tpi-run',
        subcommand: 'test',
        args: { class: 'com.example.MyClass$Inner' },
        argv: ['tpi-run', 'test', '--class', 'com.example.MyClass$Inner'],
        canonical: 'tpi-run test --class com.example.MyClass$Inner',
      });
    });

    it('normalizes redundant spaces in valid command', () => {
      const res = parseTerminalLine('  git    log   -n   5   ');
      expect(res).toEqual({
        ok: true,
        command: 'git',
        subcommand: 'log',
        args: { n: 5 },
        argv: ['git', 'log', '-n', '5'],
        canonical: 'git log -n 5',
      });
    });
  });
});
