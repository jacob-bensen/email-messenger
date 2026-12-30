# email-messenger

Spring Boot web app that transforms emails into a modern instant-message-style
conversation view.

## Current status

Working SaaS ("ConexusMail"): auth (form + Google OIDC), Stripe billing
(Free/Pro/Business), multi-account mailbox connect (IMAP password + Gmail
OAuth), polling import with sent-folder sync, the texting-style /chats
workspace keyed by participant-set conversationKey, teams, saved searches,
digests, admin metrics, and a PWA shell. See the roadmap below for what's
next.

## Related repositories

- **`email-messenger`** (this repo) — BACKEND: mobile REST API (`/api/v1`: auth, me, conversation list, one conversation (paged, with member signature contact cards and their past contact details, signature changes, the delivery state of your sent messages and its email threads, optionally narrowed to one) + mark read (whole or one thread), send (latest thread, a picked thread, new email, or reply to one message; optional file attachments) + send a Not-delivered message again + new conversation, the files and links shared in a conversation, mailboxes + signature / sync frequency / default sending mailbox, account + signed-in devices + display name / password / email change, live events over SSE: new mail, sends, read state, delivery failures, re-keyed conversations, mailbox, sync-status, account and signed-in device changes, renamed contacts (a revoked token's stream closes at once); attachment downloads; renaming a contact; archiving / muting a conversation),
  Thymeleaf website, persistence, all authoritative business rules.
- **`conexus-mail-mobile`** — FRONTEND: Flutter client. Its `lib/domain/`
  mirrors rules defined here.

Docs and their roles:

| File | Repo | Role |
|---|---|---|
| `docs/API.md` | backend | Canonical API contract; both repos follow it. Update it before code. |
| `docs/BACKEND.md` | backend | Architecture, schema overview, auth model |
| `docs/WEB.md` | backend | Thymeleaf page inventory and fragments |
| `docs/DESIGN.md` | mobile | Product design + §ROADMAP for the app |
| `docs/MOBILE.md` | mobile | Client architecture |
| `CHANGELOG.md`, `INTERNAL_TODO.md` | both | Dated run log; known gaps by severity |

Rules mirrored in the mobile client (change both sides together, see
`docs/API.md` §4): conversation key, conversation title/initials, plan limits.

## Tech stack

- Java 21 (LTS)
- Spring Boot 3.5 — web, thymeleaf, data-jpa, validation, mail, security,
  oauth2-client, actuator
- Persistence is Spring Data JPA / Hibernate (`ddl-auto: validate`); there
  is no jOOQ and no codegen step.
- PostgreSQL 16 in production and local dev, H2 for tests. Base
  `application.yml` reads `JDBC_DATABASE_URL` /
  `JDBC_DATABASE_USERNAME` / `JDBC_DATABASE_PASSWORD` env vars,
  `application-local.yml` (`local` profile, the only profile) points at
  `localhost:5432/email_messenger`, and `db/init.sql` bootstraps the
  database + app user. Tests use H2 via `src/test/resources/application.yml`.
- Thymeleaf for server-rendered views
- Maven (with wrapper) for build
- JUnit 5 + Spring Boot Test; one Testcontainers + GreenMail test that needs
  Docker
- Flyway for schema migrations (latest: V48)
- Stripe (`stripe-java`), Jakarta Mail, jsoup

## Commands

- Build: `./mvnw clean package`
- Run locally (needs local Postgres, see `db/init.sql`):
  `JDBC_DATABASE_PASSWORD=... ./mvnw spring-boot:run -Dspring-boot.run.profiles=local`
- Test: `./mvnw test`
- Single test: `./mvnw test -Dtest=ClassName#method`

## Package layout

```
com.emailmessenger
├── EmailMessengerApplication.java
├── web/          # Thymeleaf controllers, form objects
├── service/      # email parsing, IM transform, threading
├── domain/       # JPA entities
├── repository/   # Spring Data repositories
├── email/        # IMAP / mailbox integration
└── push/         # Web Push notifications
src/main/resources/
├── templates/    # Thymeleaf views
├── static/       # CSS, JS
├── db/migration/ # Flyway migrations (V1__init.sql ...)
└── application.yml
```

## Domain model

- `EmailThread` — groups messages by `Message-ID` / `In-Reply-To` chain.
- `Message` — one email: sender, recipients, plain + html body, sent-at,
  attachments.
- `Participant` — one per owner and normalized email address; display name + avatar.
- `Attachment` — filename, mime, size, blob ref.
- View model `Conversation` — messages sorted, quoted-reply text stripped,
  consecutive same-sender messages grouped into IM-style bubble runs.

## Roadmap

The routine should work the first unchecked item, then check it off in a
commit. Add follow-ups as they emerge.

- [x] Rewrite `README.md` into a proper README (description, features, setup,
      screenshots placeholder, license).
- [x] Scaffold Maven project: `pom.xml`, `mvnw`/`mvnw.cmd`, `.mvn/wrapper/`,
      `EmailMessengerApplication.java`, `application.yml` with `dev` and
      `prod` profiles.
- [x] Add starters: web, thymeleaf, data-jpa, validation, mail; runtime
      `postgresql`; test `h2`, `spring-boot-starter-test`, `testcontainers`.
- [x] Add Flyway and write `V1__init.sql` for the domain model.
- [x] Implement domain entities and Spring Data repositories.
- [x] Email-import service: parse RFC 822 via Jakarta Mail, build threads
      from `Message-ID` / `In-Reply-To` / `References`.
- [x] IM transform: strip quoted replies (`> ...`, "On … wrote:"), collapse
      consecutive same-sender messages, render basic markdown.
- [x] Thymeleaf templates: thread list, conversation view with chat bubbles,
      reply form.
- [x] CSS for the IM look: avatars, bubbles, day separators, dark mode.
- [x] IMAP polling job (`@Scheduled`) behind a feature flag.
- [x] Integration tests with Testcontainers (Postgres) + GreenMail (SMTP/IMAP).
- [x] ~~`Dockerfile` + `docker-compose.yml` (app + postgres).~~ Removed
      2026-06-11 — not deploying via Docker; run locally instead.
- [x] ~~GitHub Actions CI: build, test, cache Maven deps.~~ Removed
      2026-06-11 — tests run locally with `./mvnw test`; do not re-add CI.
- [ ] Set up the support email (a real mailbox/address users can write to, and
      wire it into the app — e.g. footer/contact links and any "need help?"
      copy). Decide the address and where outbound support mail is sent from.
- [ ] Publish the Google OAuth consent screen to production. It is still in
      Testing mode, where Google expires Gmail refresh tokens 7 days after
      issuance, so every OAuth mailbox needs a weekly "Reconnect" until the
      app is published (added 2026-07-14; reconnect flow exists at
      `/mailboxes/gmail/reconnect/{id}`).
- [x] Live delivery, part 1 (added 2026-08-09, done 2026-08-10): IMAP IDLE
      for paid-tier accounts (`ImapIdleService`, `mailbox.idle.enabled`
      flag) + SSE stream at `/chats/events` (`ChatEventStream`,
      `NewMailEvent` published by `MailboxPollingService`) + in-place chat
      updates (rail + open-pane morph in `chat.html`, wired through
      `fragments/live-refresh.html`) replacing the reload-on-new-mail
      behavior. Not yet verified against a real IMAP server that supports
      IDLE — do that when next running locally with a connected mailbox.
- [x] Live mailbox and account changes (done 2026-12-07):
      `mailboxes-changed` / `account-changed` on both SSE streams
      (`UserSettingsChangedEvent`, API.md §5.24); the /chats rail refreshes
      on `mailboxes-changed`, the mobile app refetches its screens.
- [x] Live devices and sync status (done 2026-12-11): `devices-changed`
      on sign-in / any token revocation (`DevicesChangedEvent`), revoked
      tokens' API streams completed at once, `mailboxes-changed` when a
      poll flips a mailbox's sync error / suspension (API.md §5.24); mobile
      Account device list refetches live.
- [x] Live delivery, part 2 (done 2026-12-30): Web Push while no tab is
      open (package `push`, JDK crypto only, V47; `static/push-sw.js`, a
      worker of its own that also runs on localhost; `fragments/push-client`;
      API.md §3 `/push/*`), switched on at /account/notifications. One
      notification per chat; muted chats, own and old mail stay silent. Not
      yet seen on a real phone or push service.
- [x] Archive and mute (done 2026-12-30): `archived` / `muted` on
      `email_threads` (V45, `ConversationFiling`), `filter=archived`, API.md
      §5.28, `conversation-filed`; header buttons and `e` / `m` on the website.
- [ ] Archive and mute on mobile (the API is ready, §5.28).
- [x] Pictures wait until asked (done 2026-12-30): `RemotePictures` moves a
      picture's address to `data-remote-src` and drops tracking pixels;
      "Show pictures", "Always from Ada" (V46 `pictures_allowed`), or all mail
      (`users.load_pictures`, Data & privacy).
- [x] Data export and account deletion in the app (done 2026-12-30):
      `AccountExportService`, `AccountDeletionService` (cancels Stripe first).
      A new table with user data must be added to both;
      `AccountDataIntegrationTest` fails until deletion covers it.
- [x] Delivery states, part 1 (done 2026-12-08): RFC 3464 bounces
      (`DeliveryReportParser`) are never imported; a failed one marks the
      outbound message it names (V39 `delivery_failed_at` /
      `delivery_error`), shown as "⚠ Not delivered" on the website bubble
      and the mobile app, `delivery` / `deliveryError` on API.md §5.6, live
      via the `message-status` event (§5.24). "Delivered" was dropped:
      sends go through the app relay, which never puts a copy in the
      user's Sent folder, so nothing confirms delivery.
- [x] Delivery states, part 2a (done 2026-12-09): "Send again" on a
      Not-delivered bubble — `ChatSendService.resend` re-sends the recorded
      text + stored files on the original's thread, records the copy and
      links the original (V40 `resent_message_id`); website "↻ Send again"
      button (`POST /chats/{key}/messages/{id}/resend`), API.md §5.8.3 +
      §5.6 `resentAsId`, mobile Send again.
- [ ] Delivery states, part 2b: plain-text bounces from servers that do
      not send multipart/report, and hiding MAILER-DAEMON conversations
      imported before 2026-12-08.
- [x] Signature → contact card, part 1 (done 2026-12-07): `SignatureParser`
      reads each member's latest signature into a `SignatureCard` (title,
      company, phones → tel: links, sites), shown at the top of the
      signature rail and returned as `members[].signature` on
      `GET /api/v1/conversations/{key}` (API.md §5.6); mobile contact sheet.
- [x] Signature → contact card, part 2a (done 2026-12-13):
      `SignatureHistory` compares each inbound message's `SignatureCard`
      with the sender's last known title / company / phones / sites across
      the whole conversation and reports replacements only (no removals,
      so short sign-offs are not noise); a small "Ada's phone number
      changed: old → new" line above the bubble on the website and mobile,
      `messages[].signatureChanges` on API.md §5.6. Computed per request,
      not stored.
- [x] Signature → contact card, part 2b (done 2026-12-14): each inbound
      message's card is stored at import (V41 `signature_snapshots`, per
      owner + sender; `SignatureSnapshotBackfill` fills older mail at
      startup), so `signatureChanges` compare across all conversations, and
      the contact card lists replaced details as "Previously" (website rail,
      mobile contact sheet, `members[].pastDetails` on API.md §5.6).
