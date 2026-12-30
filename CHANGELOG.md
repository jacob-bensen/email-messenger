# Changelog

Dated entries from the full-stack sync routine, newest first. The earlier
history of this repo is in `master/CHANGELOG.md`.

## 2026-12-30 — Archive and mute, push notifications, export and deletion, blocked pictures

- Asked for by the owner: the gaps listed after the modernization.
- **Archive and mute** a chat from its header (`e`, `m`), with undo; new mail
  brings an archived chat back unless it is muted. V45, API.md §5.28,
  `filter=archived`, `counts.archived`, `conversation-filed`.
- **Notifications while the site is closed** (Web Push). V47, no new
  dependency and nothing to configure. Ends on sign-out and password change.
- **Download my data / delete my account** on Data & privacy. Deletion
  cancels a paid plan first and stops if that fails. V48 is an index for it.
- **Pictures wait** for "Show pictures" or "Always from Ada", as loading them
  tells the sender the mail was opened. Tracking pixels are never loaded. V46.
- Fixed: somebody signed in to an account that no longer exists got an error
  page; now the sign-in page.
- Removed: list queries only tests used.
- Tests: 30 new. Suite: 1089 tests, 0 failures, 0 errors, 1 skipped (needs
  Docker). Also driven in a browser on PostgreSQL. A push for a real
  incoming message was verified and decrypted by a local stand-in for the
  push service; no real push service, phone or Stripe account was used.
  Archive and mute are not in the mobile app yet.

## 2026-12-29 — Website modernization

- Asked for by the owner: make the website worth using.
- **Design.** `main.css` rewritten: every color is one `light-dark()` token,
  so dark mode and the accents apply everywhere, public pages included. Icons are one SVG file.
  All signed-in pages share one shell, which is a drawer on phones.
- **Chats.** List, conversation and an optional people/files panel. On phones
  one of them at a time, with the reply box always in view. Relative times,
  colored initials, unread dots, day labels in the reader's time zone,
  pictures shown in the bubble, quotes of the message answered.
- **Replying.** A reply continues the latest thread by default (it used to go
  out as a new "(no subject)" email); "New subject" starts another. The
  message shows at once; if sending fails the text stays in the box. Drafts
  per chat, paste/drop files, Ctrl/⌘+Enter.
- **New.** Search as you type, keyboard shortcuts, suggestions in the To
  field, browser notifications while a tab is open, message spacing and time
  format, a first-run page, and a notice above the chats when a mailbox has
  stopped syncing.
- **Fixed.**
  - In a group, a message right after somebody else's was shown under the
    other person's name (runs were split by side and thread, not sender).
  - Website: a refused send returned an error page and lost the text.
  - New mail within 4 s of another event was not shown until the next one,
    and every other 60 s check was skipped by the server's 60 s floor (now 30 s).
  - Flashes from `/threads` redirects (upgrade dialog, team, verification)
    were lost; all call sites go to `/chats` and it shows them.
  - Passwords over 72 bytes on register / reset gave a 500.
  - A group had a different title in the list and when open.
  - The "To reply" filter counted noreply senders; previews included
    signatures and quotes.
  - Wide tables in mail (receipts) were cut off.
  - Pricing page: the FAQ said $5 a month and that there was no privacy
    policy; the landing page said one free mailbox instead of three.
  - A closed `/chats/events` stream no longer logs an ERROR.
- Contract: `docs/API.md` §3 (`GET /contacts/suggest`, `/chats/refresh`
  floor), §5.5 (`awaiting`, `preview`), §5.6 (`runs`, `members` order).
  The mobile app follows the new run rule since the same day.
- Removed: settings that did nothing ("Coming soon").
- Tests: 13 new. Suite: 1059 tests, 0 failures, 0 errors, 1 skipped (needs
  Docker). Driven in a browser against a local IMAP/SMTP server at desktop,
  tablet and phone widths, light and dark; no real provider was used.

## 2026-12-23 — Rename a contact (API, website, mobile)

- Chosen as the next unblocked roadmap item in both repos; it also closes
  the "cannot rename a contact" gap in `INTERNAL_TODO.md` §2. The §1 items
  still wait on the owner or a mobile OAuth design.
- Why: names come from mail only, so a contact with no name, a wrong one or
  one kept from before V43 could not be corrected.
- Contract first: `docs/API.md` §5.27 `PUT /api/v1/contacts/name`, §5.6
  `members[].renamed` / `nameFromMail`, §5.24 `contacts-changed`, §3
  `POST /contacts/name`.
- V44 adds `participants.given_name`. The typed name is shown everywhere
  (titles, initials, senders, list); the name from mail keeps updating
  underneath and comes back when the typed one is removed. Search finds
  both. Signatures are still parsed with the name from mail; otherwise the
  contact's real name would read as their job title.
- Website: "Rename" in the member rail, saved without reloading (a draft is
  kept). Every group member now has a dropdown.
- Changed for all names (§4): initials take whole Unicode code points, so an
  emoji is no longer cut in half (`ConversationLabels`; a second copy of
  the rule in `Participant` is gone). Mirrored in the mobile app.
- Tests: `ParticipantServiceTest` (+5), `ConversationLabelsTest`,
  `ApiContactIntegrationTest`, `ChatEventStreamTest`, rail rendering.
- Gates: `./mvnw -q -B verify`, run as two parallel halves — both exit 0:
  1045 tests, 0 failures, 0 errors, 1 skipped (the Docker/Testcontainers
  test). `chat.html` was changed after that; the tests that render it were
  rerun and pass. V44, search and the page script were checked with the
  built jar on PostgreSQL 16 and Chromium.

## 2026-12-22 — Contact names per user, filled in from signatures (API, website, mobile)

- Chosen from `INTERNAL_TODO.md` §2 (`participants` global across users)
  and the roadmap ("Signature → contact card, part 2c"), which needed it.
  §1 items wait on the owner, and the items above it in §2 need an outbox,
  a product decision or payment-flow changes; this one showed one user's
  data to another.
- Why: one row per address was shared by all users and the first name
  written won, so a name from one user's address book ("Mum") could title
  another user's conversation, and nothing ever corrected it.
- Contract first: `docs/API.md` §5.6 states the naming rule and adds
  `members[].nameFromSignature`.
- V43 gives every owner their own participants and repoints messages and
  recipients. It rewrites every `messages` / `message_recipients` row once.
  Names already stored are kept as they were (see `INTERNAL_TODO.md` §2).
- `ParticipantService` replaces the two copies of "find or create
  participant" in `EmailImportService` and `OutboundMessageService`.
  Behavior change: a contact's newest From name now replaces an older one.
- Website: "Name from their signature" in the signature rail.
- Tests: `ParticipantServiceTest`, `ParticipantsPerOwnerMigrationTest` (V42
  data through V43), repository, parser, import, API and rendering tests.
- Gates: `./mvnw -q -B verify`, run as two parallel halves — both exit 0:
  1034 tests, 0 failures, 0 errors, 1 skipped (the Docker/Testcontainers
  test); one rendering test was added after that and passes with its class.
  V43, the startup name search and the API response were also checked with
  the built jar on PostgreSQL 16.

## 2026-12-22 — Conversations follow address changes (API, website, mobile)

- Chosen from `INTERNAL_TODO.md` §2 ("Conversation keys go stale"): the
  most severe open item not waiting on a decision, credentials or the owner
  (§1 items are).
- Why: a conversation key leaves out the user's own addresses, but was not
  recomputed when those changed. After connecting a second mailbox, old
  threads that listed it stayed apart from new mail with the same people.
- Contract first: `docs/API.md` §4 (when keys are recomputed), §5.12 /
  §5.14 notes, §5.24 new event `conversations-rekeyed` (`moved` from → to,
  `conversationKeys`), §3 for the website stream.
- `ConversationRekeyService`, called in the same transaction by
  `MailAccountService` (connect, Gmail connect, remove) and
  `AccountService.changeEmail`; reads address projections only and updates
  in bulk, so `updated_at` (list order) does not move. The null-key startup
  backfill became `ConversationRekeyAtStartup`, which also repairs stale
  keys. No migration.
- Website: the open page switches its URL and form actions to the new key,
  keeps the draft, and refreshes the timeline, header and member rail.
- Behavior to know: after this deploy, the first start regroups existing
  conversations; mail of mailboxes removed earlier may split into
  "Ada, me@old" conversations (see `INTERNAL_TODO.md` §2).
- Fixed on the way: `/chats/{key}` answered 500 for a conversation with
  only the user's own addresses (`members()[0]` of an empty list), which
  re-keying makes more common (mail between two connected mailboxes).
