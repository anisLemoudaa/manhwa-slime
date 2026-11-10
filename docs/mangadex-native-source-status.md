# MangaDex native source: implementation and verification

## Changes in `feature/mangadex-native-source`

- Added `MangaDexSource`, implemented against the Mihon `HttpSource` / `CatalogueSource` API.
- Registered it in `AndroidSourceManager`, so it appears in the app's actual native source list and uses the existing browse, details, chapter, reader and download pipelines (no separate demo screens).
- Implemented paginated popular/latest/search requests, MangaDex cover relationship URLs, alternative-title fallback (including English alternates), details, English/Arabic chapter-feed pagination, and MangaDex@Home page-manifest parsing with real ordered page URLs.
- Manga records, chapter records and reader page records are taken from API payloads. No sample MangaDex rows or artificial image pages are added.
- Added six unit tests for MangaDex title/cover/status parsing, chapter parsing, saver/original page URL generation and order, explicit rejection of empty/publisher-hosted page manifests, and source identity.

## Verification

- Baseline `./gradlew --no-daemon testDebugUnitTest` on the repository's `main` initially could not configure because the environment had a JRE without `javac`. After installing the matching OpenJDK 21 JDK, the baseline suite completed successfully.
- After changes: `./gradlew --no-daemon testDebugUnitTest assembleDebug` completed with **BUILD SUCCESSFUL**; 24 unit tests, 0 failures, 0 errors, 0 skipped (including 6 new MangaDex tests).
- Gradle generated debug APK outputs including `app-universal-debug.apk` (238 MB). This is a build artifact only. No emulator/physical device was connected, so it has not been installed or launched.
- A live API/image end-to-end test was not completed in this sandbox. During the preceding live probe, `api.mangadex.org` resolved to a server presenting a certificate for another hostname (`radius.alonet.it`); standard TLS hostname validation rejected the connection. TLS verification has not been disabled. The earlier successful public API observations for Solo Leveling were made before that DNS/TLS failure: its MangaDex feed had 24 publisher-hosted English chapter records, and the checked MangaDex@Home record had empty image arrays. Thus Solo Leveling cannot currently prove a MangaDex-hosted image-reading flow. A separate title's public API manifest showed 37 internal page filenames, but its image bytes were not verified by the Android client in this environment.

## Important limitations

- Source behavior is verified by unit fixtures and compilation, not by real API calls from this application or by a device run.
- Publisher-hosted chapters may appear in the chapter feed while MangaDex@Home provides no images. The source deliberately fails with an availability explanation for empty manifests rather than fabricating pages.
- The strict requested Solo Leveling sequence through internal page images cannot be claimed complete from the currently observed MangaDex data. A live TLS-valid environment and a title/chapter with MangaDex-hosted pages are required for end-to-end image/network proof.
- Existing Keiyoushi Protobuf decoding and Mihon-compatible extension framework already exist in the inherited application; this branch does not reimplement the extension system.
