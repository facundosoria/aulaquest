export type TemplateFileKind = 'readme' | 'pom' | 'main' | 'test-public' | 'test-private';

/**
 * Repository directory of each kind of template file.
 */
export const TEMPLATE_PATHS: Record<TemplateFileKind, string> = {
  readme: 'README.md',
  pom: 'pom.xml',
  main: 'src/main/java/ar/edu/utn/Main.java',
  'test-public': 'src/test/java/ar/edu/utn/visible',
  'test-private': 'tests/src/test/java/ar/edu/utn/hidden',
};

/**
 * Extension of a JUnit test source authored in the Maven test source tree.
 */
const TEST_EXTENSION = '.java';

/**
 * Tells whether a kind is a test case.
 * @param kind kind of template file
 * @returns whether the kind is a test case
 */
export const isTestKind = (kind: TemplateFileKind): boolean =>
  kind === 'test-public' || kind === 'test-private';

/**
 * Builds the repository path of a new template file from its kind and name.
 * @param kind kind of template file
 * @param name the file name typed by the professor
 * @returns the repository relative path
 */
export const buildFilePath = (kind: TemplateFileKind, name: string): string => {
  const cleaned = name.trim();
  if (kind === 'readme' || kind === 'pom' || kind === 'main') {
    return TEMPLATE_PATHS[kind];
  }
  const withExtension = cleaned.endsWith(TEST_EXTENSION) ? cleaned : `${cleaned}${TEST_EXTENSION}`;
  return `${TEMPLATE_PATHS[kind]}/${withExtension}`;
};

/**
 * Builds the initial content of a new template file.
 * @param kind kind of template file
 * @returns the initial file content
 */
export const buildFileContent = (kind: TemplateFileKind): string => {
  if (kind === 'readme') {
    return '# Desafío\n\nCompletá la implementación en `src/main/java/ar/edu/utn/Main.java`.\n';
  }
  if (kind === 'pom') {
    return [
      '<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"',
      '         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">',
      '  <modelVersion>4.0.0</modelVersion>',
      '  <groupId>ar.edu.utn</groupId>',
      '  <artifactId>desafio</artifactId>',
      '  <version>1.0-SNAPSHOT</version>',
      '  <properties><maven.compiler.release>21</maven.compiler.release><project.build.sourceEncoding>UTF-8</project.build.sourceEncoding></properties>',
      '  <dependencies>',
      '    <dependency><groupId>org.junit.jupiter</groupId><artifactId>junit-jupiter</artifactId><version>5.10.2</version><scope>test</scope></dependency>',
      '  </dependencies>',
      '  <build><plugins><plugin><groupId>org.apache.maven.plugins</groupId><artifactId>maven-surefire-plugin</artifactId><version>3.2.5</version></plugin></plugins></build>',
      '</project>',
    ].join('\n');
  }
  if (kind === 'main') {
    return [
      'package ar.edu.utn;',
      '',
      'public class Main {',
      '    public static int metodo() {',
      '        return 0;',
      '    }',
      '',
      '    public static void main(String[] args) {',
      '        // TODO: implementar el desafío',
      '    }',
      '}',
    ].join('\n');
  }
  return [
    'package ar.edu.utn.' + (kind === 'test-private' ? 'hidden' : 'visible') + ';',
    '',
    'import static org.junit.jupiter.api.Assertions.assertEquals;',
    '',
    'import org.junit.jupiter.api.Test;',
    '',
    'class MiTest {',
    '',
    '    @Test',
    '    void caso() {',
    '        assertEquals(0, ar.edu.utn.Main.metodo());',
    '    }',
    '}',
  ].join('\n');
};

/**
 * Default file name suggested for a demo example of each kind.
 */
export const EXAMPLE_FILE_NAME: Record<TemplateFileKind, string> = {
  readme: 'README.md',
  pom: 'pom.xml',
  main: 'Main.java',
  'test-public': 'SumaParesTest.java',
  'test-private': 'ReservadosTest.java',
};

/**
 * Builds a ready-to-use demo example for a kind.
 * @param kind kind of template file
 * @returns example file content
 */
export const buildExampleContent = (kind: TemplateFileKind): string => {
  if (kind === 'readme' || kind === 'pom' || kind === 'main') {
    return buildFileContent(kind);
  }
  return [
    'package ar.edu.utn.' + (kind === 'test-private' ? 'hidden' : 'visible') + ';',
    '',
    'import static org.junit.jupiter.api.Assertions.assertEquals;',
    '',
    'import org.junit.jupiter.api.DisplayName;',
    'import org.junit.jupiter.api.Test;',
    '',
    'class SumaParesTest {',
    '',
    '    @Test',
    '    @DisplayName("caso: suma de los pares")',
    '    void sumaDePares() {',
    '        assertEquals(12, ar.edu.utn.Main.sumaPares(new int[] {2, 3, 4, 5, 6}));',
    '    }',
    '}',
  ].join('\n');
};
