export const SHELL_BATTERY_KEY='kono-shell-battery';
export const SHELL_ASSETS={battery:'./assets/minimal-camera/overlay-flat-battery.png',plain:'./assets/minimal-camera/overlay-flat-no-battery.png'};

// Source windows omit generated transparent padding, without editing the PNGs.
export const FILM_LABELS={
  'camera-0': ['135-b',887,1774,295,16,298,1742],
  'camera-4': ['135-gr',887,1774,335,16,217,1739],
  'camera-16':['120-sg',887,1774,280,26,327,1721],
  'camera-22':['135-m3',887,1774,296,10,296,1753],
  'camera-25':['roma',891,1765,298,52,296,1660],
  'camera-27':['pen',1024,1536,369,33,286,1470],
  'camera-32':['503cw',887,1774,327,38,234,1699],
  'camera-37':['minilux',886,1775,303,26,283,1726],
  'camera-38':['135-a',887,1774,283,19,322,1734],
  'camera-42':['ins-a',887,1774,301,15,287,1744],
  'camera-43':['135-tc',738,2132,217,86,305,1963],
  'camera-44':['swirly-2',889,1769,304,3,282,1761],
  'camera-46':['ins-70',887,1774,305,5,279,1765],
  'camera-48':['135-p',971,1619,372,12,228,1595],
  'camera-49':['mcdonalds',887,1774,306,8,275,1758],
  'camera-52':['120-m7',887,1774,299,28,290,1715],
  'camera-53':['pink-translucent',971,1619,392,52,191,1523],
};

export function filmLabelAsset(filename) {
  const label=FILM_LABELS[filename];
  if(label) {
    const [name,width,height,x,y,w,h]=label;
    return {src:`./assets/minimal-camera/film-label-${name}-minimal-vintage.png`,width,height,viewBox:`${x} ${y} ${w} ${h}`};
  }
  const id=Number(String(filename).replace('camera-',''));
  const variant=id===26?'rainbow':[4,16,17,22,25,27,38,51].includes(id)?'yellow':['cyan','magenta','yellow'][Math.abs(id||0)%3];
  return {src:`./assets/minimal-camera/film-label-${variant}.png`,width:728,height:2160,viewBox:'90 30 530 2100'};
}

export function batteryDisplay(value,charging=false) {
  if(value==null || typeof value==='boolean' || (typeof value==='string' && !value.trim()) || !Number.isFinite(Number(value)))return {known:false,count:0,color:'empty',blink:false};
  const percent=Math.max(0,Math.min(100,Number(value)));
  const count=Math.max(1,Math.ceil(percent/20));
  const result={known:true,percent,count,color:count===1?'red':count<=3?'orange':'green',blink:percent<=10};
  if(charging && percent>10 && percent<100)result.chargingIndex=count-1;
  return result;
}
