# Beta84: idle development and maximum capture quality

Android still captures retain the original and capturedAt journal immediately.
The nativePhotoDurable event releases the shutter and commits the film counter
without waiting for image processing. Normal photo recipes queue in FIFO order.
Development begins five seconds after the latest capture, or immediately when
Gallery opens. Every shot resets the idle deadline. Returning to Camera restores
the idle gate; a job already running finishes. Backgrounding pauses new jobs.
Interrupted originals remain in the existing pending-capture recovery journal;
recovery respects the same idle/gallery gate. Finished photos alone enter the
normal gallery/Photos/cloud route. Up to 24 pending native captures are allowed,
with backpressure rather than unbounded memory/storage consumption.

Double exposure keeps immediate processing for the first-shot guide and pair,
so the guide is available before a second shot. RAW and web fallback capture
paths keep their existing acquisition behavior; queued web development uses the
same idle deadline. Development is not an Android background service.

The persisted and synced Highest capture quality toggle defaults off, preserving
the fast zero-shutter-lag mode. When on, CameraX requests maximum available
resolution (including advertised high-resolution modes), maximize-quality
capture, and JPEG quality 100. The original retains that capture resolution.
Normal native developed JPEGs use quality 100. Half-size saving is overridden.
Developed output keeps the existing safe renderer ceiling (up to 4032 px;
complex layouts have smaller safety limits). This is not a tiled full-sensor
developer, nor a promise of undocumented vendor-interpolated camera modes.
Changing quality applies on the next native capture, including a warm camera.

Verification: new idle-policy tests cover five seconds, timer resets, gallery,
background, and return-to-camera. JS regression checks cover durable release,
recipe quality, backpressure, existing capture transitions and counter dedup.
49 runnable JS suites and 85 native unit tests passed. No device is currently
attached, so burst timing and actual negotiated maximum
resolution remain unmeasured. Five unrelated legacy JS harness failures reproduce
unchanged in the archived Beta83; device-transition tests require a debug phone.
