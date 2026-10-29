# Public Stable and Beta updates

Repository: https://github.com/oreogano9/kono-updates

Only the distribution README and signed APK/manifest assets are public. Do not
push the application repository, photos, credentials or signing keys here.

## App behavior

- Stable is the default. Advanced settings > App updates > Enable beta updates
  opts this device into Beta. The preference is local, not cloud-synced.
- Downloads are anonymous HTTPS release URLs, not the authenticated GitHub API.
  No GitHub account, token, pairing code, or AWS account is needed for updates.
- Checks run on app return and at most every five foreground minutes. Manual
  Check for update bypasses the interval. New work pauses while captures are
  queued and when backgrounded. An interrupted download restarts later.
- A downloaded APK must match the manifest size/SHA-256, application ID,
  monotonically increasing versionCode, and installed signing certificate.
- The existing ready-before-prompt UI and Android install approval remain.
- Opting out of Beta never downgrades Android. The next Stable must have a newer
  versionCode than the installed beta to generate an update offer.
- AWS still handles private photos/settings, but its APK checker is skipped.

## Publish

Build once using `npm run android:release`, then run one explicit command:

```
node scripts/publish-github-update.mjs --channel beta --publish
node scripts/publish-github-update.mjs --channel stable --publish
```

Only use Stable when the user explicitly approves the build as stable. Both
channels are initialized to signed version 1.0.5/code89 at the user's request.
The uploader checks APK version/signature and public repository visibility,
hides the channel as a draft during replacement, uploads KONO.apk and latest.json,
then publishes. GitHub asset size/digest are checked. No APK credentials are used;
the developer's local gh login is needed for publishing only.

Fixed anonymous URLs:

- https://github.com/oreogano9/kono-updates/releases/download/stable/KONO.apk
- https://github.com/oreogano9/kono-updates/releases/download/beta/KONO.apk

Older AWS-only installations need this migration APK once, manually or through
the final AWS bridge release. Subsequent APK publishing goes to GitHub. Existing
photos/settings/account configuration and signing identity are preserved.

Device update installation still needs hardware verification. Tests cover channel
selection, default/opt-in UI, URL allowlists, signature/hash guards, and publisher
validation. Unrelated existing legacy harness failures are documented separately.