- [x] Contact card from other conversations (done 2026-12-14):
      `members[].signature` is the newer of the member's latest signature
      in the conversation and their newest stored card from any of the
      owner's mail (`StoredSignatures.latestCards`); `signature.sentAt` /
      `fromOtherConversation` on API.md §5.6, "From their email of …" on
      the website rail and the mobile contact sheet.
- [x] Signature → contact card, part 2c (done 2026-12-22): `participants`
      belong to one owner (V43), so one user's mail never names a contact
      for another; `ParticipantService` names them from their newest From
      header, else a recipient list, else their signature
      (`SignatureParser.nameIn`, `SignatureNameBackfill` for older mail);
      `members[].nameFromSignature` on API.md §5.6, "Name from their
      signature" on the website rail and the mobile contact sheet.
- [x] Rename a contact (done 2026-12-23): a name the user types for
      somebody (V44 `participants.given_name`, `ParticipantService.rename`),
      shown above every name read from mail, which keeps updating
      underneath; `PUT /api/v1/contacts/name` (API.md §5.27),
      `members[].renamed` / `nameFromMail` (§5.6), `contacts-changed`
      (§5.24), "Rename" in the website rail (every group member has a
      dropdown now) and the mobile contact sheet.
- [x] Contacts, part 2a (done 2026-12-29): names offered as suggestions in
      the website's To field (`GET /contacts/suggest`, API.md §3,
      `ParticipantService.suggest`).
