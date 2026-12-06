import { injectCurrentUrl } from '../../../core/layout/navigation/navigation';

/** Builds navigation within the student's course market. */
export function injectStudentMarketLink(): (
  courseId: string,
  ...path: (string | number)[]
) => string[] {
  const currentUrl = injectCurrentUrl();

  return (courseId, ...path) => {
    const organizationSlug = /^\/o\/([^/]+)/.exec(currentUrl())?.[1];
    const coursesPath = organizationSlug ? ['/o', organizationSlug, 'courses'] : ['/courses'];

    return [...coursesPath, courseId, 'market', ...path.map(String)];
  };
}
