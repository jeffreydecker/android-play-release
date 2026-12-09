# Troubleshooting

Every entry below happened on a real first release. Read the failed step's log
(`gh run view <id> --log-failed`) before matching against this list, and match on the actual
error text.

## Upload step

**`The caller does not have permission`, right after `Creating a new Edit`**
The key authenticated, so the key, secret, and API are fine. The service account has no access
to this app in Play Console: it was never invited, or was invited without the app attached. Fix
per play-console.md step 4, wait a few minutes, then `gh run rerun <id>`.

**`401` / `invalid_grant` / `unauthorized_client`, before any edit is created**
The key itself is wrong: a truncated secret, the wrong JSON file, a deleted key, or the Google
Play Android Developer API not enabled on the key's project.

**`You must let us know whether your app uses any Foreground Service permissions`, at `Committing
the Edit`** (or the same message for another declared permission)
The bundle uploaded but Play refuses to commit it until the declaration is filed. The catch: the
declaration form often does not appear under App content until Play has registered a bundle with
that permission, and an edit that failed to commit does not count. The way out:

1. Download the bundle from the run's artifacts: `gh run download <id>`.
2. Upload it by hand in Play Console to the internal track. That registers the permission.
3. The declaration now appears under **Monitor and improve → Policy and programs → App
   content** (search for "App content" if it has moved). Complete it. For
   foreground services Play asks for a description, the impact of the task being deferred or
   interrupted, a use case, and a link to a video showing the feature being triggered.
4. Finish that release by hand, and paste the release notes: they only reach Play through the
   workflow, so the manual path has none.

That manual upload **uses up the versionCode**, so the next automated release must be a higher
version. Do not re-run the failed workflow run afterwards; it will be rejected as a duplicate.

The cheap prevention is the setup skill's manifest scan: warn the user about declarations before
the first tag, not after.

**`Changes cannot be sent for review automatically. Please set the query parameter
changesNotSentForReview to true`**, at `Committing the Edit`
Play Console holds changes that must be sent for review by hand, typically after a rejection or
while other changes are pending under **Publishing overview**. Either resolve them there and
re-run, or add `changesNotSentForReview: true` to the upload step. With that set, the release
commits but waits in Publishing overview until someone clicks **Send for review**. The
versionCode is used once the edit commits either way.

**An error naming a track, such as a 404 or `Track not found`**, during `Upload to Play`
A name in `distribution/tracks` does not match a track in Play Console. Closed tracks must be
created by hand first, and the name must match exactly. The edit never committed, so the
versionCode is still free. A re-run reads the same commit and fails the same way. Either create
the missing track in Play Console and re-run, or merge a PR that fixes `distribution/tracks`,
then move the tag to that commit: with an explicit yes,
`git push origin :refs/tags/vX.Y && git tag -d vX.Y`, and tag again. (The exact wording of this
error has not been seen on a real release yet.)

**`Only releases with status draft may be created on draft app`**
The app has never been published. Its first release has to go through Play Console by hand.

**`APK specifies a version code that has already been used` / duplicate version code**
That code is published or was uploaded by hand. Bump the version; codes are never reusable. If
the derived code is below codes published before this setup existed, `versionCodeBase` was set
too low - raise it past the highest published code. It may only ever go up.

## Before the upload

**`vX.Y points at a commit that is not on <branch>`**
The tag is on a branch that was never merged, or on a commit that has since been rewritten.
Nothing secret was restored and nothing was built. Delete the tag, and re-tag the version bump's
commit on the default branch.

**`vX.Y-rc.N points at a commit that is not on any pushed branch on origin`**
You tagged a local pre-release commit before pushing the branch (or after rewriting it). Push
the branch first, delete and recreate the tag on the pushed commit, and push the tag again.

**`Tag vX.Y must match vMAJOR.MINOR[.PATCH][-(alpha|beta|rc).N]`**
The tag name does not match the supported stable or pre-release format (`alpha.1..30`,
`beta.1..30`, or `rc.1..38`, with minor and patch under 100). Delete the tag and re-tag with a
valid version.

**`Tag vX.Y does not match appVersionName`**
The bump PR is not merged, or a commit that predates it got tagged. Delete the tag
(`git push origin :refs/tags/vX.Y && git tag -d vX.Y`), confirm the default branch has the bump,
re-tag the merge commit.

**`File google-services.json is missing`**
The `GOOGLE_SERVICES_JSON` secret is missing or empty, or the workflow writes it to a path the
Google Services plugin does not search for this variant. The plugin's error lists every path it
tried; the restore step must write to one of them.