- [ ] Contacts, part 2b: a list of the user's contacts (search, rename,
      open the conversation) on the website and mobile, and the To field
      suggestions on mobile (needs an `/api/v1` endpoint).
- [x] Website modernization (done 2026-12-29): new stylesheet (light and
      dark from one set of tokens), app shell, chats workspace and reply box,
      phone layout, keyboard shortcuts, drafts, browser notifications while a
      tab is open, and working settings in place of the "Coming soon" ones
      (`CHANGELOG.md`).
- [x] Attachment downloads (done 2026-12-01): bytes stored at import and
      on website sends (`attachment_contents`, V38; 10 MB cap per file),
      download at `/attachments/{id}` (📎 chips link to it) and
      `GET /api/v1/attachments/{id}` (API.md §5.25).
- [x] Send attachments from the API (done 2026-12-05): multipart variant
      of both send endpoints (API.md §5.8.2), sharing `ChatSendService` and
      `UploadedAttachments` with the website's compose boxes; mobile picker.
- [x] Per-person shared files & links, part 1 (done 2026-12-11):
      `ConversationShared` lists a conversation's attachments and the
      http(s) links of its bubbles (newest first, ≤ 200 each, links
      de-duplicated), shown as "Files" / "Links" sections in the signature
      rail and served at `GET /api/v1/conversations/{key}/shared` (API.md
      §5.26); mobile Files and links screen. Links are read from the
      cleaned bubble HTML on each request, not stored.
