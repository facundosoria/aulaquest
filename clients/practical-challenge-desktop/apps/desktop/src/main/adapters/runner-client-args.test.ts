import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  canonicalAlias,
  defaultCommand,
  explicitCommand,
  inferKind,
  noDefaultCommandMessage,
  shapingAlias,
  withFrontendHost,
  withMavenRunDefaults,
} from '../../../../../images/ide/runner/tpi-run-args.mjs';

const imageFile = (name: string): string =>
  readFileSync(
    fileURLToPath(new URL(`../../../../../images/ide/runner/${name}`, import.meta.url)),
    'utf8',
  );

describe('tpi-run default command', () => {
  it('routes dotnet commands through the isolated alias with the correct run kind', () => {
    expect(defaultCommand('dotnet', ['test', 'visible/VisibleTests.csproj'])).toEqual([
      'dotnet',
      'test',
      'visible/VisibleTests.csproj',
    ]);
    expect(defaultCommand('dotnet', ['dotnet', 'build'])).toEqual(['dotnet', 'build']);
    expect(inferKind('dotnet', ['dotnet', 'test'])).toBe('TEST');
    expect(inferKind('dotnet', ['dotnet', 'run'])).toBe('RUN');
    expect(inferKind('dotnet', ['dotnet', 'restore'])).toBe('BUILD');
    expect(inferKind('dotnet', ['dotnet', 'build', 'test'])).toBe('BUILD');
    expect(inferKind('dotnet', ['other', 'test'])).toBe('BUILD');
    expect(imageFile('dotnet')).toContain('exec /usr/local/bin/tpi-run dotnet "$@"');
  });
  it('keeps Maven as it was: `mvn` unless the command starts with it', () => {
    expect(defaultCommand('maven', ['test'])).toEqual(['mvn', 'test']);
    expect(defaultCommand('maven', ['mvn', '-q', 'package'])).toEqual(['mvn', '-q', 'package']);
    expect(defaultCommand('maven', [])).toEqual(['mvn']);
    expect(defaultCommand('maven', ['java', '-version'])).toEqual(['mvn', 'java', '-version']);
  });

  it.each([
    ['spring-boot:run'],
    ['-q', 'spring-boot:run'],
    ['mvn', '-B', 'clean', 'spring-boot:run', '-DskipTests'],
  ])('infers RUN after Maven default expansion of %j', (...args) => {
    const command = defaultCommand('maven', args);
    expect(command).toEqual(args[0] === 'mvn' ? args : ['mvn', ...args]);
    expect(inferKind('maven', command ?? [])).toBe('RUN');
  });

  it.each([
    [['java', 'Main']],
    [['java', '-cp', 'target/classes', 'ar.edu.utn.Main', 'test']],
    [['mvn', 'exec:java', '-Dexec.mainClass=ar.edu.utn.Main']],
    [['mvn', '-q', 'exec:exec']],
    [['mvn', 'org.codehaus.mojo:exec-maven-plugin:3.1.0:java']],
  ])('infers RUN for a plain Java backend: %j', (command) => {
    expect(inferKind('maven', command)).toBe('RUN');
  });

  it('keeps BUILD and TEST for the rest of the Maven commands', () => {
    expect(inferKind('maven', ['mvn', 'package'])).toBe('BUILD');
    expect(inferKind('maven', ['mvn', 'test'])).toBe('TEST');
    expect(inferKind('maven', ['mvn', 'compile', 'exec:javadoc'])).toBe('BUILD');
    expect(inferKind('maven', ['mvn', 'dependency:exec'])).toBe('BUILD');
    expect(inferKind('maven', ['javac', 'Main.java'])).toBe('BUILD');
  });

  it('does not recognize Maven wrappers as shorthand executables', () => {
    expect(defaultCommand('maven', ['./mvnw', 'spring-boot:run'])).toEqual([
      'mvn',
      './mvnw',
      'spring-boot:run',
    ]);
  });

  it('runs npm for the node alias unless the command starts with a Node tool', () => {
    expect(defaultCommand('node', ['test'])).toEqual(['npm', 'test']);
    expect(defaultCommand('node', ['run', 'build'])).toEqual(['npm', 'run', 'build']);
    expect(defaultCommand('node', ['ci'])).toEqual(['npm', 'ci']);
    expect(defaultCommand('node', [])).toEqual(['npm']);
    expect(defaultCommand('node', ['npm', 'test'])).toEqual(['npm', 'test']);
    expect(defaultCommand('node', ['npx', 'vitest'])).toEqual(['npx', 'vitest']);
    expect(defaultCommand('node', ['node', 'app.js'])).toEqual(['node', 'app.js']);
  });

  it('has no default for any other alias, including names that exist on every object', () => {
    for (const alias of ['jdk', 'quick', 'constructor', '__proto__', 'toString']) {
      expect(defaultCommand(alias, ['x'])).toBeUndefined();
    }
  });
});