- Tests: `ConversationRekeyServiceTest` (7), `ChatEventStreamTest`,
  `ConversationRenderingIntegrationTest` (own addresses only).
- Gates: `./mvnw -q -B verify` — exit 0 before the template fix (1025
  tests); after it the suite was rerun in two parallel halves, both exit 0:
  1026 tests, 0 failures, 0 errors, 1 skipped (the Docker/Testcontainers
  test). Startup repair and the page script were checked with a one-off
  Chromium run against the built jar on PostgreSQL 16.

## 2026-12-22 — Thread filter, part 8: unread counts on every chip (API, website, mobile)

- Chosen because it is the next unchecked roadmap item that fits one run
  and touches both repos; the `INTERNAL_TODO.md` §1 items still wait on a
  product decision, a mobile OAuth design or the owner.
- Why: with a thread picked, only one other thread was offered at a time,
  dismissing it hid the rest, and a hint stayed after its thread was read
  on another device.
- Contract first: `docs/API.md` §5.24 `conversation-read` gains
  `threadIds` (the threads that turned read) and §5.6 a client rule (each
  hidden chip shows its `unreadCount`; read threads count as 0).
- `ChatService.markRead` publishes the threads it flipped. No migration.
- Website: "3 new" pill on each other chip; `conversation-read` clears
  pills and the hint without waiting for the refresh, and its `threadIds`
  are not used to prefer a thread for the hint.
- Tests: `ApiConversationIntegrationTest` (`threadIds` per mark-read),
  `ChatEventStreamTest`, `ApiEventsIntegrationTest` (payload).
- Gates: `./mvnw -q -B verify` — exit 0, 1017 tests, 0 failures, 0 errors,
  1 skipped (the Docker/Testcontainers test). The page script was checked
  with a one-off Chromium run against the built jar on PostgreSQL 16.

## 2026-12-21 — Thread filter, part 7: mark read per thread (API, website, mobile)

- Chosen because it is the next unchecked roadmap item that fits one run
  and touches both repos; the `INTERNAL_TODO.md` §1 items still wait on a
  product decision, a mobile OAuth design or the owner.
- Why: opening a conversation on a picked thread marked every thread read,
  so mail offered on another thread and dismissed was never offered again
  and its list row looked read.
