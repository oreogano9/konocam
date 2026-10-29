# Gallery Rotation - Beta 50

Gallery cards now carry stable item keys. The visible card closest to the
viewport center is remembered while scrolling. Orientation relayout restores
that card to the viewport center instead of resetting both scroll axes to zero.
The obsolete axis is cleared so it cannot offset the new gallery layout.

Restoration ignores its own scroll events and uses a generation guard against
stale animation-frame callbacks. A missing/deleted anchor does not cause an
unrelated photo to be selected. Existing viewer, photo orientation, camera
orientation and capture processing remain unchanged.

Checks: app JavaScript syntax and test-gallery-rotation-anchor.mjs passed.
Physical rotation behavior still requires testing on a connected phone.
