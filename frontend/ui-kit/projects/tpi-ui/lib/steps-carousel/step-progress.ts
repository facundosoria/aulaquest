/**
 * Fills a progress template such as `'Paso {current} de {total}'`. Shared by the carousel and the
 * viewer; internal, not part of the public API.
 */
export function stepProgressText(template: string, current: number, total: number): string {
  return template.replaceAll('{current}', String(current)).replaceAll('{total}', String(total));
}