- [ ] Per-person shared files & links, part 2: plan-cap attachment storage
      via `PlanLimitKind`; a Media (image grid) view; harvest links at import
      time into a table if reading them per request gets slow; paging past
      200 items.
- [x] Reply-to-a-specific-bubble (done 2026-11-28): "↩ Reply" on each
      bubble (website) / long-press → Reply (mobile) answers that message on
      its own thread with its Message-ID in In-Reply-To/References
      (`replyTo` form field, API `replyToMessageId`, `ReplyThreading`);
      sends now carry a generated Message-ID stored on the recorded copy.
- [x] Thread filter chips (done 2026-12-15): a conversation merging
      several email threads shows "All threads" + one chip per thread
      (newest activity first, `ConversationThread`) above the timeline, and
      each `#thread` badge is clickable; picking one dims the other threads'
      runs on the website, and the mobile app refetches only that thread
      (API.md §5.6 `threads` + `threadId`).
- [x] Thread filter, part 2 (done 2026-12-17): while a thread is picked,
      the reply box continues that thread (its newest message) instead of
      the latest one — `threadId` on the send request (API.md §5.8),
      website hidden `thread` field; the website keeps the pick in the URL
      (`?thread=`) so a reload or a send's redirect keeps it; the mobile
      app keeps its filter after such a reply.
