# Internal TODO

Known gaps, tech debt and deferred work, most severe first. The sync routine
consumes from the top and appends what it discovers. Product roadmap lives in
`conexus-mail-mobile/docs/DESIGN.md` §ROADMAP (mobile) and `CLAUDE.md`
(website).

## 1. Contract breakage (client ↔ server)

- [ ] **Google-only accounts can never set a password.** `Me.passwordSet`
      and `422 password_not_set` landed 2026-11-24, but `/password/forgot`
      answers `GOOGLE_ONLY` and `/account` has no "set a password" form, so
      such an account stays Google-only (and cannot sign in on mobile).
      Decide whether to allow a first password (verified email + Google
      re-auth) before building it.
- [ ] **Gmail OAuth connect / reconnect is website-only.** Signatures,
      sync frequency and the default sending mailbox have an API since
      2026-11-24 (§5.22–5.23). A Google mailbox whose token expired can
      only be reconnected on the website (needs a mobile OAuth design).
- [ ] **Stale branches.** Hundreds of unmerged `claude/gifted-carson-*`
      branches on origin. `master` now holds the consolidated work
      (2026-11-16); the others are superseded and can be deleted by the
      owner. Two of them (`xg109u`, `7vfcku`) carry an alternate docs
      bootstrap that was not merged.
- [ ] **View models still hold JPA entities** (`BubbleMessage.attachments`
      is `List<Attachment>`, `Conversation.thread` an `EmailThread`). The
      API maps them to records inside the read transaction, so nothing
      leaks onto the wire; the view models themselves are unchanged.
- [ ] **Timestamps are zone-less.** `LocalDateTime` values are UTC by
      convention only; the API converts them to `Z` instants at the DTO
      edge (`ApiDtos`), which is right only while stored values are UTC.
