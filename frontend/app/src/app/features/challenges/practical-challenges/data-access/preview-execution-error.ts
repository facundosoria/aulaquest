/** Maps server-owned preview codes to recovery copy without exposing exception text. */
export function previewExecutionErrorKey(code: string | null | undefined): string | undefined {
  const keys: Readonly<Record<string, string>> = {
    PRACTICAL_PREVIEW_GIT_CONFIGURATION_FAILED: 'gitConfiguration',
    PRACTICAL_PREVIEW_SNAPSHOT_CREATION_FAILED: 'snapshotCreation',
    PRACTICAL_PREVIEW_SNAPSHOT_PERSISTENCE_FAILED: 'snapshotPersistence',
    PRACTICAL_PREVIEW_SANDBOX_DISPATCH_FAILED: 'sandboxDispatch',
    PRACTICAL_PREVIEW_LOCAL_DRAFT_UNSUPPORTED: 'localDraftUnsupported',
    PRACTICAL_REFACTORING_PREVIEW_COMPILATION_FAILED: 'compilationFailed',
  };
  const key = code ? keys[code] : undefined;
  return key ? `practicalAuthoringV2.previewErrors.${key}` : undefined;
}