describe('tpi-run kind inference', () => {
  it.each([
    [['mvn', 'spring-boot:run'], 'RUN'],
    [['mvn', '-q', '-B', 'spring-boot:run'], 'RUN'],
    [['mvn', 'clean', 'spring-boot:run'], 'RUN'],
    [['mvn', '-DskipTests', 'spring-boot:run', '-Dspring-boot.run.profiles=dev'], 'RUN'],
    [['mvn', 'spring-boot:run', '-q', '-B'], 'RUN'],
    [['mvn', 'test'], 'TEST'],
    [['mvn', '-q', 'test', 'spring-boot:run'], 'TEST'],
    [['mvn', 'spring-boot:run', 'test'], 'TEST'],
    [['mvn', 'package'], 'BUILD'],
    [['mvn', '-B', 'clean', 'compile'], 'BUILD'],
    [['mvn', 'verify'], 'BUILD'],
    [['mvn'], 'BUILD'],
    [['mvn', 'spring-boot:stop'], 'BUILD'],
    [['mvn', 'spring-boot:run-extra'], 'BUILD'],
    [['mvn', '-Dgoal=spring-boot:run', 'package'], 'BUILD'],
    [['mvn', '-Dtest=ExampleTest', 'compile'], 'BUILD'],
    [['./mvnw', 'spring-boot:run'], 'BUILD'],
    [['mvnw', 'spring-boot:run'], 'BUILD'],
    [['mvnw.cmd', 'spring-boot:run'], 'BUILD'],
    [['java', 'spring-boot:run'], 'BUILD'],
  ] as const)('infers the kind of %j on the maven alias: %s', (command, kind) => {
    expect(inferKind('maven', command)).toBe(kind);
  });

  it('does not infer Maven RUN goals on unrelated aliases', () => {
    expect(inferKind('jdk', ['mvn', 'spring-boot:run'])).toBe('BUILD');
    expect(inferKind('node', ['mvn', 'spring-boot:run'])).toBe('BUILD');
    expect(inferKind('dotnet', ['mvn', 'spring-boot:run'])).toBe('BUILD');
  });

  it('keeps the rule every non-Node alias always had: TEST when an argument is `test`', () => {
    expect(inferKind('maven', ['mvn', 'test'])).toBe('TEST');
    expect(inferKind('maven', ['mvn', '-q', 'package'])).toBe('BUILD');
    expect(inferKind('maven', ['mvn', 'verify'])).toBe('BUILD');
    expect(inferKind('maven', ['sleep', '5'])).toBe('BUILD');
    expect(inferKind('maven', ['npm', 'test'])).toBe('TEST');
    expect(inferKind('jdk', ['java', '-version'])).toBe('BUILD');
  });

  it.each([
    [['npm', 'test'], 'TEST'],
    [['npm', 't'], 'TEST'],
    [['npm', '--silent', 'test'], 'TEST'],
    [['npm', 'test', '--', '--reporter=dot'], 'TEST'],
    [['npm', 'run', 'test'], 'TEST'],
    [['npm', 'run', 'test:unit'], 'TEST'],
    [['npm', 'run-script', 'test'], 'TEST'],
    [['npx', 'vitest'], 'TEST'],
    [['npx', 'vitest', 'run'], 'TEST'],
    [['npx', '--yes', 'vitest', 'run'], 'TEST'],
    [['npx', '-p', 'vitest@5', 'vitest'], 'TEST'],
    [['npx', 'jest'], 'TEST'],
    [['npm', 'exec', 'vitest'], 'TEST'],
    [['npm', 'exec', '--', 'vitest', 'run'], 'TEST'],
    [['node', '--test'], 'TEST'],
    [['npm', 'install'], 'BUILD'],
    [['npm', 'i', 'left-pad'], 'BUILD'],
    [['npm', 'ci'], 'BUILD'],
    [['npm', 'run', 'build'], 'BUILD'],
    [['npm', 'run', 'lint'], 'BUILD'],
    [['npm', 'run'], 'BUILD'],
    [['npm'], 'BUILD'],
    [['npx', 'tsc', '--noEmit'], 'BUILD'],
    [['node', 'app.js'], 'RUN'],
    [['node', '--env-file=.env', 'src/main.js'], 'RUN'],
    [['npm', 'start'], 'RUN'],
    [['npm', 'run', 'start'], 'RUN'],
    [['npm', 'run', 'dev'], 'RUN'],
    [['npx', 'tsx', 'src/main.ts'], 'RUN'],
    [['vitest', 'run'], 'TEST'],
    [['sleep', '5'], 'BUILD'],
  ] as const)('infers the kind of %j on the node alias: %s', (command, kind) => {
    expect(inferKind('node', command)).toBe(kind);
  });
});

