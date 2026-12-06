import { describe, expect, it } from 'vitest';

import { COMPOSITION_PATH } from './component-add.wire';
import {
  declaredStackComponent,
  hasSpringBootSample,
  SPRING_BOOT_JPA_H2_STACK_ID,
  SPRING_BOOT_SAMPLE_STACK_IDS,
  SPRING_BOOT_STACK_ID,
  springBootStarterExercisePrefix,
} from './composed-stack';

function composition(components: readonly unknown[]): { path: string; content: string } {
  return {
    path: COMPOSITION_PATH,
    content: JSON.stringify({ composition_version: 2, components }),
  };
}

const API = { id: 'api', root: 'components/api', stack_id: 'spring-boot' };

describe('declaredStackComponent', () => {
  it('reads the only stack component of the draft', () => {
    expect(declaredStackComponent([composition([API])])).toEqual({
      componentId: 'api',
      root: 'components/api',
      stackId: 'spring-boot',
    });
  });

  it('answers null without a composition document', () => {
    expect(declaredStackComponent([{ path: 'README.md', content: 'x' }])).toBeNull();
  });

  it('answers null for an unreadable document or one without components', () => {
    expect(declaredStackComponent([{ path: COMPOSITION_PATH, content: '{' }])).toBeNull();
    expect(declaredStackComponent([{ path: COMPOSITION_PATH, content: '{}' }])).toBeNull();
    expect(declaredStackComponent([{ path: COMPOSITION_PATH, content: '' }])).toBeNull();
  });

  it('ignores a component without a stack or with a blank or non-text stack', () => {
    expect(
      declaredStackComponent([composition([{ id: 'api', root: 'components/api' }])]),
    ).toBeNull();
    expect(declaredStackComponent([composition([{ ...API, stack_id: ' ' }])])).toBeNull();
    expect(declaredStackComponent([composition([{ ...API, stack_id: 7 }])])).toBeNull();
  });

  it('ignores a root that is not exactly components/<id>', () => {
    expect(declaredStackComponent([composition([{ ...API, root: 'services/api' }])])).toBeNull();
    expect(
      declaredStackComponent([composition([{ ...API, root: 'components/other' }])]),
    ).toBeNull();
  });

  it('answers null when more than one stack component is declared', () => {
    const web = { id: 'web', root: 'components/web', stack_id: 'aspnet-core' };
    expect(declaredStackComponent([composition([API, web])])).toBeNull();
  });

  it('keeps the stack component when a frontend without a stack sits beside it', () => {
    const frontend = { id: 'ui', root: 'frontend' };
    expect(declaredStackComponent([composition([API, frontend])])?.componentId).toBe('api');
  });

  it('reads the stack id of the JPA and H2 variant as it is declared', () => {
    const h2 = { id: 'api', root: 'components/api', stack_id: SPRING_BOOT_JPA_H2_STACK_ID };
    expect(declaredStackComponent([composition([h2])])?.stackId).toBe('spring-boot-jpa-h2');
  });
});

describe('hasSpringBootSample', () => {
  it('knows both Spring Boot stacks, with and without the database', () => {
    expect(hasSpringBootSample(SPRING_BOOT_STACK_ID)).toBe(true);
    expect(hasSpringBootSample(SPRING_BOOT_JPA_H2_STACK_ID)).toBe(true);
    expect([...SPRING_BOOT_SAMPLE_STACK_IDS]).toEqual(['spring-boot', 'spring-boot-jpa-h2']);
  });

  it('says no for any other stack, an empty id or a missing one', () => {
    for (const stackId of [
      'aspnet-core',
      'aspnet-core-efcore-sqlite',
      'spring',
      '',
      'SPRING-BOOT',
    ]) {
      expect(hasSpringBootSample(stackId)).toBe(false);
    }
    expect(hasSpringBootSample(undefined)).toBe(false);
  });
});

describe('springBootStarterExercisePrefix', () => {
  it('is the folder of the template exercise under the component, with a trailing slash', () => {
    expect(springBootStarterExercisePrefix('components/api')).toBe(
      'components/api/src/main/java/ar/edu/utn/student/',
    );
  });

  it('follows the component root, so another component id gets its own folder', () => {
    expect(springBootStarterExercisePrefix('components/orders')).toBe(
      'components/orders/src/main/java/ar/edu/utn/student/',
    );
    expect(springBootStarterExercisePrefix('components/orders')).not.toContain('components/api');
  });
});
