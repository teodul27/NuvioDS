# Nuvio DS updates

The `Nuvio DS — Build from official release` workflow checks daily for the latest
published `NuvioMedia/NuvioMobile` beta. If no published beta is available, it
uses the latest published stable release instead. A published beta takes
priority even if a stable release was published later; an API failure stops
the workflow rather than triggering the fallback. It builds from that tag,
applies the DS customizations and updater patch, signs the APK, and publishes a
DS prerelease in this repository. It does not install the official NuvioMobile
APK. Existing releases are never replaced. A manual workflow dispatch defaults
to a dry run and does not publish.

The build requires the existing Supabase configuration secrets and
`DEBUG_KEYSTORE_BASE64`. The signing job requires the Android debug keystore
with the `androiddebugkey` alias and standard Android debug passwords. For the
first DS beta, it checks the APK against the previously published
`v1.1.0-debug` build 173. A manual dispatch can explicitly allow a different
signing key for that initial release; an APK signed with the new key cannot
update the old installation. Later DS releases must match the signing certificate
of the latest published DS release. If the key, reference APK, required patches,
or version checks fail, no release is published.

Nuvio DS checks this repository's DS prereleases when the app opens and
shows its update banner for newer versions. Download and installation require
user action; this is not a background push notification. The first APK with
this updater must be installed manually over an existing installation with the
same package name and signing certificate. Existing app versions recognize only
beta-based DS tags; they must first update to a version with stable-base tag
support to receive stable-based DS releases in the app.

Release notes include the official release's change list, converted to plain text
for the in-app update dialog.

The generated release tag uses `v1.2.3-beta.4.ds.7` for a beta base and
`v1.2.3-ds.7` for a stable base, with the current DS revision.
The Android version code is 1,000,000 plus 100 times the upstream code plus
the DS revision. A code that does not exceed the previously published DS code
stops the workflow for review. Increment `DS_REVISION` (1–99) when publishing a
new DS revision for the same upstream release; never replace an existing release.

The complete Android and Compose feature and updater overlay is derived from
the checked-out workflow revision against upstream beta 12 commit `a0c3c417`.
It includes the changes from APK 173, including Serbian Latin translations,
Usenet backup and duration handling, and movie calendar releases. The workflow
applies the overlay to the selected official release and runs Android host tests before
building. If it cannot apply the overlay or a test fails, it stops without
publishing; the overlay and baseline must be reviewed and updated.
