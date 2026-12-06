import { sampleLines } from './sample-java-scaffold';

/**
 * Build descriptor and repository hygiene shared by the TypeScript typed samples (bug fixing and refactoring). They
 * pin the toolchain of the TypeScript base template (TypeScript 5.9.3 and Vitest 3.2.7, ES modules), so a sample
 * type-checks and runs on the same Sandbox profile (`node22-vitest`) the language is published with.
 */

/** Package descriptor of the student-visible project: `npm test` runs the visible tests only. */
export const SAMPLE_TYPESCRIPT_PACKAGE_JSON = sampleLines(
  '{',
  '  "name": "typescript-challenge",',
  '  "version": "1.0.0",',
  '  "private": true,',
  '  "type": "module",',
  '  "scripts": {',
  '    "test": "vitest run visible",',
  '    "build": "tsc --noEmit"',
  '  },',
  '  "devDependencies": {',
  '    "typescript": "5.9.3",',
  '    "vitest": "3.2.7"',
  '  }',
  '}',
);

/** Compiler options of the student-visible project: strict, ES modules, no output. */
export const SAMPLE_TYPESCRIPT_TSCONFIG = sampleLines(
  '{',
  '  "compilerOptions": {',
  '    "target": "ES2022",',
  '    "module": "NodeNext",',
  '    "moduleResolution": "NodeNext",',
  '    "strict": true,',
  '    "noEmit": true,',
  '    "types": ["vitest/globals"],',
  '    "skipLibCheck": true',
  '  },',
  '  "include": ["src/**/*.ts", "visible/**/*.ts"]',
  '}',
);

/** Files that never belong in the repository of the student. */
export const SAMPLE_TYPESCRIPT_GITIGNORE = sampleLines('node_modules/', 'coverage/', 'dist/');
