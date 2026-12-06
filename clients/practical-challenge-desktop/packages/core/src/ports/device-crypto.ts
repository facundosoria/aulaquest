import type { DeviceKeyPair } from './secure-storage';

/**
 * Ed25519 operations on the device key (CON-205, SES-006). Kept behind a port so the core stays free
 * of Node and the crypto library.
 */
export interface DeviceCryptoPort {
  /** A new key pair: the public key is the raw 32 bytes in base64, as sent at exchange. */
  generateKeyPair(): DeviceKeyPair;
  /** Ed25519 signature, base64, of the UTF-8 bytes of `message`. */
  sign(privateKey: string, message: string): string;
}
