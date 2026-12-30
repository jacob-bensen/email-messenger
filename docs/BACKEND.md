# ConexusMail backend architecture

Spring Boot **3.5** on Java **21**, Maven wrapper, one deployable jar. It
serves the website (Thymeleaf, `docs/WEB.md`), the mobile REST API under
`/api/v1` (`docs/API.md`), and owns all persistence and business rules.

Note for the sync routine: persistence is **Spring Data JPA / Hibernate**,
not jOOQ. There is no codegen step. Hibernate runs with `ddl-auto: validate`
against the Flyway schema, and `open-in-view` is off, so anything a view or
API response needs must be loaded inside the service transaction.

## Packages (`com.emailmessenger`)
| Package | Responsibility |
|---|---|
| `domain` | JPA entities and enums (`Plan`, `AuthType`, `RecipientType`, …) |
| `repository` | Spring Data repositories; every user-data query is scoped by owner |
| `service` | Conversation model: `ConversationKeyService`, `ConversationService` (bubble runs), `ReplyService` (SMTP send), `EmailBodyCleaner` / `IMTransformService` (quote + signature stripping, markdown), `SignatureParser` (signature → `SignatureCard` contact fields for the rail and API §5.6), `SignatureHistory` (per-message `SignatureChange`s: a sender's signature replacing an earlier title/company/phone/site, API §5.6 `signatureChanges`, and each sender's replaced `PastDetail`s, `members[].pastDetails`), `SignatureSnapshotService` (stores each inbound message's card at import into `signature_snapshots`, serves a conversation's senders' history across all the owner's conversations as `StoredSignatures`, including each sender's newest card message, which `ConversationService` uses for `members[].signature` when it is newer than the latest signature in the conversation; `SignatureSnapshotBackfill` fills older mail at startup), view-model records |
| `email` | Mailbox integration: `MailAccountService` (connect/list/remove, mail preferences, signatures — rules in `MailPreferencesRules`), `EmailImportService` (MIME → threads), `MailboxPollingService` + `PollingPolicy`, `ImapIdleService`, `JakartaImapClient`, `GmailOAuthClient`, `CredentialEncryptor` |
| `web` | Thymeleaf controllers plus the chat-facing services `ChatService`, `ChatSendService` (the send flow), `ConversationListService`, `OutboundMessageService`, `SavedSearchService`, `ChatEventStream` (SSE) |
| `api` | `/api/v1` for the mobile client: `ApiSecurityConfig` (stateless bearer chain), `ApiTokenService`, `ApiAuthService`, `ApiConversationService` (list → `web.ConversationListService`; one conversation (a page of it, `ChatService.page`, optionally one email thread's timeline; the thread list is `service.ConversationThread.of`, also the website's thread chips) + mark read + shared files and links (`ChatService.shared` → `service.ConversationShared`, also the website rail) → `web.ChatService`; send / start a conversation (JSON, or multipart with files converted by `web.UploadedAttachments`, the website's converter) → `web.ChatSendService`, retry-safe via `ApiSendIdempotency` (files are part of the fingerprint); `service.HtmlText` gives bubbles a plain-text body), `ApiMailboxService` (list / connect / remove / preferences / signature → `email.MailAccountService` + `MailPreferencesRules`, connect fields validated as `web.MailboxForm`, sync now → `email.MailboxSyncService`, presets from `web.MailboxProvider`, error hints from `web.MailboxView.errorHint`), `ApiAccountService` (billing line → `auth.AccountService.billingSummary`; display name / password / email → `auth.AccountService.changeDisplayName` / `changePassword` / `changeEmail`; devices → `auth.SignedInDeviceService`), live-events SSE (`ApiEventsController` → `web.ChatEventStream`), JSON error envelope (`ApiExceptionHandler`), DTO records in `ApiDtos`. Controllers stay thin and call the same services as the website |
| `auth` | `SecurityConfig`, users, registration, Google OIDC, password reset, email verification, login throttle, account settings, `SignedInDeviceService` (list / revoke API tokens, shared by `/account` and `/api/v1/account/devices`; a password change revokes every token but the caller's, a password reset revokes all) |
| `billing` | Stripe checkout/portal/webhook, `PlanLimits` / `PlanLimitService`, trial and banner logic |
| `team` | Teams and invites (membership only — teams grant no data access yet) |
| `digest`, `activation`, `reengagement` | Lifecycle email jobs |
| `admin` | Operator revenue/churn dashboards and win-back outreach |

## Core concepts
- **Thread** (`EmailThread`): messages linked by `Message-ID` /
  `In-Reply-To` / `References`, per owner.
- **Conversation**: all of an owner's threads sharing a `conversation_key` —
  a hash of the set of non-owner participants (exact algorithm in
  `docs/API.md` §4). The key is recomputed on every import and reply, and
  for all of the owner's threads when their own addresses change
  (`ConversationRekeyService.rekey`: mailbox connected or removed, account
  email changed; and for every owner at startup, `ConversationRekeyAtStartup`).
  That is a bulk update, so `updated_at` does not move, and it publishes
  `ConversationsRekeyedEvent` → SSE `conversations-rekeyed` (API.md §5.24). It is
  not a capability: every lookup pairs it with the owner.
- **Unread** is per thread, not per message. Opening a conversation marks
  its threads read.
- **Import** (`EmailImportService`): idempotent per owner on Message-ID;
  enforces the thread cap for new threads; inbound mail sets `unread`.
  An inbound RFC 3464 delivery report (`DeliveryReportParser`) is never
  imported: a failed one marks the outbound message it names
  (`Message.markDeliveryFailed`, first bounce wins) and publishes
  `DeliveryFailedEvent` → SSE `message-status` (API.md §5.24).
- **Polling** (`MailboxPollingService.pollOne`): fetches INBOX and the Sent
  folder past stored UID cursors, imports, schedules the next poll, and
  publishes `NewMailEvent(userId, importedCount, conversationKeys, threadIds)`, which
  `ChatEventStream` forwards after commit to the website's `/chats/events`
  and the API's `/api/v1/events` (`ApiEventsController`; the bearer filter
  also runs on the stream's async dispatch) — one fan-out, same payload.
  The same streams carry `ConversationChangedEvent` (`web`): `SENT` from
  `ChatSendService` once the outbound copy is recorded, `READ` from
  `ChatService.markRead` (every thread, or one `threadId`) only when a thread actually flipped (after commit),
  sent as `message-sent` (with the send's `threadIds`) / `conversation-read`
  (with the `threadIds` that flipped)
  (`docs/API.md` §5.24), and
  `domain.UserSettingsChangedEvent`: `MAILBOXES` from every
  `MailAccountService` mutation (connect, Gmail reconnect, remove,
  signature, preferences) and `ACCOUNT` from `AccountService` (display
  name, email), `EmailVerificationService.verify` and `BillingService`
  (checkout start, Stripe webhooks), sent as `mailboxes-changed` /
  `account-changed` with `{}`. A poll that flips a mailbox's sync status
  (error appears or clears, suspension) also publishes `MAILBOXES`.
  `domain.DevicesChangedEvent(userId, revokedTokenIds)` comes from
  `ApiTokenService.issue` (sign-in) and every `SignedInDeviceService`
  revocation (API sign-out, device sign-out, sign out others, password
  change / reset): `ChatEventStream` completes the API streams opened with
  a revoked token (each API connection records its token id), then sends
  `devices-changed` with `{}` to the rest. Cadence: Free 15 min, paid 5 min (users can
  only slow it down); five consecutive failures suspend the mailbox. Paid
  mailboxes also get an IMAP IDLE worker thread.
- **Sending** (`ChatSendService` → `ReplyService` then
  `OutboundMessageService`): one service for the website's compose boxes and
  `/api/v1` owns validation, recipients, sending account, signature, default
  subject and reply-vs-new (or a reply to one chosen message,
  `ReplyThreading` resolving its thread and `In-Reply-To`/`References`).
  Every send carries a generated `Message-ID` that the recorded copy
  stores too, so the Sent-folder import de-duplicates it. Mail goes out through the single app-wide SMTP
  relay with From set to the user's mailbox address, plain text only; only
  after the relay accepts it is a local outbound copy recorded (its own
  transaction; SMTP never runs inside one). The two steps are not atomic: a
  crash between them sends without recording.

## Database (Flyway V1–V48, PostgreSQL 16; H2 in tests)
Ids are identity `BIGINT`; timestamps are zone-less `TIMESTAMP` holding UTC.
Migrations are immutable — add `V49__…` next.

| Table | Entity | Notes |
|---|---|---|
| `users` | `User` | unique `email`; `password_hash`, `google_subject`, `email_verified_at`, lifecycle-email stamps, `sync_frequency_minutes`, `default_mail_account_id`, `load_pictures` (V46) |
| `push_subscriptions` | `PushSubscription` | V47: browsers that get notifications while the site is closed: unique `endpoint`, the browser's keys; cascade with the user |
| `push_server_keys` | — | V47: this server's Web Push key pair (one row, made on first use, private key encrypted like mailbox passwords); `push.PushServerKeys` |
| `persistent_logins` | — | Spring Security remember-me |
| `api_tokens` | `ApiToken` | mobile bearer tokens: SHA-256 hash only, `device_name`, `last_used_at` (written at most every 5 min), `expires_at` (30 days); cascade-deleted with the user |
| `api_send_requests` | `ApiSendRequest` | `Idempotency-Key`s of API sends (`docs/API.md` §5.8.1): unique per (`user_id`, key), request `fingerprint` (SHA-256), `status` `PENDING` → `DONE` with the recorded `conversation_key` / `thread_id` / `message_id`; failed sends delete their row; honored for 24 h; cascade-deleted with the user |
| `auth_events` | `AuthEvent` | login/security audit; drives the login throttle |
| `password_reset_tokens`, `email_verifications` | `PasswordResetToken`, `EmailVerificationToken` | SHA-256 token hashes with expiry |
| `mail_accounts` | `MailAccount` | per user; encrypted IMAP password or Gmail refresh token; UID cursors, failure counter, `next_poll_at`, `auth_type`, `signature`; unique `(user_id, host, username)` |
| `email_threads` | `EmailThread` | `archived` / `muted` (V45, `ConversationFiling`: a conversation is archived while all its threads are, muted while any is), `owner_id`, `subject`, `root_message_id`, `unread`, `conversation_key`, `read_through_message_id` (V42: the newest message id when last marked read; while unread, received messages after it are API.md §5.6 `threads[].unreadCount`); unique `(owner_id, root_message_id)` |
| `messages` | `Message` | `thread_id`, `sender_id`, `message_id_header`, `in_reply_to`, bodies, `sent_at`, `outbound`; `delivery_failed_at` / `delivery_error` (V39) set on an outbound message when a bounce naming it is imported (`email.DeliveryReportParser`, API.md §5.6 `delivery`); `resent_message_id` (V40, FK to `messages`) points a failed message at the copy "Send again" recorded (`ChatSendService.resend`, API.md §5.8.3) |
| `message_recipients` | `MessageRecipient` | TO / CC / BCC |
| `attachments` | `Attachment` | metadata; `content_stored` (V38) says whether the bytes are kept; `blob_ref` is unused (always null) |
| `attachment_contents` | `AttachmentContent` | V38: the bytes (`bytea`), keyed by `attachment_id` (cascade delete). Written by `AttachmentContentService.store` at import and on sends (website compose boxes and API multipart sends, API.md §5.8.2); files over `attachments.max-stored-bytes` (10 MB) are skipped. Served by `GET /attachments/{id}` and `GET /api/v1/attachments/{id}` |
| `signature_snapshots` | `SignatureSnapshot` | V41: one row per parsed inbound message (`message_id` PK, cascade with the message and the owner): `owner_id`, lowercased `sender_email`, `sent_at`, `has_card`, `title`, `company`, `phones` ("label⇥number⇥tel" lines), `sites` (lines). Written by `EmailImportService` through `SignatureSnapshotService.record`; read per conversation for API.md §5.6 `signatureChanges` / `members[].pastDetails` / the newest-card fallback of `members[].signature` and the website rail's "Previously" |
| `participants` | `Participant` | a contact of one user (`pictures_allowed`, V46: load the pictures in their mail): `owner_id`, unique `(owner_id, email)` (V43; one global row per address before). `display_name` with `name_source` (`SENDER` / `OTHER` / `SIGNATURE` / `NONE` = signature searched, no name; null = from before V43) and `name_sent_at`, set only by `service.ParticipantService` (naming rule in API.md §5.6 `members[].displayName`); `SignatureNameBackfill` searches nameless contacts' signatures once, at startup. `given_name` (V44) is the name the user typed (API.md §5.27), shown instead of `display_name` when set; a column of its own (with `@DynamicUpdate`) so an import never overwrites it, and signatures are always parsed with `display_name` |
| `saved_searches` | `SavedSearch` | per owner, unique name |
| `subscriptions` | `Subscription` | one per user; plan, raw Stripe status, Stripe ids, period, cancellation and win-back stamps |
| `plan_change_events` | `PlanChangeEvent` | plan transitions for admin metrics |
| `teams`, `team_members`, `team_invites` | `Team`, `TeamMember`, `TeamInvite` | one owned team per user |
| `digest_email_preferences` | `DigestEmailPreference` | opt-out token and flag |

Every table with a user's rows must be named in
`auth.AccountDeletionService` or cascade from one that is;
`AccountDataIntegrationTest` fails when a new table is not covered.

## Auth model
Two security chains (details in `docs/API.md` §2). `/api/**`: stateless
bearer tokens, CSRF off, 401 JSON. Everything else: browser sessions with
form login (BCrypt), optional Google OIDC (enabled when the Google client
id/secret are set), persistent remember-me, CSRF on everything except the
Stripe webhook. API password sign-in goes through the same
`AuthenticationManager` as form login, so the audit listeners and login
throttle are shared. API controllers get an `ApiPrincipal(userId, email,
tokenId)` instead of a `Principal` name. A Google-provisioned user has a random password hash and
`users.password_set = false` (V19); `AccountService` refuses password and
email changes for them (`PASSWORD_NOT_SET`), and `Me.passwordSet` exposes
the flag to clients. There
are no roles; admin is an email allowlist checked in `AdminAuthorizer`.
Controllers resolve the user with
`UserService.requireByEmail(principal.getName())` and pass the `User` into
services, which scope every query by it. Not-owned resources surface as 404.
Errors raised before a controller is chosen (unknown path, wrong method)
are rendered by `web.RoutingErrorHandler`: JSON envelope under `/api/`,
HTML error page elsewhere.

Two methods take a bare id and rely on the caller to check ownership first:
`MailboxPollingService.pollOne(accountId)` and
`ReplyThreading.answering(messageId)` / `latestIn(threadId)`.
`ChatSendService` only resolves a message it found in the owner's scoped
conversation; a REST controller must do the same owner-scoped lookup the
web controllers do.

## Transactions
Method-level `@Transactional` only. Services that return view models
(`ChatService`, `ConversationListService`) build them fully inside a
read-only transaction. `MailboxPollingService.pollOne` uses a
`TransactionTemplate` because it is called from loops in the same class,
where an annotation would be bypassed.

## Scheduled jobs
| Job | Schedule | Flag (default) |
|---|---|---|
| Mailbox poll | every 5 min | `mailbox.polling.enabled` (on) |
| IMAP IDLE reconcile | every 60 s | `mailbox.idle.enabled` (on) |
| SSE keepalive | every 25 s | always |
| Weekly digest, re-engagement, activation ×3, trial-end, operator digest | cron, UTC | `digest.enabled`, `reengagement.enabled`, `activation.enabled`, `trial-end.enabled`, `admin.weekly-digest.enabled` (all off) |

## Configuration
`application.yml` reads `JDBC_DATABASE_URL` / `_USERNAME` / `_PASSWORD`,
`MAIL_HOST` / `MAIL_PORT` / `MAIL_USER` / `MAIL_PASS`, `GOOGLE_CLIENT_ID` /
`GOOGLE_CLIENT_SECRET`, `STRIPE_SECRET_KEY` / `STRIPE_WEBHOOK_SECRET`,
`MAILBOX_ENCRYPTION_PASSWORD` / `MAILBOX_ENCRYPTION_SALT`. The only Spring
profile is `local`. Stripe and Google features are inert when their keys are
blank.

## Tests
`./mvnw test` — about 1035 tests, mostly `@SpringBootTest` on H2 with the real
Flyway migrations and mocked seams (`ImapClient`, `JavaMailSender`, Stripe
gateways). One Testcontainers + GreenMail end-to-end test runs only when
Docker is available.
