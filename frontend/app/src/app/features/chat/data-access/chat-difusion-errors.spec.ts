import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { ApiError } from '../../../core/models/problem-details.model';
import { difusionErrorText } from './chat-difusion-errors';

function refusal(status: number, code: string | null, fields: readonly string[] = []): ApiError {
  return new ApiError(
    {
      type: 'about:blank',
      title: 'Error',
      status,
      detail: 'The backend text, which the user must never see',
      instance: '',
      requestId: 'r-1',
      ...(code ? { code } : {}),
      errors: fields.map(field => ({ field, code: 'VALIDATION_INVALID_VALUE', params: {} })),
    },
    null,
  );
}

describe('difusionErrorText', () => {
  it.each([
    [403, 'chat.difusion.errors.forbidden'],
    [404, 'chat.difusion.errors.notFound'],
    [409, 'chat.difusion.errors.conflict'],
    [500, 'chat.difusion.sendFailed'],
    [503, 'chat.difusion.sendFailed'],
  ])('answers a %i with its own sentence', (status, key) => {
    expect(difusionErrorText(refusal(status, null)).key).toBe(key);
    expect(difusionErrorText(new HttpErrorResponse({ status })).key).toBe(key);
  });

  it('answers a failure with no status, such as a lost connection, as a failed send', () => {
    expect(difusionErrorText(new HttpErrorResponse({ status: 0 })).key).toBe(
      'chat.difusion.sendFailed',
    );
    expect(difusionErrorText(new Error('boom')).key).toBe('chat.difusion.sendFailed');
    expect(difusionErrorText(null).key).toBe('chat.difusion.sendFailed');
  });

  it('tells a request that is still being sent from a campaign that changed', () => {
    expect(difusionErrorText(refusal(409, 'NOTIFICATIONS_CHAT_SEND_IN_PROGRESS')).key).toBe(
      'chat.difusion.errors.inProgress',
    );
    expect(difusionErrorText(refusal(409, 'NOTIFICATIONS_CHAT_COURSE_ARCHIVED')).key).toBe(
      'chat.difusion.errors.conflict',
    );
  });

  it('reads the code through a wrapper around the failure', () => {
    const wrapped = { cause: refusal(409, 'NOTIFICATIONS_CHAT_SEND_IN_PROGRESS') };

    expect(difusionErrorText(wrapped).key).toBe('chat.difusion.errors.inProgress');
  });

  it.each([
    [['recipients.user_id'], 'chat.difusion.errors.recipientsInvalid', undefined],
    [['recipients.course_id'], 'chat.difusion.errors.recipientsInvalid', undefined],
    [['recipients'], 'chat.difusion.errors.recipientsCount', { max: 500 }],
    [['name'], 'chat.difusion.errors.nameInvalid', { max: 120 }],
    [['body'], 'chat.difusion.errors.bodyInvalid', { max: 2000 }],
    [['other'], 'chat.difusion.errors.validation', undefined],
    [[], 'chat.difusion.errors.validation', undefined],
  ])('explains a 400 on %j', (fields, key, params) => {
    const text = difusionErrorText(refusal(400, 'VALIDATION_ERROR', fields));

    expect(text.key).toBe(key);
    expect(text.params).toEqual(params);
  });

  it('puts a bad recipient before a bad name when both are named', () => {
    const text = difusionErrorText(
      refusal(400, 'VALIDATION_ERROR', ['name', 'recipients.user_id']),
    );

    expect(text.key).toBe('chat.difusion.errors.recipientsInvalid');
  });

  it('answers a 422 like a 400', () => {
    expect(difusionErrorText(refusal(422, 'VALIDATION_ERROR', ['body'])).key).toBe(
      'chat.difusion.errors.bodyInvalid',
    );
  });

  it('answers a 400 that is not an ApiError, with no fields to read, with the general sentence', () => {
    expect(difusionErrorText(new HttpErrorResponse({ status: 400 })).key).toBe(
      'chat.difusion.errors.validation',
    );
  });

  it('never returns the text the backend sent', () => {
    const text = difusionErrorText(refusal(400, 'VALIDATION_ERROR', ['name']));

    expect(JSON.stringify(text)).not.toContain('backend text');
  });
});
