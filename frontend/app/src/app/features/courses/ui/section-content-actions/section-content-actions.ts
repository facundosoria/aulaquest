import { GenericMenuItem } from '@2026-p4-fe/ui';

/**
 * Entries of the "+ Add content" menu of a section, shared by every section view.
 * Sections and subsections can hold child subsections up to a depth of 5 levels.
 * Only the views that edit the roadmap of the section offer a challenge, which opens its node
 * dialog: from there an existing challenge is attached or a new one is authored. A GitHub
 * repository is published straight in the section resources, with that type already chosen.
 * `translate` resolves the i18n key of each label.
 */
export function contentActionItems(
  canAddSubsection: boolean,
  translate: (key: string) => string,
  canAddChallenge = false,
): GenericMenuItem[] {
  return [
    { id: 'add-resource', label: translate('courses.contentActions.resource') },
    { id: 'add-repository', label: translate('courses.contentActions.repository') },
    ...(canAddChallenge
      ? [{ id: 'add-challenge', label: translate('courses.contentActions.challenge') }]
      : []),
    ...(canAddSubsection
      ? [{ id: 'add-subsection', label: translate('courses.contentActions.subsection') }]
      : []),
  ];
}