describe('frontend host binding for `npx ng serve`', () => {
  it.each([
    [
      ['npx', 'ng', 'serve'],
      ['npx', 'ng', 'serve', '--host', '0.0.0.0'],
    ],
    [
      ['npx', '-y', 'ng', 'serve', '--port', '4201'],
      ['npx', '-y', 'ng', 'serve', '--port', '4201', '--host', '0.0.0.0'],
    ],
    [
      ['npx', 'ng', 'serve', '--host', 'localhost'],
      ['npx', 'ng', 'serve', '--host', 'localhost'],
    ],
    [
      ['npx', 'ng', 'serve', '--host=::'],
      ['npx', 'ng', 'serve', '--host=::'],
    ],
    [
      ['npx', 'ng', 'build'],
      ['npx', 'ng', 'build'],
    ],
    [
      ['npm', 'start'],
      ['npm', 'start'],
    ],
    [
      ['npx', 'vitest'],
      ['npx', 'vitest'],
    ],
  ])('rewrites %j to %j', (command, expected) => {
    expect(withFrontendHost('node', command)).toEqual(expected);
  });
  it('leaves other aliases alone', () => {
    expect(withFrontendHost('maven', ['npx', 'ng', 'serve'])).toEqual(['npx', 'ng', 'serve']);
  });
  it('is applied by tpi-run before the request is built', () => {
    expect(imageFile('tpi-run.mjs')).toContain('withFrontendHost(shaping, command)');
  });
});

describe('tpi-run wiring in the image', () => {
  it('has npm, npx and ng shims that go through `tpi-run node` and no shim for `node`', () => {
    expect(imageFile('npm')).toContain('exec /usr/local/bin/tpi-run node "$@"');
    expect(imageFile('npx')).toContain('exec /usr/local/bin/tpi-run node npx "$@"');
    expect(imageFile('ng')).toContain('exec /usr/local/bin/tpi-run node npx ng "$@"');
    const dockerfile = readFileSync(
      fileURLToPath(new URL('../../../../../images/ide/Dockerfile', import.meta.url)),
      'utf8',
    );
    expect(dockerfile).toContain('runner/npm /usr/local/bin/npm');
    expect(dockerfile).toContain('runner/npx /usr/local/bin/npx');
    expect(dockerfile).toContain('runner/ng /usr/local/bin/ng');
    expect(dockerfile).toContain('runner/tpi-run-args.mjs /opt/tpi/runner/tpi-run-args.mjs');
    expect(dockerfile).not.toMatch(/\/usr\/local\/bin\/node\b/);
  });

  it('has java, javac and jar shims over the Maven toolchain (no JDK in the IDE)', () => {
    const dockerfile = readFileSync(
      fileURLToPath(new URL('../../../../../images/ide/Dockerfile', import.meta.url)),
      'utf8',
    );
    for (const tool of ['java', 'javac', 'jar']) {
      expect(imageFile(tool)).toContain(`exec /usr/local/bin/tpi-run maven -- ${tool} "$@"`);
      expect(dockerfile).toContain(`runner/${tool} /usr/local/bin/${tool}`);
    }
    expect(explicitCommand('maven', ['java', '-cp', 'target/classes', 'Main'])).toEqual([
      'java',
      '-cp',
      'target/classes',
      'Main',
    ]);
  });

  it('pins the Java language server to its bundled JRE so the shims are never picked up', () => {
    const settings = readFileSync(
      fileURLToPath(new URL('../../../../../images/ide/machine-settings.json', import.meta.url)),
      'utf8',
    );
    const parsed = JSON.parse(settings) as Record<string, unknown>;
    expect(parsed['java.jdt.ls.java.home']).toContain('redhat.java/jre-current');
  });

  it('keeps the mvn shim untouched', () => {
    expect(imageFile('mvn')).toContain('exec /usr/local/bin/tpi-run maven "$@"');
  });
});

