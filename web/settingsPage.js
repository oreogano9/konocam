import { DOUBLE_EXPOSURE_AVAILABLE } from './doubleExposure.js';

// Reparent existing controls so their IDs, event handlers and saved values stay intact.
export function organizeSettings({ refreshCamera, restoreCamera }) {
  const panel = document.querySelector('.mobile-camera-panel');
  const advanced = document.querySelector('.advanced-settings-panel');
  document.querySelector('.brand-lockup h1').textContent = 'Settings';
  const section = (title, parent = panel) => {
    const details = document.createElement('details');
    details.className = 'settings-category';
    const summary = document.createElement('summary');
    summary.textContent = title;
    details.append(summary);
    parent.append(details);
    return details;
  };
  const move = (id, parent, text, help) => {
    const input = document.getElementById(id);
    const row = input.closest('label');
    if (text) {
      const span = row.querySelector('span');
      if (span) span.textContent = text;
      else row.firstChild.textContent = `${text} `;
    }
    if (help) {
      const small = document.createElement('small');
      small.className = 'settings-help';
      small.textContent = help;
      (row.querySelector('span') || row).append(small);
    }
    parent.append(row);
    return input;
  };
  const choice = (id, parent, title, labels, help) => {
    const input = move(id, parent);
    const original = input.closest('label');
    original.hidden = true;
    const row = document.createElement('label');
    row.className = 'select-control';
    row.textContent = title;
    const select = document.createElement('select');
    labels.forEach((text, i) => select.add(new Option(text, String(i))));
    const sync = () => { select.value = input.checked ? '1' : '0'; select.disabled = input.disabled; };
    select.addEventListener('change', () => {
      input.checked = select.value === '1';
      input.dispatchEvent(new Event('change', { bubbles: true }));
    });
    input.addEventListener('change', sync);
    document.addEventListener('settings:refresh', sync);
    parent.addEventListener('toggle', sync);
    new MutationObserver(sync).observe(input, { attributes: true, attributeFilter: ['disabled'] });
    row.append(select);
    if (help) {
      const small = document.createElement('small');
      small.className = 'settings-help'; small.textContent = help; row.append(small);
    }
    parent.append(row); sync();
  };
  const shooting = section('Shooting');
  if (DOUBLE_EXPOSURE_AVAILABLE) {
    move('doubleExposureGuideToggle',shooting,'Show first exposure in viewfinder','Composition guide only. Both shots and their combined photo are saved.');
  }
  move('monochromePreviewToggle', shooting, 'Black-and-white viewfinder', 'Preview only. Saved photos use the selected camera.');
  choice('halfSizeSaveToggle', shooting, 'Photo size', ['Full size', 'Half size'], 'Half size reduces image dimensions, not just file size.');
  move('highestQualityToggle', shooting, 'Highest capture quality', 'Maximum Android photo resolution and JPEG quality. Slower shutter; larger originals. Developed images remain within the safe processing size (up to 4032 px). Overrides half-size saves.');
  move('highQualityZoomToggle', shooting, 'Higher quality at 50/70 mm', 'Use maximum capture quality only at 50 and 70 mm. May slow capture; overrides half-size saves at these zooms. Highest capture quality still overrides this for all zooms.');
  move('focusSoftnessToggle', shooting, 'Focus softness', 'Before grain and frames: 28 mm 0.03%, 35 mm 0.05%, 50/70 mm 0.07% of the long edge. Does not change the live viewfinder.');
  move('videoGrainToggle',shooting,'Animated video grain','Off by default. Changes every video frame during development; does not change photo grain.');
  move('videoStabilizationToggle',shooting,'Video stabilization','Strong (300%) shake smoothing plus rolling-shutter correction during development. Crops a little; does not affect recording.');
  move('shutterLongPressActionSelect', shooting, 'Long-press shutter');
  shooting.append(document.getElementById('gifLongPressSettings'));
  move('focusDistanceSelect', document.getElementById('focusLongPressSettings'), 'Focus distance');
  shooting.append(document.getElementById('focusLongPressSettings'));
  const focusHelp = document.createElement('p'); focusHelp.className = 'settings-help';
  focusHelp.textContent = 'Focuses, takes one photo, then restores autofocus.';
  document.getElementById('focusLongPressSettings').append(focusHelp);
  const guides = section('Guides & feedback');
  move('visualLevelToggle', guides, 'Visual level guide', 'Visible in full-screen shooting, including the up/down guide.');
  move('visualLevelClickToggle', guides, 'Click on alignment', 'One haptic click when the guide turns red.');
  document.getElementById('visualLevelClickSetting').classList.add('settings-dependent');
  move('levelGuideToggle', guides, 'Level vibration', 'Pulses near the horizon. Alignment clicks replace these in full screen when enabled.');
  move('zoomHapticsToggle', guides, 'Zoom feedback', 'One, two, three or four pulses for 28, 35, 50 or 70 mm.');
  const gallery = section('Gallery');
  choice('galleryTwoColumnToggle', gallery, 'Portrait columns', ['2 columns', '1 column'], 'Landscape always uses one strip.');
  move('galleryRotationToggle', gallery);
  const limit = move('galleryDisplayLimitSelect', gallery, 'Gallery display limit', 'Older photos stay stored; this only limits the gallery display.');
  ['30 photos', '60 photos', '120 photos', 'All photos'].forEach((text, i) => { limit.options[i].textContent = text; });
  gallery.append(document.getElementById('galleryDisplayLimitWarning'));
  const appearance = section('Appearance');
  move('themeSelect', appearance);
  appearance.append(document.querySelector('.accent-control'));
  move('cameraShellBatteryToggle', appearance, 'Camera battery indicator');
  appearance.append(document.getElementById('cameraBatteryAppearanceControls'));
  move('cameraFilmCounterToggle', appearance, 'Film counter');
  appearance.append(document.getElementById('cameraFilmCounterControls'));
  const cloud = document.querySelector('.android-cloud-sync-settings');
  panel.insertBefore(cloud, appearance);
  cloud.querySelector('.effects-panel__header p').textContent = 'Only favorited photos upload for now. Transfers pause when the app is backgrounded.';
  cloud.querySelector('.cloud-sync-warning').textContent = 'These toggles save immediately. Camera sync off means transfers run in Gallery only.';
  const connection = section('Connection setup', cloud);
  for (const id of ['cloudSyncBucketInput', 'cloudSyncRegionInput', 'cloudSyncPrefixInput', 'cloudSyncAccessKeyInput', 'cloudSyncSecretKeyInput', 'cloudSyncSessionTokenInput']) move(id, connection);
  connection.append(cloud.querySelectorAll('.cloud-sync-warning')[1], document.getElementById('cloudSyncSaveButton'));
  document.getElementById('cloudSyncSaveButton').textContent = 'Save connection';
  const processing = section('Photo processing', advanced);
  const updateSettings = document.getElementById('githubUpdateSettings');
  if (updateSettings) advanced.append(updateSettings);
  choice('singleUseLabToggle', processing, 'Developer', ['Selected camera', 'Single Use Lab - Pro 400H']);
  const warning = panel.querySelector('.settings-warning:not([id])');
  processing.append(warning);
  const updateWarning = () => { warning.hidden = !document.getElementById('singleUseLabToggle').checked; };
  processing.addEventListener('toggle', updateWarning);
  document.addEventListener('settings:refresh', updateWarning);
  document.getElementById('singleUseLabToggle').addEventListener('change', updateWarning); updateWarning();
  const effects = document.getElementById('effectsRoot').closest('section');
  processing.append(effects);
  const help = document.createElement('p'); help.textContent = 'Adjustments are saved for this camera, not every camera.';
  effects.querySelector('.effects-panel__header').append(help);
  const reset = document.createElement('button'); reset.type = 'button'; reset.textContent = 'Restore camera defaults';
  reset.addEventListener('click', () => { if (confirm('Restore the selected camera\'s effect defaults?')) restoreCamera(); });
  effects.append(reset);
  const support = section('Support', advanced);
  support.append(document.getElementById('copySettingsButton'), document.querySelector('.debug-panel'));
  document.querySelector('.debug-panel').open = false;
  advanced.append(support);
  const imports = document.querySelector('.gallery-import-settings');
  const importDetails = document.createElement('details'); importDetails.className = 'gallery-import-menu';
  const importSummary = document.createElement('summary'); importSummary.textContent = 'Import photos';
  importDetails.append(importSummary, imports);
  gallery.append(importDetails);
  panel.addEventListener('toggle', refreshCamera, true);
  advanced.addEventListener('toggle', refreshCamera, true);
  refreshCamera();
}
