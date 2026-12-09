# android-play-release

[![Check templates](https://github.com/jeffreydecker/android-play-release/actions/workflows/check-templates.yml/badge.svg)](https://github.com/jeffreydecker/android-play-release/actions/workflows/check-templates.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

Agent skills that set up and run Google Play and Firebase App Tester releases for Android apps
on GitHub Actions.

You push `v1.2` on `main` (or `v2.0-rc.1` on a release branch). CI checks that the tag matches
the version in your build file, builds and signs the bundle, and uploads it with release notes
to the Play internal track, or to a closed testing track when a release is meant for specific
testers. An optional workflow also pushes branch builds straight to **Firebase App Distribution**
(**App Tester**) without touching Play `versionCode`s. Promoting to production stays with you.

Two skills:

- **`play-release-setup`** configures a repo once. It reads your project to find the module,
  flavors, package, and signing, shows you a plan, makes the changes, and checks them with a real
  signed build. It finishes with a checklist of the things only you can do.
- **`play-release`** handles each release. It proposes the next version, drafts release notes for
  you to approve, opens the version bump PR, and after you merge it, tags the merge and watches
  the upload.

These skills came out of a real app's first automated release. Every failure it hit is written
up in [troubleshooting.md](skills/play-release-setup/references/troubleshooting.md), so the setup
can warn about each one before you run into it.

## How it works

```mermaid
flowchart LR
    mainTag["main tag v1.2"] --> check1["Version check"] --> build1["Build & sign"] --> internal["Play internal track"] --> prod["Manual promote to Production"]
    rcTag["Release branch tag v2.0-rc.1"] --> check2["Version check"] --> build2["Build & sign"] --> closed["Play custom closed track"]
    fbDispatch["Branch dispatch (firebase-distribute.yml)"] --> fbBuild["Build preview"] --> appTester["Firebase App Distribution (App Tester)"]
```

## What it will never do

This pipeline handles your upload key and a Play service account key, so here are the limits:

- **It never touches credentials.** It does not ask for, type, or store passwords, keystores, or
  service account keys. You set every secret yourself with commands it gives you.
- **It never publishes on its own.** It does not push tags, merge PRs, or promote releases
  without an explicit yes each time. Setup does none of these at all.
- **It pins third-party actions to commits.** The upload action gets your service account key,
  so a moved tag can't swap in different code.
- **It uploads to testing tracks and Firebase App Distribution only**: internal, closed tracks
  you created, or App Tester. Production and open testing are refused. Production is a button you
  press in Play Console.

## Design

- **The version lives in the build file, not the CI run.** `appVersionName` is the only version
  literal. `versionCode` is derived from it with pre-release slots (`1.2.3` → `1020399`,
  `2.0-rc.1` → `2000061`, plus an optional base for apps that already have high codes). A failed
  run doesn't use up a version, so re-running is an exact retry. Any tag rebuilds the same
  version locally. Codes based on the run number, the common alternative, silently reset to 1 if
  the workflow file is renamed.
- **Stable on `main`, pre-releases on branches, rapid previews on App Tester.** Stable `v*` tags
  must be on the default branch. Pre-release `-(alpha|beta|rc).N` tags can be cut from any pushed
  branch targeting a closed track in `distribution/tracks`, and `firebase-distribute.yml`
  dispatches branch builds to Firebase App Tester without burning Play `versionCode`s.
- **A bump PR before every tag.** The release is reviewed as a diff. The workflow refuses to build
  a tag that disagrees with the build file, and it checks this before the build starts.
- **Signing that degrades gracefully.** Credentials come from `keystore.properties` locally or
  environment variables in CI. With neither, release builds still compile, unsigned.

## Install

The skills use the standard `SKILL.md` format. For Claude Code:

```bash
git clone https://github.com/jeffreydecker/android-play-release
cp -r android-play-release/skills/* ~/.claude/skills/
```

Install both skills. `play-release` refers to the troubleshooting guide that ships with
`play-release-setup`.

## Usage

In your Android repo, ask your agent to *set up automated Play releases*. It will ask for what it
can't find out itself: the highest `versionCode` you have ever uploaded to Play, whether the
current version is already on Play, and your store listing's default language.

After setup and the one-time secrets, ask it to *cut a release*.

## Requirements

- An Android app that already has at least one release on Play. The Play API can't create an app
  or publish to a never-published one.
- A GitHub repository with Actions enabled, and an authenticated [`gh`](https://cli.github.com)
  CLI.
- Gradle with the Kotlin or Groovy DSL. Tested with AGP 9.3 and Gradle 9.7. The signing and
  version logic is plain Gradle and should work much further back.

## Limitations

- One application module and one package per Play workflow, GitHub-hosted runners. (A Firebase
  App Distribution preview flavor can use its own `applicationIdSuffix`.)
- Play secrets live in a GitHub Environment that only `v*` tags can use; optional Firebase
  Distribution uses a separate `firebase` environment. Private repos on GitHub Free can't have
  environments, so they fall back to repository secrets.
- Uploads go to internal or closed testing tracks, chosen per release in `distribution/tracks`
  (see [testing-tracks.md](skills/play-release-setup/references/testing-tracks.md)). Play
  targets testers by track, so each group needs a closed track, created once by hand. Production,
  open testing, staged rollouts, and internal app sharing mean editing the workflow or using Play
  Console.
- Release notes start in one language, your listing's default. Add more as sibling files.

## Keeping it current

- **Pinned actions.** Keep the SHAs fresh by enabling Dependabot for `github-actions` in each
  repo that uses the workflow. It understands SHA pins with version comments.
- **Play Console.** The UI moves. The navigation in
  [play-console.md](skills/play-release-setup/references/play-console.md) was last checked in
  November 2026. If a menu path is wrong, please open an issue or a PR. That file is where most
  fixes will be needed.

## Checks

CI runs `ci/check_templates.py` on every pull request. It validates each `SKILL.md` (frontmatter,
links, and that every template placeholder is explained), fills `release.yml` and
`firebase-distribute.yml` the way the setup skill describes and lints each variant with
actionlint and shellcheck, and runs both Gradle templates in real builds to check the version
code math and signing fallbacks. To run it locally:

```bash
pip install -r ci/requirements.txt   # actionlint and shellcheck, for the workflow check
python3 ci/check_templates.py        # or: skills | workflow | gradle (needs gradle on PATH)
```

## License

MIT. See [LICENSE](LICENSE).
