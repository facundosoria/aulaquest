/** A button under the question board: "Entregar" when asking, these three when reviewing it. */
export type DialogAction = 'deliver' | 'previous' | 'next' | 'close';

const DELIVER_ACTIONS: readonly DialogAction[] = ['deliver'];
const REVIEW_ACTIONS: readonly DialogAction[] = ['close', 'previous', 'next'];

/**
 * What the buttons under the question board do: deliver it, or walk the review.
 * @param review whether the board shows the correction
 * @returns the buttons, in the order they are drawn
 */
export const dialogActionsOf = (review: boolean): readonly DialogAction[] =>
  review ? REVIEW_ACTIONS : DELIVER_ACTIONS;

/**
 * Whether a button of the board is off: the review stops at its first and last question.
 * @param action the button
 * @param index the question on the board, from 0
 * @param total how many questions the attempt has
 * @returns true when the button cannot be pressed
 */
export const isDialogActionOff = (action: DialogAction, index: number, total: number): boolean =>
  (action === 'previous' && index === 0) || (action === 'next' && index === total - 1);

/**
 * The i18n key of the label of a button of the board.
 * @param action the button
 * @returns its key in the dictionaries
 */
export const dialogActionLabelOf = (action: DialogAction): string =>
  action === 'deliver' ? 'theoretical.arcade.walkway.deliver' : `common.actions.${action}`;
