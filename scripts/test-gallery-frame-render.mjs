import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
const app=fs.readFileSync(new URL('../web/app.js',import.meta.url),'utf8');
function extract(name,end){return app.slice(app.indexOf(`async function ${name}`),app.indexOf(`\n${end}`,app.indexOf(`async function ${name}`)));}
const calls=[];
const filter={filename:'camera-test',name:'Test',groupFilename:'COLOR'};
const effects={grain:{enabled:false,value:0}},selections={frame:2};
const context=vm.createContext({console,defaults:{intensity:100},state:{},
  getNativeBridge:()=>({async processPhotoStack(payload){calls.push(payload);return {dataUrl:'jpeg',transparentDataUrl:'png',editRecipe:{nativeStack:payload}};}}),
  isNativeFinalStackSaveEligible:()=>true,ensureLutBytes:async()=>new Uint8Array([1]),
  decodeBlobToImage:async()=>({naturalWidth:4000,naturalHeight:3000}),getCameraSaveMaxSide:()=>4032,
  getFilterOutputSize:()=>({width:4000,height:3000}),galleryShotAspect:()=>null,shotAspectOutputSize:(f,size)=>size,bytesToBase64:()=> 'lut',blobToDataUrl:async()=> 'original',
  makeNativeStackFilterPayload:(input,lab,softness,percent,dark,frameId)=>({...input,universalOverlay:frameId,lab,softness,percent,dark}),
  dataUrlToBlob:async value=>value,
});
vm.runInContext(extract('processGalleryPresetDraftWithNativeStack','async function processGalleryPresetDraftWithWebStack'),context);
const job={filename:filter.filename,filter,effects,overlaySelections:selections,outputFilename:'edited.jpg',cameraName:'Test',
  frameId:'none',savedRecipe:{intensity:.42,filter:{...filter,universalOverlay:'old',singleUseLab:false,focusSoftness:false,darkGrain:false}},
  singleUseLabEnabled:true,focusSoftnessEnabled:true,darkGrainEnabled:true};
const result=await context.processGalleryPresetDraftWithNativeStack(job);
assert.equal(calls[0].intensity,.42);assert.equal(calls[0].filter.universalOverlay,'none');
assert.equal(calls[0].filter.lab,false);assert.equal(calls[0].filter.softness,false);assert.equal(calls[0].filter.dark,false);
assert.equal(calls[0].effects,effects);assert.equal(calls[0].overlaySelections,selections);
assert.equal(calls[0].width,4000);assert.equal(calls[0].previewFrameGeometry,true);
assert.equal(result.transparentBlob,'png');assert.equal(result.editRecipe.nativeStack,calls[0]);
job.frameId='stock';await context.processGalleryPresetDraftWithNativeStack(job);
assert.equal(calls[1].filter.name,'Test');assert.equal(calls[1].filter.universalOverlay,'stock');
assert.equal(job.savedRecipe.filter.universalOverlay,'old','Editing never mutates a saved recipe');
const lightroomFilter={id:49,filename:'camera-49',name:'McDonald’s'};
const sourceFileUrl='file:///kono-gallery/photo-edited.jpg';
const lightroom=await context.processGalleryPresetDraftWithNativeStack({
  ...job,filename:lightroomFilter.filename,filter:lightroomFilter,cameraName:'Lightroom Effects',
  lightroomEffects:true,sourceFileUrl,originalFileUrl:'file:///kono-gallery/photo-original.jpg',
});
assert.equal(lightroom.cameraName,'Lightroom Effects');
assert.equal(calls[2].sourceFileUrl,sourceFileUrl);
assert.equal(calls[2].originalFileUrl,undefined,'Lightroom Effects must not bypass the existing edit');
assert.equal(calls[2].dataUrl,undefined,'The edited file is read natively, not decoded in the WebView');
assert.deepEqual(JSON.parse(JSON.stringify(calls[2].filter)),{...lightroomFilter,lightroomEffects:true});
assert.equal(calls[2].previewFrameGeometry,undefined);
assert.equal(lightroom.transparentBlob,undefined);
console.log('Frame renders preserve full-quality dimensions, saved effects/intensity/variants and native flags; stock restoration and PNG drafts passed.');
