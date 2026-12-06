import { parseVmFrame, serializeVmFrame, type VmEnvelope } from '@tpi/contracts';
import type { DeviceProofRelay } from './device-proof-relay';

export class FakeGuestAdapter {
  private readonly relay: DeviceProofRelay;
  private readonly receivedFrames: VmEnvelope[] = [];
  private nextRequestId = 1;

  constructor(relay: DeviceProofRelay) {
    this.relay = relay;
  }

  get received(): readonly VmEnvelope[] {
    return [...this.receivedFrames];
  }

  clearReceived(): void {
    this.receivedFrames.length = 0;
  }

  /**
   * Sends a Git request frame from the guest into the broker relay,
   * exercising serialization, parsing, and non-leakage verification.
   */
  async sendGitRequest(
    route: string,
    method: 'GET' | 'POST',
    options?: {
      bodyBase64?: string;
      contentType?: string;
      tamperedHeader?: Record<string, unknown>;
    },
  ): Promise<VmEnvelope> {
    const id = `req-${this.nextRequestId++}`;
    const rawFrame: Record<string, unknown> = {
      v: 1,
      s: 'git',
      id,
      t: 'git-request',
      route,
      method,
      ...(options?.bodyBase64 ? { bodyBase64: options.bodyBase64 } : {}),
      ...(options?.contentType ? { contentType: options.contentType } : {}),
      ...(options?.tamperedHeader ?? {}),
    };

    // Serialize to wire format
    const serializedResult = serializeVmFrame(rawFrame as unknown as VmEnvelope);
    if (!serializedResult.ok) {
      const errEnv: VmEnvelope = {
        v: 1,
        s: 'git',
        id,
        t: 'git-response',
        statusCode: 413,
        contentType: 'text/plain',
        bodyBase64: Buffer.from(`413 Payload Too Large: ${serializedResult.error}`).toString(
          'base64',
        ),
      };
      this.receivedFrames.push(errEnv);
      return errEnv;
    }

    // Host receives line from stream and parses it
    const parsedResult = parseVmFrame(serializedResult.value.trim());
    if (!parsedResult.ok) {
      throw new Error(`Host failed to parse guest frame: ${parsedResult.error}`);
    }

    // Broker relay processes the frame
    const outcome = await this.relay.handleVmGitRequest(parsedResult.value);
    this.receivedFrames.push(outcome.envelope);
    return outcome.envelope;
  }

  /**
   * Helper to request info/refs for upload-pack (git clone/fetch advertisement).
   */
  async requestUploadPackAdvertisement(): Promise<VmEnvelope> {
    return this.sendGitRequest('info/refs?service=git-upload-pack', 'GET');
  }

  /**
   * Helper to request info/refs for receive-pack (git push advertisement).
   */
  async requestReceivePackAdvertisement(): Promise<VmEnvelope> {
    return this.sendGitRequest('info/refs?service=git-receive-pack', 'GET');
  }

  /**
   * Helper to upload packfile (git-upload-pack).
   */
  async uploadPack(body: Buffer): Promise<VmEnvelope> {
    return this.sendGitRequest('git-upload-pack', 'POST', {
      bodyBase64: body.toString('base64'),
      contentType: 'application/x-git-upload-pack-request',
    });
  }

  /**
   * Helper to push commits (git-receive-pack).
   */
  async pushPack(body: Buffer): Promise<VmEnvelope> {
    return this.sendGitRequest('git-receive-pack', 'POST', {
      bodyBase64: body.toString('base64'),
      contentType: 'application/x-git-receive-pack-request',
    });
  }
}
