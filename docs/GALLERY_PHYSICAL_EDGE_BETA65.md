# Beta 65: physical-edge header and full-height landscape

The prior fix misinterpreted fixed placement as top-left in screen coordinates.
The approved placement preserves the portrait header on the same physical edge:
rotate the whole portrait header into the landscape rail, with icons rotating
around their centers. Reverse landscape mirrors the rail location, not its art.

The portrait grid's two-ID selector also overrode the landscape top-margin reset.
The corrected selector removes that reservation. Landscape photos now use the
entire viewport height minus the existing 18-pixel top/bottom breathing gutters.
Sync status uses the rail rather than reserving a full-width bottom row.

Sync/update icons now live directly beneath GALLERY inside the title group.
An always-reserved 16-pixel slot keeps the header stable when progress appears.
Upward swipes over style cards at the starting boundary return to shooting,
including when native scrolling cancels pointer events. Rating holds remain.

The earlier header/grid layout was checked in the in-app-browser harness.
Final verification of the added status slot was blocked by a browser connection
failure. Expected bounds are portrait 349x80 and landscape/reverse 80x349,
with landscape grid height 349 and zero top margin. No Chrome tests were used.
Regression checks protect selector specificity, both header rotations, and the
photo-height policy. Device visual verification remains outstanding.
