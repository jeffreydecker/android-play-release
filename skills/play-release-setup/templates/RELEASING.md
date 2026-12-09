# Releasing

A release is two steps: merge a PR that bumps `appVersionName` in `__BUILD_FILE__`, then tag the
merge commit.

```bash
git tag v1.2 && git push origin v1.2
```

With the `play-release` skill installed, asking your agent to release does both, and prompts
for the version and release notes.

The tag builds a signed bundle and uploads it to the Play testing tracks listed in
`distribution/tracks`: the **internal** track unless the bump PR changed it. Promoting to
production stays manual, in Play Console.

## How it works

```
version bump PR ──merge──▶ default branch ──tag v1.2──▶ .github/workflows/release.yml
    ├─ verify the tag matches appVersionName
    ├─ restore the upload keystore and any gitignored build files from secrets
    ├─ build and sign the bundle
    ├─ upload it with the release notes to the tracks in distribution/tracks
    └─ archive the bundle on the run
                                    ▼
         Play Console: internal or closed track ──(you, by hand)──▶ production
```

**The version lives in the build file.** `appVersionName` is the only version literal.
`versionCode` is derived from it - `1.2.3` becomes `versionCodeBase + 1020399`, and `2.0-rc.1`
becomes `versionCodeBase + 2000061` - so the two cannot drift apart. Stable releases use
`MAJOR.MINOR` or `MAJOR.MINOR.PATCH` (slot `99`), while pre-releases use
`-(alpha|beta|rc).N` (`alpha.1..30` → slots `1..30`, `beta.1..30` → `31..60`, `rc.1..38` →
`61..98`). Minor and patch must stay under 100. CI refuses to build a tag that disagrees with the
build file.

Because the version belongs to the commit rather than to the CI run, a failed run consumes
nothing: re-run it and it is an exact retry. Any tag rebuilds to the same version locally.

**Codes only go up.** Play retires a `versionCode` permanently once a bundle with it has been
uploaded, even if it was never rolled out. `versionCodeBase` may be raised, never lowered.

**Signing** reads `keystore.properties` at the repo root locally, or the `KEYSTORE_FILE`,
`KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` environment variables in CI. With neither,
the release build compiles unsigned.

**Release notes** are `distribution/whatsnew/whatsnew-<locale>`, one file per store listing
language, each at most 500 characters. Going over fails the upload after the whole build. Add a
language with a sibling file such as `whatsnew-es-ES`.

**Who gets a release** is `distribution/tracks`, one track per line, set in the bump PR. Play
attaches testers to tracks, not to releases, so a release for a smaller group goes to a closed
testing track whose testers are that group. Create the track once in Play Console (**Test and
release → Testing → Closed testing → Create track**), choose its email lists or Google Groups,
and share its opt-in link. Then name it in `distribution/tracks`:

```
internal      # everyone on the internal tester list (the default)
qa            # a closed testing track named qa in Play Console
```

Someone who has opted into internal testing does not get closed-track builds, so keep each tester
on one track. Closed-track releases may wait for Play's review. Production and open testing are
refused. To give an already uploaded build to another group, promote it in Play Console instead
of re-tagging; its versionCode cannot be uploaded again.

Pre-release tags (`v2.0-alpha.1`, `v2.0-beta.1`, `v2.0-rc.1`) may be cut from any pushed
branch (such as `v2` or `release/2.0`) targeting a closed track in `distribution/tracks`,
leaving the default branch and `internal` free for hotfixes. Keep default-branch hotfix smoke
testers off a higher-versioned pre-release track, since Play always delivers the highest
`versionCode` across tracks a user belongs to.

**Deobfuscation:** the R8 mapping travels inside the bundle, and Play extracts it. Nothing to
upload separately.

## One-time setup

### Signing key

Use the upload key the app is already published with. **Do not generate a new one** for an app
that is already on Play. Find its alias:

```bash
keytool -list -v -keystore /path/to/upload-keystore.jks
```