- Contract first: `docs/API.md` §5.7 gains the optional `threadId` query
  parameter (404 when not one of the conversation's threads in scope) and
  a client rule (mark read what the timeline shows); §5.6 says a hint left
  alone is offered again on the next opening; §3 `POST /chats/{key}/read`.
- `ChatService.markRead` takes the `threadId`; `GET /chats/{key}` and
  `/pane` pass the `?thread=` pick. No migration.
- Website: chips switch without a request, so `chat.html` posts
  `/chats/{key}/read` when a pick now shows unread mail. The open row in
  the rail stays bold while another of its threads is unread.
- Tests: `ApiConversationIntegrationTest.markReadWithThreadIdLeavesTheOtherThreadsUnread`,
  `ConversationControllerTest.openingOnAPickedThreadMarksOnlyThatThreadRead`
  and `.pickingAChipMarksThatThreadRead`.
- Gates: `./mvnw -q -B verify` — exit 0, 1017 tests, 0 failures, 0 errors,
  1 skipped (the Docker/Testcontainers test). The page script was checked
  with a one-off Chromium run against the built jar on PostgreSQL 16
  (migrations applied through V42).
- Deferred: offering more than one thread at a time (roadmap part 8).

## 2026-12-21 — Thread filter, part 6: per-thread `unreadCount` (API, website, mobile)

- Chosen because it is the next unchecked roadmap item that fits one run
  and touches both repos; the `INTERNAL_TODO.md` §1 items still wait on a
  product decision, a mobile OAuth design or the owner, and push / the
  support mailbox need credentials.
- Contract first: `docs/API.md` §5.6 `threads[]` gains `unreadCount`
  (received messages since the thread was last marked read; `0` when
  read; all received ones when never read) plus the client rule: on
  opening a conversation on a picked thread, offer the first other thread
  with `unreadCount > 0` as "N new in # subject". §5.7 notes the marker.
- V42 `email_threads.read_through_message_id` (backfilled to the newest
  message of threads already read). `EmailThread.markRead` sets it;
  `countsAsUnread` decides per message; `ConversationThread` gains
  `unreadCount`; `ApiDtos.ThreadSummaryResponse` serves it.
- Website: `GET /chats/{key}` and `/pane` build the conversation before
  marking it read, chips carry `data-thread-unread`, and `chat.html`'s
  `initPane` offers the first other unread chip while a thread is picked.
- Tests: `ConversationThreadTest` (marker, own messages not counted),
  `ApiConversationIntegrationTest.eachThreadCountsMailReceivedSinceItWasLastRead`,
  `ConversationControllerTest.chipsCarryWhatArrivedWhileClosedAndOpeningThenMarksItRead`.
- Gates: `./mvnw -q -B verify` — BUILD SUCCESS, 1015 tests, 0 failures,
  0 errors, 1 skipped (the Docker/Testcontainers test).
- Deferred (roadmap part 7): opening marks every thread read, so a hint
  dismissed while filtered is not offered again; §5.7 `threadId` would fix
  it.

## 2026-12-21 — Thread filter, part 5: `threadIds` on `message-sent` (API, website, mobile)

- Chosen because the `INTERNAL_TODO.md` §1 items still wait on a product
  decision, a mobile OAuth design or the owner, push and the support
  mailbox need credentials, and "Thread filter, part 5" was the next
  roadmap item that fits one run and touches both repos. Its "mail that
  arrived while closed" half needs a per-thread last-seen count and is
  split off as part 6.
- Contract first: `docs/API.md` §5.24 `message-sent` gains `threadIds`
  (integer[], one id, always present: the send's thread, the `threadId`
  of its `201`; empty with `conversationKeys` when the thread has no
  key). `conversation-read` is unchanged. §5.6 client rule and §3 (website
  stream) say clients prefer a thread named by either event. No
  migration.
- `ConversationChangedEvent(userId, kind, conversationKeys, threadIds)`
  with `sent(...)` / `read(...)` factories; `ChatSendService.sent` passes
  the recorded message's thread; `ChatEventStream.changedData` writes
  `threadIds` for sends only.
- Website: `live-refresh` parses each SSE event's `threadIds` and passes
  them to `ConexusLive.refresh`; `chat.html`'s `findThreadNews` offers a
  grown chip named there first, else the first grown one (counts still
  from the chip diff). `docs/WEB.md`, `docs/BACKEND.md` updated.
- Mobile in the same run: `MessageSentEvent.threadIds` feeds the banner
  preference (see its changelog).
- Tests: `ChatEventStreamTest` (payload with / without `threadIds`),
  `ApiEventsIntegrationTest` (stream payload), `ApiSendIntegrationTest`
  (reply, new conversation and resend events name their thread),
  `ApiConversationIntegrationTest` (read event unchanged).
- Gates: `./mvnw -q -B verify` — exit 0; 1011 tests, 0 failures, 0
  errors, 1 skipped (`EndToEndMailboxFlowIntegrationTest`: no Docker in
  this environment). Both page scripts pass `node --check`; the website
  change was not exercised in a browser this run (no automated JS test
  exists).

## 2026-12-19 — Thread filter, part 4: `threadIds` on `new-mail`, "2 new in #" (API, website, mobile)

- Chosen because the `INTERNAL_TODO.md` §1 items still wait on a product
  decision, a mobile OAuth design or the owner, push and the support
  mailbox need credentials, and "Thread filter, part 4" was the next
  roadmap item that fits one run and touches both repos.
- Contract first: `docs/API.md` §5.24 `new-mail` gains `threadIds`
  (integer[], ascending, distinct, always present: the email threads the
  imported mail landed in, only those with a conversation key; same
  payload on the website's `/chats/events`, §3). §5.6 client rule: the
  hint says how many ("2 new in # subject": the entry's `messageCount`
  growth, its whole count when new, added up while the same thread is
  offered), may prefer a thread named in `threadIds`, and the mobile pick
  is kept on the device until sign-out. No migration.
- `NewMailEvent(userId, importedCount, conversationKeys, threadIds)`;
  `MailboxPollingService` collects thread ids next to the keys;
  `ChatEventStream.newMailData` writes them.
- Website (`chat.html`): `findThreadNews` returns the chip count's growth;
  a refresh that grows the offered thread again adds to it; the row reads
  "N new in # subject". The website still diffs chip counts and ignores
  `threadIds`. `docs/WEB.md`, `docs/BACKEND.md` updated.
- Mobile in the same run: count on the banner, `threadIds` preferred,
  picks stored on the device (see its changelog).
- Tests: `MailboxPollingServiceTest` (thread ids collected, sorted),
  `ChatEventStreamTest` (payload), `ApiEventsIntegrationTest` (stream
  payload).
- Gates: `./mvnw -q -B verify` — exit 0; 1011 tests, 0 failures, 0
  errors, 1 skipped (`EndToEndMailboxFlowIntegrationTest`: no Docker in
  this environment). The page's script passes `node --check`; the
  website change was not exercised in a browser this run (no automated
  JS test exists).

## 2026-12-18 — Thread filter, part 3: "New in # subject" while filtered (website, mobile)

- Chosen because the `INTERNAL_TODO.md` §1 items still wait on a product
  decision, a mobile OAuth design or the owner, push and the support
  mailbox need credentials, and "Thread filter, part 3" was the next
  roadmap item that fits one run and touches both repos.
- Contract first: `docs/API.md` §5.6 gains the client rule for a live
  refresh while filtered (compare `threads` with the previous response;
  another entry that is new or whose `messageCount` grew got mail; offer
  the first such one until picked or dismissed; the pick is client
  state). §5.24 `new-mail` points at it. No server code, no migration:
  `threads` was already sent whole with `threadId`.
- Website (`chat.html`, `main.css`): `refreshInPlace` compares the chip
  counts before and after the morph while a thread is picked; a new or
  grown other thread gets a dot on its chip and a "New in # subject" row
  under the chips (`#threadNews`): click picks that thread, × dismisses;
  kept across later morphs; reset on switching conversation.
  `docs/WEB.md` thread filter row updated.
- Mobile in the same run: banner + pick kept per conversation (see its
  changelog).
- Checked in Chromium (Playwright) against two server renders of
  `/chats/{key}?thread=` (before / after a reply on the other thread):
  the row appears after `ConexusLive.refresh()`, survives a second
  refresh, and clicking it picks the thread and updates `?thread=`. No
  automated JS test (the website has none).
- Gates: `./mvnw -q -B verify` — exit 0; 1011 tests, 0 failures, 0
  errors, 1 skipped (`EndToEndMailboxFlowIntegrationTest`: no Docker in
  this environment). The page's script passes `node --check`.

## 2026-12-17 — Thread filter, part 2: reply to the picked thread (API, website, mobile)

- Chosen because the `INTERNAL_TODO.md` §1 items still wait on a product
  decision, a mobile OAuth design or the owner, push and the support
  mailbox need credentials, and "Thread filter, part 2" was the next
  roadmap item that fits one run and touches both repos.
- Contract first: `docs/API.md` §5.8 — new optional `threadId` on the send
  request: continues that email thread of the conversation (answering its
  latest message, like `asReply` does for the latest thread);
  `replyToMessageId` wins over it, it wins over `asReply`/`subject`; not a
  thread of the conversation in scope → `404 not_found`; part of the
  `Idempotency-Key` fingerprint (§5.8.1). §5.6 note on sends while
  filtered updated; §1 summary. No migration.
- `ChatSendService.sendToConversation(…, threadId, …)` with
  `Rejection.NO_SUCH_THREAD` (scope enforced through the in-scope
  `ChatConversation.threads()`); `ApiDtos.SendMessageRequest.threadId`;
  `ApiConversationService` maps `NO_SUCH_THREAD` to 404.
- Website: the reply form carries a hidden `thread` field filled by the
  thread chips; while a thread is picked the subject box and "Reply to
  latest thread" toggle are disabled ("Reply goes to “Invoice”"). The pick
  is kept in the URL (`?thread=`, `history.replaceState`), read back by
  `GET /chats/{key}` and `/pane` (`ConversationController.threadPick`,
  ignoring stale or junk ids), and kept across a send's redirect.
- Tests: `ApiSendIntegrationTest` (threadId continues an older thread and
  sets `replyToId`, `replyToMessageId` wins, foreign / unknown / non-integer
  threadId), `ConversationControllerTest` (`?thread=` pre-picks the chip
  and fills the form on the page and pane, stale / junk ids show all,
  send with `thread` continues it and redirects with `?thread=`, a thread
  of another conversation sends nothing).
- Gates: `mvn -B verify` (via `./mvnw`) — BUILD SUCCESS; 1011 tests run,
  0 failures, 0 errors, 1 skipped (the Testcontainers + GreenMail test: no
  Docker here). Page script syntax-checked with `node --check`; not
  clicked through in a browser.

## 2026-12-15 — Thread filter chips (API, website, mobile)

- Chosen because the `INTERNAL_TODO.md` §1 items still wait on a product
  decision, a mobile OAuth design or the owner, push and the support
  mailbox need credentials, and "Make the #thread badges clickable filter
  chips" was the next roadmap item that could be done in one run. Made it
  two-sided: the mobile app pages, so a client-side dim would only cover
  the loaded pages — the server filters instead.
- Contract first: `docs/API.md` §5.6 — new `threads` array (`id`,
  `subject`, `messageCount`, `lastSentAt`; every thread in scope, newest
  activity first, independent of paging) and `threadId` query parameter
  (pages only that thread; `404 not_found` when it is not one of the
  conversation's threads in scope; `before` must then be in that thread);
  §1 summary. No migration.
- `service.ConversationThread` (record + `of(messages)`, owns the timeline
  comparator now used by `ChatService.page`); `ChatConversation.threads`;
  `ChatService.page(…, threadId, before, limit)` with
  `UnknownThreadException`; `ApiDtos.ThreadSummaryResponse`.
- Website: `chat-pane` thread chip row (`#threadFilter`, only with more
  than one thread) and `#thread` badges as buttons; `chat.html` dims the
  other threads' runs, keeps the pick across live-refresh morphs (chip
  row morphed too) and resets it on switching conversation.
- Tests: `ConversationThreadTest` (order, counts, ties, undated),
  `ApiConversationIntegrationTest` (threads list, filtered paging, unknown
  / malformed `threadId`, a `before` from another thread),
  `ConversationControllerTest` (chips + badge buttons with two threads,
  none with one).
- Gates: `mvn -q -B verify` (via `./mvnw`) — BUILD SUCCESS; 1004 tests
  run, 0 failures, 0 errors, 1 skipped (the Testcontainers + GreenMail
  test: no Docker here).

## 2026-12-14 — Contact card from other conversations (API, website, mobile)

- Chosen because the `INTERNAL_TODO.md` §1 items still wait on a product
  decision, a mobile OAuth design or the owner, and push / the support
  mailbox need credentials; the stored signature history from earlier
  today left a known gap (§2 "Signature history gaps"): a member who never
  signed in a conversation showed "No signature" next to their stored
  "Previously" details. Needs both repos.
- Contract first: `docs/API.md` §5.6 `members[].signature` — server rule
  now takes the newer (`sentAt`, then id) of the member's latest signature
  in the conversation in scope and their newest stored card with contact
  details from any of your mail; new fields `signature.sentAt` (instant or
  null) and `signature.fromOtherConversation` (boolean); §1 summary.
- `StoredSignatures` gains `latestCards` (sender → newest card message);
  `SignatureSnapshotService.storedFor` fills it with one `findAllById`
  (messages already in the conversation come from the persistence
  context). `ConversationService.buildMembers` picks the newer signature
  and sets `ChatMember.signatureSentAt` / `signatureElsewhere`;
  `ApiDtos.SignatureResponse` carries both. No migration.
- Website: `chat-pane :: source(member)` — "From their email of 3 Jan
  2026" under the rail's contact card; group dropdowns also open for a
  member with only "Previously" details (they were static before).
- Tests: `ApiConversationIntegrationTest` (group member gets the card from
  their 1:1; a newer group card replaces the 1:1's),
  `ConversationControllerTest` (rail shows the outside card and the
  source line, no "No signature").
- Gates: `mvn -q -B verify` — BUILD SUCCESS; 998 tests run, 0 failures,
  0 errors, 1 skipped (the Testcontainers + GreenMail test: no Docker
  here). An earlier offline (`-o`) attempt failed only at packaging
  (jar plugin not cached), not in tests.

## 2026-12-14 — Stored signature history and past contact details (API, website, mobile)

- Chosen because the `INTERNAL_TODO.md` §1 items still wait on a product
  decision, a mobile OAuth design or the owner, push and the support
  mailbox need credentials or a decision, and "Signature → contact card,
  part 2b" is the next roadmap item that needs both repos. Split: stored
  history + "Previously" done; display-name backfill moved to part 2c
  (`participants` is global, so a backfill would rename contacts across
  users).
- Contract first: `docs/API.md` §5.6 — new `members[].pastDetails`
  (`field`, `value`, `replacedAt`; always present, newest first, ≤ 10,
  de-duplicated, values shown again left out); `signatureChanges` now
  compares with every inbound message from that sender across all your
  conversations and mailboxes (sent order, then id); §1 summary.
- `V41__signature_snapshots.sql` + `domain.SignatureSnapshot` +
  `SignatureSnapshotRepository`: one row per parsed inbound message
  (`has_card` false when nothing was found, so it is never parsed again).
  `service.SignatureSnapshotService.record` is called by
  `EmailImportService` after each inbound import; `storedFor(owner,
  messages)` returns the senders' history as `StoredSignatures`;
  `SignatureSnapshotBackfill` snapshots older mail at startup in batches of
  200 (idempotent; a failure only logs, views still parse what is missing).
- `SignatureHistory.of(entries)` sorts by sent-at/id and also returns
  per-sender `PastDetail`s; `Entry` carries `sentAt`.
  `ConversationService.buildChatConversation` takes `StoredSignatures` and
  parses only the conversation's messages they do not cover (no longer the
  whole conversation per request); `ChatMember.pastDetails`;
  `ApiDtos.PastDetailResponse`. `ChatService` passes the stored history on
  the website and API paths alike.
- Website: `chat-pane :: past(details)` "Previously" list under the rail's
  contact card (1:1 and group dropdowns), CSS in `main.css`.
- Tests: `SignatureHistoryTest` (+3: sent order, past details, de-dup and
  cap), new `SignatureSnapshotServiceTest` (2), `EmailImportServiceTest`
  (+1: inbound import stores the snapshot, outbound none),
  `ApiConversationIntegrationTest` (+1: backfill, a change and past
  details from another conversation), `ConversationControllerTest` (+1:
  the rail's "Previously").
- Gates: `./mvnw -B verify` — 996 tests, 0 failures, 0 errors, 1 skipped
  (the Docker-backed PostgreSQL test); BUILD SUCCESS.

## 2026-12-13 — Signature changes in the timeline (API, website, mobile)

- Chosen because the `INTERNAL_TODO.md` §1 items still wait on a product
  decision, a mobile OAuth design or the owner, push and the support
  mailbox need credentials or a decision, and "Signature → contact card,
  part 2" is the next roadmap item that needs both repos. Split: part 2a
  (per-request change detection, shown in both clients) done; stored
  history across conversations and display-name backfill moved to 2b.
- Contract first: `docs/API.md` §5.6 `messages[].signatureChanges`
  (`field` `title`/`company`/`phone`/`site`, `before`, `after`; always
  present, `[]` on outbound) with the comparison rule; §1 summary.
- `service.SignatureHistory.changes(entries)`: per sender (email,
  case-insensitive) keeps the last title, company, phone set (by `tel`)
  and site set (case and trailing `/` ignored); reports a field only when
  the new signature has it and it differs; phones and sites only as
  replacements (removed paired with added, same label first, then in
  order). `SignatureChange` record (+ `fieldLabel()`).
  `ConversationService.buildChatConversation` parses every inbound
  message's signature of the whole conversation (so paging does not
  change the result) and puts the changes on `BubbleMessage.signatureChanges`;
  `ApiDtos.SignatureChangeResponse`.
- Website: `.signature-change` line above the bubble in `chat-pane.html`,
  CSS in `main.css`. No migration.
- Tests: `SignatureHistoryTest` (4 cases), one
  `ApiConversationIntegrationTest` case (change across two threads and
  on a `limit=1` page), one `ConversationControllerTest` case (the line
  renders).
- Gates: `./mvnw -B verify` — 988 tests, 0 failures, 0 errors, 1 skipped
  (the Docker-backed PostgreSQL test); BUILD SUCCESS.

## 2026-12-11 — Live device changes and sync status (API, mobile)

- Chosen from `INTERNAL_TODO.md` §1 (contract): "Live events gaps" —
  signed-in device changes and sync status were silent on the event
  streams, and a revoked token's `/api/v1/events` stream stayed open up to
  30 minutes (§3 security item). Needs both repos; the other §1 items
  still wait on a decision, a mobile OAuth design or the owner.
- Contract first: `docs/API.md` §5.24 — new `devices-changed` event; a
  revoked token's streams are completed after commit (the reconnect gets
  `401`); `mailboxes-changed` now also on sync-status flips (error
  appears/clears, suspension); §1 summary, §3 website stream note.
- `domain.DevicesChangedEvent(userId, revokedTokenIds)`, published by
  `ApiTokenService.issue` and every `SignedInDeviceService` revocation
  (API logout now goes through `SignedInDeviceService.revoke`;
  `ApiTokenService.revoke` removed; `revokeAllExcept` selects the ids,
  then deletes exactly those). `ChatEventStream` records each API
  connection's token id (`subscribe(userId, tokenId)`), completes the
  revoked ones and sends `devices-changed` to the rest.
- `MailboxPollingService.pollOne` publishes `UserSettingsChangedEvent`
  `MAILBOXES` when the poll flips the mailbox's error or suspension.
- Website: no UI change (it ignores `devices-changed`). No migration.
- Tests: two `ChatEventStreamTest` cases, one `ApiAccountIntegrationTest`
  case (sign-in, revoke, 404, logout, sign-out-others ids), one
  `MailboxPollingServiceTest` case (only flips publish).
- Gates: `./mvnw -B verify` — 982 tests, 0 failures, 0 errors, 1 skipped
  (the Docker-backed PostgreSQL test); BUILD SUCCESS. (First attempts
  hit Maven Central `429 Too Many Requests` while resolving plugins;
  retried.)

## 2026-12-11 — Shared files and links per conversation (API, website, mobile)

- Chosen because the top `INTERNAL_TODO.md` §1 items still wait on a
  product decision, a mobile OAuth design or the owner, and push needs
  credentials; "Per-person shared files & links" is the next CLAUDE.md
  roadmap item that needs both repos. Split: part 1 (Files and Links
  lists) done; plan-capped storage, a media grid and stored links moved to
  part 2.
- Contract first: `docs/API.md` §5.26 `GET
  /api/v1/conversations/{key}/shared` (`files[]` with the §5.6 attachment
  fields plus `messageId`, `sentAt`, `outbound`, `sender`; `links[]` with
  `url`, `text`, `host` and the same message fields; newest first, ≤ 200
  each); §1 summary.
- `service.ConversationShared.of(ChatConversation)`: walks the built
  timeline newest first; links are the `a[href]` of each bubble's cleaned
  HTML (quotes and signatures removed, plain-text URLs already linked),
  `http`/`https` only, ≤ 2048 chars, de-duplicated keeping the newest;
  visible text kept only when it is not the URL. `ChatService.shared`
  (scope rule as §5.5); `ApiConversationService.shared`; `ApiDtos`
  `SharedResponse` / `SharedFileResponse` / `SharedLinkResponse`.
- Website: "Files (n)" and "Links (n)" sections under the signature card
  (`chat-pane.html`, `shared` model attribute from the same builder);
  each row links to its bubble. CSS in `main.css`.
- No migration.
- Tests: `ConversationSharedTest` (order, de-duplication, schemes, caps,
  loose URLs), two `ApiConversationIntegrationTest` cases (lists, 404 /
  401 / empty) and a `ConversationControllerTest` rail case.
- Gates: `./mvnw -B verify` — 978 tests, 0 failures, 0 errors, 1 skipped
  (the Docker-backed PostgreSQL test); BUILD SUCCESS.

## 2026-12-09 — Send again on Not-delivered messages (API, website, mobile)

- Chosen because the top `INTERNAL_TODO.md` §1 items still wait on a
  product decision, a mobile OAuth design or the owner, and push needs
  credentials; "Send again" is the next unchecked roadmap item that needs
  both repos (mobile `DESIGN.md`; CLAUDE.md "Delivery states, part 2" was
  split, plain-text bounces stay as part 2b).
- Contract first: `docs/API.md` §5.8.3 `POST
  /api/v1/conversations/{key}/messages/{id}/resend` (no body,
  `mailboxId`, `Idempotency-Key`; `201` as §5.8; `409 not_resendable`),
  §5.6 `messages[].resentAsId`, §5.1 error table, §1 summary.
- V40 `messages.resent_message_id` (FK to `messages`);
  `Message.markResentAs` (first copy wins).
- `ChatSendService.resend` (shared by the API and the website): checks the
  message is in the conversation in scope, then that it is the user's,
  failed and not yet resent (`NOT_RESENDABLE`) and that every file has a
  stored copy (`ATTACHMENT_NOT_KEPT`); sends the recorded body (signature
  already in it) and files to the conversation's current members with the
  original's subject and In-Reply-To (`ReplyService.sendAgain`), then
  `OutboundMessageService.recordResend` records the copy on the same
  thread and links the original in one transaction; `message-sent` event.
- `AttachmentContentService.contentOf`; `BubbleMessage.resentAsMessageId`
  / `resendable()`; `ApiDtos.MessageResponse.resentAsId`.
- Website: "↻ Send again" button beside "⚠ Not delivered"
  (`POST /chats/{key}/messages/{id}/resend`), then a "Sent again" link to
  the copy; CSS in `main.css`.
- Tests: five new `ApiSendIntegrationTest` cases (resend with files and
  link, refusals, new-email subject, SMTP failure leaves it resendable,
  idempotent replay) and `ConversationControllerTest` (button, resend,
  then gone).
- Gates: `./mvnw -B verify` — 971 tests, 0 failures, 0 errors, 1 skipped
  (the Docker-backed PostgreSQL test); BUILD SUCCESS.

## 2026-12-08 — Not-delivered bounces (API, website, mobile)

- Chosen because the top `INTERNAL_TODO.md` §1 items still wait on a
  product decision, a mobile OAuth design or the owner, and push
  notifications need credentials this run does not have. The CLAUDE.md
  roadmap item "Delivery states for outbound bubbles" needs both repos.
  Scoped to part 1: "Not delivered" from bounces. "Delivered" (Sent-folder
  echo) was dropped after checking the send path: mail goes out through the
  app relay and is never appended to the user's Sent folder, so the echo
  would never arrive. "Send again" and plain-text bounces became a part-2
  roadmap item.
- Contract first: `docs/API.md` §5.6 `messages[].delivery` (`null` |
  `"sent"` | `"failed"`) and `deliveryError`, plus the bounce rule; §5.24
  new event `message-status` (one key, open conversation refetches, list
  does not); §3 the website stream carries six events.
- V39 `messages.delivery_failed_at`, `delivery_error` (≤ 500 chars);
  `Message.markDeliveryFailed` (first bounce wins).
- New `email.DeliveryReportParser`: `multipart/report;
  report-type=delivery-status` → any recipient block `Action: failed`,
  the first failed `Diagnostic-Code` (type prefix dropped, else `Status`),
  the original Message-ID from the returned `message/rfc822` or
  `text/rfc822-headers` part, else the report's `In-Reply-To`.
- `EmailImportService.importMessage` (inbound only): a delivery report is
  never imported (no MAILER-DAEMON conversation); a failed one matching an
  outbound message of the owner marks it and publishes
  `DeliveryFailedEvent`, which `ChatEventStream` sends as
  `message-status`. Polls, IDLE and the initial sync all share this path.
- `BubbleMessage.deliveryFailed` / `deliveryError` from
  `ConversationService`, mapped by `ApiDtos.MessageResponse`; the website's
  bubble meta shows "⚠ Not delivered" with the reason as tooltip
  (`.bubble-failed`); `live-refresh` listens for `message-status`.
- Tests: new `DeliveryReportParserTest` (6) with a `Bounces` fixture;
  `EmailImportServiceTest` (bounce marks + is not imported + second report
  ignored; delay / inbound target / unknown target dropped);
  `ApiConversationIntegrationTest` (`delivery` / `deliveryError` on
  inbound, sent and failed); `ConversationControllerTest` (website label);
  `ChatEventStreamTest` (`message-status`).
- Gates: `./mvnw -q -B verify` passed — 965 tests, 0 failures, 0 errors,
  1 skipped (the Docker-backed end-to-end test; no Docker here).

## 2026-12-07 — Signature contact cards (API, website, mobile)

- Chosen because the top `INTERNAL_TODO.md` §1 items still wait on a
  product decision, a mobile OAuth design or the owner, and the §3 item
  "`GET /api/v1/conversations/{key}` omits member signatures" pointed at
  the CLAUDE.md roadmap item "Signature → living contact card", which
  needs both repos. Scoped to part 1 (parse + show); the change history
  and display-name backfill became a new part-2 roadmap item.
- Contract first: `docs/API.md` §5.6 `members[].signature` (object or
  `null`: `text`, `title`, `company`, `phones[]` of `label` / `number` /
  `tel`, `sites[]`); the "signatures are not part of the response" note
  is gone.
- New `service.SignatureParser` / `SignatureCard`: plain text via
  `HtmlText`, phones by digit runs with an optional preceding label
  ("M:" → Mobile), http(s)/`www.` sites from links and text, title and
  company from the first short lines that are not the member's name, a
  closing or contact detail ("CTO | Acme", "Head of Sales, Acme Ltd",
  company-suffix lines). `ConversationService.buildMembers` attaches the
  card to each `ChatMember`, so the website and the API read the same one.
- Website: `chat-pane :: contact(card)` at the top of the signature rail
  and in each group member's dropdown (role, `tel:` links, site links);
  CSS in `main.css`.
- API: `ApiDtos.MemberResponse.signature` (`SignatureResponse`,
  `PhoneResponse`).
- Tests: `SignatureParserTest` (9 cases), `ApiConversationIntegrationTest`
  (`members[].signature` from a plain-text "-- " signature, `null` without
  one), `ConversationControllerTest` (rail renders the contact card and a
  `tel:` link), `ConversationServiceTest` (card text on members).
- Gates: `./mvnw -q -B test` — 954 tests, 0 failures, 0 errors, 1 skipped
  (the Docker-backed PostgreSQL test).

## 2026-12-07 — Live mailbox and account changes (API, website, mobile)

- Chosen as the top actionable `INTERNAL_TODO.md` §1 item ("Live events
  cover new mail, sends and reads": mailbox connect/removal and profile
  changes published nothing). The other §1 items wait on a product
  decision, a mobile OAuth design or the owner. Needs both repos.
- Contract first: `docs/API.md` §5.24 gains `mailboxes-changed` and
  `account-changed` (data `{}`), with client rules (refetch mailboxes +
  list; refetch `/me` + account). Sync results, password changes and
  device changes deliberately send nothing.
- Server: new `domain.UserSettingsChangedEvent` (`MAILBOXES`, `ACCOUNT`),
  published by the shared services, so website and API paths both emit
  it: `MailAccountService` (connect, Gmail OAuth connect / reconnect,
  remove, signature, preferences), `AccountService` (display name, email),
  `EmailVerificationService.verify`, `BillingService` (checkout start,
  Stripe subscription events). `ChatEventStream.onSettingsChanged` fans
  them out after commit, so a refused or rolled-back change sends nothing.
  The website's `live-refresh` fragment also refreshes the rail on
  `mailboxes-changed`.
- Tests: `UserSettingsChangedEventPublishingTest` (each mutation
  publishes; refused ones and password changes do not; Stripe events for
  unknown customers do not), `ChatEventStreamTest` and
  `ApiEventsIntegrationTest` (event names and `{}` data on the wire).
  Full suite (`./mvnw -B verify`): 944 run, 0 failures, 1 skipped (the
  Docker test).

## 2026-12-05 — Send attachments from the API (API, website, mobile)

- Chosen as the top `INTERNAL_TODO.md` §1 item ("API sends carry no
  attachments", unblocked by the 2026-12-01 storage) and the open mobile
  §ROADMAP item "Sending attachments". Needs both repos.
- Contract first: `docs/API.md` §5.8.2 — both send endpoints (§5.8,
  §5.9) also accept `multipart/form-data` with a `request` JSON part and
  `attachments` file parts; a message needs text or a file; new
  `413 attachments_too_large` (10 MB per file, 25 MB per request); files
  join the `Idempotency-Key` fingerprint (§5.8.1). New §4 "Attachment
  limits" shared rule (mirrored in the client).
- Server: `ApiConversationController` gains `consumes = multipart` twins
  of both send mappings; `ApiConversationService` passes the files to the
  same `ChatSendService` calls the website uses (no new send logic).
  `web.UploadedAttachments` replaces the website controller's private
  converter, so web and API share one rule (empty parts skipped, filename
  reduced to its last path segment, also Windows paths).
  `ApiSendIdempotency.fingerprint(files, …)` hashes each file's name, type
  and SHA-256 after the existing parts (unchanged for JSON sends).
  `MaxUploadSizeExceededException` moved from `GlobalExceptionHandler` to
  `RoutingErrorHandler` (it fires before a handler is chosen), which
  answers `/api/**` with the JSON envelope and the website with the same
  413 error page as before. `ApiExceptionHandler` maps a missing / non-JSON
  `request` part and malformed multipart to `400 validation_failed`. The
  API's empty-message text is now the website's ("Add a message or an
  attachment.").
- Tests: `ApiSendIntegrationTest` (multipart reply with two files + an
  empty part → SMTP args, §5.6 `downloadable` attachments, §5.25 download;
  file-only send; blank + no files → 400; missing / non-JSON `request` →
  400; multipart new conversation; fingerprint covers file bytes),
  `UploadedAttachmentsTest`, and `MultipartSendIntegrationTest` on a real
  Tomcat (own H2 database) for the 413 envelope and the mobile client's
  exact wire shape (JSON part without a filename). Full suite (`./mvnw
  -B verify`): 937 run, 0 failures, 1 skipped (the Docker test).
- Not done: no plan cap on attachment storage; see `INTERNAL_TODO.md` §3
  for the swallow-size and in-memory notes.

## 2026-12-01 — Attachment downloads (API, website, mobile)

- Chosen because every remaining `INTERNAL_TODO.md` §1 item is blocked on
  attachment storage, a product decision or a mobile OAuth design, and the
  mobile §ROADMAP "Attachments" item was blocked on the server not storing
  bytes. This run unblocks the download half; sending files from mobile
  (multipart on §5.8) stays open. Needs both repos.
- Contract first: `docs/API.md` §5.6 `attachments[]` gains `id` and
  `downloadable`; new §5.25 `GET /api/v1/attachments/{id}` (raw bytes,
  always `Content-Disposition: attachment`, `nosniff`; `404 not_found` for
  unknown / another user's / not stored).
- V38: `attachment_contents` (bytes, cascade-deleted with the attachment)
  and `attachments.content_stored`. `MimeMessageParser` reads each part's
  decoded bytes up to `attachments.max-stored-bytes` (10 MB, the same as
  the website upload limit); `EmailImportService` and
  `OutboundMessageService` store them through the new
  `service.AttachmentContentService`, which also serves downloads for the
  owner only. A stored file's `sizeBytes` becomes its decoded size.
- Website: `GET /attachments/{id}` (`AttachmentController`, same service);
  stored 📎 chips in `chat-pane` are download links, others keep the plain
  chip with a "open it in your mail app" hint.
- Tests: `ApiAttachmentIntegrationTest` (import → detail fields → API and
  website download, UTF-8 filename, HTML served as attachment, other user
  / unknown → 404, no token → 401), `AttachmentContentServiceTest` (cap),
  and the website send test now downloads its own attachment. Full suite:
  928 run, 0 failures, 1 skipped (the Docker test).
- Not done: no plan cap on storage, mail imported before today is not
  back-filled, sends from the API still carry no files.

## 2026-11-28 — Reply to a specific bubble (API, website, mobile)

- Chosen from the `CLAUDE.md` roadmap "Reply-to-a-specific-bubble" (a
  correctness fix: every reply threaded onto the thread's latest message,
  mis-threading answers to older bubbles). The `INTERNAL_TODO.md` §1 items
  above it remain blocked (attachment storage, a product decision, a
  mobile OAuth design). Needs both repos. The #thread filter-chip half of
  that roadmap item is split out as its own unchecked item.
- Contract first: `docs/API.md` §5.8 gains optional `replyToMessageId`
  (a message of the conversation in scope; answers it on its own thread
  with its Message-ID in `In-Reply-To`/`References`; `404 not_found`
  otherwise; part of the idempotency fingerprint) and documents that every
  send carries a server-generated Message-ID stored on the recorded copy.
- New `service.ReplyThreading` (`latestIn`, `answering` →
  `ReplyService.Threading`). `ReplyService.sendReply(threading, …,
  messageId)` / `sendNewEmail(…, messageId)` set `Message-ID`, and
  `References` = answered `In-Reply-To` + Message-ID. `ChatSendService`
  checks the target is in the scoped conversation (new
  `Rejection.NO_SUCH_MESSAGE`), generates the Message-ID and records it with
  `inReplyTo`, so the recorded bubble's `replyToId` points at what it
  answered. Fixes the Sent-folder duplicate for new sends.
- Website: each bubble's "↩ Reply" button (hover; always on touch) sets a
  hidden `replyTo` field and shows a "Replying to …" chip with cancel above
  the compose box; it disables the latest-thread toggle and subject.
  `POST /chats/{key}/send` takes `replyTo`. No migration.
- Tests: `ReplyServiceTest` rewritten for the new signatures,
  `ReplyThreadingTest` (new, 4), `ApiSendIntegrationTest` (+3: answers an
  older thread, answers your own sent message by its stored Message-ID,
  foreign/unknown id is 404 with nothing sent), `ConversationControllerTest`
  (+3: button rendered, `replyTo` threads onto that message, foreign id
  flashes an error and sends nothing).
  `./mvnw -B verify`: 923 run, 0 failures, 0 errors, 1 skipped (the
  Docker-only Testcontainers test), BUILD SUCCESS. The website's inline
  chat script passes `node --check`; the Reply chip was not exercised in a
  real browser (no local Postgres this run).

## 2026-11-27 — Live sends and read state on the event streams

- Chosen from `INTERNAL_TODO.md` §1 "Live events cover new mail only" (the
  contract items above it are still blocked on attachment storage, a
  product decision or a mobile OAuth design). Needs both repos.
- Contract first: `docs/API.md` §5.24 gains `message-sent` and
  `conversation-read` (`{"conversationKeys":[key]}`) with client rules (a
  read refetches only the list); §3 notes the website stream carries them.
- New `web.ConversationChangedEvent(userId, kind, conversationKeys)`.
  `ChatSendService` publishes `SENT` after recording (website and API share
  it; an idempotent API replay sends nothing); `ChatService.markRead`
  publishes `READ` only when it flipped an unread thread, so the website's
  pane refresh (which marks read) cannot echo. `ChatEventStream` fans both
  out after commit. `fragments/live-refresh.html` refreshes on all three
  event names. No migration.
- Tests: `ChatEventStreamTest` (+2), `ApiEventsIntegrationTest` (+1),
  `ApiSendIntegrationTest` and `ApiConversationIntegrationTest` assert the
  published events (`@RecordApplicationEvents`).
  `./mvnw -B clean verify`: 915 run, 0 failures, 0 errors, 1 skipped (the
  Docker-only Testcontainers test), BUILD SUCCESS.

## 2026-11-26 — Live new-mail events over the API

- Chosen from `docs/API.md` §6 Planned #1 / mobile `docs/DESIGN.md` M3
  "Live updates" and `INTERNAL_TODO.md` §1 "Live events carry only a
  count": the contract items above it are blocked on attachment storage, a
  product decision (Google-only passwords) or a mobile OAuth design. Needs
  both repos.
- Contract first: new `docs/API.md` §5.24 `GET /api/v1/events` (bearer
  SSE, same fan-out as `/chats/events`); the `new-mail` data gains
  `conversationKeys` (sorted, distinct) for both streams; the client rule
  (refetch the list, refetch the open conversation only when its key is
  named, ignore unknown events, refetch after reconnect). §3 and §6
  updated.
- `NewMailEvent` carries the keys; `MailboxPollingService` collects them
  from the imported messages' threads (received and sent). `ChatEventStream`
  is public (shared by `web` and `api`) and writes the payload with Jackson.
  New `api.ApiEventsController`. `BearerTokenAuthenticationFilter` now also
  runs on async dispatches, which a stateless chain needs for an SSE
  response to complete. No migration; website JS unchanged (it ignores the
  new field).
- Tests: `ApiEventsIntegrationTest` (+2: delivery with keys to the right
  user only, 401 without/with a bad token), `ChatEventStreamTest` (+1:
  payload), `MailboxPollingServiceTest` (event keys sorted/distinct).
  `./mvnw -B verify`: 912 run, 0 failures, 0 errors, 1 skipped (the
  Docker-only Testcontainers test), BUILD SUCCESS.
- Deferred (`INTERNAL_TODO.md`): events for sends/reads from other
  clients; closing a stream when its token is revoked.

## 2026-11-25 — Page the conversation timeline over the API

- Chosen from both `INTERNAL_TODO.md` files ("whole conversation in one
  response"): the top items above it are blocked on attachment storage, a
  product decision (Google-only passwords) or a mobile OAuth design. Needs
  both repos.
- Contract first: `docs/API.md` §5.6 gains `limit` (1–200, default 50) and
  a `before` message-id cursor, a `hasMore` flag, a defined timeline order
  (`sentAt` with missing last, then `id`) and the client rule for joining a
  run split across pages; `messageCount` / `threadCount` / members stay
  whole-conversation. `replyToId` now resolves across pages. §5.8 says how
  a refetch after sending keeps older pages.
- `ChatService.page` (new, shared service layer) returns a `ChatPage`;
  `ConversationService.buildChatConversation(all, page, owners)` builds the
  bubbles from the slice and members / thread count / reply targets from
  the whole conversation. The website path is unchanged.
- API: `ApiConversationService.get` validates `limit`, maps an unknown
  cursor to `404 not_found`; `ConversationDetail` gains `hasMore`.
- Tests: `ApiConversationIntegrationTest` +2 (paging with a cursor,
  bad paging parameters). `./mvnw test`: 909 run, 0 failures, 0 errors,
  1 skipped (the Docker-only Testcontainers test).
- Deferred: the server still reads the whole conversation per page
  (`INTERNAL_TODO.md` §3).

## 2026-11-24 — Mailbox settings over the API (signature, sync frequency, default sender)

- Chosen from `INTERNAL_TODO.md` §1 "Mailbox settings are website-only"
  (the top items above it are blocked on attachment storage or a product
  decision). Needs both repos; also clears the "rules in
  `MailboxController`" part of §2.
- Contract first: `docs/API.md` §5.10 Mailbox gains `signature`; the list
  gains `preferences` (`syncFrequencyMinutes`, `minSyncFrequencyMinutes`,
  `syncFrequencyChoices`). New §5.22 `PUT /api/v1/mailboxes/preferences`
  (replace both; answers with the §5.10 list) and §5.23
  `PUT /api/v1/mailboxes/{id}/signature`. `403 plan_limit_reached` now also
  covers a frequency below the plan floor.
- New `email.MailPreferencesRules` (choices, plan floor, 2000-char
  signature cap) and `MailSettingsException`; `MailAccountService`
  enforces them inside `updateMailPreferences` / `updateSignature`, so the
  website and the API share one rule set. `MailboxController` lost its own
  checks (it still parses form strings) and shows the exception's message
  as the flash, unchanged for users. `updateSignature` now returns the
  saved mailbox. No migration.
- Tests: `ApiMailboxIntegrationTest` (+5: preferences round trip and
  replace semantics, floor / choice / malformed body, foreign default 404,
  signature set/trim/clear, over-limit and foreign signature),
  `MailAccountServiceTest` (+2: rules enforced in the service),
  `MailboxControllerTest` (rejections now come from the service).
  `./mvnw -B verify`: 907 run, 0 failures, 0 errors, 1 skipped (the
  Docker-only Testcontainers test).

## 2026-11-24 — `passwordSet` on the user; Google-only accounts get a clear error

- Chosen from `INTERNAL_TODO.md` §1 (top unblocked contract item; the
  attachment item is still blocked on storage) and `docs/API.md` §6 item 3.
  The TODO said this needed a new column, but `users.password_set` already
  existed (V19, written `false` by Google provisioning and `true` by a
  password reset), so no migration was needed.
- Contract first: `docs/API.md` §5.4 `Me` gains `passwordSet` (boolean);
  new `422 password_not_set` in §5.1 for §5.20 / §5.21, checked before any
  other rule. `current_password_incorrect` no longer covers Google-only
  accounts.
- `AccountService.changePassword` / `changeEmail` return `PASSWORD_NOT_SET`
  when `!user.isPasswordSet()` — one rule for the website and the API
  (`ApiAccountService` maps it to the new code).
- Website `/account`: the Password and Email forms are hidden for a
  Google-only account, with a one-line reason; a direct POST gets a
  `PASSWORD_NOT_SET` flash.
- Tests: `AccountServiceTest` (both edits refused, nothing changes),
  `AccountControllerTest` (forms hidden / shown), `ApiAccountIntegrationTest`
  (`passwordSet` on `/me` and `/account`; both endpoints answer
  `password_not_set`). `./mvnw -B verify`:
  900 run, 0 failures, 0 errors, 1 skipped (the Docker-only
  Testcontainers test).

## 2026-11-23 — Email change over the API

- Chosen from `INTERNAL_TODO.md` §1 (top unblocked contract item after the
  blocked attachment item): email change was the last website-only
  account edit, and `docs/API.md` §6 listed it next.
- Contract first: `docs/API.md` §5.21 `POST /api/v1/account/email`
  (`{currentPassword, newEmail}` → the §5.4 user, now unverified); new
  error codes `email_invalid` / `email_unchanged` (422) and `email_taken`
  (409) in §5.1. The current password is checked first, so `email_taken`
  only answers someone who knows it.
- `ApiAccountService.changeEmail` maps `auth.AccountService.changeEmail`
  outcomes — the same rule as `POST /account/email` (normalize, validate,
  clear verification, revoke reset/verification links, send a new
  verification mail, audit both addresses). No logic forked.
- Devices stay signed in: API tokens belong to the account (user id), not
  the address. The website still ends its own session because that is
  keyed by the old username. Decision recorded in §5.21.
- §6 item 3 now plans a `passwordSet` flag (Google-only accounts have a
  random password hash, so they get `current_password_incorrect`).
- Tests: `ApiAccountIntegrationTest` +3 (success keeps devices and
  re-login works with the new address only; current password checked
  before `email_taken`; taken / invalid / unchanged / missing field) and
  the no-token case. `./mvnw -B verify`: 897 run, 0 failures, 0 errors,
  1 skipped (the Docker-only Testcontainers test).

## 2026-11-23 — Account edits over the API: display name and password

- Chosen from `INTERNAL_TODO.md` §1 (top unblocked contract item; the
  attachment item is blocked on storage): account edits were website-only,
  and the display name had no edit path anywhere.
- Contract first: `docs/API.md` §5.19 `PUT /api/v1/account/profile`
  (`{displayName}` → the §5.4 user; trimmed, blank/null clears, ≤ 100
  chars else `400 validation_failed`) and §5.20
  `POST /api/v1/account/password` (`{currentPassword, newPassword}` →
  `{revokedDevices}`). New codes `422 current_password_incorrect` (not
  401, so clients don't sign out), `422 password_too_short`,
  `422 password_too_long`. §6 now lists only email change.
- Shared service, no forked logic: `AccountService.changeDisplayName`
  (new) and `changePassword` back both `/account` and the API.
  `changePassword` now rejects new passwords over BCrypt's 72 bytes
  (`NEW_TOO_LONG`; previously an exception) and **signs out every API
  token except the caller's** (website: all of them) — resolves the
  "password change does not revoke tokens" item in §3. A completed
  password reset also revokes every token.
- Website: `/account` Profile section has a display-name form
  (`POST /account/display-name`, flash `displayNameOutcome`); the password
  success message mentions signed-out apps; `NEW_TOO_LONG` message.
- Tests: `ApiAccountIntegrationTest` +9, `AccountServiceTest` +7,
  `AccountControllerTest` +3, `PasswordResetServiceTest` +1. Full
  `mvn -B verify`: 894 tests, 0 failures, 1 skipped (Docker test).

## 2026-11-20 — Idempotent API sends (`Idempotency-Key`)

- Chosen from `INTERNAL_TODO.md` §1 (top contract item): a mobile retry
  after a timeout could send the same email twice.
- Contract first: `docs/API.md` §5.8.1. `POST /api/v1/conversations/{key}/messages`
  and `POST /api/v1/conversations` accept an optional `Idempotency-Key`
  header (1–100 printable ASCII). Same key + same request → the first
  `201` body again, nothing sent; key reused for a different request →
  `422 idempotency_key_reused`; earlier attempt still running or ended
  without a recorded outcome → `409 send_in_progress`. A send that provably
  sent nothing (validation, `404`, `409 no_recipients`, `502 send_failed`)
  frees its key. Keys are per user, honored for 24 h.
- `V37__api_send_requests.sql`, `ApiSendRequest` entity +
  `ApiSendRequestRepository`, `api.ApiSendIdempotency` (claim → send →
  complete/release, each its own short transaction so SMTP stays outside
  any DB transaction). `ApiConversationService` wraps the unchanged
  `ChatSendService` call; the website path is untouched (it has no retry
  problem: one form post per click).
- Tests: `ApiSendIntegrationTest` +7 (replay, reused key, per-user and
  per-endpoint keys, failed send frees the key, unknown outcome is
  in-progress, expired key reusable, malformed key). Full `mvn -B verify`:
  874 tests, 0 failures, 1 skipped (Docker test).

## 2026-11-19 (b) — Account API: plan summary and signed-in devices (M2)

- New `GET /api/v1/account` (user + the `/account` page's billing line),
  `GET /api/v1/account/devices`, `DELETE /api/v1/account/devices/{id}`,
  `POST /api/v1/account/devices/sign-out-others` (`docs/API.md`
  §5.15–5.18). Removed "device list / revoke" from §6 Planned.
- Shared with the website, no forked logic: new public
  `auth.SignedInDeviceService` (list unexpired tokens, revoke one, revoke
  all except one — every query owner-scoped) and
  `AccountService.billingSummary` back both `/account` and the API.
- Website: `/account` replaces the "Active sessions — Coming soon" row
  with a "Signed-in apps" section (name, signed-in date, last used,
  Sign out per app, "Sign out of all apps") via
  `POST /account/devices/{id}/revoke` and `POST /account/devices/revoke-all`.
- `ApiTokenRepository` bulk deletes flush and clear the persistence
  context so a revoked token is not served from a stale first-level cache.
- Tests: `ApiAccountIntegrationTest` (9), `AccountControllerTest` +3.
  Full `mvn -B verify`: 867 tests, 0 failures, 1 skipped (Docker test).

## 2026-11-19 — Mailbox API (M2: mailboxes)

- New `GET /api/v1/mailboxes`, `GET /api/v1/mailboxes/providers`,
  `POST /api/v1/mailboxes`, `POST /api/v1/mailboxes/{id}/sync`,
  `DELETE /api/v1/mailboxes/{id}` (`docs/API.md` §5.10–5.14). New error
  codes `403 plan_limit_reached` and `422 mailbox_connect_failed`.
- Shared with the website, no forked logic: list/connect/remove call
  `MailAccountService`; connect fields are validated with the website's
  `MailboxForm` constraints (bean validation); presets are
  `MailboxProvider`; error hints are `MailboxView.errorHint` (now public).
  "Sync now" moved out of `MailboxController` into the new
  `email.MailboxSyncService` (owner check → poll → reload), used by both
  `POST /mailboxes/{id}/sync` and the API.
- **Fix:** removing the mailbox that was the default sending account
  failed the flush (`TransientObjectException`: the managed `User` still
  referenced the deleted row). `MailAccountService.delete` now clears the
  default first; the DB's `ON DELETE SET NULL` stays as the backstop.
- Tests: `ApiMailboxIntegrationTest` (13), `MailAccountServiceTest` +1.
  Full `mvn -B verify`: 855 tests, 0 failures, 1 skipped (Docker test).

## 2026-11-17 (b) — Send API: reply and new message (M2)

- **Shared send flow.** New public `web.ChatSendService` owns what was
  private code in `ConversationController`: body/recipient validation,
  recipient parsing, sending-account choice, signature, default subject,
  reply-vs-new. `POST /chats/{key}/send` and `POST /chats/new` now call it,
  as do the new API endpoints, so web and API cannot drift.
  `OutboundMessageService.record*` return the recorded `Message`.
- New `POST /api/v1/conversations/{key}/messages` (`docs/API.md` §5.8) and
  `POST /api/v1/conversations` (§5.9): JSON body, `201
  {key, threadId, messageId}`. New error codes `409 no_recipients` and
  `502 send_failed` (mail server refused; nothing recorded). No
  attachments or idempotency key yet (§6).
- Website behavior unchanged except: an over-long reply now shows "The
  message is too long." (was "Reply body is too long"), and the success
  flash says "Reply sent." only for replies.
- Tests: `ApiSendIntegrationTest` (10), `ConversationControllerTest` +1
  (empty send re-renders with the field error), compose rejection asserts
  the message. Full `mvn -B verify`: 841 tests, 0 failures, 1 skipped
  (Docker test).

## 2026-11-17 — Conversation view API (M1)

- New `GET /api/v1/conversations/{key}` (`docs/API.md` §5.6): one
  conversation's bubble runs (members, runs with sender/thread/outbound,
  messages with UTC `sentAt`, sanitized `bodyHtml`, plain `bodyText`,
  `replyToId`, attachment metadata), optional `mailboxId` scope.
- New `POST /api/v1/conversations/{key}/read` (§5.7): `204`, idempotent,
  `404` when the key has no threads in scope.
- `web.ChatService` is now public and shared by `/chats/{key}` and the
  API; `markRead` returns the number of threads in scope so the API can
  tell "unknown conversation" from "already read". API DTOs are records
  in `ApiDtos`; no JPA entity reaches the wire.
- New `service.HtmlText.toPlainText` (block/`<br>`-aware HTML → text).
- Tests: `ApiConversationIntegrationTest` +4, `HtmlTextTest` (4). Full
  `mvn -B verify`: 830 tests, 0 failures, 1 skipped (Docker test).

## 2026-11-16 (b) — Conversation list API (M1) + branch consolidation

- **Landed on `master`.** Every earlier routine run pushed to its own
  `claude/gifted-carson-*` branch, so `master` never had the docs or
  `/api/v1`. Fast-forwarded `master` to `gifted-carson-saaf8j` (docs, sync
  audit, polling fix, `/api/v1` auth) after `./mvnw verify` passed (815
  tests). From now on the routine commits to `master`.
- New `GET /api/v1/conversations` (`docs/API.md` §5.5): paged
  conversation list with `q`, `mailboxId`, `filter`, per-filter counts.
  `ApiConversationService` / `ApiConversationController` call the same
  `ConversationListService` as `/chats`.
- Moved the filter parsing (`ChatFilter.parse`) and the "scope only with
  more than one mailbox" rule (`ConversationListService.scopeAddress`) out
  of `ConversationController` so web and API share them.
- `/api` errors: a non-numeric query parameter is now
  `400 validation_failed` (was `500`).
- Tests: `ApiConversationIntegrationTest` (7). Full `./mvnw verify`: pass.

## 2026-11-16 — Mobile API foundation + sign in (M1)

- New `/api/v1` for the mobile client (`com.emailmessenger.api`), contract in
  `docs/API.md` §2 and §5: `POST /api/v1/auth/login`,
  `POST /api/v1/auth/logout`, `GET /api/v1/me`.
- Separate stateless `SecurityFilterChain` for `/api/**` (order 1): opaque
  bearer tokens, CSRF off, never a session or cookie, `401` JSON instead of
  the website's login redirect. Website chain unchanged.
- `V36__api_tokens.sql`: per-device tokens, SHA-256 hash only, 30-day
  expiry, cascade-deleted with the user.
- API sign-in reuses the website's `AuthenticationManager`, so audit events,
  `last_login_at` and the 5-in-15-minutes login throttle are shared
  (`429 too_many_attempts` on the API).
- JSON error envelope `{"error":{"code","message"}}` for every API error.
  New `web.RoutingErrorHandler` renders unknown-path / wrong-method errors
  per surface (JSON under `/api/`, HTML elsewhere). Side effect on the
  website: a wrong HTTP method now shows a 405 page instead of a 500.
- `auth.ClientIp` is public so the API can feed the throttle.
- Tests: `ApiAuthIntegrationTest` (15), `ApiTokenServiceTest` (3). Full
  suite: 815 run, 0 failures, 1 skipped (Docker-only end-to-end test).
- Code ported from an earlier, unmerged routine branch
  (`claude/gifted-carson-4weihm`) and reviewed; the contract was rewritten
  against this branch's docs.

## 2026-11-14 — Sync routine bootstrap (Phase 0)

- Added `docs/BACKEND.md`, `docs/API.md` and `docs/WEB.md`,
  reverse-engineered from the code, plus `INTERNAL_TODO.md` with the sync
  audit. Headline finding: the backend has no REST API or token auth, so the
  mobile client has nothing to call yet.
- Fixed mailbox polling outside a caller transaction.
  `MailboxPollingService.pollAll`, `refreshDueForUserAsync` and
  `refreshActiveUserNow` called `pollOne` on `this`, bypassing
  `@Transactional`; the poll then failed on a lazy load and never saved its
  UID cursor, sync time or next-poll time. That covered the 5-minute
  scheduler, the on-open refresh and `POST /chats/refresh` (which always
  returned `{"imported":0}`). `pollOne` now runs in a `TransactionTemplate`.
  New `MailboxPollingNoOuterTransactionTest` fails without the fix.
- `EmailImportService.importMessage(MimeMessage, User)` is now
  `@Transactional` itself instead of relying on the overload it delegates to.
- `ConversationKeyService`: the self-conversation sentinel was a raw NUL
  byte in the source file (tools treated the file as binary); it is now the
  escape `\u0000`. Same hash. Added golden-vector assertions shared with the
  mobile client's Dart mirror.
- `CLAUDE.md`: added "Related repositories" and corrected stale stack notes.
