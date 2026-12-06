import type { CourseRoadmap } from './course-roadmaps.models';

/** Chooses the requested visible roadmap, otherwise the primary, then the first available. */
export function rankingRoadmapSelection(
  choices: readonly CourseRoadmap[],
  isStudent: boolean,
  selectedRoadmapId: string,
): string {
  if (isStudent) {
    return (
      choices.find(roadmap => roadmap.roadmapId === selectedRoadmapId)?.roadmapId ??
      choices.find(roadmap => roadmap.isPrimary)?.roadmapId ??
      choices[0]?.roadmapId ??
      ''
    );
  }
  return choices.some(roadmap => roadmap.roadmapId === selectedRoadmapId) ? selectedRoadmapId : '';
}
