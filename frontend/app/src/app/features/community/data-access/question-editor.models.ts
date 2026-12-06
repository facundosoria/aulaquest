/** Question publication uses the flat community contract. */
export interface QuestionDraft {
  title: string;
  contentMarkdown: string;
  tags: string[];
}

export interface QuestionTag {
  id: string;
  name: string;
  normalizedName: string;
  usageCount: number;
}

export type QuestionField = keyof QuestionDraft;
export type QuestionErrors = Partial<
  Record<QuestionField, 'title' | 'body' | 'tags' | 'serverField'>
>;
