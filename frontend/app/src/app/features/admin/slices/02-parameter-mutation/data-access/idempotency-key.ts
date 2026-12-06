/**
 * Compatibility entry point of the parameter mutation idempotency key.
 * The safe UUID implementation lives in core so every feature can use it.
 */
export {
  generateUuidV4 as generateIdempotencyKey,
  type SecureRandomCrypto as IdempotencyCrypto,
} from '../../../../../core/utils/secure-random-uuid';
