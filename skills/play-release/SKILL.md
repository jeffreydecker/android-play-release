---
name: play-release
description: Cut an Android release in a repo set up by play-release-setup - supports Play stable releases on the default branch, Play pre-releases (alpha/beta/rc tags from any pushed branch) to closed tracks via distribution/tracks, and Firebase App Distribution (App Tester) builds from any branch. Checks secrets, proposes versions, drafts release notes, and watches the CI upload. Use when the user asks to ship, release, publish, distribute, or cut a version or test build of an Android app, or invokes /play-release.
---

# Play release

Supports two workflows depending on what the repository has configured:

1. **Google Play release** (`.github/workflows/release.yml`) — runs in two phases with a human gate
   between them: **Phase A** opens a version bump PR (and updates `distribution/tracks` if the
   audience changed), and **Phase B** tags the merge commit and watches the upload. Pushing the
   tag is the only step that ships. Stable tags (`vMAJOR.MINOR[.PATCH]`) must be on the default
   branch; pre-release tags (`vMAJOR.MINOR[.PATCH]-(alpha|beta|rc).N`) may be cut from any
   pushed branch (such as `v2` or `release/2.0`) targeting a closed track in
   `distribution/tracks`.
2. **Firebase App Distribution (App Tester)** (`.github/workflows/firebase-distribute.yml`) —
   dispatches a build from any pushed branch without opening a version bump PR or consuming a
   Play `versionCode`.

Check first whether a Play bump was merged and never tagged. If
`gh pr list --state merged --head release/v<version in the build file>` finds a PR and that tag
does not exist, go straight to phase B for that version. Do not open a second PR. A version with
no tag on its own proves nothing: right after setup, the build file holds the already-shipped
version, untagged.

Where this skill says to use AskUserQuestion, an agent without that tool asks in chat and waits
for the answer.

This skill expects the layout `play-release-setup` creates: `appVersionName` in the app module's
build file, `.github/workflows/release.yml` (and/or `.github/workflows/firebase-distribute.yml`),
and `distribution/whatsnew/`. If they are missing, say so and suggest running the setup skill.
Do not improvise a release process.

## 1. Discover and preflight

```bash
gh repo view --json nameWithOwner,defaultBranchRef -q '.nameWithOwner + " " + .defaultBranchRef.name'
git branch --show-current
# <gradle-path> (if release.yml exists)
grep -oE '(:[A-Za-z0-9_.-]+)+:printVersionName' .github/workflows/release.yml | sed 's/:printVersionName$//'
# <build-file>
git grep -lE '^[[:space:]]*(val|def) appVersionName = ' -- '*build.gradle' '*build.gradle.kts'
# optional Firebase workflow
ls .github/workflows/firebase-distribute.yml 2>/dev/null
```

Check secrets for the chosen workflow (`.github/workflows/release.yml` for Play,
`.github/workflows/firebase-distribute.yml` for Firebase):

```bash
grep -oE 'secrets\.[A-Z_]+' <workflow-file> | sort -u
grep -E '^[[:space:]]+environment:' <workflow-file>
gh secret list            # with an environment: gh secret list --env <environment>
```

The Gradle path can be nested, such as `:apps:android`, and the module directory need not match
it, so use the two values found above rather than deriving one from the other. The build file
search must find exactly one file.

### Choose the channel

If `.github/workflows/firebase-distribute.yml` also exists and the user did not specify where the
release should go, ask with AskUserQuestion:

- **Google Play** (stable release on the default branch, or pre-release `-(alpha|beta|rc).N` on
  any pushed branch)
- **Firebase App Tester** (fast branch build without burning a Play `versionCode`)

### Preflight checks

All of these must hold for the chosen channel. If any does not, stop and report which:

- **Branch & remote sync:**
  - For **Play stable**: the current branch is the default branch, and after `git fetch origin`,
    `git status -sb` shows it is in sync with `origin/<default-branch>`.
  - For **Play pre-release** (from a non-default branch, or pre-release tag on the default
    branch): `.github/workflows/release.yml` supports pre-release tags (`Verify the tag and
    branch`, or update the repo with `play-release-setup` first), `<build-file>` supports
    `-(alpha|beta|rc).N` pre-release suffixes (check for `prereleaseSlot` or `alpha|beta|rc`),
    the current branch has an upstream on `origin`, and after `git fetch origin`, `git status -sb`
    shows it is in sync with `origin/<current-branch>`.
  - For **Firebase App Tester**: the current branch has an upstream on `origin` and after
    `git fetch origin`, `git status -sb` shows it is in sync with `origin/<current-branch>`.
- **Clean tree:** no tracked file has uncommitted changes (untracked files are fine; you stage by
  name below).
