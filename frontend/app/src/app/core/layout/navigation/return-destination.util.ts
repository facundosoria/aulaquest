/**
 * Maps a stripped (non-org-prefixed) internal `returnUrl` path to the i18n key naming that
 * destination screen, or `null` when the path does not match a known return destination.
 */
export function returnDestinationLabelKey(cleanPath: string): string | null {
  if (
    /^\/courses\/[^/]+\/general\/(?:sections\/[^/]+\/)?challenge\/[^/]+\/edit\/?$/.test(cleanPath)
  ) {
    return 'challengeNodeCreate.editTitle';
  }
  if (/^\/courses\/[^/]+\/general\/(?:sections\/[^/]+\/)?challenge\/new\/?$/.test(cleanPath)) {
    return 'challengeNodeCreate.title';
  }
  if (/^\/roadmap\/teacher\/course\/[^/]+\/(?:map|graph)\/?$/.test(cleanPath)) {
    return 'graphEditor.title';
  }
  if (/^\/roadmap\/teacher\/course\/[^/]+\/roadmaps\/?$/.test(cleanPath)) {
    return 'courseEditor.tabRoadmaps';
  }
  if (/^\/roadmap\/teacher\/course\/[^/]+\/badges\/?$/.test(cleanPath)) {
    return 'breadcrumb.badge';
  }
  if (/^\/courses\/[^/]+\/submissions\/?$/.test(cleanPath)) {
    return 'courses.routes.gradesSubmissions.title';
  }
  if (/^\/courses\/[^/]+\/grades\/?$/.test(cleanPath)) {
    return 'courses.routes.grades.title';
  }
  if (/^\/courses\/[^/]+\/question-bank\/?$/.test(cleanPath)) {
    return 'theoryBankUi.title';
  }
  return null;
}
