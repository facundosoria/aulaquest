/**
 * How the authoring header drives a rubric save when it saves several things at once: it reports
 * the outcome itself, so the rubric stays quiet when it worked and only speaks when it failed.
 */
export interface RubricSaveOptions {
  /** Skips the success toast; failures are always reported by the rubric itself. */
  readonly quietSuccess?: boolean;
  /** Also approves the prompts of the AI items the saved plan renders, in the same request. */
  readonly approvePrompts?: boolean;
  /** Called once with whether the rubric was stored. */
  readonly onSettled?: (saved: boolean) => void;
}
