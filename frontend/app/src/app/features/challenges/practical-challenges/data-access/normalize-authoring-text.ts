/**
 * Turns serialized newline escapes into line breaks in a generated summary.
 * Do not use for file content, where escapes may be meaningful.
 * @param text text returned by the authoring copilot
 * @returns text with serialized line breaks restored when clearly escaped
 */
export function normalizeAuthoringText(text: string): string {
  if (/\r?\n/.test(text)) return text;
  return text.replace(/\\r\\n|\\n|\\r/g, match =>
    match === '\\r\\n' ? '\r\n' : match === '\\r' ? '\r' : '\n',
  );
}
