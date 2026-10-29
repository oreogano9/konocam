# Learning Progress

## Asynchronous Screen Rotation

Introduced: Requesting orientation does not mean Android has resized the
WebView. Revealing a fixed-portrait preview before that resize can mismatch
the overlay and preview geometry. Page intent should decide orientation;
animation classes should only describe animation.

Demonstrated understanding: None recorded yet; the user requested a trial of
the learning workflow, without providing an engineering rationale.

Needs reinforcement: Difference between requesting, settling and revealing.
Cancellation tokens prevent an old operation from reopening a screen after
the app backgrounds or starts another operation.

User-observed evidence: Beta 43 showed portrait gallery before landscape,
and small camera before full screen. Further code inspection found that
full-screen restoration was blocked by the return animation class.
Introduced: Preparing geometry and revealing content should be separate;
the preferred camera geometry is now restored while the gallery covers it.

Current implementation is already authorized as part of fixing rotation.
No pending implementation approval.

Verification: Focused web scenarios and Android unit tests passed. Beta 44
(code 47) is installed on the cable-connected phone and archived in iCloud.
Repeated device transitions returned to the expected layouts in both camera
sizes. User feedback on the final animation remains outstanding.
