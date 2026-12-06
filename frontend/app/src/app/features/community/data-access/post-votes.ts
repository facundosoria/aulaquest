import { errorStatus } from '../../../core/http/user-error-message';
import { ApiError } from '../../../core/models/problem-details.model';
import { UserVote, VoteValue } from './community.models';

/** What a vote changes on a post or an answer. */
export interface VoteState {
  score: number;
  myVote: UserVote;
}

/**
 * The state right after a click, shown before the backend answers: the same vote again cancels it,
 * the other side moves the score by two.
 * @param current the score and vote on screen
 * @param value the button clicked
 * @returns the score and vote to show
 */
export function applyVote(current: VoteState, value: VoteValue): VoteState {
  if (current.myVote === value) return { score: current.score - value, myVote: 0 };
  return { score: current.score - current.myVote + value, myVote: value };
}

/**
 * I18n key of the message for a failed vote.
 * @param error what the vote request threw
 * @returns the key under `community.votes.errors`
 */
export function voteErrorKey(error: unknown): string {
  if (error instanceof ApiError) {
    const slug = (error.problem.type ?? '').split('/').pop() ?? '';
    if (slug === 'self-vote') return 'community.votes.errors.selfVote';
    if (slug === 'conflict' || errorStatus(error) === 409) {
      return 'community.votes.errors.conflict';
    }
    if (slug === 'access-denied' || errorStatus(error) === 403) {
      return 'community.votes.errors.forbidden';
    }
    if (slug === 'community-read-only') return 'community.votes.errors.readOnly';
  }
  return 'community.votes.errors.generic';
}
