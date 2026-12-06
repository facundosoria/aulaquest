import type { HelpSources } from '../../../../core/ui/help-hint/help-hint.models';
import type { LLM_MODELS_HELP_TOPICS } from './help-topics';

export const LLM_MODELS_HELP_SOURCES: Readonly<
  Record<keyof typeof LLM_MODELS_HELP_TOPICS, HelpSources>
> = {
  tutor: ['defined in admin.llm.functions.TUTOR.description'],
  moderator: ['defined in admin.llm.functions.MODERATOR.description'],
  evaluator: ['defined in admin.llm.functions.EVALUATOR.description'],
  practicalGrader: ['defined in admin.llm.functions.PRACTICAL_GRADER.description'],
  generator: ['defined in admin.llm.functions.GENERATOR.description'],
  agent: ['defined in admin.llm.functions.AGENT.description'],
  codeAgent: ['defined in admin.llm.functions.CODE_AGENT.description'],
  openAnswerGrader: ['defined in admin.llm.functions.OPEN_ANSWER_GRADER.description'],
  authoring: ['defined in admin.llm.functions.AUTHORING.description'],
  embedding: ['defined in admin.llm.functions.EMBEDDING.description'],
  chatModeration: ['defined in admin.llm.chatModeration.description'],
};