Compare the `SHA1` it prints with the **Upload key certificate** on Play Console's Play app signing page
(**Protected with Play → Play Store protection → Manage Play app signing**, formerly "App integrity";
the console's search box finds it if the menu has moved) to confirm it is the right key, and note the expiry
date.

### Play service account

See the play-release-setup skill's `references/play-console.md`, or Google's
[getting started guide](https://developers.google.com/android-publisher/getting_started). In
short: enable the Google Play Android Developer API on a Cloud project, create a service account
with a JSON key, and invite that account in Play Console under **Users and permissions**, with only **Release apps
to testing tracks** on this app.

<!-- __ENVIRONMENT_BEGIN__ -->
### Release environment

The secrets live in the `__ENVIRONMENT__` environment, which only `v*` tags can deploy to. A
workflow pushed on any other branch cannot read them. Create it once, before setting secrets:

```bash
gh api -X PUT repos/__REPO__/environments/__ENVIRONMENT__ \
  -F 'deployment_branch_policy[protected_branches]=false' \
  -F 'deployment_branch_policy[custom_branch_policies]=true'
gh api -X POST repos/__REPO__/environments/__ENVIRONMENT__/deployment-branch-policies \
  -f name='v*' -f type=tag
```

Adding yourself as a required reviewer in the environment's settings makes every release wait
for an approval click after the tag is pushed.
<!-- __ENVIRONMENT_END__ -->

### Who can release

Anyone who can push a `v*` tag can release. To limit that, add a tag ruleset under
**Settings → Rules → Rulesets** that restricts creating `v*` tags to maintainers.

### Secrets

Run these yourself, from the root of the main checkout (worktrees lack gitignored files):

```bash
gh secret set KEYSTORE_BASE64 __SECRET_FLAGS__ < <(base64 -i /path/to/upload-keystore.jks)
gh secret set KEY_ALIAS __SECRET_FLAGS__            # prompts; input hidden
gh secret set KEYSTORE_PASSWORD __SECRET_FLAGS__
gh secret set KEY_PASSWORD __SECRET_FLAGS__
gh secret set PLAY_SERVICE_ACCOUNT_JSON __SECRET_FLAGS__ < /path/to/service-account.json
__FILE_SECRET_LINES__
```

Secrets are write-only. `gh secret list __SECRET_FLAGS__` shows which exist but never their values.

## Building a signed release locally

Create `keystore.properties` at the repo root. It is gitignored.

```properties
storeFile=/absolute/path/to/upload-keystore.jks
storePassword=...
keyAlias=...
keyPassword=...
```

Then `./gradlew __MODULE_PATH__:__BUNDLE_TASK__`. A local build of a tagged commit carries the same
version as CI's.

<!-- __FIREBASE_BEGIN__ -->
## Branch builds with Firebase App Distribution

For rapid testing from any branch without burning Play `versionCode`s or waiting on Play review,
run `.github/workflows/firebase-distribute.yml`:

```bash
gh workflow run firebase-distribute.yml --ref <branch> \
  -f groups="__FIREBASE_GROUPS__" \
  -f release_notes="What changed for testers"
```

Testers install Google's **Firebase App Tester** app once (after accepting their first invite
email) and receive update notifications there. See the setup skill's
`references/firebase-app-distribution.md` for Firebase Console and service account steps.

<!-- __FIREBASE_ENVIRONMENT_BEGIN__ -->
Create the `__FIREBASE_ENVIRONMENT__` environment before setting Firebase secrets so branch
builds stay isolated from Play release credentials:

```bash
gh api -X PUT repos/__REPO__/environments/__FIREBASE_ENVIRONMENT__ \
  -F 'deployment_branch_policy[protected_branches]=false' \
  -F 'deployment_branch_policy[custom_branch_policies]=false'
```
<!-- __FIREBASE_ENVIRONMENT_END__ -->

Set the Firebase secrets (plus any signing or restored-file secrets the workflow uses):

```bash
gh secret set FIREBASE_SERVICE_ACCOUNT_JSON __FIREBASE_SECRET_FLAGS__ < /path/to/firebase-service-account.json
gh secret set FIREBASE_APP_ID __FIREBASE_SECRET_FLAGS__
__FIREBASE_SIGNING_SECRET_LINES__
__FIREBASE_FILE_SECRET_LINES__
```
<!-- __FIREBASE_END__ -->
