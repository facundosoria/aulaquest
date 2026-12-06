import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  CSHARP_TOOLCHAIN_DIR,
  DOTNET_SDK_DIR,
  DOTNET_SDK_IMAGE_DIR,
  MAVEN_REPOSITORY_DIR,
  NUGET_PACKAGES_DIR,
  NUGET_PACKAGES_IMAGE_DIR,
} from './toolchain-names';

// Code completion in the IDE image (images/ide). Java: the Red Hat Java extension, bundled and pinned,
// reading the session's Maven repository volume read-only. C#: the Roslyn language server of the C#
// extension over the SDK and NuGet packages of the session's C# image. JavaScript/TypeScript: the
// editor's built-in TypeScript support. These checks keep the choices that make it safe for an
// assessment from being lost in a later edit of the image files.
const IDE_DIR = fileURLToPath(new URL('../../../../../images/ide/', import.meta.url));
const read = (name: string): string => readFileSync(join(IDE_DIR, name), 'utf8');
const settings = JSON.parse(read('settings.json')) as Record<string, unknown>;
const machine = JSON.parse(read('machine-settings.json')) as Record<string, unknown>;

describe('Java code completion in the IDE image', () => {
  it('bundles the extension from Open VSX pinned by version and sha256, outside the student tmpfs', () => {
    const dockerfile = read('Dockerfile');
    expect(dockerfile).toMatch(/ARG JAVA_EXTENSION_VERSION=\d+\.\d+\.\d+\n/);
    expect(dockerfile).toMatch(/ARG JAVA_EXTENSION_SHA256=[0-9a-f]{64}\n/);
    expect(dockerfile).toContain('sha256sum -c -');
    expect(dockerfile).toContain('https://open-vsx.org/api/redhat/java/linux-x64/');
    // With code-server's built-in extensions: /opt/tpi/extensions is copied to the tmpfs on every start.
    expect(dockerfile).toContain('/opt/code-server/lib/vscode/extensions/redhat.java');
  });

  it('has the empty, student-owned directory that gives the Maven repository volume its owner', () => {
    const dockerfile = read('Dockerfile');
    expect(dockerfile).toContain(`chown student:student ${MAVEN_REPOSITORY_DIR}`);
    expect(read('maven-settings.xml')).toContain(
      `<localRepository>${MAVEN_REPOSITORY_DIR}</localRepository>`,
    );
  });

  it('never downloads: Maven offline over that repository, and no Gradle import', () => {
    expect(read('maven-settings.xml')).toContain('<offline>true</offline>');
    expect(read('Dockerfile')).toContain(
      'COPY --chmod=0644 maven-settings.xml /opt/tpi/maven-settings.xml',
    );
    expect(settings).toMatchObject({
      'java.import.maven.offline.enabled': true,
      'java.configuration.maven.userSettings': '/opt/tpi/maven-settings.xml',
      'java.configuration.maven.globalSettings': '/opt/tpi/maven-settings.xml',
      'java.import.gradle.enabled': false,
      'java.configuration.detectJdksAtStart': false,
    });
  });

  it('writes nothing into the workspace: no build output, no project metadata', () => {
    // A build of the language server would put its own classes in target/ (and compile code with
    // errors), so a later `mvn` could skip compiling and hide the student's compilation errors.
    expect(settings['java.autobuild.enabled']).toBe(false);
    // Otherwise .project, .classpath and .settings/ appear in the student's repository.
    expect(settings['java.import.generatesMetadataFilesAtProjectRoot']).toBe(false);
  });

  it('sends no telemetry to Red Hat', () => {
    expect(settings['redhat.telemetry.enabled']).toBe(false);
  });

  it('keeps the language server within the memory of the IDE container', () => {
    // One JVM (no separate syntax server) with a bounded heap: the IDE container is capped at 3 GiB.
    expect(settings['java.server.launchMode']).toBe('Standard');
    // A machine-overridable setting: in the editor (a remote window) only the Machine settings count.
    expect(settings).not.toHaveProperty('java.jdt.ls.vmargs');
    expect(machine['java.jdt.ls.vmargs']).toMatch(/-Xmx512m\b/);
  });

  it('keeps the language server off the egress proxy, so its own lookups are never reported', () => {
    // Through the proxy, Buildship's Gradle versions and the JDK docs became EGRESS_BLOCKED events.
    expect(machine['java.jdt.ls.vmargs']).toContain('-Djdt.ls.disableProxies=true');
  });

  it('runs the extensions in a trusted workspace: in restricted mode Java has no completion', () => {
    expect(settings['security.workspace.trust.enabled']).toBe(false);
  });

  it('seeds both settings files on every start, from root-owned copies in the image', () => {
    const dockerfile = read('Dockerfile');
    expect(dockerfile).toContain(
      'COPY --chmod=0644 machine-settings.json /opt/tpi/machine-settings.json',
    );
    expect(read('entrypoint.sh')).toContain(
      'cp /opt/tpi/machine-settings.json "${MACHINE_SETTINGS_DIR}/settings.json"',
    );
  });
});