describe('tool names as aliases (BUG-V2-WA2-24)', () => {
  it('treats `mvn`, `npm` and `npx` as their toolchain, with the tool as the default command', () => {
    expect(canonicalAlias('mvn')).toBe('maven');
    expect(canonicalAlias('npm')).toBe('node');
    expect(canonicalAlias('npx')).toBe('node');
    expect(canonicalAlias('maven')).toBe('maven');
    expect(defaultCommand('mvn', ['-q', 'spring-boot:run'])).toEqual([
      'mvn',
      '-q',
      'spring-boot:run',
    ]);
    expect(defaultCommand('mvn', ['mvn', 'test'])).toEqual(['mvn', 'test']);
    expect(defaultCommand('npx', ['vitest', 'run'])).toEqual(['npx', 'vitest', 'run']);
    expect(defaultCommand('npm', ['test'])).toEqual(['npm', 'test']);
    expect(inferKind('mvn', ['mvn', 'spring-boot:run'])).toBe('RUN');
  });

  it('puts the tool before an option-only command after `--`', () => {
    expect(explicitCommand('mvn', ['-q', 'spring-boot:run'])).toEqual([
      'mvn',
      '-q',
      'spring-boot:run',
    ]);
    expect(explicitCommand('maven', ['-q', 'test'])).toEqual(['mvn', '-q', 'test']);
    expect(explicitCommand('maven', ['sleep', '5'])).toEqual(['sleep', '5']);
    expect(explicitCommand('gradle', ['-q'])).toEqual(['-q']);
  });

  it('suggests the correct form when an alias has no default command', () => {
    expect(defaultCommand('gradle', ['build'])).toBeUndefined();
    const message = noDefaultCommandMessage('gradle');
    expect(message).toContain('tpi-run maven spring-boot:run');
    expect(message).toContain('tpi-run gradle -- <command>');
    expect(message).toContain('maven, node, dotnet, mvn, npm, npx');
  });

  it('is wired in the client', () => {
    const client = imageFile('tpi-run.mjs');
    expect(client).toContain('canonicalAlias(typedAlias)');
    expect(client).toContain('noDefaultCommandMessage(typedAlias)');
  });
});

describe('Maven run goals skip the tests', () => {
  it.each([
    [
      ['mvn', 'spring-boot:run'],
      ['mvn', '-DskipTests', 'spring-boot:run'],
    ],
    [
      ['mvn', '-q', 'spring-boot:run'],
      ['mvn', '-DskipTests', '-q', 'spring-boot:run'],
    ],
    [
      ['mvn', 'exec:java'],
      ['mvn', '-DskipTests', 'exec:java'],
    ],
    [
      ['mvn', 'spring-boot:run', '-DskipTests'],
      ['mvn', 'spring-boot:run', '-DskipTests'],
    ],
    [
      ['mvn', '-Dmaven.test.skip=true', 'spring-boot:run'],
      ['mvn', '-Dmaven.test.skip=true', 'spring-boot:run'],
    ],
    [
      ['mvn', 'test', 'spring-boot:run'],
      ['mvn', 'test', 'spring-boot:run'],
    ],
    [
      ['mvn', 'package'],
      ['mvn', 'package'],
    ],
  ])('%j -> %j', (command, expected) => {
    expect(withMavenRunDefaults('maven', command)).toEqual(expected);
    expect(withMavenRunDefaults('mvn', command)).toEqual(expected);
  });

  it('leaves other toolchains alone and is applied by tpi-run', () => {
    expect(withMavenRunDefaults('node', ['npm', 'start'])).toEqual(['npm', 'start']);
    expect(imageFile('tpi-run.mjs')).toContain('withMavenRunDefaults(shaping,');
  });
});

