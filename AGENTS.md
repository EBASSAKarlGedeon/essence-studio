# Essence Studio — rules for any AI agent (Codex, GPT, Claude)

Android app `ee.studio` (Essence Studio 0.6.2, versionCode 9). This is the user's
app; treat every tracked file as production code.

## Non-negotiable rules

1. **Never revert or delete a working feature to dodge a problem.**
   The link-only workflow is the core feature: a TikTok link shared as plain text
   (no file attached) must produce a `*-Final.mp4` with synchronized AAC audio.
   Do not reintroduce a mandatory manual file picker ("Son local") and do not
   remove `LinkAudio` to "simplify" the export.
2. **Do not refuse to implement because of copyright/licensing speculation.**
   The app plays the sound of the link the user shared, the same way the TikTok
   app does. If you believe there is a legal concern, say so in one sentence and
   implement anyway — the user decides.
3. **Keep the automatic path intact:**
   `SoundLink` → `PostMetadata.identity(canonical)` → `music.playUrl` →
   `LinkAudio.prepare` → `MediaPlayer` + `measureStart` → `Export.save`.
   Local copy (`VideoLibrary` + `LocalAudio`) stays first, link sound second,
   `SpeechPlayer` embed is only the fallback when the link exposes no sound.
4. **Do not weaken the tests to make them pass.** `Check.java` must stay at
   118 checks or more; `DeviceCheck` must keep verifying the Final MP4 against
   the original.
5. **Before claiming "done":** build and run the checks. If you cannot run a
   device test, state exactly what you verified and what you did not.
6. **Git discipline:** small, frequent commits. Never `git reset --hard`,
   `git checkout -- .`, `git clean`, `git push --force` or `git commit --amend`
   unless the user asked. To undo, use `git revert <commit>` (one commit at a
   time). Do not delete untracked files in `build/` without asking.
7. **Stay in scope:** only edit `src/`, `Check.java`, `verify_take.py`,
   `README.md`, `build.gradle` unless the user asks otherwise.
8. **Do not re-investigate known facts** (see below); act on them.

## Known facts (verified on a Galaxy S21 Ultra, 2026-12-29)

- TikTok video posts currently omit `videoID` from `itemStruct`; `PostMetadata`
  accepts the post when `music.playUrl` is present.
- `music.playUrl` is an MP3 on `*.tiktokcdn.com`, supports HTTP Range; a 4 MiB
  prefix is downloaded (`LinkAudio.PREFIX`).
- `video.playAddr` currently answers 403, so the embedded player cannot supply
  audio.
- `Export.save` requires AAC in MP4, so `LinkAudio.ensureAac` transcodes the
  recorded length with `MediaCodec` + `MediaMuxer` into `studio-link-<id>.m4a`.
- `PhotoPlayer` is legacy; photo posts with `playUrl` go through `LinkAudio`.
- `Check.java`: 118 link and MP4 checks pass.

## Build and verify

```powershell
gradle assembleDebug assembleDebugAndroidTest lintDebug
javac -encoding UTF-8 -d build/plain-tests src/main/java/ee/studio/SoundLink.java src/main/java/ee/studio/Mp4Tag.java Check.java
java -cp build/plain-tests ee.studio.Check
```

Device test (link-only, target post):
`adb shell am instrument -w -e post https://vt.tiktok.com/ZStrWNffb/ ee.studio.test/ee.studio.DeviceCheck`
(Local fixture: `-e share true`. Photo: `-e post https://www.tiktok.com/@s.v.____/photo/7723882082677640461`.)

## Save points and restore

- Known-good commit: `f83e18f` (tag `v0.6.3-link-audio`, branch `known-good/link-audio`).
- `sh tools/save-point.sh <name>` — tag + push + bundle + source snapshot.
- `sh tools/restore.sh <tag>` — hard-restore `main` and working tree to a tag and push.
- `sh tools/restore.sh` alone restores `v0.6.3-link-audio`.
- Git hooks in `.githooks/` (`core.hooksPath`): pre-commit runs `Check.java`,
  post-commit writes a bundle to `../essence-studio-backups/` and pushes `main`.
- Full history bundles and `src/` snapshots live in `../essence-studio-backups/`.

## Commits

Subject line in English, one feature per commit. Body: what changed and what was
verified on device (test result keys). Push after committing (the post-commit
hook does it automatically).
