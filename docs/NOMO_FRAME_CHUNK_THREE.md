# Chunk 3: 620 B and Lunar Rabbits

620 B's original six frame files are enabled for the stock camera. Frame
selection uses the persisted per-photo stackTransform seed, not a fixed recipe
hash. Reprocessing the same shot retains its choice; a manually selected
singleton frame remains fixed. Original region: 2000|101|110|2956|87|264.

Lunar Rabbits uses its extracted mcdonald-photo frame and region
4032|235|230|3024|175|175. Removed the stock-only crop-to-photo exception in
web and both Android compositors; stock and manual frame placement now agree.
The referenced faddon-box asset is still absent and is not fabricated.

Rainbow is unchanged. M3's special Mixture compositor remains pending.
Static eligibility, asset and selection-policy tests are available in
scripts/test-frame-chunk-three.mjs. Portrait/landscape device visual fidelity
still requires verification; this is not a claim of full original parity.
