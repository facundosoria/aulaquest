/**
 * Build descriptor and repository hygiene shared by the typed sample challenges (bug fixing and refactoring).
 * It pins the same Java 21, Maven and JUnit 5 toolchain as the ordinary sample, which is not touched, so a
 * typed sample compiles and runs on the runtime the authoring page already supports for Java.
 */

/** Joins source lines into one file body that ends with a newline. */
export function sampleLines(...rows: readonly string[]): string {
  return rows.join('\n') + '\n';
}

/** Maven descriptor of the student-visible project: Java 21 and JUnit 5, no other dependency. */
export const SAMPLE_JAVA_POM = sampleLines(
  '<?xml version="1.0" encoding="UTF-8"?>',
  '<project xmlns="http://maven.apache.org/POM/4.0.0"',
  '         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"',
  '         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">',
  '  <modelVersion>4.0.0</modelVersion>',
  '',
  '  <groupId>ar.edu.utn.frc.tup.p4</groupId>',
  '  <artifactId>java-challenge</artifactId>',
  '  <version>1.0.0</version>',
  '  <packaging>jar</packaging>',
  '',
  '  <name>Java challenge</name>',
  '  <description>Student-visible Java starter project for a practical challenge.</description>',
  '',
  '  <properties>',
  '    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>',
  '    <maven.compiler.release>21</maven.compiler.release>',
  '    <exec.mainClass>ar.edu.utn.Main</exec.mainClass>',
  '  </properties>',
  '',
  '  <dependencies>',
  '    <dependency>',
  '      <groupId>org.junit.jupiter</groupId>',
  '      <artifactId>junit-jupiter</artifactId>',
  '      <version>5.11.0</version>',
  '      <scope>test</scope>',
  '    </dependency>',
  '  </dependencies>',
  '',
  '  <build>',
  '    <plugins>',
  '      <plugin>',
  '        <groupId>org.apache.maven.plugins</groupId>',
  '        <artifactId>maven-compiler-plugin</artifactId>',
  '        <version>3.13.0</version>',
  '        <configuration>',
  '          <release>${maven.compiler.release}</release>',
  '        </configuration>',
  '      </plugin>',
  '      <plugin>',
  '        <groupId>org.apache.maven.plugins</groupId>',
  '        <artifactId>maven-surefire-plugin</artifactId>',
  '        <version>3.5.2</version>',
  '      </plugin>',
  '    </plugins>',
  '  </build>',
  '</project>',
);

/** Keeps build output out of the repository the student works on. */
export const SAMPLE_JAVA_GITIGNORE = sampleLines('target/');
