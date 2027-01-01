# Nuvio DS updates

The `Nuvio DS — Build from official release` workflow checks daily for the latest
published `NuvioMedia/NuvioMobile` stable and beta releases. It builds each
available channel separately, applies the DS customizations and updater patch,
signs the APK, and publishes a DS prerelease in this repository. It does not
install the official NuvioMobile APK. Existing releases are never replaced.
An API failure stops that channel's build. A manual workflow dispatch defaults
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
In About settings, users can select stable or beta. Stable offers only DS
builds based on stable upstream releases; beta prefers beta-based DS builds,
falling back to stable when no beta APK is available. The selected channel is
remembered. To avoid downgrades and data loss, an update is offered only when
both its version tag and Android version code are newer than the installed
version. Switching channels may therefore require waiting for a later release.
Older DS versions that recognize stable-based tags but predate channel selection
may offer a stable-based release even when their channel is set to beta; only
the new updater enforces the selected channel.

Release notes include the official release's change list, converted to plain text
for the in-app update dialog.

The generated release tag uses `v1.2.3-beta.4.ds.7` for a beta base and
`v1.2.3-ds.7` for a stable base, with the current DS revision.
The Android version code is 1,000,000 plus 100 times the upstream code plus the
DS revision. The code must exceed the previously published code for the same
channel. Codes can differ across channels; the updater compares the actual code
as well as the version tag before offering an APK. Increment `DS_REVISION`
(1–99) when publishing a new DS revision for the same upstream release; never
replace an existing release.

The complete Android and Compose feature and updater overlay is derived from
the checked-out workflow revision against upstream beta 12 commit `a0c3c417`.
It includes the changes from APK 173, including Serbian Latin translations,
Usenet backup and duration handling, and movie calendar releases. The workflow
applies the overlay to the selected official release and runs Android host tests before
building. If it cannot apply the overlay or a test fails, it stops without
publishing; the overlay and baseline must be reviewed and updated.
