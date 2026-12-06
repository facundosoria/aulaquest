/** Fills `{used}` and `{max}` in a screen-reader counter template such as `'{used} de {max} caracteres'`. */
export function counterText(template: string, used: number, max: number | undefined): string {
  return template.replaceAll('{used}', String(used)).replaceAll('{max}', String(max ?? ''));
}
