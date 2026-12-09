# Firebase App Distribution setup

The steps the user performs by hand to distribute builds to testers through **Firebase App
Tester** without touching Google Play tracks or `versionCode`s. They involve credentials, so
the agent explains them and the user runs them; the agent never creates keys or enters secrets.

## 1. Enable App Distribution and create a tester group

1. Open [Firebase Console](https://console.firebase.google.com/) and select your project (or
   create/link one for the app).
2. Go to **Release & Monitor → App Distribution** → **Get started**.
3. Under **Testers & Groups**, create a group (for example `internal-testers` or `v2-preview`)
   and add tester emails.
4. Note the **group alias** (the lowercase slug shown next to the group, not necessarily the
   display name). CI passes this alias to `--groups`.

## 2. Find the Firebase App ID

Open **Project Settings → General → Your apps**, select the Android app matching the variant
you are distributing, and copy its **App ID** (`1:<project_number>:android:<hash>`). If
`google-services.json` is already present, it is the `mobilesdk_app_id` entry under the matching
`package_name`.

## 3. Create a dedicated service account and key

Use a separate service account from the Play uploader so Play credentials and Firebase
credentials stay isolated:

1. Enable the Firebase App Distribution API in Google Cloud:
   `https://console.cloud.google.com/apis/library/firebaseappdistribution.googleapis.com`
   with the Firebase project selected → **Enable**.
2. Open `https://console.cloud.google.com/iam-admin/serviceaccounts` in the same project and
   create a service account (for example `firebase-app-distro-uploader`).
3. Grant it only **`Firebase App Distribution Admin`** (`roles/firebaseappdistro.admin`). Do not
   grant project Editor/Owner or Play Console access.
4. Open the service account → **Keys** tab → **Add key → Create new key → JSON** and download
   the key file.

If key creation fails with **Service account key creation is disabled**, the Cloud organization
enforces `iam.disableServiceAccountKeyCreation`. Only an organization policy administrator can
grant an exception for this project.

## 4. Store the secrets and delete the download

Set `FIREBASE_SERVICE_ACCOUNT_JSON` and `FIREBASE_APP_ID` (plus any signing or restored-file
secrets the workflow uses) in the `firebase` environment (or repository secrets when environments
are unavailable), then delete the downloaded JSON key file.

## APK vs. AAB

- **APK (`assemble<Variant>`) — recommended for branch previews:** Works for any variant or
  package name, including a preview flavor with an `applicationIdSuffix` (such as `.beta` or
  `.dev`), and needs no Play Console link. A separate `applicationId` lets testers keep the
  preview build installed side-by-side with the Play Store release.
- **AAB (`bundle<Variant>`):** Requires linking Firebase to Google Play under **Project Settings →
  Integrations → Google Play**, an exact `packageName` match, and at least one existing release
  on Play.

## Signing security

- If you distribute a **preview flavor** or **debug-signed** APK, you do not need the Play
  upload key in the `firebase` environment at all. Using a separate preview keystore (or debug
  signing) keeps the Play upload key restricted strictly to `v*` tag releases.
- If you distribute a **release-signed** build using the Play upload key, restrict the `firebase`
  GitHub Environment's deployment branches or require a reviewer so arbitrary branches cannot read
  the upload key.
- Note that installing an APK signed with a different key over a Play-installed build that shares
  the same `applicationId` will fail on Android (`App not installed` / signature conflict) unless
  testers uninstall first or the preview build uses a distinct `applicationIdSuffix`.

## Tester onboarding

Testers receive an invitation email the first time a build goes out to their group. They accept
the invitation once and install Google's **Firebase App Tester** app; after that, new builds
appear in App Tester with update notifications rather than requiring one-off download links.
