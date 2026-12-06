/**
 * The commands a run launched by the AI agent (`launchedBy: 'AGENT'`) may carry. The assistant
 * extension already refuses anything but a known `tpi-run <alias> <task>` template
 * (`agent/assistant-extension/tools.mjs`, `isAgentCommand`); this is the same rule applied again in the
 * app to the resolved argv, so a run marked as the agent's can only be a build, test or run task of
 * the toolchain's own build tool. An exact command (`tpi-run node -- cat .env`), another executable
 * or free-form arguments would send any file of the workspace back to the model as run output.
 *
 * `launchedBy` is a client hint: the student's own terminal never sets it and is not restricted.
 */

const SCRIPT_NAME = /^[A-Za-z0-9][A-Za-z0-9:_.-]{0,63}$/;
const MAVEN_GOALS: ReadonlySet<string> = new Set([
  'clean',
  'validate',
  'compile',
  'test-compile',
  'test',
  'package',
  'verify',
  'spring-boot:run',
  // The exec plugin by its full coordinates and a pinned version: it needs no entry in the student's
  // pom.xml (`tpi-run maven run` in the assistant extension builds this goal). Keep the version in step
  // with MAVEN_EXEC_GOAL in agent/assistant-extension/tools.mjs.
  'org.codehaus.mojo:exec-maven-plugin:3.5.0:java',
]);
// `-Dexec.mainClass=` takes a Java qualified name only: no other `exec.*` property (`exec.executable`,
// `exec.args`) is ever accepted.
const MAVEN_FLAGS =
  /^(?:-q|-B|-o|-DskipTests|-Dtest=[A-Za-z0-9_.#*,+-]{1,200}|-Dexec\.mainClass=[A-Za-z_][A-Za-z0-9_]*(?:\.[A-Za-z_][A-Za-z0-9_]*){0,19})$/;
const NPM_TASKS: ReadonlySet<string> = new Set(['test', 'start', 'install', 'ci']);
const DOTNET_TASKS: ReadonlySet<string> = new Set(['build', 'test', 'run', 'restore', 'clean']);
const DOTNET_FLAGS = /^(?:--no-build|--no-restore)$/;

function mavenAllowed(args: readonly string[]): boolean {
  const goals = args.filter((arg) => !arg.startsWith('-'));
  return (
    goals.length > 0 &&
    goals.every((goal) => MAVEN_GOALS.has(goal)) &&
    args.every((arg) => !arg.startsWith('-') || MAVEN_FLAGS.test(arg))
  );
}

function npmAllowed(args: readonly string[]): boolean {
  const [task, script] = args;
  if (task === 'run') return args.length === 2 && script !== undefined && SCRIPT_NAME.test(script);
  return args.length === 1 && task !== undefined && NPM_TASKS.has(task);
}

function dotnetAllowed(args: readonly string[]): boolean {
  const [task, ...flags] = args;
  return task !== undefined && DOTNET_TASKS.has(task) && flags.every((f) => DOTNET_FLAGS.test(f));
}

/** True when the resolved argv of a run (`['mvn', 'test']`, `['npm', 'run', 'build']`) is an agent task. */
export function agentRunCommandAllowed(command: readonly string[]): boolean {
  const [tool, ...args] = command;
  if (tool === 'mvn') return mavenAllowed(args);
  if (tool === 'npm') return npmAllowed(args);
  if (tool === 'dotnet') return dotnetAllowed(args);
  return false;
}
