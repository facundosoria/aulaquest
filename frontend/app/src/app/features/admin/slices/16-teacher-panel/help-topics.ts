import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help of the teacher panel screen, beside its heading. The texts live in the
 * `admin.teacherPanel.help.*` dictionaries. Only what the platform does today is said. The evidence
 * behind each text is in `help-sources.ts`, which only the spec reads, so it does not travel in
 * the bundle.
 */
export const TEACHER_PANEL_HELP_TOPICS: Readonly<Record<'teacherPanel', HelpTopic>> = {
  teacherPanel: {
    id: 'teacherPanel',
    titleKey: 'admin.teacherPanel.help.teacherPanel.title',
    stepKeys: [
      'admin.teacherPanel.help.teacherPanel.step1',
      'admin.teacherPanel.help.teacherPanel.step2',
      'admin.teacherPanel.help.teacherPanel.step3',
    ],
    staffKey: 'admin.teacherPanel.help.teacherPanel.staff',
  },
};