- [x] Thread filter, part 3 (done 2026-12-18): while a thread is picked,
      a live refresh that shows another thread new or grown in `threads`
      offers "New in # subject" (website: dot on its chip + a row under
      the chips; mobile: a banner), tap to switch, × to dismiss (API.md
      §5.6 client rule, no server change); the mobile app keeps each
      conversation's pick in memory while signed in and reopens on it.
- [x] Thread filter, part 4 (done 2026-12-19): `new-mail` carries
      `threadIds` (`NewMailEvent`, API.md §5.24); the hint says how many
      ("2 new in # subject", the chip count's growth added up while the
      same thread is offered, §5.6) on the website and mobile; the mobile
      pick is stored on the device until sign-out.
- [x] Thread filter, part 5 (done 2026-12-21): `message-sent` carries
      `threadIds` (the send's thread, `ConversationChangedEvent`, API.md
      §5.24); the website's "N new in #" row and the mobile banner prefer
      a thread named by `new-mail` / `message-sent` (`live-refresh` passes
      the event's `threadIds` to `ConexusLive.refresh`). Counts still come
      from the chip diff.
- [x] Thread filter, part 6 (done 2026-12-21): each email thread keeps a
      read marker (V42 `read_through_message_id`, set by `markRead`) and
      reports `threads[].unreadCount` (received messages after it, API.md
      §5.6); the website builds the conversation before marking it read
      and its chips carry `data-thread-unread`, so opening on a picked
      thread offers "3 new in # subject" for mail that arrived while it
      was closed; the mobile app does the same from its opening load.
- [x] Thread filter, part 7 (done 2026-12-21): mark-read takes `threadId`
      (API.md §5.7, `ChatService.markRead`); while a thread is picked only
      it is marked read (website open / live refresh, mobile), so mail on
      another thread stays unread — in the list too — and is offered again
      on the next opening; picking a chip on the website posts
      `/chats/{key}/read` for what it now shows.
- [x] Thread filter, part 8 (done 2026-12-22): while a thread is picked,
      every other chip with unread mail shows it ("3 new", from
      `threads[].unreadCount`, API.md §5.6) on the website and mobile;
      `conversation-read` carries `threadIds` (the threads it turned read,
      §5.24), so a count or "new in #" hint goes away when that thread is
      read on another device.

- [x] Re-key conversations when the owner's addresses change (done
      2026-12-22): connecting or removing a mailbox, or changing the
      account email, recomputes every thread's `conversation_key`
      (`ConversationRekeyService`, also at startup for keys already stale),
      so old and new mail with the same people share one conversation;
      `conversations-rekeyed` on both SSE streams (API.md §4, §5.24) lets
      the open website page and the mobile app follow the new key.

## Conventions

- Constructor injection only; no field `@Autowired`.
- Records for DTOs and view models; entities are classes.
- Package-private by default; widen visibility only when needed.
- Tests mirror the package of the class under test in `src/test/java/...`.
- Flyway migrations are immutable once merged — add a new `V{n}__*.sql`
  rather than editing an existing one.
- Don't add comments that just restate the code. Comment only non-obvious
  *why*.
- No backwards-compatibility shims while the project is pre-1.0; change
  call sites directly.

## Working agreement for the routine

- Always work on the branch the session started on. Do not push to `main`.
- Each iteration: pick the first unchecked roadmap item, implement it,
  update this file (check the box, add follow-ups), commit, push.
- Keep commits scoped to one roadmap item where possible.
- If a step is blocked (missing decision, external credential, etc.),
  leave the box unchecked, add a `> blocked: …` note under the item, and
  move on to the next independent item.
- Run `./mvnw test` before committing once the project compiles.

## Definition of done for the MVP

A user can connect a mailbox, see imported threads rendered as IM-style
conversations, and reply inline. Tests pass via `./mvnw test` and the app
boots locally via `./mvnw spring-boot:run -Dspring-boot.run.profiles=local`
against a local PostgreSQL 16 instance (bootstrap it with `db/init.sql`).
