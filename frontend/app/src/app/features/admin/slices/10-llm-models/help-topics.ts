import type { HelpTopic } from '../../../../core/ui/help-hint/help-hint.models';

/**
 * Help topics for each LLM function card and moderation card.
 * Contextual help accessed via the info button (i).
 */
export const LLM_MODELS_HELP_TOPICS: Readonly<
  Record<
    | 'tutor'
    | 'moderator'
    | 'evaluator'
    | 'practicalGrader'
    | 'generator'
    | 'authoring'
    | 'openAnswerGrader'
    | 'agent'
    | 'codeAgent'
    | 'embedding'
    | 'chatModeration',
    HelpTopic
  >
> = {
  tutor: {
    id: 'tutor',
    titleKey: 'admin.llm.functions.TUTOR.name',
    stepKeys: ['admin.llm.functions.TUTOR.description'],
  },
  moderator: {
    id: 'moderator',
    titleKey: 'admin.llm.functions.MODERATOR.name',
    stepKeys: ['admin.llm.functions.MODERATOR.description'],
  },
  evaluator: {
    id: 'evaluator',
    titleKey: 'admin.llm.functions.EVALUATOR.name',
    stepKeys: ['admin.llm.functions.EVALUATOR.description'],
  },
  practicalGrader: {
    id: 'practicalGrader',
    titleKey: 'admin.llm.functions.PRACTICAL_GRADER.name',
    stepKeys: ['admin.llm.functions.PRACTICAL_GRADER.description'],
  },
  generator: {
    id: 'generator',
    titleKey: 'admin.llm.functions.GENERATOR.name',
    stepKeys: ['admin.llm.functions.GENERATOR.description'],
  },
  agent: {
    id: 'agent',
    titleKey: 'admin.llm.functions.AGENT.name',
    stepKeys: ['admin.llm.functions.AGENT.description'],
  },
  codeAgent: {
    id: 'codeAgent',
    titleKey: 'admin.llm.functions.CODE_AGENT.name',
    stepKeys: ['admin.llm.functions.CODE_AGENT.description'],
  },
  openAnswerGrader: {
    id: 'openAnswerGrader',
    titleKey: 'admin.llm.functions.OPEN_ANSWER_GRADER.name',
    stepKeys: ['admin.llm.functions.OPEN_ANSWER_GRADER.description'],
  },
  authoring: {
    id: 'authoring',
    titleKey: 'admin.llm.functions.AUTHORING.name',
    stepKeys: ['admin.llm.functions.AUTHORING.description'],
  },
  embedding: {
    id: 'embedding',
    titleKey: 'admin.llm.functions.EMBEDDING.name',
    stepKeys: ['admin.llm.functions.EMBEDDING.description'],
  },
  chatModeration: {
    id: 'chatModeration',
    titleKey: 'admin.llm.chatModeration.name',
    stepKeys: ['admin.llm.chatModeration.description'],
  },
};
