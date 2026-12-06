/**
 * The assessment workbench exposes only the workspace tools needed by students.
 * VS Code contributes Accounts and Manage actions to the activity bar by default;
 * keep those controls out of the student surface, including when the workbench
 * recreates its action bar after startup.
 */
export function installWorkbenchActivityBarPolicy(container: HTMLElement): () => void {
  const style = document.createElement('style');
  style.textContent = [
    '.part.activitybar [aria-label="Accounts"],',
    '.part.activitybar [aria-label="Manage"],',
    '.part.activitybar [title="Accounts"],',
    '.part.activitybar [title="Manage"] { display: none !important; }',
  ].join('');
  container.append(style);

  return () => {
    style.remove();
  };
}
