import { describe, expect, it } from 'vitest';
import { createIdeRuntime } from './runtime';

const image = { resolve: () => Promise.reject(new Error('not used: nothing is started here')) };

describe('createIdeRuntime: an allowlist that collapsed to nothing', () => {
  it('warns once and exposes the warning when the backend address cannot be allowed', () => {
    const warnings: string[] = [];
    const runtime = createIdeRuntime({
      image,
      apiGatewayUrl: 'http://10.1.2.3:3000',
      onWarning: (message) => warnings.push(message),
    });
    expect(runtime.ideEgressPolicy).toEqual({ mode: 'ALLOWLIST', destinations: [] });
    expect(runtime.ideEgressWarning).toMatch(/API_GATEWAY_URL/);
    expect(warnings).toEqual([runtime.ideEgressWarning]);
  });

  it('warns about a localhost backend in a packaged build, where it is dropped on purpose', () => {
    const runtime = createIdeRuntime({
      image,
      apiGatewayUrl: 'http://localhost:3000',
      developmentEgressException: false,
    });
    expect(runtime.ideEgressWarning).toBeDefined();
  });

  it('stays quiet without a backend when the runtime is meant to have none, and still blocks all', () => {
    const warnings: string[] = [];
    const runtime = createIdeRuntime({
      image,
      withoutBackend: true,
      onWarning: (message) => warnings.push(message),
    });
    expect(runtime.ideEgressPolicy).toEqual({ mode: 'ALLOWLIST', destinations: [] });
    expect(runtime.ideEgressWarning).toBeUndefined();
    expect(warnings).toEqual([]);
  });

  it('stays quiet when the backend is allowed', () => {
    const warnings: string[] = [];
    const runtime = createIdeRuntime({
      image,
      apiGatewayUrl: 'https://api.example.org',
      onWarning: (message) => warnings.push(message),
    });
    expect(runtime.ideEgressWarning).toBeUndefined();
    expect(warnings).toEqual([]);
  });

  it('exposes the app-owned deadline push and fails closed without a telemetry agent', async () => {
    const runtime = createIdeRuntime({ image, withoutBackend: true });

    expect(runtime.pushDeadlineAttempt).toBeDefined();
    expect(
      await runtime.pushDeadlineAttempt?.(
        '403cdc0d-a1d0-44cc-88ee-d967420ab94b',
        'main',
        '0f8fad5b-d9cb-469f-a165-70867728950e',
        'c'.repeat(40),
      ),
    ).toBe('unconfirmed');
  });
});
