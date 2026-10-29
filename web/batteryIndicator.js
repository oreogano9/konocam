import {batteryDisplay} from './cameraShellAssets.js';

export const BATTERY_APPEARANCE_KEY = 'kono-battery-appearance-v1';
export const BATTERY_DEFAULTS = Object.freeze({
  plasticOpacity:14, plasticBlend:'screen', lightTexture:8,
  glowStrength:40, glowReach:10, pulseMinOpacity:50,
});
export const BATTERY_WINDOWS = Object.freeze([1362,1405,1447,1490,1532]);
export const BATTERY_PREVIEW_WIDTH = 480;

export function normalizeBatteryAppearance(value = {}) {
  const result = {...BATTERY_DEFAULTS};
  for (const key of ['plasticOpacity','lightTexture','glowStrength','glowReach','pulseMinOpacity']) {
    if (typeof value?.[key] === 'number' && Number.isFinite(value[key]))
      result[key] = Math.max(0,Math.min(key === 'glowReach' ? 40 : 100,value[key]));
  }
  if (['screen','normal'].includes(value?.plasticBlend)) result.plasticBlend = value.plasticBlend;
  return result;
}

export function readBatteryAppearance(storage) {
  try { return normalizeBatteryAppearance(JSON.parse(storage.getItem(BATTERY_APPEARANCE_KEY) || '{}')); }
  catch { return {...BATTERY_DEFAULTS}; }
}

export function batteryGlow(color, appearance, shellScale, pulse = 1) {
  const radius = appearance.glowReach * 290 * shellScale / BATTERY_PREVIEW_WIDTH;
  const strength = appearance.glowStrength / 100;
  if (!radius || !strength) return 'none';
  const alpha = coefficient => Math.round(strength * coefficient * pulse).toString(16).padStart(2,'0');
  return `0 0 ${radius*.4*pulse}px ${radius*.08*pulse}px ${color}${alpha(210)},0 0 ${radius*pulse}px ${radius*.2*pulse}px ${color}${alpha(120)}`;
}

export function createBatteryIndicator(storage = localStorage) {
  const element = document.createElement('div');
  element.className = 'minimal-camera-battery';
  element.setAttribute('role','img');
  let appearance = readBatteryAppearance(storage), scale = 1, level = null, charging = false;
  try { storage.setItem(BATTERY_APPEARANCE_KEY,JSON.stringify(appearance)); } catch {}
  const grain = document.createElement('canvas'); grain.width = grain.height = 64;
  const ctx = grain.getContext('2d');
  if (ctx) {
    const pixels = ctx.createImageData(64,64); let seed = 7349;
    for (let i=0;i<pixels.data.length;i+=4) {
      seed=(Math.imul(seed,1664525)+1013904223)>>>0;
      pixels.data[i]=pixels.data[i+1]=pixels.data[i+2]=seed>>>24; pixels.data[i+3]=170;
    }
    ctx.putImageData(pixels,0,0);
    element.style.setProperty('--battery-light-grain',`url("${grain.toDataURL()}")`);
  }
  const bars = BATTERY_WINDOWS.map(x => {
    const bar=document.createElement('span'),plastic=document.createElement('span');
    bar.className='camera-battery-light'; plastic.className='camera-battery-plastic';
    for (const node of [bar,plastic]) {
      node.style.left=`${(x+1)/1672*100}%`; node.setAttribute('aria-hidden','true');
      element.append(node);
    }
    return bar;
  });
  function render() {
    const info=batteryDisplay(level,charging);
    const colors={red:'#ed342b',orange:'#f49b31',green:'#4cdb84'};
    element.style.setProperty('--battery-preview-scale',290*scale/BATTERY_PREVIEW_WIDTH);
    element.style.setProperty('--battery-plastic-opacity',appearance.plasticOpacity/100);
    element.style.setProperty('--battery-plastic-blend',appearance.plasticBlend);
    element.style.setProperty('--battery-pulse-min',appearance.pulseMinOpacity/100);
    bars.forEach((bar,index) => {
      const lit=info.known && index<info.count, color=colors[info.color];
      bar.style.background=lit ? color : '#040404';
      bar.style.setProperty('--battery-light-texture',lit ? appearance.lightTexture/100 : 0);
      bar.style.setProperty('--battery-glow-full',lit ? batteryGlow(color,appearance,scale) : 'none');
      bar.style.setProperty('--battery-glow-soft',lit ? batteryGlow(color,appearance,scale,appearance.pulseMinOpacity/100) : 'none');
      bar.classList.toggle('is-low',info.blink && index===0);
      bar.classList.toggle('is-charging',info.chargingIndex===index);
    });
    element.setAttribute('aria-label',info.known ? `Battery ${Math.round(info.percent)} percent${charging?' charging':''}` : 'Battery unavailable');
  }
  const controls=document.createElement('details'); controls.id='cameraBatteryAppearanceControls';
  controls.className='settings-category';
  const summary=document.createElement('summary'); summary.textContent='Battery appearance'; controls.append(summary);
  const inputs=new Map();
  for (const [key,title] of Object.entries({plasticOpacity:'Plastic opacity',plasticBlend:'Plastic blend',lightTexture:'Light texture',glowStrength:'Glow strength',glowReach:'Glow reach',pulseMinOpacity:'Pulse minimum opacity'})) {
    const label=document.createElement('label'); label.className='select-control';
    const text=document.createElement('span'),output=document.createElement('output'); text.textContent=title+' '; text.append(output);
    const input=document.createElement(key==='plasticBlend'?'select':'input');
    if (key==='plasticBlend') for (const [value,name] of [['screen','Screen'],['normal','Normal']]) input.add(new Option(name,value));
    else {input.type='range'; input.min='0'; input.max=key==='glowReach'?'40':'100'; input.step='1';}
    input.setAttribute('aria-label',title); label.append(text,input); controls.append(label);
    inputs.set(key,{input,output});
    input.addEventListener('input',() => {
      appearance=normalizeBatteryAppearance({...appearance,[key]:key==='plasticBlend'?input.value:Number(input.value)});
      try {storage.setItem(BATTERY_APPEARANCE_KEY,JSON.stringify(appearance));} catch {}
      refreshControls(); render();
    });
  }
  function refreshControls() {
    for (const [key,{input,output}] of inputs) {
      input.value=appearance[key]; output.textContent=key==='plasticBlend'?'':`${appearance[key]}${key==='glowReach'?' px':'%'}`;
    }
  }
  document.addEventListener('settings:refresh',() => {appearance=readBatteryAppearance(storage);refreshControls();render();});
  refreshControls(); render();
  return {element,controls,
    setStatus(value,isCharging=false) {level=value;charging=isCharging===true;render();},
    setScale(value) {if (scale!==value) {scale=value;render();}},
    setActive(active) {element.hidden=!active;element.dataset.active=String(active);},
  };
}
