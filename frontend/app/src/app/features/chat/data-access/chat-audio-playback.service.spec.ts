import '@angular/compiler';
import { HttpErrorResponse } from '@angular/common/http';
import { Injector } from '@angular/core';
import { Observable, of, throwError } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { ChatAudioPlaybackService } from './chat-audio-playback.service';
import { ChatService } from './chat.service';

class ChatServiceStub {
  downloadAttachment = vi.fn((attachmentId: string): Observable<Blob> =>
    attachmentId === 'gone'
      ? throwError(() => new HttpErrorResponse({ status: 404 }))
      : throwError(() => new HttpErrorResponse({ status: 500 })),
  );
}

describe('ChatAudioPlaybackService', () => {
  let service: ChatAudioPlaybackService;
  let chat: ChatServiceStub;

  beforeEach(() => {
    chat = new ChatServiceStub();
    service = Injector.create({
      providers: [ChatAudioPlaybackService, { provide: ChatService, useValue: chat }],
    }).get(ChatAudioPlaybackService);
  });

  it('marks an attachment the server no longer has as missing', () => {
    service.load('gone');

    expect(chat.downloadAttachment).toHaveBeenCalledWith('gone');
    expect(service.sources().get('gone')).toEqual({ status: 'missing' });
  });

  it('keeps a transport failure as failed so the person can retry it', () => {
    service.load('broken');

    expect(service.sources().get('broken')).toEqual({ status: 'failed' });
  });

  it('does not download a note whose sound is already missing', () => {
    service.load('gone');
    service.load('gone');

    expect(chat.downloadAttachment).toHaveBeenCalledTimes(1);
  });

  it('frees the object URL of a downloaded note when the session ends', () => {
    const createObjectURL = vi.fn(() => 'blob:note');
    const revokeObjectURL = vi.fn();
    vi.stubGlobal('URL', { createObjectURL, revokeObjectURL });
    chat.downloadAttachment.mockReturnValue(of(new Blob(['audio'])));

    service.load('ready');
    expect(service.sources().get('ready')).toEqual({ status: 'ready', url: 'blob:note' });

    service.reset();
    expect(revokeObjectURL).toHaveBeenCalledWith('blob:note');
    vi.unstubAllGlobals();
  });
});
