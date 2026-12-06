import { ChangeDetectionStrategy, Component, input, model, output } from '@angular/core';
import { SurveyQuestion, SurveyValue } from './survey.models';

/** Form that renders a list of questions and emits every answer on submit. */
@Component({
  selector: 'generic-survey',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './survey.html',
  styleUrl: './survey.css',
})
export class GenericSurvey {
  /** Heading of the form. */
  readonly title = input('Encuesta');
  /** Visible label of the submit button. */
  readonly submitLabel = input('Enviar');
  /** Questions to render, in order. */
  readonly questions = input<SurveyQuestion[]>([]);
  /** Answers keyed by question id (two-way). */
  readonly value = model<SurveyValue>({});
  /** Emits every answer when the form is submitted. */
  readonly submitted = output<SurveyValue>();

  /** Answer of a multi-choice question as a list. */
  asList(id: string): string[] {
    const current = this.value()[id];
    return Array.isArray(current) ? current : [];
  }

  /** Answer of a text question. */
  asText(id: string): string {
    const current = this.value()[id];
    return typeof current === 'string' ? current : '';
  }

  /** Answer of a numeric question. */
  asNumber(id: string): number {
    const current = this.value()[id];
    return typeof current === 'number' ? current : 0;
  }

  setSingle(id: string, optionId: string): void {
    this.patch(id, optionId);
  }

  toggleMulti(id: string, optionId: string): void {
    const list = this.asList(id);
    const next = list.includes(optionId)
      ? list.filter(item => item !== optionId)
      : [...list, optionId];
    this.patch(id, next);
  }

  setRating(id: string, score: number): void {
    this.patch(id, score);
  }

  setText(id: string, text: string): void {
    this.patch(id, text);
  }

  submit(): void {
    this.submitted.emit(this.value());
  }

  private patch(id: string, next: string | string[] | number): void {
    this.value.set({ ...this.value(), [id]: next });
  }

  stars(max: number): number[] {
    return Array.from({ length: max }, (_, i) => i + 1);
  }
}
