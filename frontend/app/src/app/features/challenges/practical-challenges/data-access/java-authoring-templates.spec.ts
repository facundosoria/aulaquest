import { javaAuthoringTemplate } from './java-authoring-templates';

describe('java authoring templates', () => {
  it('returns the README content regardless of the path', () => {
    const content = javaAuthoringTemplate('readme', 'src/main/java/ar/edu/utn/Main.java');

    expect(content).toContain('# Challenge');
    expect(content).toContain('Describe the task');
  });

  it('infers the package from the java source root', () => {
    const content = javaAuthoringTemplate('java', 'src/main/java/ar/edu/utn/Main.java');

    expect(content).toContain('package ar.edu.utn;');
    expect(content).toContain('public class Main');
    expect(content).toContain('public static void main(String[] args)');
  });

  it('builds a JUnit template for public and private tests', () => {
    const publicTest = javaAuthoringTemplate(
      'public-test',
      'src/test/java/ar/edu/utn/MainTest.java',
    );
    const privateTest = javaAuthoringTemplate(
      'private-test',
      'tests/src/test/java/ar/edu/utn/MainTest.java',
    );

    for (const content of [publicTest, privateTest]) {
      expect(content).toContain('package ar.edu.utn;');
      expect(content).toContain('import org.junit.jupiter.api.Test;');
      expect(content).toContain('class MainTest');
      expect(content).toContain('@Test');
    }
  });

  it('does not add a package when the path has no java source root', () => {
    const content = javaAuthoringTemplate('java', 'Main.java');

    expect(content).not.toContain('package');
    expect(content).toContain('public class Main');
  });

  it('rejects unsupported extensions, class names and package segments', () => {
    expect(javaAuthoringTemplate('java', 'src/main/java/ar/edu/utn/Main.kt')).toBeNull();
    expect(javaAuthoringTemplate('java', 'src/main/java/ar/edu/utn/1Main.java')).toBeNull();
    expect(javaAuthoringTemplate('java', 'src/main/java/ar/edu/utn/Mi-Clase.java')).toBeNull();
    expect(javaAuthoringTemplate('java', 'src/main/java/ar/1edu/Main.java')).toBeNull();
    expect(javaAuthoringTemplate('java', 'src/main/java/ar/edu/../../Main.java')).toBeNull();
  });
});
