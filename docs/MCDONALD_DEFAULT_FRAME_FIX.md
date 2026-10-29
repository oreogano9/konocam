# McDonald's default frame regression

Root cause: web `isFrameDisabledCamera` and Android `isFrameDisabledFilter`
hardcoded camera 49 as disabled. Manual universal selection bypasses this
guard. This rule predates the current work: it exists in commit 117eb0e,
the Android pre-film-beta snapshot. Web history contains earlier frame
changes in c55a07b and a1e05ba; no claim is made about the original rationale.

Fix: remove camera 49 from disabled stock-frame lists and route its region
frame through the same photo-opening placement used by manual selection,
rather than the old randomly transformed crop-to-photo route. Both Android
GPU/CPU and web paths are covered. Camera 51 remains disabled pending its
separate frame work; camera 50's old geometry is unchanged.

Regression script checks stock/manual eligibility and placement policies.
Pixel/device parity remains to be tested; source checks alone do not prove it.
Do not implement rendering workarounds by silently disabling a camera's
stock frame. Track unsupported stages explicitly and test stock versus
manual selection for the same artwork.
