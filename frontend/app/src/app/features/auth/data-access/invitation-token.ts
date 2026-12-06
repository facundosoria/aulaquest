/** Reads `#token=` once and wipes the fragment in the same tick. */
export function consumeInvitationToken(fragment: string | null, clearFragment: () => void): string {
  clearFragment();
  if (!fragment?.startsWith('token=')) return '';
  try {
    return decodeURIComponent(fragment.slice('token='.length));
  } catch {
    return '';
  }
}
