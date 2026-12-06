import { compileRetiredIdsYaml } from './compile/compile-grading-yaml';
import { GradingYamlParseError, patchGradingRetiredIds } from './grading-yaml.util';

const RETIRED = compileRetiredIdsYaml(['old-suite', '1234']);

describe('patchGradingRetiredIds', () => {
  it('compilesTheRetiredIdsLikeTheWholeFile', () => {
    expect(RETIRED).toBe('retiredIds:\n  - old-suite\n  - "1234"\n');
    expect(compileRetiredIdsYaml([])).toBe('');
  });

  it('appendsTheRetiredIdsWhenTheFileHasNone', () => {
    expect(patchGradingRetiredIds('schemaVersion: 1\nsuites: []\n', RETIRED)).toBe(
      `schemaVersion: 1\nsuites: []\n${RETIRED}`,
    );
  });

  it('replacesTheRetiredIdsAndKeepsTheRestByteForByte', () => {
    const text = '# Challenge 3\nschemaVersion: 1 # v1\nretiredIds:\n  - gone\nsuites: []\n# end\n';

    expect(patchGradingRetiredIds(text, RETIRED)).toBe(
      `# Challenge 3\nschemaVersion: 1 # v1\n${RETIRED}suites: []\n# end\n`,
    );
  });

  it('removesTheKeyWhenNoIdIsRetiredAnymore', () => {
    expect(patchGradingRetiredIds('a: 1\nretiredIds:\n  - gone\nb: 2\n', '')).toBe('a: 1\nb: 2\n');
    expect(patchGradingRetiredIds('a: 1\nb: 2\n', '')).toBe('a: 1\nb: 2\n');
  });

  it('keepsWindowsLineEndings', () => {
    expect(patchGradingRetiredIds('a: 1\r\nretiredIds: []\r\nb: 2\r\n', RETIRED)).toBe(
      `a: 1\r\n${RETIRED.replace(/\n/g, '\r\n')}b: 2\r\n`,
    );
  });

  it('throwsOnInvalidYaml', () => {
    expect(() => patchGradingRetiredIds('suites: [\n', RETIRED)).toThrow(GradingYamlParseError);
  });
});