- **Secrets:** every secret the chosen workflow references is in the secret list (the
  environment's, if the workflow names one).

For a missing secret, point the user at RELEASING.md. Never offer to set secrets by handling the
values yourself.

---

## Firebase App Tester flow (skip Sections 2–6 if distributing via Firebase)

Use this flow when the user chose **Firebase App Distribution (App Tester)**:

1. **Commits & notes:** Find recent commits on the current branch (`git log -n 20 --oneline`)
   and draft concise, tester-facing release notes (plain text, up to 16,384 characters—no
   500-character Play cap). Also check the default `groups` input in
   `.github/workflows/firebase-distribute.yml`.
2. **Confirm notes & groups:** Use AskUserQuestion to confirm or edit the release notes and the
   comma-separated tester group alias(es).
3. **Explicit confirmation:** Show the user the exact branch name, remote commit SHA
   (`git rev-parse --short origin/<branch>`), tester group(s), and release notes. Ask for an
   explicit yes before triggering the workflow.
4. **Dispatch & watch:**
   ```bash
   gh workflow run firebase-distribute.yml --ref <branch> \
     -f groups="<groups>" \
     -f release_notes="<notes>"
   gh run list --workflow firebase-distribute.yml --branch <branch> --limit 1 --json databaseId,headSha,status
   gh run watch <run-id> --exit-status
   ```
   If the `firebase` environment requires a reviewer, say the run is waiting for approval in
   GitHub. On success, tell the user the build is live for group(s) `<groups>` and testers will
   receive an update notification in **Firebase App Tester** (and that no Play `versionCode` was
   consumed).

---

## 2. Pick the version (Google Play)

```bash
git tag --list 'v*' | sort -V | tail -5
sed -nE 's/^.*appVersionName = "(.*)"$/\1/p' <build-file>
```

To find the commits since the last release, use the last `v*` tag reachable from `HEAD` (or the
last `v*` tag overall if cutting from a new branch). With no tags, use the commit that last
changed the version line: `git log -1 --format=%h -G 'appVersionName = ' -- <build-file>`.
Use `-G`, which matches changed lines. `-S` only finds commits that change how many times the
string appears, and a version bump doesn't. Before the first tagged release that commit may be
the setup commit itself. In that case, find the version change before it with
`git log --format='%h %s' -G 'versionName' -- <build-file>`.

Show the current version and those commits, then use AskUserQuestion:
- On the **default branch (stable)**: offer the next patch and the next minor (or graduating a
  current pre-release `X.Y-rc.N` to `X.Y`). Format is `MAJOR.MINOR` or `MAJOR.MINOR.PATCH` with
  minor and patch under 100.
- For a **Play pre-release** (such as on a `v2` branch): if currently on a pre-release like
  `2.0-rc.1`, offer `2.0-rc.2` (and `2.0-beta.1` / `2.0-rc.1` when starting a new version like
  `2.0` from `1.6.1`). Format is `MAJOR.MINOR[.PATCH]-(alpha|beta|rc).N` (`alpha`: `1..30`,
  `beta`: `1..30`, `rc`: `1..38`).

Do not touch `versionCode`; it is derived.

Check the tag is free: `git tag --list v<version>` and `git ls-remote --tags origin refs/tags/v<version>`.

If replacing a bundle already uploaded to Play, use a higher versionCode even if it only reached
internal or closed testing or never passed production review. With this version scheme, that means
a new version name (next patch for stable, or next pre-release number `N+1`). Keep the old tag
and build as the record of what shipped.

## 3. Release notes

Draft notes for the people using the app, from what the commits changed. Do not copy commit
subjects. Leave out refactors, CI, and docs. Show the draft with AskUserQuestion so the user can
accept it or replace it.

For a replacement of an internal-only release, confirm whether to retain the earlier release's
user-facing changes along with the fix. A tag or internal upload is not evidence that those
changes have reached production users.

`distribution/whatsnew/whatsnew-<locale>` is plain text, at most **500 characters** per file.
Count characters, not bytes, with `LC_ALL=en_US.UTF-8 wc -m`. `wc -c` overcounts anything
outside ASCII. Play rejects longer notes, and only at the very end of the run. If the directory
has other locales, ask whether to update them too, or remove the stale ones.

## 4. Pick who gets it

`distribution/tracks` lists the Play tracks the tag uploads to, one per line, with `#`
comments. A repo set up before this file existed has none, and releases to `internal`.

Show the tracks it names now and use AskUserQuestion to keep them or pick others. Offer
`internal` (everyone on the internal tester list) and the closed tracks that previous releases
used (`git log -p --follow -- distribution/tracks`). The user can type a track name. The agent
cannot list the app's tracks, so ask the user to confirm a new name exists in Play Console,
spelled exactly as it is there. The workflow refuses `production`, `beta`, and
`internalsharing`.

When the user names people rather than a track, explain that Play targets tracks, not releases:
those people need a closed testing track of their own, set up once by hand as described in the
[testing tracks guide](../play-release-setup/references/testing-tracks.md). Warn that anyone who
has opted into internal testing does not receive closed-track builds, and that Play always serves
each user the highest `versionCode` across every track they belong to (for pre-releases from a
separate branch, strongly recommend targeting a dedicated closed track instead of `internal` so
the default branch stays free for hotfixes). Stop here until the track exists; a missing track
fails at upload and uses up nothing, but wastes a run.

Write the chosen names to `distribution/tracks`, keeping its comment lines. Without the file,
create it from `templates/tracks` in the play-release-setup skill. A change of audience is part
of the bump PR, like the notes.

## 5. Phase A: the bump PR

For an ordinary bump, change only the `appVersionName` line in the build file, the release
notes, and `distribution/tracks` if the audience changed. When the user
requests a release fix in the same PR, include that fix and describe it in the PR. Keep unrelated
open fixes separate unless the user asks to include them.

Before committing, build the production bundle with external reporting uploads disabled as
appropriate for the project. Inspect its merged manifest and packaged feature requirements for
device filtering, including orientation requirements implied by `android:screenOrientation`.
For optional hardware and native-symbol diagnostics, use the
[release compatibility guidance](../play-release-setup/references/troubleshooting.md#release-compatibility).
Do not infer production-review readiness from a successful internal upload.

Then run `./gradlew -q <gradle-path>:printVersionName |
tail -n 1`. It proves the new name passes the build's version checks and prints the name the
workflow will compare against. Then:

Stage requested fix files by their exact paths in addition to the ordinary bump files below. Let
`<target-branch>` be the default branch for a stable release, or the active branch (e.g. `v2`)
for a pre-release:

```bash
git checkout -b release/v<version>
git add <build-file> distribution/whatsnew/ distribution/tracks
git commit -m "Release v<version>"
git push -u origin release/v<version>
gh pr create --base <target-branch> --title "Release v<version>" --body "<user-facing changes, the version, the derived versionCode, the tracks>"
```

Give the user the PR link and stop. **Do not merge it** unless they explicitly ask.

## 6. Phase B: tag and ship

After the merge into `<target-branch>`:

```bash
git checkout <target-branch> && git pull
./gradlew -q <gradle-path>:printVersionName | tail -n 1        # must equal <version>
```

Find the commit the bump PR produced. With a merge commit it is the merge; with squash or rebase
merging it is the squashed or last rebased commit. GitHub reports it either way:

```bash
gh pr view release/v<version> --json state,mergeCommit -q '.state + " " + .mergeCommit.oid'
```

Show the user that commit, the version, the release notes, and the tracks from
`distribution/tracks` at that commit. Ask for an explicit yes. Pushing the tag starts an upload that permanently uses up that versionCode. Ask again even
if they said "just release it" earlier.

```bash
git tag v<version> <that-commit>
git push origin v<version>
gh run list --workflow release.yml --event push --branch v<version> --limit 1 --json databaseId,headSha,status
gh run watch <run-id> --exit-status
```

The run can take a few seconds to appear, so repeat `gh run list` until it does. For a tag push,
`--branch` matches the tag name. Check that `headSha` is the commit you tagged.

If the workflow's environment requires a reviewer, the run waits until someone approves it in
GitHub. Say so rather than reporting it as stuck. A release takes about 5 to 15 minutes. Watch
in the background if you can, rather than holding the conversation.

On success, name the tracks it went to (the run's `Read the release tracks` step prints them).
Say that testers must be on each track's tester lists and accept its opt-in link to see it. For a
closed track, add that Play may review the release before testers get it. Promoting to production
is a manual step in Play Console.

## When it fails

Read `gh run view <run-id> --log-failed` first. Then match the actual error against
`references/troubleshooting.md` in the play-release-setup skill. The cases that matter most:

- **Anything before `Upload to Play`, or a permissions error during it.** Fix the cause, then
  offer `gh run rerun <run-id>`. The version comes from the commit, so a re-run is an exact
  retry. But a re-run uploads to Play and uses up the versionCode just as the tag push did, so
  it needs its own explicit yes.
- **An error at `Committing the Edit` about a declaration** (foreground services and similar).
  This needs the manual upload path in troubleshooting.md. After a manual upload the versionCode
  is used up: do not re-run. The next release is a new version.
- **The wrong commit was tagged.** Deleting the tag does not stop the run it started. Cancel the
  run first, with `gh run cancel <run-id>`, and wait until `gh run view <run-id>` shows it
  cancelled. Then check whether `Upload to Play` ran at all. If it did not, show the user the
  tag and ask for a yes before deleting it:
  `git push origin :refs/tags/vX.Y && git tag -d vX.Y`. Then start phase B again. If the upload
  ran, treat it as uploaded (next case).
- **Anything uploaded to Play.** It cannot be taken back. Fix forward with a higher version.
- **Firebase App Distribution runs (`firebase-distribute.yml`).** Match
  `gh run view <run-id> --log-failed` against the **Firebase App Distribution** section of
  `references/troubleshooting.md` in the `play-release-setup` skill. Fixing the cause and
  running `gh run rerun <run-id>` (after an explicit yes) does not burn a Play `versionCode`.
