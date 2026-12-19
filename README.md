# Insider Edits

Insider Edits is an Android app for writing and reviewing Bitcoin++ Insider Edition
articles on Supernote Manta and Nomad. Version 0.9.2 uses the
[Insider v1 API](https://beta.btcpp.dev/api/v1/openapi.json). Save your own
drafts directly and send other authors comments and proposed edits.

## Moving from Notedita or Insider Edits 0.7.1 and earlier

Starting with version 0.7.2, the app installs as `dev.btcpp.insideredits`.
If you're upgrading from 0.7.1 or earlier, save your
writing to Insider and send or export pending reviews in the old app first.
The new app cannot access the old app’s encrypted workspace or sign-in.

The [Mac installer](scripts/Install%20Insider%20Edits.command) opens the new
app when installation finishes. Pair it again to download your server drafts.
Both icons may say **Insider Edits**. Keep the older version installed until
you’ve checked that all your work is accounted for.

## Sign in with a phone or computer

1. Tap **Sign in with QR code** near the bottom of the Supernote screen.
   Keep the code visible. It expires after ten minutes.
2. Scan the QR code with your phone. If the image is unavailable, open
   `https://btcpp.dev/device` and enter the code shown on the Supernote.
3. Sign in to your bitcoin++ reporter or editor account there. Check that
   the page says **Insider Edits** and shows exactly the code on your Supernote.
   Confirm the match and tap **Approve sign-in**. Decline any request you
   did not start yourself.
4. Insider Edits connects and downloads the drafts automatically. You can remove
   Insider Edits from your connected apps in [bitcoin++ settings](https://btcpp.dev/dashboard/settings).

The QR page follows the Supernote’s sleep setting. Pairing checks pause
when you leave the app. Wake the device and return to Insider Edits to
finish pairing. If the code expires, start sign-in again.

No email, browser or client ID entry is needed on the Supernote.
In **Drafts**, tap the circled **i** to check the client ID in **App Info** after pairing.
Versions 0.7.2 and later use `btcpp_insider_edits`. Earlier versions use `btcpp_notedita`.
[bitcoin++ PR #59](https://github.com/btcppdev/website/pull/59) registered the
new client while preserving earlier grants.
The private device code stays in memory. Cancelling stops polling, and
a new sign-in always requires a fresh code and approval.

If you already signed in with an API token or browser, your session remains
available after updating from 0.7.2 or 0.7.3. When you need to sign in again,
pair with the same account to reopen your downloads and unfinished reviews.
The default sign-in server is `https://btcpp.dev` and the Insider API is
`https://beta.btcpp.dev`.

Older saved reviews without an Insider publication version can be read and
exported. Start a new review on a refreshed draft to submit to v1.

## Browse drafts

After sign-in, tap a square in **Drafts** to open the article. Each square
shows its status, title, authors and date. **Modified** puts the most
recent edits first by default. **Created** puts the newest drafts first,
and **Author** sorts by the displayed byline from A to Z. Tap the underlined
option again to reverse the arrow and the sort order. Insider Edits remembers
the order for each account.

Sorting works offline. Tap the circular arrow to download changes and fill in
creation dates for drafts saved before 0.5.0. Missing dates or authors
appear last in their respective sorts. **Reviews** opens unfinished work,
including reviews of older revisions. Simply opening a draft doesn't
create a saved review.

Tap the circled **i** to open **App Info**. The installed version and build number
appear under the heading. Below them you’ll find the saved account, sign-in
method, Insider API address, permissions and last successful draft refresh.
OAuth sessions also show the sign-in server, public client ID and access
token expiry. Token values stay hidden. This read-only panel works offline
and leaves the grid position unchanged. Long-press either icon beside
**Reviews** to see its label. Older OAuth sessions may show only the general sign-in method.

If Insider rejects expired or revoked credentials, choose **Reconnect** to
return to the sign-in screen or **Stay offline** to keep working with
downloaded drafts.

## Write your own article

Tap **+** on the Drafts page for a new article or open a **My draft** tile.
If you have read and review access only, choose **Pair device** and approve
writing on your phone or computer using the same account.
Insider identifies authors by account ID, including coauthors. An editor
working on someone else's article still uses the review tools.

Enter a title, optional subtitle and Markdown with the Supernote keyboard.
**Rendered** previews the body. Tap or circle words to select them in
Markdown, draw a caret to position the cursor or cross words out to remove
them. **Undo strike** restores the last deletion while previewing.

**Save draft** creates or updates the article in Insider. It leaves the
article unpublished and sends no review. The app keeps unsaved writing in
the encrypted workspace. Choose **Keep on device** when leaving to resume
from an **Unsaved** tile. **Discard changes** removes only that local work.
Once Insider confirms a save, the updated article replaces the local copy.

To reduce storage writes, the app saves changed text locally after two
seconds of inactivity or every ten seconds during continuous typing. It
also saves pending text when you switch apps. Use **Save draft** to send
the changes to Insider.

Insider needs to allow direct editing. A pending revision can block edits.
If the server copy changes, choose **Keep as separate draft** to preserve
your text as a new, unsaved copy alongside the refreshed article.

## Submit a draft for review

Once you save your own draft, **Save draft** becomes **Submit for review**.
Tap it and confirm to mark the article **In review**. It stays unpublished.
You can keep editing and saving while it’s in review. If another device
changed the draft, refresh your library and check the new text first.

## Discuss a draft

On your own draft, tap **Comments** at the bottom of the Markdown view.
On someone else’s draft, tap **Comments** at the top. You can also reply
directly under a suggestion. The Comments tab includes conversations from
closed suggestions.

Use **Reply** to continue a thread or **+ Comment** to start a new one.
**Send** posts the message immediately, separately from any unsent review.
The thread starter and people with edit access can **Resolve** and **Reopen**
a conversation. The back arrow returns to the article.

## Compare and restore versions

Open **History** in the Markdown footer or next to **Suggestions**. Tap a
saved version to see what restoring it would change in the current draft.
**Compare with…** selects another starting version. **Full text** shows
the selected version’s entire Markdown, title and subtitle.

**Restore…** always applies the selected version to the current draft.
Confirm to save it as a new version. Earlier versions stay in History.
Save any unsaved writing first. If the draft changes on another device,
refresh History and compare again. History, discussions and submission
require an internet connection.

## Decide on incoming suggestions

Open a saved **My draft** and tap **Suggestions**. A count on the draft tile
shows how many proposals are open. Counts load for visible tiles when
scrolling stops. The app reuses them until you refresh the library or
open a draft’s review details. Tap **Suggestions** even if no count is
visible to fetch the latest draft, proposals and comments from Insider.

Use **<** and **>** to switch reviewers’ proposals. Each page compares the
reviewer’s original version with the proposed title, subtitle and Markdown.
Deletions are struck through and additions are underlined. The reviewer’s
note appears above the changes. Scroll down for the discussion and comments
on the draft.

Choose **Accept** or **Decline** and confirm the decision. Insider applies
the whole proposal or declines it without changing the text. The app reloads
the saved draft, including any independent changes Insider merged. It opens
the next suggestion or returns to the draft after the last decision.

You can read suggestions with unsaved writing. Save your changes before
deciding. If the draft or suggestion changes during review, tap the circular
arrow to reload it. After a connection failure, check the latest state before
trying again. Decisions require an internet connection and review permission.

## Write a review with the Supernote keyboard

In **Settings → Display & Input → Keyboard → Handwriting** on the Supernote,
select your recognition language. Download the language pack once if needed.
See [Supernote's keyboard guide](https://support.supernote.com/en_US/Tools-Features/keyboard).
The selected Android keyboard controls handwriting recognition. Insider Edits opens
a regular text field and accepts the text the keyboard commits. It doesn't
switch keyboards, send ink to a service, or require Supernota.

Open a draft. Use **<** and **>** at the bottom to turn pages.
Gray arrows mark the ends of the draft.
**← Drafts** returns to the library.

Drafts open at full width. Tap a number in the left margin with your finger
or pen to open **Notes** on the right. The selected line’s notes appear
first. A **+** beside the number means several notes share that line.
Tap a note to edit or discard it. Tap **×** to close the column.
Confirmed edits update your local preview immediately.

To revise a change, double-tap its highlighted text with a finger or tap it
with the pen. **Confirm** updates the same change. **×** closes the editor
and keeps the last saved wording. **Discard** removes the saved change.

To add a paragraph, tap **+ Add text** below the last line in **Rendered**
or **Markdown**. Write with the Supernote keyboard and tap **Confirm**.
Insider Edits supplies the paragraph break. You can include Markdown and line
breaks, add more paragraphs, or tap the new text with the pen to revise it.
Each addition appears under **End of article** in the review. **Save for
later** keeps an unfinished addition in Notes until you confirm it.

1. Tap a word with the pen or circle a passage in one stroke to comment.
   A loop across rows selects one
   continuous passage from the first enclosed word to the last. Check the
   quote before confirming. For proposed wording, the quote uses its
   original passage in the downloaded draft. Draw a single **^**
   with its tip at the gap between words to insert text. Check the selected
   word and placement, write using the Supernote keyboard, then tap **Confirm**.
2. To delete, draw a horizontal stroke through the middle of one or more
   words on the same row. The words disappear locally. Tap **Undo strike**
   to bring them back, or discard the deletion from **Notes**.
3. To suggest new wording, tap or circle the passage and change **Comment**
   to **Replace** in the note editor. **New line** adds a break and
   **Join lines** folds breaks into spaces. **Save for later** keeps a note
   in the column without applying it.
4. Switch between **Rendered** and **Markdown** at the bottom to check the same proposed
   draft. The local reader styles common headings, lists, quotes, emphasis,
   links and code. It does not load external images or run HTML. For complex
   markup or an edit spanning hidden syntax, use **Markdown**. Tapping an
   existing edit reopens it.
5. Tap **Review & send** at the top right. The full-page review shows the
   original and proposed Markdown with deletions struck through and additions
   underlined. Tap an edit or comment to revise it. Confirm or discard any
   unfinished notes, then tap **Send review** at the bottom right.

## Review tools

The reader wraps at word boundaries. A single token wider than the page,
such as a long URL or hash, continues on the next row. Display wrapping
leaves the Markdown untouched.

- Insider Edits uses pen strokes to recognize gestures, then discards the points.
  When you open a workspace, the app removes old pen strokes and private
  ink archives. Unsent edits, comments, transcriptions and upload progress
  stay available.
- Tap the quoted passage in the note editor to adjust the source line or
  exact quote. Selecting directly with the pen distinguishes repeated
  words in suggestions. A manually edited quote must match uniquely on
  the specified line. Insider comments include a line number and quote.
- **Comment**, **Fact-check**, **Move**, and **Stet** become Studio comments.
  A move is a written instruction. **Insert** accepts just the new text
  before or after the selected passage, adding a space between adjacent
  letters or digits. **Write complete wording** lets you specify exact
  spacing and keeps older insertions editable. **Replace** takes the
  complete new wording for the selected passage.
  **Delete** removes the quoted passage in the proposal. Overlapping changes
  must be combined or narrowed before sending.
- **Review & send** shows what will be shared. **Send review** groups edits
  into one proposed version with the original title and subtitle. Comments
  are submitted individually. Reviews leave the article unchanged until accepted.
  When Insider confirms every suggestion and comment, Insider Edits removes
  the local review and returns to **Drafts**. Reopening the article starts
  a fresh review. The sent feedback remains in Insider Studio. The next
  time you open an account’s drafts, Insider Edits also clears reviews that
  earlier versions marked as sent.
- **Resume review → Resume upload** checks the history for a possibly delivered request after an
  interruption, then continues from saved progress. Each command becomes
  visible as soon as Insider accepts it. The API has no atomic batch or
  idempotency key. If in doubt, check the article in Studio before starting
  another review. Unconfirmed uploads remain available for retry.
- If the article changes, refresh the drafts and open the new version.
  Older unfinished work remains in **Reviews**. **Export** on the full-page review saves a plaintext
  JSON file with the Markdown and review notes. Keep it private.
  Account tokens are excluded. The app’s private workspace uses Android
  Keystore encryption and Android backup is disabled.

## API behavior

The app checks discovery at `GET /api/v1` before sign-in, then uses bearer
authentication. The Insider server needs no changes for device sign-in.

| Request | Purpose |
| --- | --- |
| `GET /api/v1/me` | Get the account ID, name, and granted scopes |
| `GET /api/v1/publications?kind=article&status=draft,in_review&limit=100` | List articles, following relative pagination links |
| `POST /api/v1/publications` | Create an unpublished article with the signed-in author |
| `PATCH /api/v1/publications/{id}` | Save an authored draft’s title, subtitle and Markdown with an `If-Match` version check |
| `GET /api/v1/publications/{id}` | Download changed Markdown snapshots and verify the current version before submission |
| `POST /api/v1/publications/{id}/review` | Submit a saved draft for review with `If-Match` |
| `GET /api/v1/publications/{id}/reviews` | Read proposals, threads and versions, count pending suggestions and check upload history |
| `POST /api/v1/publications/{id}/reviews` | Send `suggest`, `comment`, `resolve`, `reopen`, `accept`, `reject` or `restore` |

Decisions include the displayed suggestion’s ID and version. Accepting,
suggesting and restoring send the draft’s exact `updated_at` as `publication_version`.
Replies reference the original comment’s `thread_id`. Comments made on a
passage use the Markdown field and quoted text. Insider checks the quote
but does not require a version for comments. A concurrent edit can still
occur between the version check and a comment. The app preserves the local
review on conflicts. Individual responses are limited to 8 MiB.

## Build and install

Use JDK 17 or newer with Android SDK Platform 35, Build Tools 36.0.0 and
Platform Tools. Set `ANDROID_HOME` or set `sdk.dir` in `local.properties`.
On macOS, `sh scripts/setup-android-sdk.sh` installs SDK packages under
`.tools/android-sdk` and writes the local SDK path.

```sh
./gradlew assembleDebug
```

Enable sideloading under Security & Privacy on the Supernote, connect with
a USB data cable, then double-click **scripts/Install Insider Edits.command** on
the Mac or install the debug APK from a terminal.

```sh
adb devices
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The app targets Android API 27 and up and uses standard Android pen input.

## Tests

```sh
sh scripts/test-core.sh
sh scripts/test-insider.sh
```

The second script downloads a checksum-pinned Android JSON library on its
first run for JVM tests only. Tests cover device pairing, polling delays,
expiry, denial, and simulated responses for login,
refresh token rotation, paginated downloads, pen selections, keyboard text,
circle, caret and strike recognition, Markdown mapping, live edits, diff previews, stale
drafts, authorship, direct saves, suggestion decisions, thread replies and resolution,
review submission, version restoration, partial uploads and lost responses. The APK uses Android’s built-in
JSON library.