**Signing fails with a keystore or key password error**
`KEYSTORE_PASSWORD` or `KEY_PASSWORD` is wrong. They are often identical: for a PKCS12 keystore
they must be. To test a JKS locally without changing it,
`keytool -certreq -alias <alias> -keystore <file> > /dev/null` asks for the key password only if
it differs from the store password. Never pass passwords as keytool flags; they land in shell
history.

## After a successful upload

### Release compatibility

**`Required hardware feature declarations are restricting your app's availability`**

Inspect the release variant's merged manifest and packaged feature requirements, not only the
source manifest. An omitted `android:required` on `<uses-feature>` defaults to `true`, and
permissions or an activity's orientation can imply requirements without an explicit declaration.
For example, `screenOrientation="sensorPortrait"` implies `android.hardware.screen.portrait`.
If portrait hardware is not essential to the app, add this directly under `<manifest>`:

```xml
<uses-feature
    android:name="android.hardware.screen.portrait"
    android:required="false" />
```

This removes the installation filter while preserving the activity's orientation preference.
Do not mark genuinely required features optional or remove orientation locks without checking
the app's behavior. Smoke-test relevant flows in the newly eligible window/device configurations.
See [Android's feature-filtering documentation](https://developer.android.com/guide/topics/manifest/uses-feature-element).

Distinguish device-availability findings and diagnostic recommendations from actual review
blockers using the specific Play Console issue and available submission controls. A successful
internal upload does not prove production review is unblocked. If the manifest must change after
an upload, build a replacement with a higher versionCode; do not reuse the uploaded code or move
its tag. Console-only declarations may instead be resolved without changing the bundle.

**`This App Bundle contains native code, and you've not uploaded debug symbols`**

This recommendation concerns native crash diagnostics, separately from Kotlin/Java R8 mappings.
For future bundles, AGP's `ndk.debugSymbolLevel = "SYMBOL_TABLE"` or `"FULL"` can embed available
symbols when the selected NDK tools are installed. Verify actual
`BUNDLE-METADATA/com.android.tools.build.debugsymbols/` entries; the setting alone is not proof.
Pre-stripped dependencies require matching publisher-provided symbols. For an uploaded version,
only provide a symbol ZIP verified against its exact native binaries; a newly rebuilt bundle is
not a replacement for that upload. See
[Android's native-symbol guidance](https://developer.android.com/build/include-native-symbols).

**The release does not show up for a tester**
Publishing to internal testing is not enough: the tester's account must be on the track's tester
list and must accept the opt-in link from the **Testers** tab. Also check **Publishing
overview** - with managed publishing on, approved changes wait for an explicit **Publish
changes**.

**Release notes are missing**
The release went out by hand. Notes reach Play only through the workflow's `whatsNewDirectory`.

## Firebase App Distribution

**`403` / `Caller does not have permission` during Firebase upload**
Either `FIREBASE_SERVICE_ACCOUNT_JSON` lacks the **`Firebase App Distribution Admin`** IAM role
on the Firebase project, or the Firebase App Distribution API
(`firebaseappdistribution.googleapis.com`) is not enabled in Google Cloud. Check both in
`firebase-app-distribution.md`, then re-run the workflow.

**Unknown group / invalid tester group**
`--groups` expects the group **alias** (slug) shown in Firebase Console under **App
Distribution → Testers & Groups**, not the display name.

**AAB upload fails because Firebase is not linked to Google Play**
App Bundles require linking the Firebase project to Google Play under **Project Settings →
Integrations → Google Play**, matching the Play package name, and having at least one release on
Play. If you only want branch testing (or a separate preview `applicationIdSuffix`), configure
`firebase-distribute.yml` to build an APK (`assemble<Variant>`) instead.

**`App not installed` / signature conflict on a tester's phone**
Installing an APK signed with a preview or debug key over a Play-installed build fails when both
use the same `applicationId`. Either uninstall the Play build first, or configure a preview
flavor/build type with `applicationIdSuffix` (such as `.beta`) so both install side by side.

## Local gotchas

**`app/src/<flavor>/google-services.json: no such file or directory` when setting secrets**
Git worktrees do not contain gitignored files. Run secret commands from the main checkout, or use
an absolute path into it.

**A value written to `$GITHUB_ENV` is not visible**
`$GITHUB_ENV` only affects later steps, never the step that writes it. Use `export` within one
step.
