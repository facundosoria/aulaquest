/* eslint-disable @typescript-eslint/no-meaningless-void-operator */
import { GIT_ROUTES, type GitRoute } from '@tpi/contracts';

export class FakeGit {
  handleRoute(
    route: string,
    method: 'GET' | 'POST',
    bodyBase64?: string,
  ): { statusCode: number; contentType: string; bodyBase64: string } {
    void bodyBase64;
    if (!GIT_ROUTES.includes(route as GitRoute)) {
      return {
        statusCode: 403,
        contentType: 'text/plain',
        bodyBase64: Buffer.from('403 Forbidden: route not allowlisted\n').toString('base64'),
      };
    }

    if (route === 'info/refs?service=git-upload-pack' && method === 'GET') {
      const payload =
        '001e# service=git-upload-pack\n0000004b0123456789abcdef0123456789abcdef01234567 HEAD\0multi_ack\n0000';
      return {
        statusCode: 200,
        contentType: 'application/x-git-upload-pack-advertisement',
        bodyBase64: Buffer.from(payload).toString('base64'),
      };
    }

    if (route === 'info/refs?service=git-receive-pack' && method === 'GET') {
      const payload =
        '001f# service=git-receive-pack\n0000004b0123456789abcdef0123456789abcdef01234567 refs/heads/main\0report-status\n0000';
      return {
        statusCode: 200,
        contentType: 'application/x-git-receive-pack-advertisement',
        bodyBase64: Buffer.from(payload).toString('base64'),
      };
    }

    if (route === 'git-upload-pack' && method === 'POST') {
      // Mock packfile response
      const payload = '0008NAK\n0000PACK...mockpackfiledata...';
      return {
        statusCode: 200,
        contentType: 'application/x-git-upload-pack-result',
        bodyBase64: Buffer.from(payload).toString('base64'),
      };
    }

    if (route === 'git-receive-pack' && method === 'POST') {
      // Mock unpack ok response
      const payload = '000eunpack ok\n0019ok refs/heads/main\n0000';
      return {
        statusCode: 200,
        contentType: 'application/x-git-receive-pack-result',
        bodyBase64: Buffer.from(payload).toString('base64'),
      };
    }

    return {
      statusCode: 405,
      contentType: 'text/plain',
      bodyBase64: Buffer.from('405 Method Not Allowed\n').toString('base64'),
    };
  }
}
