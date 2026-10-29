# Beta85 - sanitized cloud settings defaults

The local distribution APK includes 15 settings merged read-only from the two
AWS device snapshots retrieved on 2026-10-14. Selection follows existing settings
sync ordering: newest changedAt wins, then deviceId for ties. Device identities
and timestamps are not included in the defaults module.

Excluded: camera/frame favorites, camera star ratings, sample descriptors, AWS
credentials and cloud connection settings. No photo data is bundled. Existing
AWS support remains available but no account configuration is added by this seed.

Defaults are applied before app state initializes, only for missing local keys.
A one-time local marker prevents later user resets from being undone. Installing
over an existing copy preserves its settings, favorites and account configuration;
this build does not remove any existing phone data. Later cloud sync behaves as
before if the user configures it.

The signed local build is Beta85/code88. It was requested as a local APK;
AWS's latest public-to-this-account update stays Beta84 unless separately published.

Five targeted checks passed: app modules, bundled defaults, settings sync,
deferred development and capture pipeline. No physical-device checks were run.
