import { cloneErrorKey, roadmapErrorKey } from './course-roadmaps.models';

/** The action stays separate from the status so both can be translated without server text. */
export type RoadmapManagementAction =
  'settings' | 'create' | 'update' | 'primary' | 'archive' | 'visibility' | 'clone' | 'courses';

/** Keeps agreed business messages; unknown codes receive safe, actionable HTTP context. */
export function managementErrorKey(code: string, status: number, cloning = false): string {
  const known = cloning ? cloneErrorKey(code) : roadmapErrorKey(code);
  if (known !== 'courseRoadmaps.errors.unknown') return known;
  const statusKey =
    status === 0
      ? 'network'
      : status === 401
        ? 'session'
        : status === 403
          ? 'forbidden'
          : status === 404
            ? 'missing'
            : status === 409
              ? 'conflict'
              : status === 400 || status === 422
                ? 'validation'
                : status === 429
                  ? 'limited'
                  : status >= 500
                    ? 'server'
                    : 'unknown';
  return `courseRoadmaps.recovery.${statusKey}`;
}

/** Resolves uncovered course groups to names when the current screen has that data. */
export function groupUncoveredMessage(
  code: string,
  params: Readonly<Record<string, unknown>>,
  groups: readonly { readonly id: string; readonly name: string }[],
  translate: (key: string, params?: Record<string, string | number>) => string,
): string | undefined {
  if (code !== 'roadmap.group-uncovered' && code !== 'ROADMAP_GROUP_UNCOVERED') return undefined;
  const ids = params['groupIds'];
  const names = Array.isArray(ids)
    ? ids.flatMap(id => {
        const group = typeof id === 'string' ? groups.find(item => item.id === id) : undefined;
        return group ? [group.name] : [];
      })
    : [];
  return names.length
    ? translate('courseRoadmaps.errors.groupUncoveredWithNames', { groups: names.join(', ') })
    : translate('courseRoadmaps.errors.groupUncovered');
}
