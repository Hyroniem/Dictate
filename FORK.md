# Dictate — fork that does not wait for a silent server

A fork of [DevEmperor/DictateKeyboard](https://github.com/DevEmperor/DictateKeyboard) that changes one
thing: when a transcription server accepts a recording and then stays silent, the on-device model starts
alongside it instead of after the request timeout.

Everything else is upstream, unmodified, and meant to stay that way.

---

## Why this exists

A self-hosted Whisper server that is busy with another job accepts the connection, takes the upload and
queues it. Upstream's fallback only steps in when the request *ends*, which for a silent server is the
request timeout: 120 s by default, 30 s at the lowest setting (which then also limits the on-device engine).

| situation | upstream v6.6.0 | this fork |
|---|---|---|
| no internet, or server unreachable | falls back on its own, 4 s connect timeout | same |
| server refuses (quota, key, 5xx) | falls back on its own (#524) | same |
| server accepts the upload, then is silent | full request timeout | on-device engine starts after 2 s + 0.2 s per second of audio |

The first to finish wins and the other is cancelled; if one fails, the other is awaited. The request itself
is never cut short.

A server that gave no answer (silent, unreachable, or no internet) is then skipped for 90 s
(`ServerCooldown`), so the next dictations go on-device at once. One that refuses is asked again every time.

The trade-off: a healthy but slow server can lose to the on-device model, and the race
costs some battery.

It only happens when **both** are true: the on-device engine is the chosen transcription fallback
(Transcription dialog, upstream default: none), and a local model is downloaded.

The fork also carries `SharedModelCache`, which keeps a recognizer alive while a decode still uses it.
Upstream frees it when another model or language is asked for, and a losing decode that is still finishing
its pass makes that crash likelier.

### Dropped at v6.6.0

The pre-flight network check and the 3 s connect budget (`NetworkBudget`). Upstream covers both well enough.

### Installing beside the store version

The fork builds as `net.devemperor.dictate.fork`, labelled **Dictate (Fork)**, so it installs
alongside the Play release rather than colliding with it. That is not cosmetic: a self-built APK is
signed with a different key, and Android refuses to install it over one signed with another — the only
alternative would be uninstalling the app that currently works.

The label lives in `app/src/release/res/values/strings.xml` as an override of `floris_app_name`, not
in `app_name`. `app_name` is translated into some thirty locales, so editing `values/strings.xml`
renames the app for English only and leaves every other device showing the same "Dictate" as the store
build. `floris_app_name` is what every manifest label actually points at and is translated nowhere;
the `debug` and `beta` source sets already override it the same way. Verify a build with:

```
aapt2 dump badging app-release.apk | grep -E '^package:|application-label'
```

All 97 locale labels should read `Dictate (Fork)`.

Consequences worth knowing:

- Both appear separately in Android's keyboard list, under names that tell them apart.
- The id is deliberately a *suffix* of the original, because `Restore.PACKAGE_NAME` identifies a
  genuine Dictate backup by prefix. Backups therefore move between the two in both directions.
- The Wear module carries the same id — the Wearable data layer pairs watch and phone by package name.
- **Dictate Cloud in-app purchases do not work under this id.** Play billing is bound to the package it
  was sold under. Bring-your-own-key providers and the on-device models are unaffected; if you rely on
  Cloud credit, keep using the Play build for that — which side-by-side installation makes possible.
- It is a separate app, so it starts with empty settings. Restore a backup from the store version to
  carry yours over.

---

## Footprint in upstream files

This is what determines rebase cost; new files cannot conflict.

| file | what |
|---|---|
| `.../dictate/DictateController.kt` | two calls to `raceOnDevice`, one line in each `catch` after them, and the function itself |
| `.../dictate/provider/LocalTranscriptionProvider.kt`, `LocalRealtimeSession.kt` | caches delegate to `SharedModelCache` |
| `app/build.gradle.kts`, `wear/build.gradle.kts`, `wear/.../strings.xml` | fork id and name |

New: `HedgedTranscription.kt`, `ServerCooldown.kt`, `SharedModelCache.kt`, their tests, `app/src/release/res/values/strings.xml`
and the workflows. `git log --oneline $(git merge-base main <tag>)..main` lists the fork's commits.

---

## Rebasing onto a new upstream release

`upstream-sync.yml` does this by itself; by hand it is for when that reports a conflict.

```bash
git fetch https://github.com/DevEmperor/DictateKeyboard.git 'refs/tags/v*:refs/tags/v*'
git rebase --onto <new-tag> $(git merge-base main <new-tag>) main
git push --force-with-lease origin main
```

Use the merge-base, not the last tag, or upstream's own commits may be replayed as the fork's.

---

## CI

`.github/workflows/build.yml` runs on every push: unit tests, then `:app:assembleRelease` (including
`lintVitalRelease`, no longer skipped — see issue #332 below), then uploads the APK as an artifact. A
full green run takes about 15-17 minutes and produces a signed ~104 MB APK (a ~46 MB artifact
download), retained for 90 days. Fetch it with `gh run download <run-id> --repo Hyroniem/Dictate`, or
from the Actions tab.

Signing is optional and read from repository secrets — `KEYSTORE_BASE64`, `STORE_PASSWORD`,
`KEY_ALIAS`, `KEY_PASSWORD`. With them the APK upgrades in place on the phone; without them
`app/build.gradle.kts` falls back to an unsigned release on its own.

Native libraries: `tools/fetch-sherpa-onnx.sh` downloads sherpa-onnx, and since v6.4.0
`tools/bergamot/build-android.sh` compiles Bergamot with the NDK and CMake versions pinned in
`gradle/tools.versions.toml`. Both land in `app/libs` / `app/src/main/jniLibs` and are cached on the
scripts that pin them, so only a run after one of those changes pays for the native build.

The repo is public, so Actions minutes and artifact storage are free. That stops being true if the
fork is ever made private.

### Automatic upstream sync

`.github/workflows/upstream-sync.yml` runs daily (05:17 UTC) and on demand from the Actions tab:

1. Looks for the newest `vX.Y.Z` tag on DevEmperor/DictateKeyboard that `main` does not contain.
   Nothing new: it stops there.
2. Rebases the fork onto that tag from the merge-base, exactly as in the section above, and pushes the
   result to `sync/<tag>`.
3. Builds `sync/<tag>` with `build.yml` (tests, release APK).
4. Only if that is green, force-pushes it to `main` (with a lease on the `main` it started from) and
   deletes `sync/<tag>`. The push to `main` triggers the regular build, whose artifact is the APK to
   install.

If the rebase conflicts or the build fails, `main` is left as it was and an issue titled
"Upstream sync failed for <tag>" is opened (or commented on). Fix it by hand, then re-run the
workflow, optionally with the tag as input.

It needs a repository secret `SYNC_TOKEN`: a fine-grained personal access token for this repository
with **Contents: read and write** and **Workflows: read and write**. The default `GITHUB_TOKEN` cannot
do it, because the rebased commits touch `.github/workflows/`, which that token may never push.

---

## Upstream

- [Discussion #330](https://github.com/DevEmperor/DictateKeyboard/discussions/330): the original proposal.
  Partly accepted in v6.5.0 (short connect timeout); v6.6.0 added the fallback on refusals (#524).
- Open: propose the race upstream. If it is accepted, this fork has no reason left to exist. #391 declined
  switching to another *provider* after N seconds because it pays twice; the on-device engine costs nothing.
