import { ApiError, httpStatusOf } from '../../../core/models/problem-details.model';
import {
  DIFUSION_MAX_BODY_LENGTH,
  DIFUSION_MAX_NAME_LENGTH,
  DIFUSION_MAX_RECIPIENTS,
  SEND_IN_PROGRESS_CODE,
} from './chat-difusion.limits';

/** Dictionary key of the words that explain a failed send, with the values they interpolate. */
export interface DifusionErrorText {
  readonly key: string;
  readonly params?: Readonly<Record<string, number>>;
}

/** The `ApiError` an answer became, looking through the wrappers a request failure may have. */
function apiErrorOf(error: unknown): ApiError | null {
  if (error instanceof ApiError) return error;
  const cause = (error as { cause?: unknown } | null | undefined)?.cause;
  return cause && cause !== error ? apiErrorOf(cause) : null;
}

/** What a 400 asks the sender to fix: the first field the server names that the screen can explain. */
function validationText(error: unknown): DifusionErrorText {
  const fields = (apiErrorOf(error)?.errors ?? []).map(entry => entry.field);
  if (fields.some(field => field.startsWith('recipients.'))) {
    return { key: 'chat.difusion.errors.recipientsInvalid' };
  }
  if (fields.includes('recipients')) {
    return {
      key: 'chat.difusion.errors.recipientsCount',
      params: { max: DIFUSION_MAX_RECIPIENTS },
    };
  }
  if (fields.includes('name')) {
    return { key: 'chat.difusion.errors.nameInvalid', params: { max: DIFUSION_MAX_NAME_LENGTH } };
  }
  if (fields.includes('body')) {
    return { key: 'chat.difusion.errors.bodyInvalid', params: { max: DIFUSION_MAX_BODY_LENGTH } };
  }
  return { key: 'chat.difusion.errors.validation' };
}

/**
 * Why a diffusion message was not sent, in words the sender can act on. The user never sees the
 * backend text: the key picks the screen's own sentence from the status, the contract code and the
 * fields of the refusal.
 */
export function difusionErrorText(error: unknown): DifusionErrorText {
  const status = httpStatusOf(error);
  if (status === 400 || status === 422) return validationText(error);
  if (status === 403) return { key: 'chat.difusion.errors.forbidden' };
  if (status === 404) return { key: 'chat.difusion.errors.notFound' };
  if (status === 409) {
    // The same request still going is not a campaign that changed: the retry gets its result.
    return apiErrorOf(error)?.code === SEND_IN_PROGRESS_CODE
      ? { key: 'chat.difusion.errors.inProgress' }
      : { key: 'chat.difusion.errors.conflict' };
  }
  return { key: 'chat.difusion.sendFailed' };
}
