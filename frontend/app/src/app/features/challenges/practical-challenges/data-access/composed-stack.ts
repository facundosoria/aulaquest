import { COMPOSITION_PATH } from './component-add.wire';
import { WorkspaceFileDto } from './practical-challenges.models';

/** The stack component a composed draft declares in its `.tpi/composition.json`. */
export interface ComposedStack {
  /** Component id, which is also its folder name under `components/`. */
  readonly componentId: string;
  /** Repository folder of the component, always `components/<componentId>`. */
  readonly root: string;
  /** Web stack id of the stack contract, for example `spring-boot`. */
  readonly stackId: string;
}

/**
 * Reads the stack component the draft declares. Only a component with a `stack_id` whose root is exactly
 * `components/<id>` counts, which is the folder the stack template is scaffolded to and the same rule the backend
 * applies. An absent, unreadable or ambiguous document (none or several stack components) answers null, so a caller
 * never guesses which module a sample would belong to.
 *
 * @param files every file of the editor draft
 * @returns the single declared stack component, or null
 */
export function declaredStackComponent(files: readonly WorkspaceFileDto[]): ComposedStack | null {
  const raw = files.find(file => file.path === COMPOSITION_PATH)?.content;
  if (!raw) return null;
  let components: unknown;
  try {
    components = (JSON.parse(raw) as { components?: unknown }).components;
  } catch {
    return null;
  }
  if (!Array.isArray(components)) return null;
  const stacks = components.flatMap((component: unknown): ComposedStack[] => {
    const item = component as { id?: unknown; root?: unknown; stack_id?: unknown } | null;
    if (!item || typeof item.id !== 'string' || typeof item.stack_id !== 'string') return [];
    if (item.stack_id.trim() === '' || item.root !== `components/${item.id}`) return [];
    return [{ componentId: item.id, root: item.root, stackId: item.stack_id.trim() }];
  });
  return stacks.length === 1 ? stacks[0] : null;
}

/** Stack id of Spring Boot without a database. */
export const SPRING_BOOT_STACK_ID = 'spring-boot';

/** Stack id of Spring Boot with JPA and the in-memory H2 database. */
export const SPRING_BOOT_JPA_H2_STACK_ID = 'spring-boot-jpa-h2';

/**
 * The stacks a prepared Spring Boot sample exists for. Both share the module layout (`components/<id>`), the Maven
 * build, the starter exercise folder and the grading profile; they differ only in the persistence files the template
 * ships around the exercise, which a sample never removes.
 */
export const SPRING_BOOT_SAMPLE_STACK_IDS: readonly string[] = [
  SPRING_BOOT_STACK_ID,
  SPRING_BOOT_JPA_H2_STACK_ID,
];

/**
 * Whether a prepared Spring Boot sample exists for the stack.
 *
 * @param stackId stack id a composition declares, or undefined when it declares none
 * @returns true for Spring Boot with or without the database
 */
export function hasSpringBootSample(stackId: string | undefined): boolean {
  return stackId !== undefined && SPRING_BOOT_SAMPLE_STACK_IDS.includes(stackId);
}

/**
 * Folder of the generic exercise the Spring Boot base template ships (`StudentService`). Every prepared sample removes
 * it, so a draft that still holds a file here is still on the template's exercise.
 *
 * @param root component folder, such as `components/api`
 * @returns the folder prefix, with a trailing slash
 */
export function springBootStarterExercisePrefix(root: string): string {
  return `${root}/src/main/java/ar/edu/utn/student/`;
}
