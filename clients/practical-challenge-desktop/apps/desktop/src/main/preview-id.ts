/**
 * The id of an integrated preview tab. Every preview, frontend or backend, is named after the
 * component that owns it, whatever the case of its alias (aliases are unique per stack). This module
 * has no Electron import so the preview controller and the IDE controller can load it in plain Node.
 */
export type PreviewId = `preview:${string}`;

export function componentPreviewId(alias: string): PreviewId {
  return `preview:${alias.toLowerCase()}`;
}
