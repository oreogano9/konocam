import assert from 'node:assert/strict';
import fs from 'node:fs';
const read=path=>fs.readFileSync(new URL('../'+path,import.meta.url),'utf8');
const controller=read('android/app/src/main/java/com/konocam/app/KonoCameraController.java');
const store=read('android/app/src/main/java/com/konocam/app/KonoGalleryStore.java');
const pending=read('android/app/src/main/java/com/konocam/app/KonoPendingCaptureStore.java');
const bridge=read('android/app/src/main/java/com/konocam/app/KonoNativeBridgePlugin.java');
assert.match(controller,/onCaptureStarted\(\)\s*\{\s*long capturedAt = System.currentTimeMillis\(\)/);
assert.match(bridge,/pendingCapture.exposureAt = capturedAt/);
assert.match(pending,/capture.metadata.put\("capturedAt", capturedAt\)/);
assert.match(bridge,/\.put\("capturedAt", payload.getLong\("capturedAt"\)\)/);
for(const suffix of ['ORIGINAL','DIGITIZED','']) {
  const date=suffix?'TAG_DATETIME_'+suffix:'TAG_DATETIME';
  const offset=suffix?'TAG_OFFSET_TIME_'+suffix:'TAG_OFFSET_TIME';
  const subsec=suffix?'TAG_SUBSEC_TIME_'+suffix:'TAG_SUBSEC_TIME';
  assert.match(store,new RegExp('exif.setAttribute\\(ExifInterface\\.'+date+', date\\)'));
  assert.match(store,new RegExp('exif.setAttribute\\(ExifInterface\\.'+offset+', "\\+00:00"\\)'));
  assert.ok(store.includes(`exif.setAttribute(ExifInterface.${subsec}, String.format(Locale.US, "%03d", createdAt % 1000))`));
}
assert.match(store,/Instant.ofEpochMilli\(createdAt\).atOffset\(ZoneOffset.UTC\)/);
assert.match(store,/writePhotoDate\(originalFile, createdAt\)/);
assert.match(store,/previous.optLong\("capturedAt", createdAt\)/);
assert.match(store,/DATE_TAKEN, capturedAt/);
assert.match(read('android/app/src/androidTest/java/com/konocam/app/KonoGalleryStoreInstrumentedTest.java'),/captureTimestampSurvivesJpegPngAndEditing/);
console.log('Photo timestamp audit: shutter callback, pending recovery, UTC EXIF plus milliseconds/offsets, original/processed writes, edit retention and MediaStore date paths verified. Device EXIF round-trip still requires a phone.');
