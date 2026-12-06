import { createServer, type IncomingMessage, type Server, type ServerResponse } from 'node:http';
import type { AddressInfo } from 'node:net';
import type { MockGatewayOptions, RecordedGatewayRequest } from './types';

export class MockGatewayAdapter {
  private server: Server | null = null;
  private addressInfo: AddressInfo | null = null;
  private readonly options: MockGatewayOptions;
  private readonly recordedRequests: RecordedGatewayRequest[] = [];
  public customHandler?: (req: IncomingMessage, res: ServerResponse) => boolean;

  constructor(options: MockGatewayOptions) {
    this.options = options;
  }

  async start(): Promise<void> {
    const port = this.options.port ?? 0;
    const host = this.options.host ?? '127.0.0.1';

    await new Promise<void>((resolve, reject) => {
      this.server = createServer((req, res) => {
        void this.handleRequest(req, res);
      });
      this.server.on('error', reject);
      this.server.listen(port, host, () => {
        this.addressInfo = this.server?.address() as AddressInfo;
        resolve();
      });
    });
  }

  async stop(): Promise<void> {
    if (!this.server) return;
    await new Promise<void>((resolve) => {
      this.server?.close(() => {
        resolve();
      });
      this.server = null;
      this.addressInfo = null;
    });
  }

  baseUrl(): string {
    if (!this.addressInfo) {
      throw new Error('MockGatewayAdapter is not started');
    }
    return `http://${this.addressInfo.address}:${this.addressInfo.port}`;
  }

  getRecordedRequests(): readonly RecordedGatewayRequest[] {
    return [...this.recordedRequests];
  }

  clearRecordedRequests(): void {
    this.recordedRequests.length = 0;
  }

  private async handleRequest(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const chunks: Buffer[] = [];
    for await (const chunk of req as AsyncIterable<Buffer | string>) {
      chunks.push(typeof chunk === 'string' ? Buffer.from(chunk) : chunk);
    }
    const body = Buffer.concat(chunks);

    const recorded: RecordedGatewayRequest = {
      method: req.method ?? 'GET',
      url: req.url ?? '/',
      headers: { ...req.headers },
      body,
    };
    this.recordedRequests.push(recorded);

    if (this.customHandler && this.customHandler(req, res)) {
      return;
    }

    const expectedPrefix = `/api/practical-challenge/assessment/git/${this.options.sessionId}/repo.git/`;
    if (!req.url?.startsWith(expectedPrefix)) {
      res.writeHead(404, { 'content-type': 'text/plain' });
      res.end('404 Not Found: Path does not match assessment git repository');
      return;
    }

    // Security & Identity header verification
    const authHeader = req.headers['authorization'];
    if (authHeader !== `Bearer ${this.options.expectedBearer}`) {
      res.writeHead(401, { 'content-type': 'text/plain' });
      res.end('401 Unauthorized: Invalid or missing bearer token');
      return;
    }

    if (req.headers['x-assessment-contract'] !== '1.0') {
      res.writeHead(400, { 'content-type': 'text/plain' });
      res.end('400 Bad Request: Missing or invalid X-Assessment-Contract header');
      return;
    }

    if (req.headers['x-assessment-device-proof'] !== this.options.expectedProof) {
      res.writeHead(403, { 'content-type': 'text/plain' });
      res.end('403 Forbidden: Invalid device proof signature');
      return;
    }

    if (req.headers['x-assessment-install-id'] !== this.options.expectedInstallId) {
      res.writeHead(403, { 'content-type': 'text/plain' });
      res.end('403 Forbidden: Invalid install ID');
      return;
    }

    if (req.headers['x-assessment-challenge-id'] !== this.options.expectedChallengeId) {
      res.writeHead(403, { 'content-type': 'text/plain' });
      res.end('403 Forbidden: Invalid challenge ID');
      return;
    }

    const subPath = req.url.slice(expectedPrefix.length);

    // info/refs?service=git-upload-pack
    if (subPath === 'info/refs?service=git-upload-pack' && req.method === 'GET') {
      const payload =
        '001e# service=git-upload-pack\n0000004b0123456789abcdef0123456789abcdef01234567 HEAD\0multi_ack\n0000';
      res.writeHead(200, { 'content-type': 'application/x-git-upload-pack-advertisement' });
      res.end(payload);
      return;
    }

    // info/refs?service=git-receive-pack
    if (subPath === 'info/refs?service=git-receive-pack' && req.method === 'GET') {
      const payload =
        '001f# service=git-receive-pack\n0000004b0123456789abcdef0123456789abcdef01234567 refs/heads/main\0report-status\n0000';
      res.writeHead(200, { 'content-type': 'application/x-git-receive-pack-advertisement' });
      res.end(payload);
      return;
    }

    // git-upload-pack
    if (subPath === 'git-upload-pack' && req.method === 'POST') {
      const payload = '0008NAK\n0000PACK...mock-packfile-stream-ok...';
      res.writeHead(200, { 'content-type': 'application/x-git-upload-pack-result' });
      res.end(payload);
      return;
    }

    // git-receive-pack
    if (subPath === 'git-receive-pack' && req.method === 'POST') {
      const pushTrigger = req.headers['x-assessment-push-trigger'];
      if (!pushTrigger || !['STUDENT', 'AUTO_PERIODIC', 'SUBMIT'].includes(pushTrigger as string)) {
        res.writeHead(400, { 'content-type': 'text/plain' });
        res.end('400 Bad Request: Missing or invalid X-Assessment-Push-Trigger header');
        return;
      }
      const payload = '000eunpack ok\n0019ok refs/heads/main\n0000';
      res.writeHead(200, { 'content-type': 'application/x-git-receive-pack-result' });
      res.end(payload);
      return;
    }

    res.writeHead(404, { 'content-type': 'text/plain' });
    res.end('404 Not Found: Unknown subpath or method');
  }
}
