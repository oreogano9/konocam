// Older synced recipes stored values rather than the complete native stack.
export function galleryFrameRecipe(recipe, defaults) {
  if(recipe?.nativeStack)return structuredClone(recipe.nativeStack);
  const effects=structuredClone(defaults);
  const names={highlights:'highlight',shadows:'shadow'};
  for(const [key,value] of Object.entries({...recipe?.adjustments,...recipe?.konoEffects})) {
    const id=names[key]||key;
    if(effects[id] && Number.isFinite(value))effects[id]={enabled:value!==0,value};
  }
  return {effects,intensity:recipe?.filterIntensity,overlaySelections:recipe?.overlaySelections};
}
