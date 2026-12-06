/** Devuelve el saludo para `name`; sin nombre saluda al mundo. */
export function greet(name?: string): string {
  const trimmed = name?.trim() ?? '';
  return `Hello, ${trimmed === '' ? 'World' : trimmed}!`;
}
