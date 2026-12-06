import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { describe, expect, it } from 'vitest';

import { CHAT_ROUTES } from '../chat.routes';
import { redirectChatGuard } from './redirect-chat.guard';

@Component({ template: '' })
class DashboardPage {}

const COHORT_ID = '3f2b8c1e-7d4a-4b6e-9a10-5c2d8e7f1a30';

describe('redirectChatGuard', () => {
  async function visit(url: string): Promise<string> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'dashboard', component: DashboardPage },
          { path: 'chat', children: CHAT_ROUTES },
          {
            path: 'courses/:cohortId/chat',
            canActivate: [redirectChatGuard],
            children: [],
          },
        ]),
      ],
    });
    const harness = await RouterTestingHarness.create();
    await harness.navigateByUrl(url);
    return TestBed.inject(Router).url;
  }

  it.each(['/chat', `/chat/${COHORT_ID}`, `/courses/${COHORT_ID}/chat`])(
    'sends %s to the dashboard without opening a chat screen',
    async url => {
      expect(await visit(url)).toBe('/dashboard');
    },
  );
});
