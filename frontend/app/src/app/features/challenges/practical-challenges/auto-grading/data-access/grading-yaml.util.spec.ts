import {
  GradingYamlParseError,
  patchGradingExecution,
  patchGradingRetiredIds,
  patchGradingSuites,
  readGradingExecution,
} from './grading-yaml.util';

describe('grading-yaml.util', () => {
  const minimalChange = {
    profile: 'java21-junit',
    timeoutSec: 20,
    memoryMb: 512,
  };

  it('preserves comments', () => {
    const input = `# File header comment
schemaVersion: 1
# Profile comment
profile: java21-junit
# Limits comment
limits:
  # Timeout setting
  timeoutSec: 15
  # Memory setting
  memoryMb: 256
# Suites section
suites:
  # Base suite
  - id: base-tests
    name: "Base"
`;

    const patched = patchGradingExecution(input, {
      profile: 'python310',
      timeoutSec: 45,
      memoryMb: 1024,
    });

    expect(patched).toContain('# File header comment');
    expect(patched).toContain('# Profile comment');
    expect(patched).toContain('# Limits comment');
    expect(patched).toContain('# Timeout setting');
    expect(patched).toContain('# Memory setting');
    expect(patched).toContain('# Suites section');
    expect(patched).toContain('# Base suite');
    expect(patched).toContain('profile: python310');
    expect(patched).toContain('timeoutSec: 45');
    expect(patched).toContain('memoryMb: 1024');
  });

  it('preserves suites and unknown root keys and their order', () => {
    const input = `schemaVersion: 1
customPreProfile: true
profile: java21-junit
image: "legacy/runner:latest"
customPreLimits: 100
limits:
  timeoutSec: 20
  memoryMb: 512
suites:
  - id: unit-tests
    name: "Unit Tests"
    points: 40
  - id: integration-tests
    name: "Integration Tests"
    points: 60
customPostSuites: "footer"
`;

    const patched = patchGradingExecution(input, {
      profile: 'node20',
      timeoutSec: 60,
      memoryMb: 1024,
    });

    expect(patched).toContain('customPreProfile: true');
    expect(patched).toContain('customPreLimits: 100');
    expect(patched).toContain('customPostSuites: "footer"');
    expect(patched).toContain('id: unit-tests');
    expect(patched).toContain('name: "Unit Tests"');
    expect(patched).toContain('points: 40');
    expect(patched).toContain('id: integration-tests');

    const preProfileIndex = patched.indexOf('customPreProfile');
    const profileIndex = patched.indexOf('profile: node20');
    const imageIndex = patched.indexOf('image: "legacy/runner:latest"');
    const preLimitsIndex = patched.indexOf('customPreLimits');
    const limitsIndex = patched.indexOf('limits:');
    const suitesIndex = patched.indexOf('suites:');
    const postSuitesIndex = patched.indexOf('customPostSuites');

    expect(preProfileIndex).toBeLessThan(profileIndex);
    expect(profileIndex).toBeLessThan(imageIndex);
    expect(imageIndex).toBeLessThan(preLimitsIndex);
    expect(preLimitsIndex).toBeLessThan(limitsIndex);
    expect(limitsIndex).toBeLessThan(suitesIndex);
    expect(suitesIndex).toBeLessThan(postSuitesIndex);
  });

  it('handles block limits correctly', () => {
    const input = `schemaVersion: 1
profile: java21-junit
limits:
  timeoutSec: 30
  memoryMb: 256
suites: []
`;

    const read = readGradingExecution(input);
    expect(read).toEqual({
      profile: 'java21-junit',
      timeoutSec: 30,
      memoryMb: 256,
    });

    const patched = patchGradingExecution(input, {
      profile: 'java21-junit',
      timeoutSec: 90,
      memoryMb: 2048,
    });

    expect(patched).toContain('limits:\n  timeoutSec: 90\n  memoryMb: 2048');
    const readPatched = readGradingExecution(patched);
    expect(readPatched.timeoutSec).toBe(90);
    expect(readPatched.memoryMb).toBe(2048);
  });

  it('handles flow limits correctly', () => {
    const input = `schemaVersion: 1
profile: java21-junit
limits: { timeoutSec: 120, memoryMb: 1024 }
suites:
  - id: base
`;

    const read = readGradingExecution(input);
    expect(read).toEqual({
      profile: 'java21-junit',
      timeoutSec: 120,
      memoryMb: 1024,
    });

    const patched = patchGradingExecution(input, {
      profile: 'python310',
      timeoutSec: 60,
      memoryMb: 512,
    });

    expect(patched).toContain('limits: { timeoutSec: 60, memoryMb: 512 }');
    const readPatched = readGradingExecution(patched);
    expect(readPatched).toEqual({
      profile: 'python310',
      timeoutSec: 60,
      memoryMb: 512,
    });
  });

  it('adds the limits block when missing', () => {
    const input = `schemaVersion: 1
profile: java21-junit
suites:
  - id: base-tests
    points: 10
`;

    const read = readGradingExecution(input);
    expect(read).toEqual({
      profile: 'java21-junit',
      timeoutSec: null,
      memoryMb: null,
    });

    const patched = patchGradingExecution(input, {
      profile: 'java21-junit',
      timeoutSec: 25,
      memoryMb: 512,
    });

    expect(patched).toContain('limits:\n  timeoutSec: 25\n  memoryMb: 512');
    const limitsIndex = patched.indexOf('limits:');
    const suitesIndex = patched.indexOf('suites:');
    expect(limitsIndex).toBeLessThan(suitesIndex);

    const readPatched = readGradingExecution(patched);
    expect(readPatched).toEqual({
      profile: 'java21-junit',
      timeoutSec: 25,
      memoryMb: 512,
    });
  });

  it('leaves existing image untouched', () => {
    const input = `schemaVersion: 1
profile: java21-junit
image: "registry.utn.edu.ar/p4/custom-grader:2.1"
limits:
  timeoutSec: 20
  memoryMb: 512
suites: []
`;

    const patched = patchGradingExecution(input, {
      profile: 'python310',
      timeoutSec: 40,
      memoryMb: 1024,
    });

    expect(patched).toContain('image: "registry.utn.edu.ar/p4/custom-grader:2.1"');
    expect(patched).toContain('profile: python310');
    expect(patched).toContain('timeoutSec: 40');
    expect(patched).toContain('memoryMb: 1024');
  });

  it('handles null/empty input by producing minimal valid document', () => {
    expect(readGradingExecution(null)).toEqual({
      profile: null,
      timeoutSec: null,
      memoryMb: null,
    });
    expect(readGradingExecution('')).toEqual({
      profile: null,
      timeoutSec: null,
      memoryMb: null,
    });
    expect(readGradingExecution('   \n  \t  ')).toEqual({
      profile: null,
      timeoutSec: null,
      memoryMb: null,
    });

    const expectedMinimal = `schemaVersion: 1
profile: java21-junit
limits:
  timeoutSec: 20
  memoryMb: 512
`;

    const patchedNull = patchGradingExecution(null, minimalChange);
    expect(patchedNull).toBe(expectedMinimal);
    expect(patchedNull.endsWith('\n')).toBe(true);

    const patchedEmpty = patchGradingExecution('', minimalChange);
    expect(patchedEmpty).toBe(expectedMinimal);

    const patchedWhitespace = patchGradingExecution('   \n\t  ', minimalChange);
    expect(patchedWhitespace).toBe(expectedMinimal);
  });

  it('throws typed GradingYamlParseError on invalid YAML and returns nothing', () => {
    const invalidYml = 'schemaVersion: [unclosed sequence';

    expect(() => readGradingExecution(invalidYml)).toThrowError(GradingYamlParseError);
    expect(() => patchGradingExecution(invalidYml, minimalChange)).toThrowError(
      GradingYamlParseError,
    );

    const nonMappingYml = '- list item 1\n- list item 2';
    expect(() => readGradingExecution(nonMappingYml)).toThrowError(GradingYamlParseError);
    expect(() => patchGradingExecution(nonMappingYml, minimalChange)).toThrowError(
      GradingYamlParseError,
    );
  });

  it('reports the line and column of the first syntax error, and none for a non-mapping root', () => {
    const misaligned =
      'schemaVersion: 1\nprofile: java21-junit\nlimits:\n  timeoutSec: 60\n memoryMb: 512\n';
    let syntax: unknown;
    try {
      readGradingExecution(misaligned);
    } catch (error) {
      syntax = error;
    }
    expect(syntax).toBeInstanceOf(GradingYamlParseError);
    expect((syntax as GradingYamlParseError).line).toBe(5);
    expect((syntax as GradingYamlParseError).column).toBe(1);

    let root: unknown;
    try {
      readGradingExecution('- list item 1\n- list item 2');
    } catch (error) {
      root = error;
    }
    expect((root as GradingYamlParseError).line).toBeNull();
    expect((root as GradingYamlParseError).column).toBeNull();
  });

  it('round trip is idempotent (patching twice with the same values gives the same text)', () => {
    const inputWithComments = `# Header
schemaVersion: 1
# Profile
profile: java21-junit
image: old-runner
limits:
  timeoutSec: 20
  memoryMb: 512
suites:
  - id: s1
    name: "Suite"
`;

    const first = patchGradingExecution(inputWithComments, {
      profile: 'rust175',
      timeoutSec: 15,
      memoryMb: 256,
    });
    const second = patchGradingExecution(first, {
      profile: 'rust175',
      timeoutSec: 15,
      memoryMb: 256,
    });

    expect(second).toBe(first);

    // Also check flow limits idempotency
    const flowInput = `schemaVersion: 1\nprofile: p1\nlimits: { timeoutSec: 10, memoryMb: 128 }\n`;
    const flowFirst = patchGradingExecution(flowInput, {
      profile: 'p2',
      timeoutSec: 20,
      memoryMb: 256,
    });
    const flowSecond = patchGradingExecution(flowFirst, {
      profile: 'p2',
      timeoutSec: 20,
      memoryMb: 256,
    });
    expect(flowSecond).toBe(flowFirst);

    // Minimal document idempotency
    const minFirst = patchGradingExecution(null, minimalChange);
    const minSecond = patchGradingExecution(minFirst, minimalChange);
    expect(minSecond).toBe(minFirst);
  });

  it('reads the limits with YAML 1.1 like the Sandbox (SnakeYAML)', () => {
    const read = readGradingExecution(
      'schemaVersion: 1\nprofile: java21-junit\nlimits:\n  timeoutSec: 020\n  memoryMb: 1_024\n',
    );

    expect(read).toEqual({ profile: 'java21-junit', timeoutSec: 16, memoryMb: 1024 });
  });

  it('writes patched limits in decimal and keeps the suites as the Sandbox reads them', () => {
    const patched = patchGradingExecution(
      'schemaVersion: 1\nprofile: java21-junit\nlimits:\n  timeoutSec: 020\n  memoryMb: 512\n' +
        'suites:\n  - points: 017\n',
      { profile: 'java21-junit', timeoutSec: 60, memoryMb: 512 },
    );

    expect(patched).toContain('timeoutSec: 60\n');
    expect(patched).toContain('points: 017\n');
  });

  it('ensures numbers stay integers', () => {
    const patched = patchGradingExecution(null, {
      profile: 'java21-junit',
      timeoutSec: 25.7,
      memoryMb: 512.2,
    });

    expect(patched).toContain('timeoutSec: 26');
    expect(patched).toContain('memoryMb: 512');
    expect(patched).not.toContain('25.7');
    expect(patched).not.toContain('512.2');

    const read = readGradingExecution(patched);
    expect(Number.isInteger(read.timeoutSec)).toBe(true);
    expect(Number.isInteger(read.memoryMb)).toBe(true);
    expect(read.timeoutSec).toBe(26);
    expect(read.memoryMb).toBe(512);
  });

  it('reads retiredIds when present and ignores invalid types with tolerance', () => {
    const valid = readGradingExecution(
      'schemaVersion: 1\nprofile: java21-junit\nretiredIds:\n  - old-one\n  - old-two\n',
    );
    expect(valid).toEqual({
      profile: 'java21-junit',
      timeoutSec: null,
      memoryMb: null,
      retiredIds: ['old-one', 'old-two'],
    });

    const notAList = readGradingExecution(
      'schemaVersion: 1\nprofile: java21-junit\nretiredIds: "not-a-list"\n',
    );
    expect(notAList).toEqual({
      profile: 'java21-junit',
      timeoutSec: null,
      memoryMb: null,
    });

    const mixedList = readGradingExecution(
      'schemaVersion: 1\nprofile: java21-junit\nretiredIds:\n  - valid\n  - 123\n',
    );
    expect(mixedList).toEqual({
      profile: 'java21-junit',
      timeoutSec: null,
      memoryMb: null,
    });
  });

  describe('suite_to_component written by the server', () => {
    const WITH_MAP = `schemaVersion: 1
profile: node22-vitest
suites:
  - id: web-tests
    points: 30
    scoring: proportional
    select:
      classes:
        - src/sum.spec.ts
suite_to_component:
  web-tests: web
`;

    const NEW_SUITES = `suites:
  - id: web-tests
    points: 60
    scoring: proportional
    select:
      classes:
        - src/sum.spec.ts
`;

    it('keeps the map byte for byte when the form rewrites the suites', () => {
      const patched = patchGradingSuites(WITH_MAP, NEW_SUITES);

      expect(patched).toBe(
        WITH_MAP.replace(
          `suites:
  - id: web-tests
    points: 30
    scoring: proportional
    select:
      classes:
        - src/sum.spec.ts
`,
          NEW_SUITES,
        ),
      );
      expect(patched).toContain('suite_to_component:\n  web-tests: web\n');
    });

    it('does not change the file when the suites it writes are the ones it already has', () => {
      const suites = WITH_MAP.slice(
        WITH_MAP.indexOf('suites:'),
        WITH_MAP.indexOf('suite_to_component:'),
      );

      expect(patchGradingSuites(WITH_MAP, suites)).toBe(WITH_MAP);
    });

    it('keeps the map when the retired ids are written too', () => {
      const patched = patchGradingRetiredIds(patchGradingSuites(WITH_MAP, NEW_SUITES), '');

      expect(patched).toContain('suite_to_component:\n  web-tests: web\n');
      expect(patched).not.toContain('retiredIds');
    });
  });
});
