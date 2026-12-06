import { buildAuthoringTemplate, isValidAuthoringPath } from './authoring-file-templates';

describe('authoring file templates', () => {
  it('accepts repository paths and rejects traversal, Git metadata and platform-ambiguous names', () => {
    expect(isValidAuthoringPath('src/main/java/ar/edu/utn/Helper.java')).toBe(true);
    for (const path of [
      '',
      '../Secret.java',
      '/root.java',
      'src//Main.java',
      'C:\\Main.java',
      '.GIT/config',
      'src/NUL.txt',
      'src/with\nnewline.java',
      'src/trailing.',
    ]) {
      expect(isValidAuthoringPath(path)).toBe(false);
    }
  });

  it('adapts class and package names and rejects incompatible Java filenames', () => {
    const source = buildAuthoringTemplate('java', 'src/main/java/ar/edu/utn/helpers/Helper.java');
    expect(source).toContain('package ar.edu.utn.helpers;');
    expect(source).toContain('public class Helper');
    expect(buildAuthoringTemplate('java', 'NotJava.txt')).toBeNull();
    expect(buildAuthoringTemplate('java', 'invalid-name.java')).toBeNull();
    expect(buildAuthoringTemplate('java', 'src/main/java/invalid-package/Helper.java')).toBeNull();
  });

  it('only builds the refactoring policy at its required path', () => {
    const policy = buildAuthoringTemplate('refactoringPolicy', 'tests/refactoring.yml');
    expect(policy).toContain('type: REFACTORING');
    expect(policy).toContain('min_improvement_pct: 10');
    expect(buildAuthoringTemplate('refactoringPolicy', 'tests/other.yml')).toBeNull();
  });
});
