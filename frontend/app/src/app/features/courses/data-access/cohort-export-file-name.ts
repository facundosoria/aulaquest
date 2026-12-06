/** Lowercase, accent-free, dash-separated form of a text, safe inside a file name. */
export function fileSlug(text: string): string {
  return text
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '');
}

/** The local day as `yyyy-mm-dd`: the export belongs to the day the teacher downloads it. */
function dayStamp(day: Date): string {
  const month = String(day.getMonth() + 1).padStart(2, '0');
  const date = String(day.getDate()).padStart(2, '0');
  return `${day.getFullYear()}-${month}-${date}`;
}

/**
 * File name of a CSV a teacher downloads from a cohort, e.g.
 * `calificaciones-programacion-iv-2026-10-23.csv`. The cohort shows by the name of its course and
 * the day of the download, never by its id; without a known name the file carries only the day.
 * @param label translated name of the report, e.g. "calificaciones"
 * @param courseName name of the course of the cohort, when it is known
 * @param day day of the download
 * @returns the file name, with its `.csv` extension
 */
export function cohortExportFileName(
  label: string,
  courseName: string | null | undefined,
  day: Date = new Date(),
): string {
  const parts = [fileSlug(label), fileSlug(courseName ?? ''), dayStamp(day)];
  return `${parts.filter(Boolean).join('-')}.csv`;
}
