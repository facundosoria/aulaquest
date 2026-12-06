// What `tpi-run` makes of its arguments: the command an alias runs when none is named and the `kind`
// of a run when `--kind` is absent. Pure functions with no I/O, split from `tpi-run.mjs` (which talks
// to the bridge as soon as it is imported) so that they can be unit tested.
//
// The `kind` is advisory: the student can always pass `--kind`, or write any frame to the socket. The
// app validates it against the kinds the stack allows for the alias (RUN-002) and the frames keep the
// same format whatever the toolchain.

/**
 * Per alias: the executable it runs when the command does not start with a tool of its own, and the
 * tools that count as "starting with a tool". `tpi-run maven test` runs `mvn test`; `tpi-run node
 * test` runs `npm test`, while `tpi-run node node app.js` runs exactly `node app.js`.
 */
const TOOLS = {
  maven: { default: 'mvn', known: ['mvn'] },
  node: { default: 'npm', known: ['npm', 'npx', 'node'] },
  dotnet: { default: 'dotnet', known: ['dotnet'] },
};

/** Test runners that `npx` or `npm exec` start by name. */
const TEST_RUNNERS = ['vitest', 'jest', 'mocha', 'ava'];
/** `npm test` has aliases; `npm run` too. */
const NPM_TEST = ['test', 't', 'tst'];
const NPM_RUN = ['run', 'run-script', 'rum', 'urn'];
const NPM_EXEC = ['exec', 'x'];

/**
 * The tool names students type where the toolchain alias goes (`tpi-run mvn test`): each one is the
 * same toolchain as its alias, and the tool itself is the default command.
 */
const TOOL_ALIASES = { mvn: 'maven', npm: 'node', npx: 'node' };

/** The toolchain alias a typed alias stands for: `mvn` is `maven`, `npm` and `npx` are `node`. */
export function canonicalAlias(alias) {
  return Object.hasOwn(TOOL_ALIASES, alias) ? TOOL_ALIASES[alias] : alias;
}

const TOOL_PROFILE = { mvn: 'maven', npm: 'node', npx: 'node', node: 'node', dotnet: 'dotnet' };

/**
 * The profile alias to shape a run with when the assistant writes `tpi-run <id> -- <command>` and `<id>` is
 * not a profile alias: a component of a v2 stack is addressed by its id, which says nothing about the tool,
 * so the tool of the command does. The client cannot tell a component id from a v1 alias (`jdk`), so the
 * rule is tied to who asks, not to the alias: only a run of the assistant (`TPI_LAUNCHED_BY=AGENT`, which
 * could not use `--` before) is shaped by its tool. A student's `tpi-run jdk -- mvn ...`, a typed profile
 * alias (`maven`, `mvn`, `node`, ...) and any form without `--` keep deciding as they always did. The
 * command is not changed; only `inferKind`, `withMavenRunDefaults` and `withFrontendHost` get the profile.
 */
export function shapingAlias(typedAlias, { explicit, agent }, command) {
  if (!explicit || !agent) return canonicalAlias(typedAlias);
  if (Object.hasOwn(TOOLS, canonicalAlias(typedAlias))) return canonicalAlias(typedAlias);
  const tool = command[0];
  return Object.hasOwn(TOOL_PROFILE, tool) ? TOOL_PROFILE[tool] : canonicalAlias(typedAlias);
}

/** The command `tpi-run <alias> <args...>` runs, or `undefined` when the alias has no default tool. */
export function defaultCommand(alias, args) {
  if (Object.hasOwn(TOOL_ALIASES, alias)) {
    return args[0] === alias ? args : [alias, ...args];
  }
  if (!Object.hasOwn(TOOLS, alias)) return undefined;
  const tools = TOOLS[alias];
  return tools.known.includes(args[0]) ? args : [tools.default, ...args];
}

/**
 * The command written after `--`. It is exact, except that one that starts with an option (`-- -q
 * spring-boot:run`) can only be the arguments of the tool of the alias, so the tool goes in front.
 */
export function explicitCommand(alias, command) {
  if (command.length === 0 || !command[0].startsWith('-')) return command;
  const tool = Object.hasOwn(TOOL_ALIASES, alias) ? alias : TOOLS[canonicalAlias(alias)]?.default;
  return tool === undefined ? command : [tool, ...command];
}

/** The line `tpi-run` prints when an alias has no default command. */
export function noDefaultCommandMessage(alias) {
  const known = [...Object.keys(TOOLS), ...Object.keys(TOOL_ALIASES)].join(', ');
  return (
    `no default command for "${alias}"; use one of the toolchains (${known}), for example ` +
    '"tpi-run maven spring-boot:run" or "tpi-run mvn test", or write the exact command after "--": ' +
    `tpi-run ${alias} -- <command>`
  );
}

/** The first argument that is not an option (`npm --silent test` is `test`). */
function firstWord(args) {
  return args.find((arg) => !arg.startsWith('-'));
}

