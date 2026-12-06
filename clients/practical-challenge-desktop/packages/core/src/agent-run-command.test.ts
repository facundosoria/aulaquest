import { describe, expect, it } from 'vitest';
import { agentRunCommandAllowed } from './agent-run-command';

describe('agentRunCommandAllowed', () => {
  it.each([
    ['mvn', 'test'],
    ['mvn', 'clean', 'verify', '-q'],
    ['mvn', 'test', '-Dtest=MainTest#adds'],
    ['mvn', 'spring-boot:run'],
    [
      'mvn',
      '-DskipTests',
      'compile',
      'org.codehaus.mojo:exec-maven-plugin:3.5.0:java',
      '-Dexec.mainClass=ar.edu.utn.ApiServer',
    ],
    ['mvn', 'compile', 'org.codehaus.mojo:exec-maven-plugin:3.5.0:java', '-Dexec.mainClass=Main'],
    ['npm', 'test'],
    ['npm', 'start'],
    ['npm', 'install'],
    ['npm', 'ci'],
    ['npm', 'run', 'build'],
    ['npm', 'run', 'test:unit'],
    ['dotnet', 'build'],
    ['dotnet', 'test', '--no-build'],
    ['dotnet', 'run'],
  ])('accepts the task %j', (...command) => {
    expect(agentRunCommandAllowed(command)).toBe(true);
  });

  it.each([
    // What `tpi-run node -- cat .env`, `-- env` and `-- cat .git/config` resolve to.
    ['cat', '.env'],
    ['env'],
    ['cat', '.git/config'],
    ['sleep', '5'],
    ['node', '-e', 'console.log(process.env)'],
    ['node', 'app.js'],
    ['npx', 'vitest'],
    ['java', '-jar', 'app.jar'],
    ['mvn'],
    ['mvn', '-q'],
    ['mvn', 'exec:exec', '-Dexec.executable=cat', '-Dexec.args=.env'],
    ['mvn', 'test', '-Dexec.executable=cat'],
    ['mvn', 'org.codehaus.mojo:exec-maven-plugin:3.5.0:exec', '-Dexec.executable=cat'],
    ['mvn', 'org.codehaus.mojo:exec-maven-plugin:3.4.0:java', '-Dexec.mainClass=Main'],
    ['mvn', 'org.codehaus.mojo:exec-maven-plugin:3.5.0:java', '-Dexec.mainClass=a.b;rm'],
    ['mvn', 'org.codehaus.mojo:exec-maven-plugin:3.5.0:java', '-Dexec.mainClass=a..b'],
    [
      'mvn',
      'org.codehaus.mojo:exec-maven-plugin:3.5.0:java',
      '-Dexec.mainClass=Main',
      '-Dexec.args=.env',
    ],
    [
      'mvn',
      'org.codehaus.mojo:exec-maven-plugin:3.5.0:java',
      '-Dexec.mainClass=Main',
      '-Dexec.classpathScope=test',
    ],
    ['mvn', 'test', '-f', '../pom.xml'],
    ['npm'],
    ['npm', 'install', 'left-pad'],
    ['npm', 'run'],
    ['npm', 'run', 'build', '--', '--x'],
    ['npm', 'run', '../x'],
    ['npm', 'exec', 'cat', '.env'],
    ['npm', 'test', '--', '--reporter=json'],
    ['dotnet'],
    ['dotnet', 'run', '--project', '../other'],
    ['dotnet', 'nuget', 'list', 'source'],
  ])('rejects %j', (...command) => {
    expect(agentRunCommandAllowed(command)).toBe(false);
  });

  it('rejects an empty argv', () => {
    expect(agentRunCommandAllowed([])).toBe(false);
  });
});