describe('tpi-run <component id> -- <tool>: the tool decides, the id only names the component', () => {
  const shaped = (alias: string, command: string[]) =>
    shapingAlias(alias, { explicit: true, agent: true }, command);

  it('infers the kind from the command when the alias is a component id', () => {
    expect(
      inferKind(shaped('orders', ['mvn', 'spring-boot:run']), ['mvn', 'spring-boot:run']),
    ).toBe('RUN');
    expect(inferKind(shaped('orders', ['mvn', 'test']), ['mvn', 'test'])).toBe('TEST');
    expect(inferKind(shaped('web', ['npm', 'start']), ['npm', 'start'])).toBe('RUN');
    expect(inferKind(shaped('web', ['npm', 'test']), ['npm', 'test'])).toBe('TEST');
    expect(inferKind(shaped('api', ['dotnet', 'run']), ['dotnet', 'run'])).toBe('RUN');
    expect(inferKind(shaped('api', ['dotnet', 'build']), ['dotnet', 'build'])).toBe('BUILD');
  });

  it('skips the starter tests of a Spring Boot component and opens the Angular dev server', () => {
    const maven = shaped('orders', ['mvn', 'spring-boot:run']);
    expect(withMavenRunDefaults(maven, ['mvn', 'spring-boot:run'])).toEqual([
      'mvn',
      '-DskipTests',
      'spring-boot:run',
    ]);
    const node = shaped('web', ['npx', 'ng', 'serve']);
    expect(withFrontendHost(node, ['npx', 'ng', 'serve'])).toEqual([
      'npx',
      'ng',
      'serve',
      '--host',
      '0.0.0.0',
    ]);
  });

  it('never changes a profile alias', () => {
    const agent = { explicit: true, agent: true };
    expect(shapingAlias('maven', agent, ['mvn', 'test'])).toBe('maven');
    expect(shapingAlias('mvn', agent, ['mvn', 'test'])).toBe('maven');
    expect(shapingAlias('dotnet', agent, ['mvn', 'test'])).toBe('dotnet');
    expect(shapingAlias('orders', agent, ['cat', '.env'])).toBe('orders');
  });

  it('keeps v1 aliases and the student exactly as they were: only an assistant `--` run is shaped by its tool', () => {
    const command = ['mvn', 'spring-boot:run'];
    // The student, with or without `--`, and the assistant without `--`: the alias decides, as always.
    for (const from of [
      { explicit: true, agent: false },
      { explicit: false, agent: false },
      { explicit: false, agent: true },
    ]) {
      const alias = shapingAlias('jdk', from, command);
      expect(alias).toBe('jdk');
      expect(inferKind(alias, command)).toBe('BUILD');
      expect(withMavenRunDefaults(alias, command)).toEqual(command);
    }
    // The assistant with `--` (the component form): the tool decides.
    const alias = shapingAlias('jdk', { explicit: true, agent: true }, command);
    expect(inferKind(alias, command)).toBe('RUN');
    // Limitation, pinned: the client does not know the stack, so an assistant run `tpi-run jdk -- mvn ...`
    // in a v1 stack is shaped like a component of that tool.
    expect(alias).toBe('maven');
  });

  it('is wired in the client from the environment of the run', () => {
    const client = imageFile('tpi-run.mjs');
    expect(client).toContain('shapingAlias(');
    expect(client).toContain("explicit: tail[0] === '--'");
    expect(client).toContain("agent: process.env.TPI_LAUNCHED_BY === 'AGENT'");
  });
});