/** `npx -y vitest run` and `npx --package=x -- tool` start `vitest` / `tool`. */
function npxTarget(args) {
  const rest = [];
  for (let i = 0; i < args.length; i += 1) {
    const arg = args[i];
    if (arg === '--') {
      rest.push(...args.slice(i + 1));
      break;
    }
    if (arg === '-p' || arg === '--package' || arg === '-c' || arg === '--call') i += 1;
    else if (!arg.startsWith('-')) {
      rest.push(...args.slice(i));
      break;
    }
  }
  return rest;
}

function npmScriptKind(script) {
  if (script === undefined) return 'BUILD';
  if (script === 'test' || script.startsWith('test:')) return 'TEST';
  if (script === 'start' || script === 'dev' || script === 'serve') return 'RUN';
  return 'BUILD';
}

function npmKind(args) {
  const word = firstWord(args);
  if (NPM_TEST.includes(word)) return 'TEST';
  if (word === 'start') return 'RUN';
  if (NPM_RUN.includes(word)) return npmScriptKind(firstWord(args.slice(args.indexOf(word) + 1)));
  if (NPM_EXEC.includes(word)) return npxKind(args.slice(args.indexOf(word) + 1));
  return 'BUILD';
}

function npxKind(args, angularServe = false) {
  const [target, action] = npxTarget(args);
  if (angularServe && target === 'ng' && action === 'serve') return 'RUN';
  if (TEST_RUNNERS.includes(target)) return 'TEST';
  if (target === 'tsx' || target === 'ts-node') return 'RUN';
  return 'BUILD';
}

/**
 * Angular's dev server binds loopback inside the toolchain container, which the host cannot reach
 * through the published port. `npx ng serve` therefore gets `--host 0.0.0.0` unless the student
 * already chose a host (`--host x`, `--host=x`). Any other command is returned unchanged.
 */
export function withFrontendHost(requestedAlias, command) {
  const alias = canonicalAlias(requestedAlias);
  if (alias !== 'node' || command[0] !== 'npx') return command;
  const [target, action] = npxTarget(command.slice(1));
  if (target !== 'ng' || action !== 'serve') return command;
  const hasHost = command.some((arg) => arg === '--host' || arg.startsWith('--host='));
  return hasHost ? command : [...command, '--host', '0.0.0.0'];
}

/** `node app.js` runs; `node --test` is Node's own test runner. */
function nodeKind(args) {
  return args.includes('--test') ? 'TEST' : 'RUN';
}

/** Goals that start a program and wait for it: Spring Boot and the exec plugin (short or full name). */
const MAVEN_EXEC_GOAL = /(?:^|:)exec(?:-maven-plugin)?:(?:[\d.]+:)?(?:java|exec)$/;
function isMavenRunGoal(arg) {
  return arg === 'spring-boot:run' || MAVEN_EXEC_GOAL.test(arg);
}

/**
 * `spring-boot:run` and the exec plugin goals start a program: running the tests first is never what
 * the student asked for (the starter tests fail on purpose), so `-DskipTests` goes in unless the
 * command already says what to do with them.
 */
export function withMavenRunDefaults(alias, command) {
  if (canonicalAlias(alias) !== 'maven' || command[0] !== 'mvn') return command;
  if (!command.some(isMavenRunGoal) || command.includes('test')) return command;
  const decided = command.some(
    (arg) => /^-DskipTests(?:=.*)?$/.test(arg) || arg.startsWith('-Dmaven.test.skip'),
  );
  return decided ? command : [command[0], '-DskipTests', ...command.slice(1)];
}

/**
 * The kind of `command` (its first element is the executable) for the toolchain `alias`.
 * Maven keeps `TEST` precedence for an exact `test` argument; otherwise `mvn` with the exact
 * `spring-boot:run` goal is `RUN`, and so is the way a student runs a plain Java backend (`java ...` or the
 * exec plugin goals `exec:java` / `exec:exec`): a server has to be able to stay alive. Other non-Node/.NET
 * commands keep the `TEST`/`BUILD` fallback.
 *
 * Node: `npm test`, `npm run test`, `npx vitest` and the like are `TEST`; `npm install`, `npm ci`
 * and `npm run build` are `BUILD`; `node file.js` and `npm start` are `RUN`.
 */
export function inferKind(requestedAlias, command) {
  const alias = canonicalAlias(requestedAlias);
  if (alias === 'dotnet') {
    if (command[0] !== 'dotnet') return 'BUILD';
    if (command[1] === 'test') return 'TEST';
    if (command[1] === 'run') return 'RUN';
    return 'BUILD';
  }
  if (alias !== 'node') {
    if (alias === 'maven' && command[0] === 'java' && !command.includes('spring-boot:run'))
      return 'RUN';
    if (command.includes('test')) return 'TEST';
    if (alias === 'maven' && command[0] === 'mvn' && command.some(isMavenRunGoal)) return 'RUN';
    return 'BUILD';
  }
  const [tool, ...args] = command;
  if (tool === 'npm') return npmKind(args);
  if (tool === 'npx') return npxKind(args, true);
  if (tool === 'node') return nodeKind(args);
  if (TEST_RUNNERS.includes(tool)) return 'TEST';
  return 'BUILD';
}
