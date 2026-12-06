import { SectionResponse } from '../../data-access/section.models';

/**
 * Body of a section or subsection, shown when it is open. Empty when the body only repeats the
 * description, so the card does not show the same text twice.
 */
export function sectionBodyContent(section: SectionResponse): string {
  const html = section.settings.content.html?.trim() || '';
  const desc = section.description?.trim() || '';
  if (!html || html === desc || html.replace(/<[^>]*>/g, '').trim() === desc) {
    return '';
  }
  return html;
}
