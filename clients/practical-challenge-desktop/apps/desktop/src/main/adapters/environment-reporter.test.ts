import { describe, expect, it } from 'vitest';

import { stackSchema } from '@tpi/contracts';
import { sha256Jcs } from '@tpi/core/assessment-telemetry';

import { EXAMPLE_NODE_STACK_INPUT, loadExampleStack } from '../example-stack';
import { createEnvironmentReportedEvent } from './environment-reporter';

describe('createEnvironmentReportedEvent', () => {
  it('reports the paired stack hash and digest-pinned images', () => {
    const stack = loadExampleStack();
    const event = createEnvironmentReportedEvent({
      appVersion: '1.2.3',
      os: 'Windows 11',
      dockerVersion: '27.1.0',
      ideImageDigest: `sha256:${'a'.repeat(64)}`,
      stack,
    });

    expect(event).toEqual({
      type: 'ENV_REPORTED',
      source: 'APP',
      payload: {
        appVersion: '1.2.3',
        os: 'Windows 11',
        dockerVersion: '27.1.0',
        ideImageDigest: `sha256:${'a'.repeat(64)}`,
        toolchainImageDigests: stack.toolchains.map((toolchain) =>
          toolchain.image.slice(toolchain.image.indexOf('@') + 1),
        ),
        stackHash: sha256Jcs(stack as unknown as Record<string, unknown>),
      },
    });
  });

  it('fails closed if the IDE image digest is missing or malformed', () => {
    expect(() =>
      createEnvironmentReportedEvent({
        appVersion: '1.2.3',
        os: 'Linux',
        dockerVersion: '27.1.0',
        ideImageDigest: 'tpi-ide:dev',
        stack: loadExampleStack(),
      }),
    ).toThrow(/SHA-256 digest/);
  });

  it('includes the port toolchain in the hash of the parsed stack', () => {
    const port = { name: 'frontend', containerPort: 4200, hostPort: 4200 };
    const hashOf = (ports: unknown[]): unknown =>
      createEnvironmentReportedEvent({
        appVersion: '1.2.3',
        os: 'Linux',
        dockerVersion: '27.1.0',
        ideImageDigest: `sha256:${'a'.repeat(64)}`,
        stack: stackSchema.parse({ ...EXAMPLE_NODE_STACK_INPUT, ports }),
      }).payload['stackHash'];

    expect(hashOf([{ ...port, toolchain: 'node' }])).not.toBe(hashOf([port]));
  });

  it('hashes the exact paired stack instead of the schema-normalized Runner copy', () => {
    const stack = loadExampleStack();
    const reportedStack = {
      schemaVersion: 1,
      toolchains: stack.toolchains.map((toolchain) => ({
        alias: toolchain.alias,
        image: toolchain.image,
        workdir: toolchain.workdir,
        kinds: toolchain.kinds,
        limits: toolchain.limits,
      })),
      network: { egress: 'ALLOWLIST', hosts: [] },
    };
    const event = createEnvironmentReportedEvent({
      appVersion: '1.2.3',
      os: 'Linux',
      dockerVersion: '27.1.0',
      ideImageDigest: `sha256:${'a'.repeat(64)}`,
      stack: stackSchema.parse(reportedStack),
      reportedStack,
    });

    expect(event.payload['stackHash']).toBe(sha256Jcs(reportedStack));
    expect(event.payload['stackHash']).not.toBe(sha256Jcs(stackSchema.parse(reportedStack)));
  });
});
