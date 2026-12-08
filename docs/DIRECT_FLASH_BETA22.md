# Direct Flash Only - 1.0.6-beta.22

Android beta only, versionCode 111.

On a camera with a flash unit, Flash On uses the rear LED once, then captures
a fresh still as soon as CameraX confirms the light is on. There is no metered
preflash or flash-off fallback. Lamp confirmation has a 750 ms safety timeout,
not a fixed shutter delay; failure stops the shot and clears the LED request.
The LED turns off after acquisition, before film development.

Flash Off retains its previous capture path. The JPEG and resolution settings
are unchanged. This is a short LED burst, not a synchronized xenon flash.

37 app regression scripts and Android unit tests passed. Instrumentation
compiled. Real flash timing and exposure still need a Jelly Star check.
