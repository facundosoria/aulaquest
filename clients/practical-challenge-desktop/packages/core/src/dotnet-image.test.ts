import { readFileSync } from 'node:fs';
import { spawnSync } from 'node:child_process';
import { describe, expect, it } from 'vitest';

const dockerfile = readFileSync(
  new URL('../../../images/dotnet/Dockerfile', import.meta.url),
  'utf8',
);
const buildStep = dockerfile.match(/^RUN ([\s\S]*?)\nUSER /m)?.[1]?.replace(/\\\r?\n/g, '');

describe('.NET image identity setup', () => {
  it.each([
    [true, true],
    [true, false],
    [false, true],
    [false, false],
  ])('supports existing group=%s and user=%s', (hasGroup, hasUser) => {
    expect(buildStep).toBeDefined();
    // Exercise the actual Dockerfile shell chain without changing host accounts or files.
    const result = spawnSync(
      'sh',
      [
        '-c',
        `
      getent() {
        case "$1:$2" in
          group:1000) ${hasGroup ? 'return 0' : 'return 2'} ;;
          passwd:1000) ${hasUser ? 'return 0' : 'return 2'} ;;
          *) return 2 ;;
        esac
      }
      groupadd() { ${hasGroup ? 'return 9' : 'echo group-created'}; }
      useradd() { ${hasUser ? 'return 9' : 'echo user-created'}; }
      dotnet() { if [ "$1" = --version ]; then echo 10.0.401; fi; }
      chmod() { echo "chmod $*"; }
      mkdir() { echo "mkdir $*"; }
      chown() { echo "chown $*"; }
      BASE_IMAGE=sdk@sha256:test
      ${buildStep}
    `,
      ],
      { encoding: 'utf8' },
    );
    expect(result.error).toBeUndefined();
    expect(result.status, result.stderr).toBe(0);
    expect(result.stdout.includes('group-created')).toBe(!hasGroup);
    expect(result.stdout.includes('user-created')).toBe(!hasUser);
    expect(result.stdout).toContain('chown 1000:1000 /workspace');
    expect(result.stdout).toContain('chmod -R a+rX /opt/tpi/nuget');
    expect(dockerfile).toContain('USER 1000:1000');
  });

  it('preloads the ASP.NET Core web template for the composed stack', () => {
    // The aspnet-core stack runs with egress NONE, so these packages must already be in the image.
    expect(dockerfile).toContain('COPY restore-web/ /opt/tpi/restore-web/');
    expect(buildStep).toContain('/opt/tpi/restore-web/visible/VisibleTests.csproj');
    const lock = JSON.parse(
      readFileSync(
        new URL('../../../images/dotnet/restore-web/visible/packages.lock.json', import.meta.url),
        'utf8',
      ),
    ) as { dependencies: Record<string, Record<string, unknown>> };
    expect(Object.keys(lock.dependencies['net10.0'] ?? {})).toEqual(
      expect.arrayContaining(['Microsoft.AspNetCore.OpenApi', 'Swashbuckle.AspNetCore.SwaggerUI']),
    );
  });

  it('preloads the EF Core SQLite web template for the composed stack', () => {
    // The aspnet-core-efcore-sqlite stack runs with egress NONE, so these packages must already be
    // in the image. Nothing in the test cache or the SDK bundle provides the EF Core graph.
    expect(dockerfile).toContain('COPY restore-web-ef/ /opt/tpi/restore-web-ef/');
    expect(buildStep).toContain('/opt/tpi/restore-web-ef/visible/VisibleTests.csproj');
    const lock = JSON.parse(
      readFileSync(
        new URL(
          '../../../images/dotnet/restore-web-ef/visible/packages.lock.json',
          import.meta.url,
        ),
        'utf8',
      ),
    ) as { dependencies: Record<string, Record<string, unknown>> };
    expect(Object.keys(lock.dependencies['net10.0'] ?? {})).toEqual(
      expect.arrayContaining([
        'Microsoft.EntityFrameworkCore.Sqlite',
        'Microsoft.Data.Sqlite.Core',
      ]),
    );
  });

  it('documents the composed stack argv the contract ships', () => {
    // The contract lives in tpi-practical-challenge; if its argv moves, this doc must move with it.
    const doc = readFileSync(new URL('../../../docs/csharp-toolchain.md', import.meta.url), 'utf8');
    const composed = doc.split('## Composed web stack')[1]?.split('\n## ')[0] ?? '';
    expect(composed).toContain('readiness `GET /health`');
    expect(composed).toContain('/swagger/index.html');
    expect(composed).toContain('restore-web-ef');
    // The console section may skip restore; the composed one may not: the workspace arrives without
    // obj/ and the container has no network. Assert the command block, not the prose around it.
    const block = composed.match(/```sh\n([\s\S]*?)```/)?.[1] ?? '';
    expect(block).toContain('dotnet run --project src/Exercise --urls http://0.0.0.0:8080');
    expect(block).not.toMatch(/--no-restore|--no-build/);
  });
});
