# Nuvio DS beta updates

The `Nuvio DS — Build official beta` workflow checks daily for the latest
published `NuvioMedia/NuvioMobile` beta. It builds from that beta's tag, applies
the DS customizations and updater patch, signs the APK, and publishes a
prerelease in this repository. Existing releases are never replaced. A manual
workflow dispatch defaults to a dry run and does not publish.

The build requires the existing Supabase configuration secrets and
`DEBUG_KEYSTORE_BASE64`. The signing job requires the Android debug keystore
with the `androiddebugkey` alias and standard Android debug passwords. For the
first DS beta, it checks the APK against the previously published
`v1.1.0-debug` build 173. A manual dispatch can explicitly allow a different
signing key for that initial release; an APK signed with the new key cannot
update the old installation. Later DS betas must match the signing certificate
of the latest published DS beta. If the key, reference APK, required patches,
or version checks fail, no release is published.

Nuvio DS checks this repository's DS beta releases when the app opens and
shows its update banner for newer versions. Download and installation require
user action; this is not a background push notification. The first APK with
this updater must be installed manually over an existing installation with the
same package name and signing certificate.

The generated release tag includes `.ds.1` after the upstream beta version.
The Android version code is the upstream code plus 1,000,000; a code that does
not exceed the previously published DS code stops the workflow for review.
The updater changes are derived from the checked-out workflow revision against
the upstream beta 12 commit `a0c3c417`, then applied to each upstream tag. If
upstream changes the corresponding files, the workflow may stop until the
patch and baseline are updated.
