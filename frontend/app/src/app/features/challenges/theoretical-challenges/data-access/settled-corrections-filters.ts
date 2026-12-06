import { toScaleCents } from './grade-scale';
import { SettledCorrectionAnswer } from './settled-corrections.models';

export type CorrectionResult = 'correct' | 'partial' | 'failed';

export interface SettledCorrectionFilters {
  readonly question: string;
  readonly result: CorrectionResult | '';
  readonly gradedBy: SettledCorrectionAnswer['gradedBy'] | '';
}

export function correctionResult(item: SettledCorrectionAnswer): CorrectionResult {
  const score = toScaleCents(item.currentScore, 100);
  if (score === toScaleCents(item.points, 100)) return 'correct';
  return score === 0 ? 'failed' : 'partial';
}

export function readSettledCorrectionFilters(
  query: Readonly<Record<string, string | null>>,
  items: readonly SettledCorrectionAnswer[],
): SettledCorrectionFilters {
  const question = query['question'] ?? '';
  const result = query['result'];
  const gradedBy = query['graded_by'];
  return {
    question:
      /^[1-9]\d*$/.test(question) &&
      Number.isSafeInteger(Number(question)) &&
      items.some(item => item.questionId === Number(question))
        ? question
        : '',
    result: result === 'correct' || result === 'partial' || result === 'failed' ? result : '',
    gradedBy: gradedBy === 'TEACHER' || gradedBy === 'AI' || gradedBy === 'AUTO' ? gradedBy : '',
  };
}

export function filterSettledCorrections(
  items: readonly SettledCorrectionAnswer[],
  filters: SettledCorrectionFilters,
): SettledCorrectionAnswer[] {
  return items.filter(
    item =>
      (!filters.question || item.questionId === Number(filters.question)) &&
      (!filters.result || correctionResult(item) === filters.result) &&
      (!filters.gradedBy || item.gradedBy === filters.gradedBy),
  );
}

export function settledQuestionChoices(items: readonly SettledCorrectionAnswer[]): {
  id: number;
  number: number;
  statement: string;
  count: number;
}[] {
  const questions = new Map<
    number,
    { id: number; number: number; statement: string; count: number }
  >();
  for (const item of items) {
    const question = questions.get(item.questionId);
    if (question) {
      question.count++;
    } else {
      questions.set(item.questionId, {
        id: item.questionId,
        number: item.questionNumber ?? questions.size + 1,
        statement: item.statement,
        count: 1,
      });
    }
  }
  return [...questions.values()];
}