- [ ] **Live events gaps** (`docs/API.md` §5.24). Mailbox and account
      changes landed 2026-12-07; signed-in device changes
      (`devices-changed`), sync-status flips (`mailboxes-changed`) and
      closing a revoked token's streams landed 2026-12-11. Re-keying landed
      2026-12-22 (`conversations-rekeyed`). Still silent: a sync error whose text changes while it keeps
      failing (only the error appearing/clearing or suspension is sent).
      The website ignores `devices-changed` (its `/account` list updates
      on the next load). Since 2026-12-21 `message-sent` names its
      thread (`threadIds`); the website and mobile use event `threadIds`
      only to prefer which thread to offer, counts still come from
      diffing `threads` (and, on opening, from `threads[].unreadCount`,
      2026-12-21). Since 2026-12-22 `conversation-read` names the threads
      that turned read; a refresh already in flight when it arrives can
      bring an old unread count back until the next refresh. A send that
      reads its thread announces only `message-sent`. A list client still refetches its
      first page per event (rows depend on its filter/search). A send
      recorded by a mailbox poll (Sent-folder import) arrives as
      `new-mail`, not `message-sent`. The website ignores
      `account-changed` (its nav name/plan update on the next page load).
      `contacts-changed` (2026-12-23) does not say who was renamed, so
      every client refetches its list and open conversation; the website
      page that saved the name refreshes twice (its own and the event's).

## 2. Logic drift and correctness

- [ ] **Send then record is not atomic.** `ChatSendService` records the
      outbound copy only after SMTP accepts; a crash or DB error in between
      leaves a sent email with no bubble (until the Sent-folder import, if
      the user's mailbox stores it). An outbox table would fix both this and
      idempotency.
- [ ] **Sent messages can still appear twice in two cases.** Since
      2026-11-28 every send goes out with the Message-ID its recorded copy
      stores, so the Sent-folder import skips it. Outbound rows recorded
      before then have no (or an unsent) Message-ID, and a relay that
      rewrites Message-ID (some ESPs do) defeats the match. Those older
      replies also cannot be answered with threading headers (§5.8
      `replyToMessageId` omits them).
- [ ] **Re-keying gaps** (2026-12-22, API.md §4, §5.24
      `conversations-rekeyed`). Removing a mailbox makes its address
      somebody else's, so its old conversations become "Ada, me@old" and
      split from other mail with Ada, as §4 says; decide whether removed
      mailboxes should stay "mine" (a formerly shared mailbox must not). An
      import that commits while a re-key runs can keep an old key until the
      next re-key or restart. The startup pass reads the addresses of all
      threads of all users on every boot. A client that was offline misses
      the event and gets `404` for the old key. A send replayed by
      `Idempotency-Key` (§5.8.1) still answers the old `key`.
- [ ] **Outbound mail uses the app SMTP relay with the user's From
      address** — no per-mailbox SMTP or Gmail send. Deliverability
      (SPF/DKIM/DMARC) risk; plain text only.
- [ ] **Plan is set at checkout start, not on payment**; webhooks never
      change `Subscription.plan`. No Stripe event-id de-duplication.
- [ ] **Flash messages lost on `/threads`.** Redirects to `/threads` bounce
      again to `/chats` and drop flashes, so the plan-limit upgrade modal,
      `verifyFlash` and `teamFlash` never render. Several flashes have no
      template reading them at all.
- [ ] **Business rules in controllers** (beyond the send flow): sync
      the Gmail OAuth state machine in `GmailConnectController`; opt-out
      mutation in `DigestController`; password length in
      `PasswordResetController`; duplicated plan→checkout logic in
      `AuthController` and `PlanCheckoutSuccessHandler`.
- [ ] **Time zones.** Entity `@PrePersist` stamps and
      `MailAccount.markSynced()` use the JVM default zone while `Clock` and
      `sent_at` are UTC; correct only when the JVM runs in UTC.
- [ ] **Contact name gaps** (2026-12-22, V43, API.md §5.6
      `members[].displayName`). Names stored before V43 were copied to every
      owner as they were (which user's mail gave them is not recorded), so
      another user's name for a contact stays until that contact's next
      mail with a From name. A shared sender that puts a different name in
      each From header ("Bob (via GitHub)") is titled by its newest mail,
      also above its older bubbles. The user can rename a contact since
      2026-12-23 (V44, §5.27), one address at a time: two addresses of one
      person are two contacts. Only people already in the user's mail can
      be named.
- [ ] **A group is titled in a different order in the list and when
      open** (seen 2026-12-23): `ConversationListService` sorts members by
      name ("Bobby, Mum"), `ConversationService` keeps first-seen order
      ("Mum, Bobby"), so the initials differ too, although API.md §5.6 says
      `title` is as in §5.5. Pick one order (§4) and use it in both.
- [ ] `Message.messageIdHeader` is annotated `unique = true` but V3 dropped
      the constraint; `findByMessageIdHeaderAndOwner` returns `Optional` and
      would throw on duplicates.

- [ ] **Bounce handling gaps** (2026-12-08, API.md §5.6 `delivery`).
      Only RFC 3464 `multipart/report` bounces are recognized; plain-text
      bounces (older qmail/Exchange) still import as a MAILER-DAEMON
      conversation, and such conversations imported before 2026-12-08 are
      not hidden. A failure for any one recipient of a group message marks
      the whole bubble failed (the reason usually names the address, but
      the API has no per-recipient state). A bounce whose original is not
      a stored outbound message is dropped with an INFO log only. Not yet
      seen against a real relay's bounces — check the envelope sender actually routes
      DSNs back to the user's mailbox, not to the relay account.

- [ ] **"Send again" gaps** (2026-12-09, API.md §5.8.3). Two devices
      resending the same message at once (different idempotency keys)
      both send; the second record keeps the first link. A copy that
      bounces too can be sent again in turn (each copy is its own failed
      message). Messages sent before 2026-12-01 have no stored files, so
      one with attachments is `not_resendable`. The resend's `References`
      is only the original's `In-Reply-To` (no stored chain).

- [ ] **Signature history gaps** (2026-12-14, V41 `signature_snapshots`,
      API.md §5.6 `signatureChanges` / `pastDetails`). Snapshots are
      written only by `EmailImportService`; a `SignatureParser` improvement
      does not re-parse stored rows (delete the rows to have the startup
      backfill redo them). The startup backfill runs synchronously on
      `ApplicationReadyEvent` (a large first run delays readiness; it only
      covers mail imported before V41). A view loads every snapshot of the
      conversation's senders (all their mail to the owner), unbounded.
      Since 2026-12-14 the contact card (`members[].signature`) falls back
      to / is replaced by the newest stored card from other mail. The
      newest card wins whole: a newer short card elsewhere (title only)
      hides an older card's phone numbers, which are not "Previously"
      either (dropped, not replaced). Merging fields across cards would
      fix it but needs a rule for stale values. Only cards with details
      count from other mail (a name-only signature elsewhere is ignored);
      each view with an outside card costs one extra `findAllById`.

## 3. Security and operations

- [ ] `POST /api/v1/mailboxes` and `…/{id}/sync` hold the request open
      for the whole IMAP login + import (clients wait up to 90 s), and
      `MailAccountService.connect` keeps a DB transaction open across IMAP
      I/O, as the website does. No rate limit on connect attempts either
      (an IMAP-credential probing vector).

- [ ] `GET /api/v1/conversations` (like `/chats`) fires an async mailbox
      refresh on every request; a client polling the list triggers IMAP
      work each time (bounded by the per-mailbox "due" check).
- [ ] `api_send_requests` rows older than 24 h are ignored and replaced
      on reuse, but never pruned; add the cleanup with the `api_tokens`
      one below.
- [ ] A send whose server failed after SMTP accepted (e.g. recording
      threw) leaves its key `PENDING`: retries get `409 send_in_progress`
      for 24 h instead of a replay. Correct (no double send) but the
      client cannot learn the message id; an outbox table would fix it.
- [ ] Expired `api_tokens` rows are never pruned (rejected, hidden from
      the device lists, but kept). Add a cleanup to an existing daily job.
- [ ] Signing a device out (website or API) writes no `auth_events` row;
      the "Recent account activity" panel does not show it. Needs a new
      `AuthEventType` (check the DB constraint on `event_type` first).
- [ ] Registration (`RegistrationForm`, max 100 chars) and password
      reset (`PasswordResetService.consumeToken`, no max) accept passwords
      over BCrypt's 72-byte limit, which Spring's encoder rejects with an
      exception (a 500). `AccountService.changePassword` checks it
      (`password_too_long`); give the other two paths the same rule.
- [ ] `POST /api/v1/account/password` and `…/email` have no attempt
      throttle on a wrong `currentPassword` (a stolen token could guess the
      password; the website forms likewise). Reuse `LoginThrottleService`
      keyed by user.
- [ ] An email change sends no notice to the **old** address (website and
      API alike), so a hijacked session can move the account silently.
- [ ] Google-only accounts cannot sign in on mobile (no password). Needs a
      native Google sign-in → token exchange design.

- [ ] `CredentialEncryptor` falls back to a hardcoded dev key (WARN only)
      when `MAILBOX_ENCRYPTION_*` are unset; production should refuse to
      start instead.
- [ ] `admin.emails` is hardcoded in the committed `application.yml`.
- [ ] `ClientIp` trusts the leftmost `X-Forwarded-For` value (spoofable
      without a trusted proxy). No rate limit on register, forgot-password,
      send or `/chats/refresh`. No Content-Security-Policy.
- [ ] `ChatEventStream` is in-memory: single instance only. An
      `/api/v1/events` stream outlives an **expired** token for up to its
      30-minute timeout (checked only at connect); revoked tokens' streams
      are completed since 2026-12-11. Disabling a user does not close their
      streams either. No cap on open streams per user.
- [ ] A browser closing `/chats/events` is logged as an ERROR with a stack
      trace ("Unhandled exception for /chats/events",
      `AsyncRequestNotUsableException`): `GlobalExceptionHandler` should
      ignore that exception (seen 2026-12-21; harmless noise).
- [ ] Search is `LIKE '%q%'` with no full-text index.
- [ ] `GET /api/v1/conversations/{key}` pages its payload (`before` /
      `limit`, 2026-11-25) but `ChatService.page` still loads and sorts
      every message of the conversation per request (members and counts
      need them); move the slice into SQL (keyset on `sent_at`, `id`) with
      separate member/count queries when histories get long. The website's
      `/chats/{key}` still renders the whole conversation.
- [ ] `SignatureParser` is heuristic (2026-12-07): title/company come
      from the first short non-contact lines, so a signature that opens
      with a slogan or address, or names the person differently from their
      display name, yields a wrong title. Phones are found by digit runs
      (7–15 digits), so some IDs or account numbers will read as phones.
      The card is rebuilt on every request (cheap, but nothing is stored
      for the part-2 change history). Sanitized signatures lose `tel:`
      links (`Safelist.relaxed()` allows only http/https/mailto/ftp), so
      phones come from text only. Collect real-world misses into
      `SignatureParserTest`.

- [ ] Reply threading has no stored `References` chain: a reply's
      `References` is the answered message's `In-Reply-To` + its
      Message-ID, not the full chain. Store `References` at import (new
      column) if deep threads mis-group in some clients.

- [ ] Attachment bytes live in PostgreSQL (`attachment_contents`, V38)
      with no per-plan cap or total quota, and mail imported before
      2026-12-01 has none (no back-fill; a re-fetch from IMAP by UID would
      need the folder + UID, which messages do not store). Downloads load
      the whole file into memory (≤ 10 MB). Move to an object store and add
      a `PlanLimitKind` storage cap before larger files or quotas.

- [ ] Shared files and links (2026-12-11, API.md §5.26) are rebuilt from
      the whole conversation on every request (links by parsing each
      bubble's HTML with jsoup), capped at 200 each with no paging, and the
      website rail does not refresh them on live events (only on opening
      the conversation). Tracking/unsubscribe links from newsletters are
      listed like any other link.

- [ ] An upload over the multipart limits is answered `413` only when
      Tomcat can still swallow the rest of the body (`maxSwallowSize`,
      2 MB by default); a much larger upload gets the connection closed
      instead, which clients see as a network error. API.md §5.8.2 tells
      clients to check sizes first (the mobile app does). Raise
      `server.tomcat.max-swallow-size` if this bites.
- [ ] Multipart sends hold every file in memory (up to 25 MB per request)
      while sending and recording; fine for one instance, revisit with the
      object-store move above.

- [ ] Thread filter (2026-12-15, API.md §5.6 `threads` / `threadId`):
      the server still loads and sorts the whole conversation and then
      filters to the thread in memory (same cost as the unfiltered page).
      The website only dims (every thread stays loaded). Since 2026-12-17
      a picked thread is what a reply continues (§5.8 `threadId`) and the
      website keeps it in `?thread=`; a "New email" or an answer to a
      bubble of another thread still lands elsewhere (mobile then drops
      the filter, the website keeps dimming to the picked thread).
      Since 2026-12-18 the "New in # subject" hint is computed by each
      client from `threads` counts (§5.6 client rule; since 2026-12-19 it
      says how many, preferring the event's `threadIds`): only one thread
      is offered at a time (roadmap part 8), a removed-and-re-imported
      message can hide a new one (count unchanged), and the website has no
      automated JS test for it or for `POST /chats/{key}/read` after a chip
      click (checked with a one-off Chromium script against PostgreSQL 16,
      2026-12-21). While a thread is picked only it is marked read (§5.7
      `threadId`), although the website still shows the others, dimmed.

## 4. Missing tests

- [ ] The website's rename form script (`chat.html`) has no automated
      test; checked with a one-off Chromium run on PostgreSQL 16
      (2026-12-23).

- [ ] The V38 `bytea` column and `AttachmentContent` mapping are validated
      only on H2 here; the Docker-backed PostgreSQL test covers it when
      Docker is available.

- [ ] Only one test exercises real PostgreSQL, and it needs Docker; the
      large JPQL conversation queries are otherwise checked on H2 only.
- [ ] The cron `run*Cycle()` jobs call their `@Transactional send*For`
      methods on `this` — the same self-invocation shape as the polling bug
      fixed 2026-11-14. Check each without a test-managed transaction.

## 5. Stale docs and dead code

- [ ] `DEPLOY.md` still describes Docker/GHCR deploys and a
      `claude_routine` branch; `Dockerfile` and `docker-compose.yml` are
      still in the repo although `CLAUDE.md` says they were removed.
- [ ] `CLAUDE.md` and `README` point at `db/init.sql`, which is not in the
      repo.
- [ ] `master/PLAN.md`, `BACKLOG.md`, `MASTER_ACTIONS.md` describe the old
      "MailIM" product and four-tier pricing.
- [ ] Dead code: `ConversationService.buildSenderConversation`,
      `SenderConversation`, several unused repository queries, the reply
      form in `conversation.html`, `/searches` endpoints with no caller.
      Comments reference a removed `ThreadController`.
- [ ] `robots.txt` disallows `/threads` but not `/chats`, `/account`,
      `/admin`, `/team`. PWA icons draw "MI".
