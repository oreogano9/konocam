// NOMO regions are W|L|R|H|T|B, not CSS margin order.
export function photoRegion(raw) {
  if (typeof raw !== 'string') return null;
  const values = raw.split('|').map(Number);
  if (values.length !== 6 || values.some(value => !Number.isFinite(value))) return null;
  const [width, left, right, height, top, bottom] = values;
  if (width <= 0 || height <= 0 || Math.min(left, right, top, bottom) < 0
      || left + right >= width || top + bottom >= height) return null;
  return {width, height, x: left, y: top, photoWidth: width-left-right, photoHeight: height-top-bottom};
}

function stem(path) {
  return path.split('/').pop().replace(/\.[^.]+$/, '').toLowerCase();
}

export function buildOverlayCatalog(cameras) {
  const catalog = [];
  for (const camera of cameras) {
    for (const [role, paths] of Object.entries(camera.overlayAssets ?? {})) {
      for (const path of paths) {
        // This is camera-menu artwork, not a photographic dust texture.
        if (stem(path) === 'settings-display-dust') continue;
        const effect = (camera.filters ?? []).find(effect => {
          const names = effect.params?.name?.split('|') ?? effect.params?.ImageNames ?? [];
          return names.some(name => String(name).toLowerCase() === stem(path));
        });
        const params = effect?.params ?? {};
        const defaultMode = {grain:'overlay', dust:'screen', leak:'screen', vignette:'multiply', water:'nomo-soft-light'}[role] ?? 'normal';
        const mode = String(params.mode ?? defaultMode).toLowerCase();
        const region = photoRegion(params.region);
        const complex = effect?.type?.toLowerCase() === 'mixture' || params.replace === '1';
        const value = Number(effect?.value ?? params.v ?? (role === 'blend' ? 1 : 10));
        const alpha = role === 'frame' || role === 'blend' && ['screen','srcover','source-over'].includes(mode) ? 1
          : Math.max(0, Math.min(1, Number.isFinite(value) ? (role === 'blend' ? value : value/10) : 1));
        catalog.push({
          id: `${camera.filename}:${role}:${stem(path)}`, sourceCamera: camera.filename,
          cameraName: camera.name, name: stem(path), role, path,
          mode, alpha, region, orientation: params.only ?? null,
          fillMode: params.fillmode ?? 'fill', autoRotate: params.autorotate === '1',
          randomMirror: params.mirrorrandom === '1',
          effect: effect ? structuredClone(effect) : null,
          application: complex ? 'special-compositor' : region ? (role === 'frame' ? 'photo-opening' : 'positioned-texture') : 'texture',
          universalReady: !complex && (!params.region || region !== null),
        });
      }
    }
  }
  return catalog;
}

// undefined preserves the stock recipe; null removes its decorative artwork.
export function buildFrameSetCatalog(cameras) {
  const variants = buildOverlayCatalog(cameras).filter(entry => entry.role === 'frame'
    || entry.role === 'blend' && /^frame[-_]/i.test(entry.name));
  const groups = new Map();
  for (const entry of variants) {
    const key = `${entry.sourceCamera}:${entry.role}:${JSON.stringify(entry.effect)}`;
    let group = groups.get(key);
    if (!group) {
      const camera = cameras.find(camera => camera.filename === entry.sourceCamera);
      const associatedAssets = structuredClone(camera.overlayAssets ?? {});
      if (associatedAssets.dust) associatedAssets.dust = associatedAssets.dust.filter(path => stem(path) !== 'settings-display-dust');
      group = {...entry, paths: [], variantIds: [], associatedAssets,
        associatedEffects: structuredClone((camera.filters ?? []).filter(effect =>
          ['frame','blend','water'].includes(String(effect.type).toLowerCase()))),
        effectDefaults: {}};
      for (const [role, id] of [['grain','nomoGrain'],['dust','dust'],['leak','lightLeak'],['vignette','vignette']]) {
        if (associatedAssets[role]?.length) group.effectDefaults[id] = Number(camera.defaults?.[id] ?? 5);
      }
      groups.set(key, group);
    }
    group.paths.push(entry.path);
    group.variantIds.push(entry.id);
  }
  return [...groups.values()];
}

export function withOverlayChoice(camera, choice) {
  if (choice === undefined) return camera;
  if (choice && !choice.universalReady) throw new Error('This artwork needs a special compositor');
  const filter = structuredClone(camera);
  const decorative = new Set(['frame','blend','water','mixture']);
  filter.filters = (filter.filters ?? []).filter(effect => !decorative.has(String(effect.type).toLowerCase()));
  filter.overlayAssets ??= {};
  for (const role of ['frame','blend','water']) delete filter.overlayAssets[role];
  filter.universalOverlay = choice?.id ?? 'none';
  if (!choice) return filter;
  if (choice.paths) {
    // Keep the selected camera's color recipe, but replace its photographic
    // artwork with the complete source-camera set, not a single frame variant.
    for (const role of ['grain','dust','leak','vignette','frame','blend','water']) delete filter.overlayAssets[role];
    Object.assign(filter.overlayAssets, structuredClone(choice.associatedAssets));
    filter.overlayAssets[choice.role] = [...choice.paths];
    filter.filters.push(...structuredClone(choice.associatedEffects).filter(effect => {
      if (String(effect.type).toLowerCase() === choice.role) return JSON.stringify(effect) === JSON.stringify(choice.effect);
      const names = effect.params?.name?.split('|') ?? [];
      const role = String(effect.type).toLowerCase();
      return filter.overlayAssets[role]?.some(path => names.includes(stem(path)));
    }));
    filter.overlaySetEffects = Object.fromEntries(Object.entries(choice.effectDefaults)
      .map(([id,value]) => [id,{enabled:true,value}]));
    filter.randomizedOverlaySet = true;
    return filter;
  }
  const originalStage = String(choice.effect?.type ?? '').toLowerCase();
  const effect = ['frame','blend','water'].includes(originalStage) ? structuredClone(choice.effect) : {
    type:choice.mode === 'screen' ? 'Water' : 'Blend',
    value:choice.alpha * (choice.mode === 'screen' ? 10 : 1),
    params:{mode:choice.mode,name:choice.name},
  };
  // Keep the original region and transform recipe, but bind just this variant.
  effect.params ??= {};
  effect.params.name = choice.name;
  const role = String(effect.type).toLowerCase();
  if (!['frame','blend','water'].includes(role)) throw new Error('Unsupported universal overlay stage');
  filter.overlayAssets[role] = [choice.path];
  filter.filters.push(effect);
  return filter;
}
