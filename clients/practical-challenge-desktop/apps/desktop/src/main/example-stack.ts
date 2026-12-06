import { parseStack, stackFromWire, type Stack } from '@tpi/contracts';

/**
 * Maven toolchain image, pinned by digest (CON-400, RUN-003). Resolved with
 * `docker pull maven:3.9-eclipse-temurin-21` and
 * `docker inspect --format '{{index .RepoDigests 0}}' maven:3.9-eclipse-temurin-21`.
 * To bump it, repeat both commands and replace the digest; the app verifies it on every pull.
 */
export const MAVEN_IMAGE =
  'maven@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320';

/**
 * Node toolchain image (Node 22 LTS), pinned by digest like the Maven one. Resolved with
 * `docker pull node:22` and `docker inspect --format '{{index .RepoDigests 0}}' node:22` (it was
 * Node 22.23.3 with npm 10.9.9 when pinned). To bump it, repeat both commands and replace the digest.
 * The image has to be the official one: the npm cache volume relies on its `/home/node` (uid 1000).
 */
export const NODE_IMAGE =
  'node@sha256:0e5f906573693feaa1e21057ebdcfdb5bd5021f050b2dc7c9deceb629c7da2a8';

/**
 * The `stack` of the session until the session API supplies a real one (CON-400): one Maven
 * toolchain. `network` is the default allowlist with no extra hosts: egress is enforced (RUN-015),
 * so a toolchain reaches the platform baseline registries (Maven Central, npm) through the egress
 * proxy and nothing else.
 */
export const EXAMPLE_STACK_INPUT = {
  schemaVersion: 1,
  toolchains: [
    {
      alias: 'maven',
      image: MAVEN_IMAGE,
      workdir: '/workspace',
      kinds: ['BUILD', 'RUN', 'TEST'],
      limits: { cpus: 2, memoryMb: 1536, timeoutSec: 600, pids: 512 },
    },
  ],
  network: { egress: 'ALLOWLIST', hosts: [] },
} as const;

/**
 * The Node counterpart of the example stack: one toolchain with the alias `node` that the backend
 * delivers for JavaScript and TypeScript challenges. Its declared frontend port lets Runner
 * correlate supported Node server commands with the integrated preview lifecycle. Same egress
 * policy: `registry.npmjs.org` is a platform baseline host.
 */
export const EXAMPLE_NODE_STACK_INPUT = {
  schemaVersion: 1,
  toolchains: [
    {
      alias: 'node',
      image: NODE_IMAGE,
      workdir: '/workspace',
      kinds: ['BUILD', 'RUN', 'TEST'],
      limits: { cpus: 2, memoryMb: 1536, timeoutSec: 600, pids: 512 },
    },
  ],
  ports: [
    {
      name: 'frontend',
      containerPort: 4200,
      hostPort: 4200,
      protocol: 'tcp',
      toolchain: 'node',
    },
  ],
  network: { egress: 'ALLOWLIST', hosts: [] },
} as const;

/**
 * Java + Node stack used by the HU23-C mock. Its one port names the `node` toolchain (HU24-A,
 * `ports[].toolchain`): the Desktop validates it, and the toolchain's own run publishes it (HU24-B).
 *
 * The input is a literal on purpose: importing the mock-server fixture would make a test file a
 * build-time dependency of the app, and the container image build (`docker/desktop/Dockerfile`)
 * does not copy `mock-server/`, so that import broke it. `mock-server/test/java-node-fixture.test.ts`
 * checks this literal and the fixture stay equal.
 */
export const EXAMPLE_COMPOSED_STACK_INPUT = stackFromWire({
  schema_version: 1,
  toolchains: [
    {
      alias: 'maven',
      image: MAVEN_IMAGE,
      workdir: '/workspace',
      kinds: ['BUILD', 'RUN', 'TEST'],
      limits: { cpus: 2, memory_mb: 2048, timeout_sec: 600, pids: 512 },
    },
    {
      alias: 'node',
      image: NODE_IMAGE,
      workdir: '/workspace',
      kinds: ['BUILD', 'RUN', 'TEST'],
      limits: { cpus: 2, memory_mb: 2048, timeout_sec: 600, pids: 512 },
    },
  ],
  services: [],
  ports: [
    {
      name: 'frontend',
      container_port: 4200,
      host_port: 4200,
      protocol: 'tcp',
      toolchain: 'node',
    },
  ],
  network: { egress: 'ALLOWLIST', hosts: ['repo.maven.apache.org', 'registry.npmjs.org'] },
});

/** Which example stack the development flag and the demos use. Maven is the default. */
export type ExampleStackName = 'maven' | 'node' | 'composed';

const EXAMPLE_STACK_INPUTS = {
  maven: EXAMPLE_STACK_INPUT,
  node: EXAMPLE_NODE_STACK_INPUT,
  composed: EXAMPLE_COMPOSED_STACK_INPUT,
} as const;

/** The example stack, validated. Throws when the constant above stops satisfying CON-400. */
export function loadExampleStack(name: ExampleStackName = 'maven'): Stack {
  const parsed = parseStack(EXAMPLE_STACK_INPUTS[name]);
  if (!parsed.ok) {
    throw new Error(
      `The built-in ${name} example stack is invalid: ${parsed.error.issues.map((i) => `${i.path}: ${i.message}`).join('; ')}`,
    );
  }
  return parsed.value;
}
