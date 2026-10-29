# Synced photo chronology - beta 36

Cloud manifests already preserve each photo's original createdAt timestamp.
Two downstream problems made gallery order inconsistent:

1. Android album export omitted DATE_TAKEN and JPEG EXIF dates. Android could
   therefore organize synced photos by download time. Exports now write the
   original timestamp into MediaStore and EXIF, including UTC offset and
   millisecond precision, without recompressing image pixels.
2. Web pagination switched from date sorting to galleryOffset sorting. Unknown
   offsets were also converted from null to zero. Gallery presentation now uses
   descending createdAt with a deterministic ID tie break, matching Android's
   native index. Offsets remain pagination metadata only.

Existing synced album exports receive a one-time date repair during sync.
The repair uses each saved export receipt and existing filename; it does not
create another copy or recreate an exported image removed from the phone album.
Repair receipts prevent repeated EXIF writes on later sync passes.

Apps explicitly sorting by date added may still display download order; choosing
date taken is necessary in those apps. Device clocks still determine the original
timestamp, so inaccurate clocks across phones cannot be corrected by sorting.
