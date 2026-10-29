export async function setupGithubUpdates() {
  const panel = document.querySelector('#githubUpdateSettings');
  const plugin = window.Capacitor?.Plugins?.KonoNativeBridge;
  if (!panel || !plugin?.getGithubUpdateSettings) return;
  const beta = panel.querySelector('input[type="checkbox"]');
  const status = panel.querySelector('output');
  const button = panel.querySelector('button');
  const refresh = value => {
    beta.checked = value.channel === 'beta';
    status.textContent = value.error || `${beta.checked ? 'Beta' : 'Stable'} updates from GitHub. No account or code required.`;
  };
  try { refresh(await plugin.getGithubUpdateSettings()); }
  catch { status.textContent = 'Update settings unavailable'; }
  beta.addEventListener('change', async () => {
    beta.disabled = true;
    try {
      refresh(await plugin.configureGithubUpdates({channel: beta.checked ? 'beta' : 'stable'}));
    } catch (error) {
      beta.checked = !beta.checked;
      status.textContent = error?.message || 'Could not save update channel';
    } finally { beta.disabled = false; }
  });
  button.addEventListener('click', async () => {
    button.disabled = true;
    try {
      await plugin.checkGithubUpdates();
      status.textContent = 'Checking in background; the install prompt appears when ready.';
    } catch (error) { status.textContent = error?.message || 'Could not check for updates'; }
    finally { button.disabled = false; }
  });
}