describe('C# code completion in the IDE image', () => {
  const dockerfile = read('Dockerfile');

  it('bundles the C# extension and the .NET Install Tool pinned by version and sha256, without the debugger', () => {
    expect(dockerfile).toMatch(/ARG CSHARP_EXTENSION_VERSION=[0-9][0-9a-z.-]+\n/);
    expect(dockerfile).toMatch(/ARG CSHARP_EXTENSION_SHA256=[0-9a-f]{64}\n/);
    expect(dockerfile).toMatch(/ARG DOTNET_RUNTIME_EXTENSION_SHA256=[0-9a-f]{64}\n/);
    expect(dockerfile).toContain('https://open-vsx.org/api/muhammad-sammy/csharp/linux-x64/');
    // A program runs through the Runner, never under a debugger inside the IDE.
    expect(dockerfile).toContain('rm -rf /tmp/csharp/extension/.debugger');
  });

  it('keeps the C# output quiet: no run-time installs, a writable MEF cache, real cultures', () => {
    expect(dockerfile).toContain('touch .debugger/install.Lock .vswebassemblybridge/install.Lock');
    expect(dockerfile).toContain('ln -s /tmp/tpi-roslyn-cache .roslyn/cache');
    expect(read('entrypoint.sh')).toContain('mkdir -p /tmp/tpi-roslyn-cache');
    expect(dockerfile).toContain('/tmp/csharp/extension/.vsixmanifest');
    // ICU instead of invariant globalization: otherwise hundreds of NETSDK1188 warnings per project.
    expect(dockerfile).toMatch(/apt-get install[^\n]* libicu72/);
    expect(dockerfile).not.toContain('DOTNET_SYSTEM_GLOBALIZATION_INVARIANT');
  });

  it('loads the C# extensions only when the SDK is mounted, so they never try to download .NET', () => {
    const entrypoint = read('entrypoint.sh');
    expect(dockerfile).not.toContain(
      '/opt/code-server/lib/vscode/extensions/muhammad-sammy.csharp',
    );
    expect(dockerfile).toContain(
      'COPY --from=fetch /opt/tpi/dotnet-extensions/ /opt/tpi/dotnet-extensions/',
    );
    expect(entrypoint).toContain(`if [ -x ${DOTNET_SDK_DIR}/dotnet ]; then`);
    expect(entrypoint).toContain('ln -sfn "${extension}" "${EXT_DIR}/');
  });

  it('has the folder the app mounts the C# image on, and the SDK and NuGet paths as links into it', () => {
    expect(dockerfile).toMatch(new RegExp(`mkdir -p [^\\n]* ${CSHARP_TOOLCHAIN_DIR} `));
    expect(dockerfile).toContain(
      `ln -s ${CSHARP_TOOLCHAIN_DIR}/${DOTNET_SDK_IMAGE_DIR} ${DOTNET_SDK_DIR}`,
    );
    expect(dockerfile).toContain(
      `ln -s ${CSHARP_TOOLCHAIN_DIR}/${NUGET_PACKAGES_IMAGE_DIR} ${NUGET_PACKAGES_DIR}`,
    );
  });

  it('points only the language server at that SDK: `dotnet` in the terminal stays the Runner shim', () => {
    const server = settings['dotnet.server.environmentVariables'] as Record<string, string>;
    expect(server['DOTNET_HOST_PATH']).toBe(`${DOTNET_SDK_DIR}/dotnet`);
    expect(server['PATH']?.split(':')[0]).toBe(DOTNET_SDK_DIR);
    expect(settings['omnisharp.dotNetCliPaths']).toEqual([DOTNET_SDK_DIR]);
    expect(settings['dotnetAcquisitionExtension.existingDotnetPath']).toEqual([
      { extensionId: 'muhammad-sammy.csharp', path: `${DOTNET_SDK_DIR}/dotnet` },
    ]);
    // The image's own PATH has no SDK: the shim in /usr/local/bin is the only `dotnet`.
    expect(dockerfile).not.toMatch(/ENV[^\n]*PATH=[^\n]*dotnet/);
  });

  it('never downloads, restores or runs anything by itself', () => {
    expect(settings).toMatchObject({
      'dotnet.server.useOmnisharp': false,
      'dotnet.projects.enableAutomaticRestore': false,
      'dotnet.projects.enableFileBasedPrograms': false,
      'dotnet.codeLens.enableTestsCodeLens': false,
      'dotnetAcquisitionExtension.enableTelemetry': false,
      // It would offer to write a launch.json for a debugger the IDE does not have.
      'csharp.suppressBuildAssetsNotification': true,
    });
    const server = settings['dotnet.server.environmentVariables'] as Record<string, string>;
    expect(server['NuGetAudit']).toBe('false');
    expect(machine['dotnet.enableXamlTools']).toBe(false);
  });
});

describe('JavaScript and TypeScript code completion in the IDE image', () => {
  it('never fetches types or package data from the network', () => {
    expect(settings['typescript.disableAutomaticTypeAcquisition']).toBe(true);
    expect(settings['npm.fetchOnlinePackageInfo']).toBe(false);
  });

  it('keeps the TypeScript server within the memory of the IDE container', () => {
    expect(settings['typescript.tsserver.maxTsServerMemory']).toBeLessThanOrEqual(512);
  });

  it('restarts the TypeScript server after an npm install (tpi.language-support)', () => {
    expect(read('Dockerfile')).toContain(
      'agent-build/tpi.language-support-1.0.0/extension.js /opt/code-server/lib/vscode/extensions/tpi.language-support-1.0.0/extension.js',
    );
  });
});
