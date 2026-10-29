# Preview Refinement - Beta 58

Normal and temporary Cameras browsers request maximum foreground brightness.
The track uses native inertia on the orientation-correct axis, including both
reverse orientations. Gallery cards no longer retain an obsolete touch axis
after rotation. Camera scene visibility and gallery layout confirmation guard
the native orientation handoff; duplicate foreground resumes do not reset it.

## Photo Style Previews

The viewer's Preview styles button opens a separate read-only chooser. Ratings
and sample reassignment are disabled. It uses the original sidecar; a missing
original falls back to the developed file with an explicit notice. Picking a
camera returns a full-quality draft to the viewer; Save stays explicit and
shooting selection is unchanged.

Temporary sources/results live in app cache KonoStylePreviews, never in Gallery,
Photos or AWS. Native session APIs validate UUIDs/hash keys and atomic metadata;
sessions expire 30 minutes after creation. Cleanup runs in the foreground and
on the next startup/resume, not through a background worker. Session/render
tokens prevent stale selections and previews from crossing photo sessions.

Frame preview geometry comes from stock artwork bounds. Portrait frames remain
portrait and photographs use proportional cover/cropping. INS 70 retains its
square input and performs its existing expansion only once. Normal capture
processing is unchanged. Persistent sample cache version is now v2.

## Chrome And Battery

Settings uses a gear SVG. Gallery transfer/update indicators sit at the landscape
rail's bottom-left, match the heading color, and omit the old extra status dot.
Charging status comes from BatteryManager status, not simply a connected cable.
The currently filling band breathes every two seconds below 100%; earlier bands
stay steady. At 10% or below the red 1.4-second warning takes precedence. Reduced
motion uses steady indicators. Hidden/background battery observation stays off.

## Verification

Targeted JS tests cover readonly behavior, charging boundaries, scroll-axis
reactivity, expiry guards, brightness restoration, ratings/sample races, gallery
save races and transition invariants. Android unit tests pass; instrumentation
tests for temporary cache/geometry compile but were not run on a device. Browser
component checks use explicit image fixtures, not actual native-processed output.
No debug phone was connected. Physical rotation handoffs and full camera/frame
visual parity require device checks. The full web suite still encounters the
pre-existing iOS GIF/video invariant failures.

Built and published to AWS on request, with APK/source archived in iCloud.
No new agents are to be started unless the user explicitly requests them.
