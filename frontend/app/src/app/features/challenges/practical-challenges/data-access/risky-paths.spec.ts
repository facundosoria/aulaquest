import { WorkspaceFileDto } from './practical-challenges.models';
import {
  RiskyComponent,
  isMoveGuarded,
  matchRiskyPath,
  riskyComponents,
  riskyLineMatches,
} from './risky-paths';

const COMPOSITION = JSON.stringify({
  components: [
    { id: 'api', root: 'components/api', stack_id: 'spring-boot-jpa-h2', technology_id: 'java' },
    { id: 'web', root: 'frontend', stack_id: 'typescript-frontend', technology_id: 'angular' },
    { id: 'svc', root: 'components/svc', stack_id: 'aspnet-core', technology_id: 'csharp' },
    { id: 'cli', root: 'components/cli', stack_id: 'node-express', technology_id: 'node' },
    { id: 'odd', root: 'components/odd', stack_id: 'java-javalin-h2', technology_id: 'java' },
  ],
});

function file(path: string, content = ''): WorkspaceFileDto {
  return { path, content };
}

describe('risky-paths', () => {
  const components = riskyComponents([file('.tpi/composition.json', COMPOSITION)]);

  describe('riskyComponents', () => {
    it('maps stack and technology ids to a kind', () => {
      expect(components.map(component => [component.id, component.root, component.kind])).toEqual([
        ['api', 'components/api', 'spring'],
        ['web', 'frontend', 'angular'],
        ['svc', 'components/svc', 'dotnet'],
        ['cli', 'components/cli', 'js-ts'],
        ['odd', 'components/odd', null],
      ]);
    });

    it('is empty without composition or recognizable project files', () => {
      expect(riskyComponents([file('README.md')])).toEqual([]);
      expect(riskyComponents([file('.tpi/composition.json', '{broken')])).toEqual([]);
    });

    it('infers one root component from a classic single-project layout', () => {
      expect(riskyComponents([file('pom.xml')])).toEqual([{ id: '', root: '', kind: 'spring' }]);
      expect(riskyComponents([file('angular.json'), file('package.json')])[0].kind).toBe('angular');
      expect(riskyComponents([file('package.json')])[0].kind).toBe('js-ts');
      expect(riskyComponents([file('src/Exercise/Exercise.csproj')])[0].kind).toBe('dotnet');
    });
  });

  describe('matchRiskyPath', () => {
    const rule = (path: string, list: readonly RiskyComponent[] = components): string | null =>
      matchRiskyPath(path, list)?.ruleId ?? null;

    it('flags the repo level files with their level', () => {
      expect(matchRiskyPath('.tpi/composition.json', components)).toEqual({
        ruleId: 'compositionJson',
        level: 'critical',
        messageKey: 'practicalAuthoringV2.risk.rules.compositionJson',
      });
      expect(matchRiskyPath('.tpi/other.txt', components)?.level).toBe('caution');
      expect(matchRiskyPath('tests/grading.yml', components)?.level).toBe('critical');
      expect(rule('tests/composition-evaluation.json')).toBe('evaluationJson');
      expect(rule('.gitignore')).toBe('gitignore');
      expect(rule('README.md')).toBeNull();
    });

    it('scopes component rules to the component root and kind', () => {
      expect(rule('components/api/pom.xml')).toBe('pom');
      expect(rule('pom.xml')).toBeNull();
      expect(rule('components/web/pom.xml')).toBeNull();
      expect(rule('frontend/angular.json')).toBe('ngAngularJson');
      expect(rule('frontend/pom.xml')).toBeNull();
      expect(rule('components/cli/vitest.config.ts')).toBe('jsBundlerConfig');
      expect(rule('components/svc/src/Exercise/Exercise.csproj')).toBe('dotnetExerciseCsproj');
      expect(rule('components/odd/pom.xml')).toBeNull();
    });

    it('prefers the most specific hidden test rule', () => {
      expect(rule('tests/components/api/src/test/java/Foo.java')).toBe('hiddenTests');
      expect(rule('tests/components/api/src/test/java/ar/edu/utn/hidden/FooTest.java')).toBe(
        'hiddenJavaTests',
      );
      expect(rule('tests/components/api/src/test/java/ar/edu/utn/hidden/StarterTest.java')).toBe(
        'starterTest',
      );
      expect(rule('tests/components/cli/tests/a-starter.test.ts')).toBe('starterTest');
      expect(
        matchRiskyPath('tests/components/svc/hidden/HiddenTests.csproj', components)?.level,
      ).toBe('critical');
      expect(rule('tests/components/unknown/Foo.java')).toBeNull();
    });
  });

  describe('isMoveGuarded', () => {
    it('guards critical files and the files that must keep their place', () => {
      expect(isMoveGuarded('tests/grading.yml', components)).toBe(true);
      expect(isMoveGuarded('tests/components/api/src/test/java/Foo.java', components)).toBe(true);
      expect(isMoveGuarded('frontend/src/main.ts', components)).toBe(true);
      expect(isMoveGuarded('components/api/src/main/java/ar/App.java', components)).toBe(false);
      expect(
        isMoveGuarded('components/api/src/main/java/ar/DemoApplication.java', components),
      ).toBe(true);
      expect(isMoveGuarded('.gitignore', components)).toBe(false);
    });
  });

  describe('riskyLineMatches', () => {
    it('marks the pom blocks with their level, 1-based and inclusive', () => {
      const pom = [
        '<project>', // 1
        '  <parent>', // 2
        '    <version>4.0.9</version>', // 3
        '  </parent>', // 4
        '  <properties>', // 5
        '    <java.version>21</java.version>', // 6
        '  </properties>', // 7
        '  <dependencies>', // 8
        '    <dependency>', // 9
        '    </dependency>', // 10
        '  </dependencies>', // 11
        '  <build>', // 12
        '    <plugins>', // 13
        '      <plugin>', // 14
        '        <artifactId>spring-boot-maven-plugin</artifactId>', // 15
        '      </plugin>', // 16
        '      <plugin>', // 17
        '        <artifactId>other</artifactId>', // 18
        '      </plugin>', // 19
        '    </plugins>', // 20
        '  </build>', // 21
        '</project>', // 22
      ].join('\n');
      const marks = riskyLineMatches('components/api/pom.xml', pom, components).map(mark => [
        mark.from,
        mark.to,
        mark.level,
        mark.messageKey.split('.').pop(),
      ]);
      expect(marks).toEqual([
        [2, 4, 'critical', 'pomParent'],
        [6, 6, 'critical', 'pomJavaVersion'],
        [8, 11, 'critical', 'pomDependencies'],
        [14, 16, 'caution', 'pomBootPlugin'],
        [17, 19, 'caution', 'pomExtraBuild'],
      ]);
    });

    it('marks the grading.yml blocks up to the end of their indentation', () => {
      const yaml = [
        'profile: java21-spring', // 1
        'suite_to_component:', // 2
        '  unit: api', // 3
        '  api-suite: api', // 4
        'limits:', // 5
        '  timeout_seconds: 30', // 6
        '', // 7
        'suites:', // 8
        '  - id: unit', // 9
        '    select:', // 10
        '      classes:', // 11
        '        - FooTest', // 12
      ].join('\n');
      const marks = riskyLineMatches('tests/grading.yml', yaml, components).map(mark => [
        mark.from,
        mark.to,
        mark.level,
      ]);
      expect(marks).toEqual([
        [1, 1, 'critical'],
        [2, 4, 'critical'],
        [5, 6, 'caution'],
        [11, 12, 'caution'],
      ]);
    });

    it('marks one line per matching application.properties key', () => {
      const props = [
        '# server.port=1',
        'server.port=8080',
        'server.address=127.0.0.1',
        'spring.datasource.url=jdbc:h2:mem:x',
        'spring.datasource.username=sa',
        'spring.jpa.hibernate.ddl-auto=none',
        'management.endpoints.web.exposure.include=health',
        'app.name=demo',
      ].join('\n');
      const marks = riskyLineMatches(
        'components/api/src/main/resources/application.properties',
        props,
        components,
      ).map(mark => [mark.from, mark.level]);
      expect(marks).toEqual([
        [2, 'caution'],
        [3, 'caution'],
        [4, 'critical'],
        [5, 'critical'],
        [6, 'critical'],
        [7, 'caution'],
      ]);
    });

    it('marks composition keys and the tests block', () => {
      const json = JSON.stringify(
        {
          components: [
            { id: 'api', root: 'components/api', stack_id: 'spring-boot', technology_id: 'java' },
          ],
        },
        null,
        2,
      );
      const marks = riskyLineMatches('.tpi/composition.json', json, components);
      expect(marks.filter(mark => mark.level === 'critical').length).toBe(4);
    });

    it('returns nothing for a file that is not risky', () => {
      expect(riskyLineMatches('README.md', 'server.port=1', components)).toEqual([]);
    });
  });
});
