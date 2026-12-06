import {
  EXAMPLE_FILE_NAME,
  TEMPLATE_PATHS,
  buildExampleContent,
  buildFileContent,
  buildFilePath,
  isTestKind,
} from './java-setup-templates';

describe('java setup templates', () => {
  it('classifies the test kinds', () => {
    expect(isTestKind('test-public')).toBe(true);
    expect(isTestKind('test-private')).toBe(true);
    expect(isTestKind('readme')).toBe(false);
    expect(isTestKind('pom')).toBe(false);
    expect(isTestKind('main')).toBe(false);
  });

  it('keeps the repository path of the fixed kinds and ignores the typed name', () => {
    expect(buildFilePath('readme', 'anything.java')).toBe(TEMPLATE_PATHS.readme);
    expect(buildFilePath('pom', 'Main.java')).toBe(TEMPLATE_PATHS.pom);
    expect(buildFilePath('main', 'Other.java')).toBe(TEMPLATE_PATHS.main);
  });

  it('places test files under their source tree and adds the extension only once', () => {
    expect(buildFilePath('test-public', ' SumaPares ')).toBe(
      'src/test/java/ar/edu/utn/visible/SumaPares.java',
    );
    expect(buildFilePath('test-private', 'HiddenTest.java')).toBe(
      'tests/src/test/java/ar/edu/utn/hidden/HiddenTest.java',
    );
  });

  it('builds the README, the POM and the main source', () => {
    expect(buildFileContent('readme')).toContain('# Desafío');
    expect(buildFileContent('readme')).toContain('src/main/java/ar/edu/utn/Main.java');

    const pom = buildFileContent('pom');
    expect(pom).toContain('<groupId>ar.edu.utn</groupId>');
    expect(pom).toContain('<artifactId>junit-jupiter</artifactId>');
    expect(pom).toContain('<maven.compiler.release>21</maven.compiler.release>');

    const main = buildFileContent('main');
    expect(main).toContain('package ar.edu.utn;');
    expect(main).toContain('public class Main');
    expect(main).toContain('// TODO: implementar el desafío');
  });

  it('builds JUnit sources in the visible and hidden packages', () => {
    expect(buildFileContent('test-public')).toContain('package ar.edu.utn.visible;');
    expect(buildFileContent('test-public')).toContain('@Test');
    expect(buildFileContent('test-public')).toContain('assertEquals');

    expect(buildFileContent('test-private')).toContain('package ar.edu.utn.hidden;');
    expect(buildFileContent('test-private')).toContain('@Test');
  });

  it('suggests a file name per kind', () => {
    expect(EXAMPLE_FILE_NAME.readme).toBe('README.md');
    expect(EXAMPLE_FILE_NAME.pom).toBe('pom.xml');
    expect(EXAMPLE_FILE_NAME.main).toBe('Main.java');
    expect(EXAMPLE_FILE_NAME['test-public']).toMatch(/Test\.java$/);
    expect(EXAMPLE_FILE_NAME['test-private']).toMatch(/Test\.java$/);
  });

  it('builds the demo example with a display name for tests and the base content otherwise', () => {
    expect(buildExampleContent('readme')).toBe(buildFileContent('readme'));
    expect(buildExampleContent('pom')).toBe(buildFileContent('pom'));
    expect(buildExampleContent('main')).toBe(buildFileContent('main'));

    const example = buildExampleContent('test-public');
    expect(example).toContain('package ar.edu.utn.visible;');
    expect(example).toContain('class SumaParesTest');
    expect(example).toContain('@DisplayName("caso: suma de los pares")');
  });
});
