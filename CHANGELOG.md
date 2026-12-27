# Changelog

## [Unreleased]

- See how much narration is cached ahead and when Folio is preparing more, beside the passage details. The narrator and playback speed controls have matching heights.
- Turn on **Prepare narration while charging** under **Narration storage** to cache 30 minutes, 1 hour, or 2 hours ahead in your current book, even while listening. Folio gives playback priority and checks that the battery is gaining charge or remains full.
- Allow the charging check for narration to recover from brief battery dips without delaying the next check.
- Turn on **Compress new narration (AAC)** under **Narration storage** in the app menu to save space. WAV remains the default, and Folio reuses audio it has already saved.
- Restore right-to-left ebook margins after leaving full screen, including after rotating the device ([F-Droid merge request comment](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/63107#note_4567080198)).
- Turn on **Show finished books** in **Continue reading** to browse and reopen completed Calibre-Web books.
- Mark a book unfinished from its library menu without losing your place. The change syncs to Calibre-Web, including its native Read flag if enabled.
- See which books in the offline library came from Calibre-Web, a local file, or the built-in sample.
- Opt in to marking finished Folio books as **Read** on Calibre-Web so you can find them with its **Read Status** filter.
- Confirm before marking a book finished from its library menu or **Continue reading**. Finishing narration still marks it automatically. Finished status syncs to Calibre-Web and stays set if you listen again.
- Remove books from the offline library to delete Folio’s EPUB copy, generated audio, and local progress. Progress already synced to Calibre-Web is kept.
- Sync Calibre-Web reading and listening positions, narrator, speed, bookmarks, and pronunciation lists through a custom metadata column. Use **Continue reading** to resume or download in-progress books on another device.
- Keep Calibre-Web setup errors visible when saving server settings, including when sync is enabled.
- Opt in to sign-in and sync for an HTTP-only Calibre-Web server on a trusted network.
- Open **Calibre-Web sync** in the app menu to visit the linked book on Calibre-Web, see the last successful sync and server errors, or sync the book and all-books pronunciations on demand.
- Refresh the player’s elapsed and remaining time immediately after restoring listening progress from Calibre-Web, even while paused.
- Sign in to private Calibre-Web catalogs over HTTPS to browse and download EPUBs.
- Add and preview custom Kokoro pronunciations without changing the text you read. Open **Pronunciations** in the app menu and choose **All books** or **This book**.
- **Read along** and **Read ebook** sit side by side on the book screen.
- Skip narration forward or backward by chapter or passage from **Read along**.
- Skip footnote and endnote reference numbers and marked printed page numbers during EPUB narration, including numbered note links in older EPUBs.
- Copy all-books pronunciations, favorite narrators, and ebook appearance through the clipboard from **Transfer settings** in the app menu. When pasting, choose which categories to restore.
- The README and F-Droid listing show the updated player, Read along controls, and offline library with book source labels.

## [2026.12.2]

- Open **Read ebook** to browse the original EPUB with its formatting, images, and table of contents. Folio remembers your reading place separately from narration. Tap the headphones button to jump to your listening position without interrupting playback.
- Use **Full screen** in the ebook page controls to hide the toolbars and Android system bars. Tap the center of the page to reveal the exit button, or use Android Back.
- Save ebook pages with optional notes. **Bookmarks** shows both ebook and listening bookmarks, so you can jump to a saved spot from either reader.
- Open DRM-free EPUBs in Folio directly from Android’s **Open with** menu.
- Resize the home-screen playback widget horizontally or vertically. Narrow layouts make room for the playback controls, and taller layouts show more text.
- **Follow audio** keeps the highlighted narration in view as playback moves through long paragraphs. Turn it off to scroll freely.
- The README and F-Droid listing show read-along and full-screen ebook reading.
- Release builds reuse the Android toolchain, native narration libraries, and verified Kokoro model download across CI runs.
- Release APKs use R8 to optimize and shrink app code for F-Droid inclusion.

## [2026.12.1]

- Open **About** from the top-right app menu to see the installed version, build type, version code, application ID, and license. **Library** stays visible beside it while you scroll.
- See elapsed, remaining, and total listening time for the current chapter and the whole book, plus a duration for every chapter. Estimates include narration pauses and adjust to playback speed.
- Star favorite narrators and find them together in the voice picker, across all books and languages.
- Save listening bookmarks with notes from the player or reader. Edit or delete bookmarks, jump to one, and return to your original listening position.
- Transfer progress between Folio installations through the clipboard. When importing progress for the same EPUB, choose which items to restore: listening position, narrator, playback speed, or bookmarks. Imported bookmarks merge with existing ones.
- Refreshed the player, library, book sources, catalog, reader, voice picker, and dialogs with consistent styling and clearer controls. Voice filters now scroll on narrow screens.
- Added a one-tap Obtainium setup link for stable releases alongside the existing continuous-build link.
- Licensed Folio under GPL-3.0-only, bundled license notices, and documented local F-Droid build verification.
- Build the bundled narration library from pinned source on ARM64 and x86-64 to support independent release verification.
- Added `just deploy-release` to build, install, and launch a signed APK using Vaultwarden credentials or a local keystore.

## [2026.12.0]

- Turn DRM-free EPUBs into audiobooks with on-device narration, including 28 built-in English voices.
- Import books from Android Files or browse and download them from Calibre-Web.
- Read along with the current passage, adjust narration speed per book, and resume where you left off.
- Listen in the background and control playback from the lock screen or home-screen widget.
- Cache generated audio for offline replay and download additional multilingual voices when needed.
