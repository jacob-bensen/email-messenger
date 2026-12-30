# ConexusMail API contract

The canonical contract between the backend (`email-messenger`) and every
machine client — the mobile app (`conexus-mail-mobile`), the website's own
JavaScript, and Stripe. Both repos depend on this file. Change it **before**
changing either implementation, and change both implementations in the same
run.

Status legend: **Implemented** = exists in code and is tested.
**Planned** = agreed direction, no code yet; shapes are not final until the
section is promoted to Implemented.

## 1. Current state (2026-12-30)

`/api/v1` exposes bearer-token sign-in, sign-out, the current user, the
paged conversation list, one conversation's timeline (paged by
message, newest first, with each member's signature as a contact card (from
your other mail with them when that is newer or none is here) and
the contact details they used to have, the
signature changes (new phone number, title, …) on the messages that made them,
the delivery state of your own messages, and the conversation's email
threads with how many unread messages each holds, optionally filtered to one of them),
mark-read (the whole conversation or one email thread), sending
into a conversation (its latest thread, one picked thread, or one message), sending a Not-delivered message again (§5.8.3), starting a new one (both retry-safe with an
`Idempotency-Key`, both with optional file attachments, §5.8.2), mailboxes (list, connect
with an IMAP password, sync now, remove, signature, sync frequency and
default sending mailbox), and the account: plan summary,
signed-in devices, sign a device out, edit the display name, change the
password and change the email address, plus a live event stream for new
mail and sends (naming the conversations and email threads they landed in), read state, delivery failures, mailbox and sync-status changes, account changes and signed-in device changes (§5.24), attachment downloads (§5.25), each conversation's shared files and links (§5.26), renaming a contact (§5.27), and archiving or muting a conversation (§5.28) (§5). Gmail OAuth connect and
reconnect are website-only. The website's own machine endpoints (§3) still use the
browser session cookie and are not for mobile use.

## 2. Authentication

Two independent Spring Security chains:

| Paths | Chain | Credential | CSRF | Unauthenticated |
|---|---|---|---|---|
| `/api/**` | `ApiSecurityConfig` (order 1, stateless, never creates a session) | `Authorization: Bearer <token>` | off | `401` + JSON error envelope (§5.1) |
| everything else | `SecurityConfig` (website) | session cookie `JSESSIONID` | on | `302 → /login` |

Website: form login `POST /login` (`email`, `password`, optional
`remember-me`) or Google OIDC. Every non-GET request needs a CSRF token
(form field `_csrf`, or header `X-CSRF-TOKEN`), except
`POST /billing/webhook`. A `fetch`/SSE caller without a session also gets
the `302`, never `401`.

Both chains share one login throttle: 5 failures within 15 minutes for the
same email **or** the same client IP locks further attempts (website:
redirect `/login?error=locked`; API: `429 too_many_attempts`). Failures and
successes from either path land in the same `auth_events` audit log and
stamp `users.last_login_at`.

API tokens are opaque (43-char base64url of 32 random bytes), valid for
**30 days** from issue, one per signed-in device. Only SHA-256(token) is
stored (`api_tokens`). A token stops working when it expires, when it is
revoked by `POST /api/v1/auth/logout`, or when the user is disabled. There
is no refresh endpoint: when a request returns `401`, the client signs in
again. Google sign-in on mobile is not supported yet. No CORS is configured
(native clients do not need it).

## 3. Implemented machine endpoints

### POST /chats/refresh
Synchronously polls the signed-in user's mailboxes that have not synced in
the last 30 seconds. Used by the website when a chats page is opened or
returned to, and every 60 seconds while it is open.

- Auth: session cookie + CSRF header.
- Request body: none.
- `200 application/json`:
  ```json
  { "imported": 3 }
  ```
  `imported` (integer ≥ 0): messages imported across the user's mailboxes
  (received + sent). Per-mailbox IMAP failures are logged and count as 0.

### GET /chats/events
Server-Sent Events stream of change notifications for the signed-in user.

- Auth: session cookie.
- `200 text/event-stream`. The server closes the stream after 30 minutes;
  clients reconnect.
- Event `new-mail`, data is JSON:
  ```
  event: new-mail
  data: {"imported":2,"conversationKeys":["154e1e0a1872533ddf397a16e5a65dcf"],"threadIds":[41]}
  ```
  Sent after a poll commits with at least one imported message. Same
  payload as the API stream (§5.24); the website ignores
  `conversationKeys`, refetches the rail and open pane, and while a
  thread chip is picked prefers a thread in `threadIds` for its
  "N new in #" row (§5.6 client rule).
- Event `conversations-rekeyed` (§5.24): when the open conversation's key
  is in `moved`, the page switches its URL and forms to the new key
  (keeping a draft), then refreshes in place.
- Event `contacts-changed` (§5.24): the page refreshes in place, with the
  header and the member rail.
- Events `message-sent`, `conversation-read`, `conversation-filed`,
  `message-status` and `mailboxes-changed` (§5.24) on the same stream; the website refreshes the
  rail and open pane on each, as for `new-mail` (`message-sent`'s
  `threadIds` are used the same way; `conversation-read`'s clear those
  chips' unread counts, §5.6). `account-changed` and
  `devices-changed` arrive too; the website ignores them. It ignores
  `account-changed`.
- Comment line `:ping` every 25 s (`mailbox.sse.keepalive-ms`).
- No event ids, no replay of missed events. Fan-out is in-memory, so it
  works on a single backend instance only.

### GET /chats/{key}/pane
HTML fragment (not JSON) of one conversation, used by the website to swap
the open pane in place. Marks the conversation read. Returns `200` with a
"missing" fragment when the key is unknown. Not for mobile use.

### POST /chats/{key}/read
Marks the open conversation read when the user picks a thread chip or "All
threads" on the page (opening and live refreshes mark it themselves).

- Auth: session cookie + CSRF header. Optional query parameters `mailbox`
  (as on the page) and `thread` (an email thread id; omitted = every
  thread).
- `204`: marked, by the same `ChatService.markRead` as §5.7. `404`: no such
  conversation, or `thread` is not one of its threads.

### POST /contacts/name
Renames a contact from the "Rename" form in the member rail. Website twin
of §5.27, same `ParticipantService.rename`.

- Auth: session cookie + CSRF header. Form fields `email` and `name`
  (blank or missing = go back to the name from their mail).
- `204`: saved. `404`: no such contact. `400`: name too long.

### POST /contacts/pictures
Whether pictures in one contact's messages load without asking
(`ParticipantService.allowPictures`; `bodyHtml` in §5.6). Called by "Always
from Ada" under a message and "Stop" in the member rail. No `/api/v1` twin
yet: the mobile app shows text only.

- Auth: session cookie + CSRF header. Form fields `email`, `allowed` (boolean).
- `204`: saved, announced as `contacts-changed`. `404`: no such contact.

### POST /chats/{key}/filing
Archives, mutes or brings back a conversation. Website twin of §5.28, same
`ChatService.file`.

- Auth: session cookie + CSRF header. Form fields `archived`, `muted`
  (booleans; a missing one stays as it is).
- `204`: saved. `404`: no such conversation.

### GET /push/key, POST /push/subscribe, /push/unsubscribe, /push/test
Notifications while the site is closed (Web Push), called by
`fragments/push-client`. No mobile twin (§6).

- Auth: session cookie; the POSTs also the CSRF header.
- `GET /push/key` → `{ "publicKey": "…" }`, the server's P-256 key
  (base64url) for `PushManager.subscribe`. Made once and kept.
- `subscribe`: form fields `endpoint`, `p256dh`, `auth` from the browser's
  subscription. `204` and a `conexus-push` cookie, by which `/logout` ends
  this browser's notifications; idempotent. `400`: unusable keys, or an
  endpoint that is not `https` on one of the browsers' push services
  (`push.allowed-hosts`), since the server posts to it.
- `unsubscribe`: form field `endpoint`; `204` always.
- `test`: form field `endpoint`; sends a sample. `204`: the push service took
  it. `502`: it did not, or this browser is not subscribed.
- The message (encrypted for the browser, RFC 8291) is
  `{ "title", "body", "url", "tag" }`: one per conversation that received
  mail, titled by the sender, with `tag` its key; more than three at once
  become one. Not sent for muted conversations, the user's own mail, or mail
  sent over a day ago. A subscription the push service calls gone
  (404 / 410) is deleted; a password change deletes all of the user's.

### GET /account/export, POST /account/delete
Settings → Data & privacy. No `/api/v1` twin.

- Auth: session cookie; the POST also the CSRF header.
- `GET /account/export` → `200 application/zip`, streamed: `account.json`,
  `contacts.json`, `messages.json`, `attachments/`, `README.txt`. No
  passwords, tokens or keys. If it fails midway the ZIP does not open.
- `POST /account/delete`: form field `confirmation`, the password, or the
  account's email when it has none (`passwordSet: false`). Cancels a running
  Stripe subscription first, then deletes everything and answers a redirect
  to `/login?account-deleted`. A redirect to `/account/privacy#delete` means
  nothing was deleted (wrong confirmation, or Stripe did not answer).
  Bearer tokens of the account answer `401` from then on.

### GET /contacts/suggest
People for the To field of a new message (`ParticipantService.suggest`).
No `/api/v1` twin yet.

- Auth: session cookie. Query `q`: the start of any word of their name or of
  their address; a domain only as `@acme`.
- `200 application/json`: at most 6, latest correspondents first, never the
  user's own addresses:
  ```json
  [{ "email": "ada@acme.com", "name": "Ada Lovelace", "initials": "AL", "tone": 3 }]
  ```
  `name` falls back to the address. `tone` (0–7) is the website's avatar color.

### POST /billing/webhook
Stripe webhook receiver.

- Auth: `Stripe-Signature` header verified against
  `billing.stripe.webhook-secret`. Public, CSRF-exempt.
- Request: raw Stripe event JSON.
- Responses (`text/plain`): `200 ok`; `400 missing Stripe-Signature header`;
  `400 invalid signature`; `503 webhook not configured`; `500 error`.
- Handled event types: `checkout.session.completed`,
  `customer.subscription.created`, `customer.subscription.updated`,
  `customer.subscription.deleted`. Anything else is acknowledged with `200`.

### GET /manifest.webmanifest, GET /sw.js
(`/push-sw.js` is a second, static service worker for the notifications
above; it handles no requests.) PWA manifest (`application/manifest+json`: `name`, `short_name`,
`description`, `start_url` `/chats`, `scope` `/`, `display` `standalone`,
`orientation`, `lang`, `dir`, `theme_color` `#2f855a`, `background_color`
`#0f1512`, `icons[]`) and service worker. Public.

### GET /actuator/health
Spring Boot health, public: `{"status":"UP"}`.

### Errors (website endpoints only)
Every other failure on these endpoints is rendered as an **HTML** error page
(`error` template) with the status from `GlobalExceptionHandler`: 400
(`IllegalArgumentException`), 404 (unknown/not-owned resource), 409 (data
integrity), 413 (upload too large: 10 MB/file, 25 MB/request), 502
(mail or billing provider failure), 500. There is no JSON error envelope yet.

## 4. Shared rules (Implemented on both sides)

Rules the server owns and the client mirrors in `lib/domain/`. The server's
answer always wins.

### Conversation key
A conversation is all of one owner's threads that share a key; the key
identifies the set of non-owner people. Server: `ConversationKeyService`.
Client: `lib/domain/conversation_key.dart`.

1. Take every message's sender plus To/Cc recipients (Bcc excluded).
2. Trim (Java `String.trim()` semantics) and lowercase each address; drop
   blanks and the owner's own addresses (account email + every connected
   mailbox address, normalized the same way).
3. De-duplicate, sort ascending by UTF-16 code unit, join with `\n`. If
   nothing is left, use the sentinel `U+0000` followed by `self`.
4. SHA-256 the UTF-8 bytes; the key is the first **32 lowercase hex chars**.

The owner's own addresses change when a mailbox is connected or removed
(§5.12, §5.14, Gmail OAuth) or the account email changes (§5.21). The server
then recomputes the key of every thread the user has, in the same
transaction (`ConversationRekeyService`): conversations that now have the
same people merge, and removing an address can split one. Clients that hold
a key follow it with `conversations-rekeyed` (§5.24); an old key that no
thread has any more is `404 not_found`. The server also recomputes every
user's keys at startup, which repairs keys left stale by older versions.
Re-keying does not change read state or the order of the list.

Golden vectors (owner addresses = `me@example.com`), asserted by
`ConversationKeyServiceTest#goldenVectorsMatchTheMobileClientMirror` and
`test/domain/conversation_key_test.dart`:

| Emails | Key |
|---|---|
| `ada@acme.com` | `154e1e0a1872533ddf397a16e5a65dcf` |
| ` Bob@Acme.com`, `ada@acme.com`, `ME@example.com`, `ADA@ACME.COM ` | `487b97fee6493a379888b62e3969cb14` |
| `me@example.com`, blank | `95270985d1d4b88724c13887a7794ec3` |

### Conversation title and initials
Server: `ConversationLabels`. Client: `lib/domain/conversation_labels.dart`.
Title: `You` (no members), the single label, or the first three labels joined
with `, ` plus ` +N` for the rest. Initials: first characters (whole Unicode
code points, so an emoji is not cut in half) of the first two
whitespace-separated words of the display name, uppercased; with no display
name, the first character of the email local-part; otherwise `?`.

### Plan limits
Server: `PlanLimits` / `PlanLimitService`. Client:
`lib/domain/plan_limits.dart`. A plan counts only while the subscription
status is `active` or `trialing`; otherwise the user is FREE.

| Plan | Mailboxes | Threads | Saved searches |
|---|---|---|---|
| FREE | 3 | 500 | unlimited |
| PRO | 5 | unlimited | unlimited |
| BUSINESS | unlimited | unlimited | unlimited |

### Attachment limits
Server: `spring.servlet.multipart.max-file-size` / `max-request-size`
(`application.yml`), answered as `413 attachments_too_large` by
`RoutingErrorHandler` (§5.8.2). Client: `lib/domain/attachment_limits.dart`,
checked before uploading. Each file at most 10 MB (10 × 1024 × 1024 bytes);
the whole request at most 25 MB, of which the client lets files use 24 MB
so the JSON part and multipart framing fit. Change both sides together.

## 5. `/api/v1` (Implemented)

Base path `/api/v1`. Request and response bodies are `application/json`,
UTF-8, field names in camelCase. Timestamps are ISO-8601 UTC instants with a
`Z` suffix (e.g. `2026-12-16T04:20:47.566Z`). Server code:
`com.emailmessenger.api`. Client code: `lib/data/`.

### 5.1 Error envelope
Every `/api/**` error, including authentication failures from the security
chain, is:
```json
{ "error": { "code": "invalid_credentials", "message": "Incorrect email or password." } }
```
`code` is stable and machine-readable; `message` is English, safe to show to
the user, and may change. Clients branch on `code` only.

| HTTP | `code` | When |
|---|---|---|
| 400 | `validation_failed` | Body missing, not JSON, a required field blank, or a query parameter out of range |
| 404 | `not_found` | A referenced resource (e.g. `mailboxId`) is not the user's |
| 401 | `unauthorized` | No/invalid/expired/revoked bearer token, or user disabled |
| 401 | `invalid_credentials` | Login: wrong email or password (same for unknown email) |
| 403 | `forbidden` | Authenticated but not allowed |
| 403 | `plan_limit_reached` | Connect mailbox: already at the plan's mailbox cap (§5.12); mail preferences: sync frequency faster than the plan allows (§5.22) |
| 404 | `not_found` | Unknown `/api` path (after authentication) |
| 405 | `method_not_allowed` | Wrong HTTP method on an existing endpoint |
| 409 | `no_recipients` | Send: the conversation has nobody but you in it (§5.8) |
| 409 | `not_resendable` | Send again: the message is not a Not-delivered one of yours, was already sent again, or a file of it was not kept (§5.8.3) |
| 409 | `email_taken` | Change email: another account already uses `newEmail` (§5.21) |
| 409 | `send_in_progress` | Send: an earlier request with the same `Idempotency-Key` has not finished, or its outcome is unknown (§5.8.1) |
| 413 | `attachments_too_large` | Send with attachments: a file over 10 MB or the request over 25 MB (§5.8.2) |
| 422 | `current_password_incorrect` | Change password or email: `currentPassword` is wrong (§5.20, §5.21) |
| 422 | `password_not_set` | Change password or email: the account signs in with Google and has no password (`passwordSet: false`, §5.4) (§5.20, §5.21) |
| 422 | `email_invalid` | Change email: `newEmail` is not an email address or is over 254 characters (§5.21) |
| 422 | `email_unchanged` | Change email: `newEmail` is already the account's address (§5.21) |
| 422 | `password_too_short` | Change password: `newPassword` under 8 characters (§5.20) |
| 422 | `password_too_long` | Change password: `newPassword` over 72 bytes in UTF-8 (§5.20) |
| 422 | `idempotency_key_reused` | Send: the `Idempotency-Key` was already used for a different message (§5.8.1) |
| 422 | `mailbox_connect_failed` | Connect mailbox: IMAP login or connection failed (§5.12) |
| 429 | `too_many_attempts` | Login: throttle lock (§2) |
| 500 | `internal_error` | Anything unexpected |
| 502 | `send_failed` | Send: the mail server refused or could not be reached; nothing was sent or recorded (§5.8, §5.9) |

Clients must treat an unknown `code` like `internal_error` for its status.

### 5.2 POST /api/v1/auth/login
Public. Exchanges email + password for a bearer token.

Request:
```json
{ "email": "ada@example.com", "password": "correct-horse", "deviceName": "Pixel 9" }
```
- `email` (string, required, non-blank): case- and surrounding-whitespace-
  insensitive.
- `password` (string, required, non-blank).
- `deviceName` (string, optional, ≤ 100 chars; longer is a
  `validation_failed`): shown to the user in a future device list. Blank is
  stored as null.

`200`:
```json
{
  "token": "q1Zr…43 chars…",
  "tokenType": "Bearer",
  "expiresAt": "2026-12-16T04:20:47.566Z",
  "user": { …same object as GET /api/v1/me… }
}
```
Errors: `400 validation_failed`, `401 invalid_credentials`,
`429 too_many_attempts`. A Google-only account (no password set) gets
`401 invalid_credentials`. Unverified email addresses may sign in, as on the
website. No `Set-Cookie` is ever sent.

### 5.3 POST /api/v1/auth/logout
Bearer token required. Revokes **only the token used for this request**;
other devices stay signed in. Request body: none. `204`, empty body.
Errors: `401 unauthorized`.

### 5.4 GET /api/v1/me
Bearer token required. The signed-in user.

`200`:
```json
{
  "id": 42,
  "email": "ada@example.com",
  "displayName": "Ada Lovelace",
  "emailVerified": false,
  "passwordSet": true,
  "plan": "free",
  "limits": { "mailboxes": 3, "threads": 500, "savedSearches": null }
}
```
- `id` (integer), `email` (string, normalized lowercase).
- `displayName` (string or `null`).
- `emailVerified` (boolean).
- `passwordSet` (boolean): `false` for an account created by Google sign-in
  that never chose a password (`users.password_set`). Such an account cannot
  change its password or email (§5.20, §5.21 answer
  `422 password_not_set`), so clients hide those actions. It becomes `true`
  once a password is set; today no path sets one for a Google-only account
  (`/password/forgot` sends them to Google sign-in instead).
- `plan` (string): `free`, `pro` or `business` — the **effective** plan
  (§4 Plan limits: a lapsed subscription is `free`).
- `limits` (object): caps of the effective plan per §4; each value is an
  integer or `null` meaning unlimited.

Errors: `401 unauthorized`.

### 5.5 GET /api/v1/conversations
Bearer token required. One page of the user's conversations (one row per
person or group, §4 Conversation key), most recently active first, plus
the per-filter counts for the same mailbox scope. The same
`ConversationListService` query the website's `/chats` list uses; like the
website, the request also kicks off a non-blocking refresh of mailboxes
that are due for a sync (results show up on a later request).

Query parameters (all optional):

| Name | Type | Default | Rule |
|---|---|---|---|
| `page` | integer ≥ 0 | `0` | Zero-based page index |
| `size` | integer 1–100 | `30` | Page size |
| `q` | string | — | Free-text search; blank = none. Matches subject, body or a participant's name/address |
| `mailboxId` | integer | — | Scope to one connected mailbox (an id the user owns). Omitted = all mailboxes merged |
| `filter` | `all`, `unread`, `awaiting`, `attachments`, `archived` (case-insensitive) | `all` | `unread`: has an unread thread. `awaiting`: latest message is inbound (you owe a reply) and not from an address that cannot be answered (`noreply`, `no-reply`, `donotreply`, `do-not-reply`, `notifications@`, `mailer-daemon@`; since 2026-12-29). `attachments`: has an attachment. `archived` (since 2026-12-30): only archived conversations (§5.28), which the other filters leave out; `all` with a `q` finds them too |

Scope rule (server-owned, same as the website): a `mailboxId` narrows the
list only when the user has **more than one** connected mailbox; with a
single mailbox every conversation belongs to it, so the list is unscoped.

`200`:
```json
{
  "items": [
    {
      "key": "154e1e0a1872533ddf397a16e5a65dcf",
      "title": "Ada Lovelace",
      "initials": "AL",
      "group": false,
      "memberCount": 1,
      "preview": "You: sounds good, see you then",
      "lastActivityAt": "2026-11-16T09:30:00Z",
      "unread": true,
      "threadCount": 2,
      "accounts": ["work@acme.com"],
      "senderEmail": "ada@acme.com",
      "archived": false,
      "muted": false
    }
  ],
  "page": 0,
  "size": 30,
  "totalItems": 1,
  "hasNext": false,
  "counts": { "all": 1, "unread": 1, "awaiting": 0, "attachments": 0, "archived": 0 }
}
```
- `key` (string): the conversation key (§4); stable id for later endpoints.
- `title`, `initials` (string): §4 Conversation title and initials.
- `group` (boolean): more than one non-owner member; `memberCount` (integer).
- `preview` (string): latest message as one line of plain text without its
  quoted reply and signature (since 2026-12-29), ≤ 120 chars plus `…`; prefixed `You: ` when you sent it; `""` when empty.
- `lastActivityAt` (instant or `null`): when the latest message was sent.
- `unread` (boolean): any thread in it is unread.
- `threadCount` (integer ≥ 1): email threads merged into this conversation.
- `accounts` (string[]): the user's own addresses this conversation came in
  on. Filled only for the unscoped list; `[]` when scoped.
- `senderEmail` (string or `null`): latest inbound sender, else the first
  member's address.
- `archived`, `muted` (boolean, since 2026-12-30): §5.28.
- `totalItems` (integer): rows matching `q` + `filter` in scope.
- `counts` (object of integers): conversations in scope per filter,
  ignoring `q` and `filter`.

Errors: `400 validation_failed` (`page` < 0, `size` outside 1–100, a
non-integer number, or an unknown `filter`); `404 not_found` (`mailboxId`
is not one of the user's mailboxes); `401 unauthorized`.

### 5.6 GET /api/v1/conversations/{key}
Bearer token required. One conversation as a texting-style timeline: every
message of the user's threads that share `key` (§4), merged across email
threads, oldest first, grouped into bubble runs. The same `ChatService`
build the website's `/chats/{key}` uses. Reading does **not** mark the
conversation read (§5.7) and does not trigger a mailbox refresh.

Path: `key` — a conversation key from §5.5. Anything that is not one of the
user's conversations (including a malformed key) is `404 not_found`.

Query parameters (all optional):

| Name | Type | Default | Rule |
|---|---|---|---|
| `mailboxId` | integer | — | Same meaning and scope rule as §5.5: with more than one connected mailbox, only the threads that involve that mailbox's address are included |
| `limit` | integer 1–200 | `50` | How many messages to return: the newest `limit` messages (before `before`, when given) |
| `before` | integer | — | A message id from this conversation (in scope). Only messages older than it in timeline order are returned. Omitted = start from the newest message |
| `threadId` | integer | — | One of this conversation's `threads[].id` (in scope). Only that email thread's messages are paged and returned (`runs`, `hasMore`, `before` all apply to the thread's own timeline). Omitted = every thread, merged |

Timeline order (server-owned): `sentAt` ascending with a missing `sentAt`
last, ties broken by message `id`. A page is the newest `limit` messages
before the cursor, returned oldest first and grouped into runs **within the
page**, so one run can be split across two pages. To load older history,
send `before` = the `id` of the oldest message held. When a client joins an
older page in front of a newer one, it merges the older page's last run
into the newer page's first run when both have the same `outbound`,
`thread.id` and `sender.email` (the server's run rule, `runs` below; the
sender since 2026-12-29: before, a group member's message could appear
under the previous writer's name).

`200`:
```json
{
  "key": "154e1e0a1872533ddf397a16e5a65dcf",
  "title": "Ada Lovelace",
  "initials": "AL",
  "group": false,
  "threadCount": 1,
  "messageCount": 2,
  "hasMore": false,
  "archived": false,
  "muted": false,
  "threads": [
    { "id": 7, "subject": "Lunch", "messageCount": 2, "lastSentAt": "2026-11-16T09:31:00Z", "unreadCount": 0 }
  ],
  "members": [
    {
      "email": "ada@acme.com", "displayName": "Ada Lovelace", "nameFromSignature": false,
      "renamed": false, "nameFromMail": null, "initials": "AL", "label": "Ada Lovelace",
      "signature": {
        "text": "Ada Lovelace\nHead of Research\nAnalytical Engines Ltd\nM: +44 7700 900123\nwww.engines.example",
        "title": "Head of Research",
        "company": "Analytical Engines Ltd",
        "phones": [ { "label": "Mobile", "number": "+44 7700 900123", "tel": "+447700900123" } ],
        "sites": [ "https://www.engines.example" ],
        "sentAt": "2026-11-16T09:30:00Z",
        "fromOtherConversation": false
      },
      "pastDetails": [
        { "field": "phone", "value": "+44 7700 900001", "replacedAt": "2026-11-16T09:30:00Z" }
      ]
    }
  ],
  "runs": [
    {
      "outbound": false,
      "sender": { "email": "ada@acme.com", "displayName": "Ada Lovelace", "initials": "AL" },
      "thread": { "id": 7, "subject": "Lunch" },
      "messages": [
        {
          "id": 101,
          "sentAt": "2026-11-16T09:30:00Z",
          "bodyHtml": "<p>Pizza at noon?</p>",
          "bodyText": "Pizza at noon?",
          "replyToId": null,
          "delivery": null,
          "deliveryError": null,
          "resentAsId": null,
          "signatureChanges": [
            { "field": "phone", "before": "+44 7700 900001", "after": "+44 7700 900123" }
          ],
          "attachments": [
            { "id": 55, "filename": "menu.pdf", "mimeType": "application/pdf", "sizeBytes": 20480, "downloadable": true }
          ]
        }
      ]
    }
  ]
}
```
- `key`, `title`, `initials`, `group`: as in §5.5. `threadCount`
  (integer ≥ 1) and `messageCount` (integer ≥ 1) count the **whole**
  conversation in scope, not just this page; `members`, `title` and
  `initials` likewise come from every message, so they do not change
  between pages.
- `hasMore` (boolean): older messages exist before this page's oldest one.
  Ask for them with `before` = that message's `id` (and the same
  `threadId`, when filtering).
- `threads` (array, always present, ≥ 1 entry): every email thread merged
  into this conversation in scope, whatever `threadId`, `before` and
  `limit` say (so `threads.length == threadCount`). Ordered by latest
  activity, newest first: by each thread's newest message in timeline
  order. Each entry: `id` (integer, the same id as `runs[].thread.id`),
  `subject` (string or `null`), `messageCount` (integer ≥ 1: that thread's
  messages in scope), `lastSentAt` (instant or `null`: its newest
  message's `sentAt`), `unreadCount` (integer ≥ 0: messages received on
  that thread since it was last marked read, below). Clients offer a thread filter (chips: "All" plus one
  per thread) when there is more than one, and refetch with `threadId`.
  With `threadId`, `title`, `initials`, `group`, `threadCount`,
  `messageCount` (the whole conversation), `members` and every message's
  `signatureChanges` / `replyToId` are unchanged — only the paged
  timeline is narrowed. A send (§5.8) goes where its own fields say;
  clients answer the filtered thread by sending its id as §5.8 `threadId`.
  Client rule while filtered: a live refresh (§5.24) refetches only the
  picked thread, so mail on another thread does not show in the
  timeline. Compare `threads` with the previous response instead: an entry
  other than the picked one that is new or whose `messageCount` grew got
  mail, and clients offer it ("2 new in # subject", the first such entry in
  this order) until it is picked or dismissed. A `new-mail` or
  `message-sent` event's `threadIds` (§5.24) name the threads that got
  mail (a `message-sent` one: the thread a send from this or another
  device landed in), so a client may prefer the first entry listed there
  over the first one that grew; a send to the picked thread itself is
  never offered. The
  number shown is the entry's `messageCount` growth (its whole
  `messageCount` when new), added up over later refreshes while the
  same thread is offered; offering another thread starts again from its
  own growth.
  `unreadCount` (server rule, since 2026-12-21): each email thread
  remembers the newest message it held when it was last marked read
  (§5.7, the website opening it, or your own send on it). While the
  thread is unread it counts its **received** messages (not your own)
  newer than that marker — all of them when the thread was never read;
  a read thread is always `0`. Reading (§5.6) does not change it, so the
  response that opens a conversation still shows what arrived while it
  was closed. Client rule while filtered, on opening a conversation (the
  first response before it marks read, §5.7): the first entry in
  `threads` order other than the picked one with `unreadCount > 0` is
  offered the same way, its number being that `unreadCount` ("3 new in #
  subject"); later live refreshes add their growth to it as above. A
  filtering client marks only the picked thread read (§5.7 `threadId`), so
  an entry it offered but the user dismissed or left alone keeps its
  `unreadCount` and is offered again on the next opening (not by a later
  refresh of the same visit, unless it grows).
  Client rule for the chips (since 2026-12-22): while filtered, every
  chip except the picked one whose `unreadCount > 0` shows it ("3 new"),
  so unread mail on several threads is visible at once; the offer above
  still names one thread, and dismissing it leaves the chip's count.
  Without a filter every thread is shown and read, so no chip shows one. A
  client counts a thread it has marked read (§5.7) as `0` without
  refetching, and likewise the threads a `conversation-read` event names
  (§5.24), whose offer it also withdraws.
  The website and the mobile app follow this. Which thread a client has picked is client state (the
  website keeps it in `?thread=`, the mobile app per conversation on the
  device until sign-out); the server does not store it.
- `members` (array): the non-owner participants by `label`, ignoring case
  (since 2026-12-29; the order §5.5 titles a group in).
  `displayName` is a string or `null`; `label` is the display name, else the
  email (§4 title input); `initials` per §4.
  Whose name it is (server rule, since 2026-12-22; the same name is used
  for titles, `sender` and search): contacts belong to the user, so a name
  in another user's mail never shows here. It is the name the user typed
  for them (§5.27); else the name in the From
  header of the newest mail they sent; else one written for them in a
  recipient list; else one read from their signature. A name that only
  repeats the address counts as none, and mail without a name changes
  nothing. A signature gives a name only when its first line (after a
  closing) is two to four capitalized words that fit the address's local
  part ("Ada Lovelace" for `ada@…`, `alovelace@…` or `al@…`), so somebody
  signing `info@…` does not name it.
  `nameFromSignature` (boolean): `true` when `displayName` was read from
  their signature. Clients then say "Name from their signature" on the
  contact card.
  `renamed` (boolean, since 2026-12-23): `true` when `displayName` is a
  name the user typed (§5.27); `nameFromSignature` is then `false`.
  `nameFromMail` (string or `null`): with `renamed`, the name `displayName`
  would be without the typed one, `null` when their mail gives none (the
  address is shown then). Always `null` when `renamed` is `false`. Clients
  show it next to the typed name and as what "remove my name" goes back to.
  `signature` (object or `null`): the member's most recent signature, read
  into a contact card by the server (`SignatureParser`, the same card the
  website's signature rail shows). Server rule: take their newest inbound
  message in the conversation in scope that has a signature, and their
  newest message in **any** of your mail whose stored signature has contact
  details (title, company, a phone or a site; §5.6 `signatureChanges`
  storage); use whichever is newer (`sentAt`, then id). So a member who
  never signed in this conversation still gets the card from your other
  mail with them, and a newer card elsewhere wins over an older one here.
  `null` when neither exists. Fields:
  - `text` (string, non-empty): the whole signature as plain text, same
    conversion as `bodyText`. Clients show it under the card.
  - `title`, `company` (string or `null`): best-effort job title and
    company from the signature's short lines (the member's own name,
    closings like "Thanks," and lines with phones, links, emails or 3+
    digits are skipped). Both may be `null` even when `text` is not.
  - `phones` (array, ≤ 4, in signature order, de-duplicated by `tel`):
    `label` (string or `null`: "Phone", "Mobile", "Office", "Direct",
    "Work", "Main", "Fax", … when a label preceded the number), `number`
    (string: as written), `tel` (string: `+` if written, then digits only,
    7–15 digits; for a `tel:` link).
  - `sites` (array of strings, ≤ 5): `http(s)` URLs from the signature's
    links and text, `www.` prefixed ones given `https://`. `mailto:` links
    and bare domains are not included.
  - `sentAt` (instant or `null`): when the message the card was read from
    was sent (`null` only for a message with no date).
  - `fromOtherConversation` (boolean): `true` when that message is not part
    of this conversation in scope (another conversation, or another
    mailbox when `mailboxId` scopes the request). Clients then say where
    the card came from, e.g. "From their email of 3 Dec 2026".
  The card is heuristic and may change as the parser improves; clients
  render what is present and never parse `text` themselves.
  `pastDetails` (array, always present, usually empty): contact details
  this member's signatures used to show and later replaced — the `before`
  side of their signature changes (`signatureChanges` below), taken from
  **all** your mail from them, not just this conversation. Newest first by
  `replacedAt`, at most 10, de-duplicated by `field` + value (ignoring
  case), and a value their latest signature shows again is left out. Each
  entry: `field` (`"title"`, `"company"`, `"phone"` or `"site"`), `value`
  (string, as written), `replacedAt` (instant: when the first message
  without it, carrying its replacement, was sent). Clients show them on the
  contact card as "Previously".
- `runs` (array, chronological): consecutive messages from the same sender
  within the same email thread. `outbound` (boolean): sent by the user.
  `sender` (object): who sent the run's messages (`displayName` may be
  `null`). `thread` (object): the email thread the run belongs to (`id`
  integer, `subject` string or `null`).
- `messages[]`, oldest first within the run:
  - `id` (integer): message id.
  - `sentAt` (instant or `null`).
  - `bodyHtml` (string): the server-sanitized body with quoted replies and
    the signature removed (jsoup `Safelist.relaxed()`: text formatting,
    lists, tables, links and `img`; no scripts, styles or event
    attributes). May be `""`. Since 2026-12-30 an `img` has no `src` but a
    `data-remote-src` until the user allows pictures from that sender or in
    all mail (website only, §3): loading it tells the sender's server that
    the message was opened. Clients that render HTML load it only when asked.
    Tracking pixels are left out.
  - `bodyText` (string): the same body as plain text — block elements and
    `<br>` become line breaks, runs of blank lines collapse to one, trimmed.
    Clients that do not render HTML show this. May be `""`.
  - `replyToId` (integer or `null`): the message this one answers, when
    that message is also in this conversation (it may be on an older page).
  - `delivery` (string or `null`): `null` on inbound messages (`outbound:
    false` runs). On your own messages: `"sent"` — the mail server accepted
    it and no bounce has come back; `"failed"` — a bounce naming it arrived
    (below). There is no `"delivered"`: nothing reliable confirms delivery
    to the recipient (sends go out through the app's relay, which keeps no
    copy in your Sent folder). Clients show nothing for `"sent"` beyond the
    bubble and "Not delivered" for `"failed"`.
  - `deliveryError` (string or `null`): with `"failed"`, the bounce's reason
    as the remote server gave it (the DSN `Diagnostic-Code` text, else its
    `Status` code), at most 500 characters, possibly `null`. Always `null`
    otherwise. Plain text; clients show it as-is.
  - `resentAsId` (integer or `null`): on a `"failed"` message that was
    sent again (§5.8.3), the id of the new copy (a later message of this
    conversation). `null` otherwise. Clients offer "Send again" only on a
    `"failed"` message whose `resentAsId` is `null`, and label one with a
    `resentAsId` "Sent again".

  - `signatureChanges` (array, always present, usually empty): contact
    details in this message's signature that replaced what the same sender's
    earlier signatures said, in any of your conversations (server rule,
    `SignatureHistory`, from the same `SignatureParser` card as
    `members[].signature`). Always `[]` on your own messages. Each entry:
    `field` (string: `"title"`, `"company"`, `"phone"` or `"site"`),
    `before` (string: the earlier value), `after` (string: the new value);
    phones are given as written (`number`). Rule: the server walks every
    inbound message you have from that sender, across all conversations and
    mailboxes, oldest first by `sentAt` then `id` (so the first message of a
    page still compares with older pages, and a number first seen in another
    conversation counts), and keeps, per sender, the last title, company,
    phone set and site set any of their signatures showed.
    A message reports a field only when its own signature has that field
    and the last known value exists and differs (title/company compared
    ignoring case; phones by `tel`; sites ignoring case and a trailing
    `/`). Phones and sites are reported only as replacements: each number
    (site) that disappeared is paired with one that appeared — same label
    first, then in order; numbers only added or only dropped are not
    reported, so a shorter sign-off is never read as a removal. Clients
    show each entry as a small line above the bubble, e.g. "Ada's phone
    number changed: +44 7700 900001 → +44 7700 900123", and never
    re-derive changes from `bodyHtml`. The server stores each inbound
    message's parsed signature at import (older mail is filled in at
    startup); heuristic like the card itself.

  Bounces (server rule, `DeliveryReportParser`): an inbound mail whose
  top-level type is `multipart/report; report-type=delivery-status`
  (RFC 3464) is a delivery report. It is **never** imported as a message
  (so no `MAILER-DAEMON` conversation appears). When at least one of its
  recipients has `Action: failed`, the server looks up the original by the
  Message-ID in the report's returned message or headers part (else the
  report's own `In-Reply-To`) among the user's outbound messages, and marks
  it failed. Delay warnings (`Action: delayed`) and success reports change
  nothing. A failed send stays failed (a later report does not clear it).
  Bounces in other formats (plain-text bounces from older servers) are
  still imported as ordinary mail.
  - `attachments` (array, in the email's order): `id` (integer),
    `filename` (string), `mimeType` (string or `null`), `sizeBytes`
    (integer or `null`; the decoded size when the bytes are stored, else
    the size the mail server reported), `downloadable` (boolean): the
    server kept a copy, so §5.25 serves it. `false` for files over the
    10 MB storage cap and for mail imported before 2026-12-01; the client
    shows the name only and suggests the user's mail app.

Every page is built from the same `ChatService` timeline the
website renders whole; the server still reads the full conversation for
each page (only the payload is paged).

Errors: `404 not_found` (unknown key, `mailboxId` not the user's,
`before` is not a message of this conversation in scope (of that thread,
with `threadId`) — a client should reload from the newest page — or
`threadId` is not one of this conversation's threads in scope — a client
should drop the filter and reload); `400 validation_failed` (`limit`
outside 1–200, or a non-integer `mailboxId`, `limit`, `before` or
`threadId`); `401 unauthorized`.

### 5.7 POST /api/v1/conversations/{key}/read
Bearer token required. Marks every thread of the conversation read — only
the threads involving `mailboxId`'s address when that query parameter
scopes it (§5.5 scope rule), so the same person reached through another
mailbox keeps its unread state. The same `ChatService.markRead` the website
runs when a conversation is opened. Idempotent. Request body: none.
Each thread it marks also remembers its newest message, the marker §5.6
`threads[].unreadCount` counts from.

Query parameters (all optional):

| Name | Type | Default | Rule |
|---|---|---|---|
| `mailboxId` | integer | — | Scope, as in §5.6 |
| `threadId` | integer | — | One of this conversation's `threads[].id` (in scope): marks only that email thread read. Omitted = every thread in scope. Added 2026-12-21 |

`204`, empty body. Errors: `404 not_found` (no such conversation in scope,
`mailboxId` not the user's, or `threadId` not one of its threads in scope;
nothing is marked); `400 validation_failed` (a non-integer `mailboxId` or
`threadId`); `401 unauthorized`.

Client rule: mark read what the timeline shows — with the §5.6 `threadId`
filter it was fetched with, or without one when it shows every thread — on
opening, after a live refresh, and after the user picks another thread or
"All". While another thread stays unread, the conversation's list row
stays `unread` (§5.5).

Clients may show the row as read immediately (prediction) when they mark
the whole conversation, and must take the next `GET /api/v1/conversations`
as the truth.

### 5.8 POST /api/v1/conversations/{key}/messages
Bearer token required. Sends a message to everyone in the conversation and
records it as your bubble. The same `ChatSendService` the website's
reply box (`POST /chats/{key}/send`) uses, so recipients, sending account,
signature, subject and threading follow one rule set.

Path: `key` — a conversation key (§5.5). Query parameter (optional):
`mailboxId` — scopes the conversation lookup exactly like §5.6, **and**
picks the sending account.

Request:
```json
{ "body": "Pizza at noon works.", "subject": null, "asReply": true, "replyToMessageId": null, "threadId": null }
```
- `body` (string): the message text, plain text; at most 100 000
  characters. Must not be blank unless the request carries attachments
  (§5.8.2), in which case it may be blank or missing.
- `subject` (string, optional): subject of the new email when `asReply` is
  false. Blank or missing → `(no subject)`. Ignored when `asReply` is true.
- `asReply` (boolean, optional, default `false`): `true` continues the
  conversation's most recently active email thread — the first of §5.6
  `threads` (subject
  `Re: <thread subject>`, `In-Reply-To`/`References` set to that thread's
  latest message); `false` sends a new email that the server files under
  this same conversation.
- `replyToMessageId` (integer, optional, default `null`): answers one
  specific message — any message `id` of this conversation in scope (§5.6
  `runs[].messages[].id`, inbound or your own, on any page). The send then
  continues **that message's** email thread (subject `Re: <its thread
  subject>`), with `In-Reply-To` = that message's Message-ID and
  `References` = its own `In-Reply-To` (if any) followed by its Message-ID;
  `asReply` and `subject` are ignored. If that message has no Message-ID
  (some older copies of your own sends), the threading headers are
  omitted but the thread and subject are still its own. Not a message of
  this conversation in scope → `404 not_found`, nothing sent.
- `threadId` (integer, optional, default `null`): continues one specific
  email thread of the conversation — any `threads[].id` of §5.6 in scope —
  answering **its** latest message exactly as `asReply` answers the latest
  thread's (subject `Re: <its subject>`, `In-Reply-To`/`References` from
  that message). Clients send it while the conversation is filtered to that
  thread (§5.6 `threadId`). `asReply` and `subject` are ignored;
  `replyToMessageId`, if also given, wins. Not one of this conversation's
  threads in scope → `404 not_found`, nothing sent.

Server rules (clients must not predict beyond the bubble text):
- Recipients are the conversation's members (§5.6 `members`), reply-all.
- Sending account: `mailboxId` if given; else the user's default sending
  mailbox if it still exists; else the only connected mailbox; else the
  account email. The account's signature, if set, is appended under a
  `-- ` line, so the recorded bubble matches what recipients got.
- The mail is sent first and recorded only after the mail server accepted
  it. The recorded message is outbound and its thread is marked read.
- Every sent email carries a server-generated `Message-ID`, stored on the
  recorded message, so the Sent-folder import recognizes it instead of
  adding a second copy, and a later reply can answer it. A reply's
  recorded message gets `replyToId` (§5.6) = the message it answered
  (`replyToMessageId`, or the thread's latest message for `threadId` and
  `asReply`).

`201`:
```json
{ "key": "154e1e0a1872533ddf397a16e5a65dcf", "threadId": 7, "messageId": 102 }
```
- `key` (string): the conversation the message was filed under (equals
  the path key). `threadId`, `messageId` (integer): the recorded message.
  Clients refetch §5.6 (newest page) to show it; the server's timeline
  replaces any locally predicted bubble. When the refetched page's oldest
  message is one the client already holds, it keeps the messages it held
  before that one in front of the page; otherwise it drops them and goes
  by the page's `hasMore`.

Errors: `400 validation_failed` (body blank with no attachments, body too
long, malformed JSON or multipart, non-integer `mailboxId`,
`replyToMessageId` or `threadId`); `413 attachments_too_large` (§5.8.2);
`404 not_found` (unknown key in scope, `mailboxId` not the user's,
`replyToMessageId` not a message of this conversation in scope, or
`threadId` not one of its threads in scope); `409 no_recipients`; `502 send_failed`;
`401 unauthorized`; `409 send_in_progress` and
`422 idempotency_key_reused` (§5.8.1).

#### 5.8.1 Idempotency-Key (§5.8 and §5.9)
Both send endpoints accept an optional request header
`Idempotency-Key: <key>` so a client can retry after a timeout or a
dropped connection without sending the email twice.
- `key`: 1–100 printable ASCII characters (`0x21`–`0x7E`); clients should
  use a fresh random UUID per message they compose and reuse it for every
  retry of that same message. Anything else → `400 validation_failed`.
- Keys are per user and remembered for 24 hours from the first request.
  Without the header the request is not idempotent (a retry may send
  twice).
- The server fingerprints the request (endpoint, path key, `mailboxId`,
  the body fields, including `replyToMessageId` and `threadId`, and each attachment's
  filename, content type and SHA-256 of its bytes, in order) and, for a key it has seen:
  - earlier request **succeeded** → the same `201` body again (same
    `key`, `threadId`, `messageId`); nothing is sent;
  - earlier request **failed** with `400`/`404`/`409 no_recipients`/
    `502 send_failed` (nothing was sent) → the key is free again and the
    request runs normally;
  - earlier request **still running, or ended without a recorded outcome**
    (e.g. the server failed after the mail server accepted the message) →
    `409 send_in_progress`; nothing is sent. Clients should refetch the
    conversation (§5.6) rather than retry with a new key, since the
    message may have gone out;
  - **different request** under the same key → `422
    idempotency_key_reused`; nothing is sent.
- Checks that run before any key is claimed (`401`, `mailboxId`
  `404 not_found`, `413 attachments_too_large`) leave no trace.

#### 5.8.2 Attachments (multipart, §5.8 and §5.9)
Both send endpoints also accept `Content-Type: multipart/form-data` on the
same path, to send files with the message. The JSON request is otherwise
unchanged; responses, errors, scope and `Idempotency-Key` (§5.8.1) are the
same. Parts:
- `request` (exactly one, `Content-Type: application/json`): the JSON
  body of §5.8 or §5.9, unchanged. Missing, or not JSON →
  `400 validation_failed`.
- `attachments` (zero or more file parts, in the order to attach them):
  each part's `filename` becomes the attachment's name (path segments are
  stripped; missing → `attachment`) and its `Content-Type` the attachment's
  MIME type (missing → none). Empty (0-byte) parts are ignored.

Rules (the website's compose boxes, `POST /chats/{key}/send` and
`POST /chats/new`, share them through `ChatSendService`):
- A message needs text or at least one attachment: blank `body` with no
  non-empty `attachments` → `400 validation_failed`.
- Limits: at most **10 MB per file** and **25 MB per request** (all parts).
  Over either → `413 attachments_too_large`; nothing is sent. The server
  may stop reading an oversized upload and close the connection before
  answering, so clients should check sizes before uploading.
- Files go out as MIME attachments on the email and are stored on the
  recorded message, so they appear in §5.6 `attachments[]` with
  `downloadable: true` and can be fetched with §5.25.

#### 5.8.3 POST /api/v1/conversations/{key}/messages/{id}/resend
Bearer token required. Sends one of your Not-delivered messages again
("Send again"). The same `ChatSendService.resend` as the website's
`POST /chats/{key}/messages/{id}/resend` button on a "⚠ Not delivered"
bubble. Request body: none. Query parameter (optional): `mailboxId` —
scope and sending account exactly as §5.8. Accepts `Idempotency-Key`
(§5.8.1; the fingerprint is the endpoint, path key, `mailboxId` and `id`).

Path: `key` — a conversation key (§5.5); `id` — a message `id` of that
conversation in scope (§5.6).

Server rules:
- Only your own message with `delivery: "failed"` and `resentAsId: null`
  can be sent again; anything else in the conversation →
  `409 not_resendable`, nothing sent.
- The copy carries the original's recorded text unchanged (it already
  holds the signature, so none is added again) and the original's
  attachments, read from the server's stored copies. An attachment
  without a stored copy → `409 not_resendable`, nothing sent.
- Recipients are the conversation's members now (reply-all, as §5.8).
  Sending account as §5.8 (`mailboxId`, else default, else the only
  mailbox, else the account email).
- It goes out on the original's email thread: with the original's subject
  and, when the original answered a message, the same `In-Reply-To` /
  `References`; a new Message-ID. After the mail server accepts it, the
  copy is recorded as a new outbound message (§5.6 `delivery: "sent"`,
  `replyToId` as the original's) and the original gets `resentAsId` = the
  copy's id, in one transaction. The original keeps `delivery: "failed"`
  and its `deliveryError`.
- A `message-sent` event (§5.24) goes out as for §5.8.

`201`: same shape as §5.8 (`messageId` is the new copy). Clients refetch
the conversation's newest page as after §5.8.

Errors: `404 not_found` (unknown key in scope, `mailboxId` not the user's,
or `id` not a message of this conversation in scope); `409 not_resendable`
(not your message, not failed, already sent again, or a file was not
kept); `409 no_recipients`; `502 send_failed`; `400 validation_failed`
(non-integer `id` or `mailboxId`); `401 unauthorized`;
`409 send_in_progress` and `422 idempotency_key_reused` (§5.8.1).

Not atomic across devices: two devices pressing Send again at the same
moment (different idempotency keys) can both send; the second record
finds `resentAsId` already set and keeps the first.

### 5.9 POST /api/v1/conversations
Bearer token required. Starts a new conversation — or adds to the existing
one with the same people — by sending a new email. The same
`ChatSendService` path as the website's `POST /chats/new`.

Query parameter (optional): `mailboxId` — the sending account (rule as
§5.8; `404 not_found` if not the user's).

Request:
```json
{ "to": ["bob@acme.com", "cy@acme.com"], "subject": "Lunch", "body": "Pizza at noon?" }
```
- `to` (string[], required): recipients. Each entry is split on commas,
  semicolons and whitespace (as the website's To field), parts without `@`
  are dropped, and duplicates are removed. Nothing left →
  `400 validation_failed`.
- `subject` (string, optional): blank or missing → `(no subject)`.
- `body` (string, required): as §5.8.

`201`: same shape as §5.8. `key` is computed by the server from the
recipients (§4 Conversation key; your own addresses are excluded) — the
conversation to open next. Errors: `400 validation_failed`,
`404 not_found` (`mailboxId`), `413 attachments_too_large`,
`502 send_failed`, `401 unauthorized`, `409 send_in_progress`,
`422 idempotency_key_reused`. Accepts `Idempotency-Key` (§5.8.1) and
attachments (§5.8.2).

### 5.10 GET /api/v1/mailboxes
Bearer token required. The user's connected mailboxes, oldest first (the
same `MailAccountService.list` as the website's `/mailboxes`), plus the
plan's mailbox cap.

`200`:
```json
{
  "items": [
    {
      "id": 3,
      "address": "ada@example.com",
      "host": "imap.gmail.com",
      "port": 993,
      "ssl": true,
      "authType": "password",
      "isDefault": true,
      "lastSyncedAt": "2026-11-19T08:15:00Z",
      "lastSyncError": null,
      "errorHint": null,
      "pollingSuspended": false,
      "signature": "Ada Lovelace\nAnalytical Engines Ltd"
    }
  ],
  "limit": 3,
  "preferences": {
    "syncFrequencyMinutes": null,
    "minSyncFrequencyMinutes": 15,
    "syncFrequencyChoices": [5, 15, 30, 60]
  }
}
```
Mailbox object (also returned by §5.12 and §5.13):
- `id` (integer) — the `mailboxId` that §5.5–5.9 accept.
- `address` (string): the IMAP login, normally the email address.
- `host` (string), `port` (integer), `ssl` (boolean): IMAP endpoint.
- `authType` (string): `password` (IMAP password / app password) or
  `google` (Gmail OAuth, connected on the website). Unknown future values
  must be shown as a generic mailbox, not rejected.
- `isDefault` (boolean): the user's default sending mailbox (website
  setting). At most one is `true`; none when no default is set.
- `lastSyncedAt` (instant or `null` = never synced).
- `lastSyncError` (string or `null`): the last poll's error, raw. Cleared
  by the next successful poll.
- `errorHint` (string or `null`): what to do about `lastSyncError`, in
  plain English (`MailboxView.errorHint`, the same text the website shows).
  `null` exactly when `lastSyncError` is `null`.
- `pollingSuspended` (boolean): automatic polling stopped after repeated
  failures; a successful Sync now (§5.13) or reconnect resumes it.
- `signature` (string or `null`): plain-text signature appended to mail
  sent from this mailbox; `null` when none. Set with §5.23.

`limit` (integer or `null` = unlimited): the effective plan's mailbox cap
(same as `GET /me` `limits.mailboxes`).

`preferences` (object): the user's mail preferences, shared by all
mailboxes (website: `/mailboxes` "Preferences"). Set with §5.22.
- `syncFrequencyMinutes` (integer or `null`): how often mailboxes are
  checked; `null` = the plan default (`minSyncFrequencyMinutes`).
- `minSyncFrequencyMinutes` (integer): the plan's fastest cadence (Free
  15, paid 5). A saved value below it (left over from a downgrade) is
  applied as this floor.
- `syncFrequencyChoices` (integer array, ascending): the values §5.22
  accepts besides `null`, before the plan floor. Clients show choices
  below `minSyncFrequencyMinutes` as unavailable ("paid plans"), never
  hard-code the list.

Errors: `401 unauthorized`.

### 5.11 GET /api/v1/mailboxes/providers
Bearer token required. Presets for the connect form, in display order (the
website's connect wizard, `MailboxProvider`). The server owns the list;
clients must not hard-code hosts.

`200`:
```json
{
  "items": [
    {
      "id": "gmail",
      "name": "Gmail",
      "host": "imap.gmail.com",
      "port": 993,
      "ssl": true,
      "appPasswordUrl": "https://myaccount.google.com/apppasswords",
      "help": "Gmail accepts a 16-character App Password (turn on 2-Step Verification first)."
    }
  ]
}
```
- `id` (string): stable slug (`gmail`, `icloud`, `fastmail`, `outlook`,
  `other`). `other` has `host` `""`: the user types it.
- `appPasswordUrl` (string or `null`): where to create an app password.
- `help` (string): one sentence to show under the password field.

Errors: `401 unauthorized`.

### 5.12 POST /api/v1/mailboxes
Bearer token required. Connects a mailbox with an IMAP password (usually an
app password). The same `MailAccountService.connect` as the website's
`POST /mailboxes`: checks the plan cap, logs in over IMAP to verify the
credentials, stores the password encrypted, then imports the most recent
30 INBOX messages before answering. Allow **up to 90 seconds**; the
default client timeout is too short.

Request:
```json
{ "host": "imap.gmail.com", "port": 993, "ssl": true, "username": "ada@example.com", "password": "abcd efgh ijkl mnop" }
```
- `host` (string, required, non-blank, ≤ 255 chars; trimmed).
- `port` (integer, optional, default `993`; 1–65535).
- `ssl` (boolean, optional, default `true`).
- `username` (string, required, non-blank, ≤ 254 chars; trimmed).
- `password` (string, required, non-blank; sent as-is). Never logged or
  returned.

Field rules are the website form's (`MailboxForm`); a violation is
`400 validation_failed` whose `message` names the first problem.

`201`: the Mailbox object (§5.10). If the credentials worked but the
first import failed, the mailbox is still connected and `lastSyncError`
says why — show it, do not treat it as a failure. The new address is now
one of yours, so older conversations that listed it as a member are re-keyed
(§4 Conversation key, `conversations-rekeyed` §5.24).

Errors: `400 validation_failed`; `403 plan_limit_reached` (already at the
plan's mailbox cap — `message` names the cap; upgrades happen on the
website); `422 mailbox_connect_failed` (IMAP login or connection failed;
`message` includes the server's reason; nothing was stored);
`401 unauthorized`.

### 5.13 POST /api/v1/mailboxes/{id}/sync
Bearer token required. Polls one mailbox now — received and sent mail —
and answers when the poll is done (the website's "Sync now",
`MailboxSyncService`). Allow up to 90 seconds. Request body: none.

`200`:
```json
{ "imported": 2, "mailbox": { …Mailbox object, after the poll… } }
```
- `imported` (integer): messages new to the inbox from this poll.
- A failed poll is **not** an HTTP error: it is `200` with
  `mailbox.lastSyncError` / `errorHint` set, exactly as a scheduled poll
  records it. Clients refetch §5.5 when `imported > 0`.

Errors: `404 not_found` (not one of the user's mailboxes);
`401 unauthorized`.

### 5.14 DELETE /api/v1/mailboxes/{id}
Bearer token required. Disconnects a mailbox (website: "Remove"):
deletes its stored credentials and sync cursor so polling stops.
Conversations already imported stay, but its address no longer counts as
yours, so conversations that include it are re-keyed (§4 Conversation key,
`conversations-rekeyed` §5.24) and list it as a member. If it was the default sending
mailbox, there is no default afterwards. `204`, empty body.

Errors: `404 not_found` (unknown, foreign or already removed);
`401 unauthorized`.

### 5.15 GET /api/v1/account
Bearer token required. The Account screen: the user (same object as
§5.4) plus their paid subscription, summarized exactly as the website's
`/account` page shows it (`AccountBillingSummary`).

`200`:
```json
{
  "user": { …same object as GET /api/v1/me… },
  "billing": { "label": "Pro · Annual", "renewsOn": "2027-06-07", "trialing": false, "canceled": false }
}
```
- `billing` is `null` on the Free plan (no paid subscription row).
- `label` (string): display text, e.g. `Pro · Monthly`,
  `Pro · Annual trial`, `Business · Canceled`. Show it as-is.
- `renewsOn` (calendar date `YYYY-MM-DD` or `null` = not known yet): the
  trial end while `trialing`, else the next renewal. Not meaningful when
  `canceled`.
- `trialing`, `canceled` (boolean).
- Upgrades, cancellation and payment details happen on the website.

Errors: `401 unauthorized`.

### 5.16 GET /api/v1/account/devices
Bearer token required. The user's signed-in apps: every unexpired API
token (one per sign-in, §2), most recently used first. The website's
`/account` "Signed-in apps" section lists the same rows
(`SignedInDeviceService`).

`200`:
```json
{
  "items": [
    {
      "id": 17,
      "deviceName": "ConexusMail for android",
      "signedInAt": "2026-11-19T08:00:00Z",
      "lastUsedAt": "2026-11-19T09:12:00Z",
      "expiresAt": "2026-12-19T08:00:00Z",
      "current": true
    }
  ]
}
```
- `id` (integer): pass to §5.17.
- `deviceName` (string or `null`): what the client sent at sign-in.
- `signedInAt`, `expiresAt` (instants).
- `lastUsedAt` (instant or `null` = not used since sign-in). Updated at
  most every 5 minutes, so treat it as approximate.
- `current` (boolean): the token that made this request. Exactly one row
  is `true`.

Errors: `401 unauthorized`.

### 5.17 DELETE /api/v1/account/devices/{id}
Bearer token required. Signs one device out (revokes its token). Revoking
the `current` device is the same as `POST /auth/logout`: the next request
with this token is `401`. `204`, empty body.

Errors: `404 not_found` (unknown, expired, already revoked, or another
user's); `401 unauthorized`.

### 5.18 POST /api/v1/account/devices/sign-out-others
Bearer token required. Revokes every token of the user except the one
making this request. Request body: none.

`200`:
```json
{ "revoked": 2 }
```
- `revoked` (integer): tokens revoked, `0` when there were none.

Errors: `401 unauthorized`.

### 5.19 PUT /api/v1/account/profile
Bearer token required. Replaces the editable profile fields; today that is
only the display name. Same rule as the website's `/account` "Display
name" form (`AccountService.changeDisplayName`).

Request:
```json
{ "displayName": "Ada King" }
```
- `displayName` (string or `null`): surrounding whitespace is trimmed;
  blank, `null` or a missing field clears the name. At most 100
  characters after trimming.

`200`: the user, same object as §5.4, with the new `displayName`.

Errors: `400 validation_failed` (no/malformed body, or name over 100
characters); `401 unauthorized`.

### 5.20 POST /api/v1/account/password
Bearer token required. Changes the password (website: `/account`
"Password"). On success every **other** signed-in device is signed out
(its token revoked, §5.16); the token making this request stays valid.
The website's form signs out every app, since it has no token of its
own, and so does a completed password reset.

Request:
```json
{ "currentPassword": "correct-horse", "newPassword": "battery-staple" }
```
- `currentPassword` (string, required).
- `newPassword` (string, required): 8 characters to 72 bytes (UTF-8).

`200`:
```json
{ "revokedDevices": 2 }
```
- `revokedDevices` (integer): other devices signed out, `0` when none.

Errors: `400 validation_failed` (body missing or malformed, or a field
missing); `422 password_not_set` (Google-only account, §5.4; checked
first); `422 current_password_incorrect` (deliberately not `401`: the
token is still valid and the client must not sign out);
`422 password_too_short`; `422 password_too_long`; `401 unauthorized`.
The length checks run before the current password is checked. Nothing
changes on any error.

### 5.21 POST /api/v1/account/email
Bearer token required. Changes the sign-in email address (website:
`/account` "Email"), through the same rule
(`AccountService.changeEmail`). On success the new address is
**unverified**: `emailVerified` becomes `false` and a verification email is
sent to the new address (a send failure is logged, not an error; the user
can ask for another link on the website). Outstanding password-reset and
verification links are invalidated. Signed-in devices stay signed in —
tokens belong to the account, not the address — including the caller's.
(The website signs its own browser session out instead, because that
session is keyed by the old address.)

Request:
```json
{ "currentPassword": "correct-horse", "newEmail": "ada.king@example.com" }
```
- `currentPassword` (string, required).
- `newEmail` (string, required): normalized like the login `email`
  (trimmed, lowercased); at most 254 characters and of the form
  `local@domain`.

`200`: the user, same object as §5.4, with the new `email` and
`"emailVerified": false`. The client should replace its cached user with
it and sign in with the new address from now on.

Errors: `400 validation_failed` (body missing or malformed, or a field
missing); `422 password_not_set` (Google-only account, §5.4; checked
first); `422 current_password_incorrect` (not `401`; the token is still
valid); `422 email_invalid`; `422 email_unchanged`; `409 email_taken`;
`401 unauthorized`. The current password is checked **first**, so
`email_taken` is only revealed to someone who knows it. Nothing changes on
any error.

### 5.22 PUT /api/v1/mailboxes/preferences
Bearer token required. Replaces the mail preferences (website:
`/mailboxes` "Preferences", the same `MailAccountService.updateMailPreferences`
and rules). Both fields are replaced: an omitted field counts as `null`.

Request:
```json
{ "syncFrequencyMinutes": 30, "defaultMailboxId": 3 }
```
- `syncFrequencyMinutes` (integer or `null`): one of
  `preferences.syncFrequencyChoices` (§5.10) and not below
  `minSyncFrequencyMinutes`; `null` = plan default. A change makes every
  mailbox due for a poll now so the new cadence applies at once.
- `defaultMailboxId` (integer or `null`): the default sending mailbox
  (§5.10 `isDefault`); `null` clears it.

`200`: the full mailbox list, same object as §5.10.

Errors: `400 validation_failed` (body malformed, or the frequency is not
one of the choices); `403 plan_limit_reached` (frequency faster than the
plan allows; `message` says so; upgrades happen on the website);
`404 not_found` (`defaultMailboxId` is not one of the user's mailboxes);
`401 unauthorized`. The frequency is checked first. Nothing changes on
any error.

### 5.23 PUT /api/v1/mailboxes/{id}/signature
Bearer token required. Sets one mailbox's signature (website:
`/mailboxes` "Signature", `MailAccountService.updateSignature`).

Request:
```json
{ "signature": "Ada Lovelace\nAnalytical Engines Ltd" }
```
- `signature` (string or `null`): at most 2000 characters before trimming.
  Leading/trailing whitespace is trimmed; `null`, empty or blank clears
  it.

`200`: the Mailbox object (§5.10) with the new `signature`.

Errors: `400 validation_failed` (body malformed, or over 2000
characters); `404 not_found` (not one of the user's mailboxes);
`401 unauthorized`. Nothing changes on any error.

### 5.24 GET /api/v1/events
Bearer token required. Server-Sent Events stream of change notifications
(new mail, sends, read state, delivery failures, re-keyed conversations,
mailbox and sync-status changes, account changes, signed-in device changes,
renamed contacts) for the signed-in user — the same fan-out (`ChatEventStream`) as the
website's `GET /chats/events` (§3). A client keeps it open while it is in
the foreground and reacts to each event instead of polling.

- Request: `Authorization: Bearer <token>`, `Accept: text/event-stream`.
- `200 text/event-stream`. Errors before the stream opens use the §5.1
  envelope as JSON: `401 unauthorized`.
- The server closes the stream after 30 minutes; the client reconnects.
- When the stream's token is revoked (sign-out §5.3, a device signed out
  by §5.17 / §5.18 or the website's "Sign out" / "Sign out all apps", a
  password change §5.20 or reset that signed devices out), the server
  completes that token's open streams right after the revocation commits,
  with no further event; the client's reconnect then gets `401` and it
  signs out. A token that merely **expires** while the stream is open is
  noticed only at the next connect (`401`). No event ids, no replay: after a reconnect the
  client refetches what it shows. In-memory fan-out (single instance).
- Comment line `:ping` every 25 s; clients ignore comment lines.
- Event `new-mail`, sent after a mailbox poll (scheduled, IMAP IDLE, sync
  now, the list's on-open refresh) commits with at least one imported
  message:
  ```
  event: new-mail
  data: {"imported":2,"conversationKeys":["154e1e0a1872533ddf397a16e5a65dcf"],"threadIds":[41]}
  ```
  - `imported` (integer ≥ 1): messages imported (received + sent).
  - `conversationKeys` (string[], sorted, no duplicates): the §4 keys of
    the conversations those messages landed in. May be empty when a
    thread has no key yet.
  - `threadIds` (integer[], ascending, no duplicates, always present):
    the email threads those messages landed in (the §5.6 `threads[].id`
    / `runs[].thread.id`), across all the listed conversations; a client
    matches them against the `threads` it holds. Only threads with a
    conversation key are listed.
  - Client rule: refetch the conversation list it shows (§5.5, its own
    page/filter/search) and, when the open conversation's key is in
    `conversationKeys`, refetch that conversation's newest page (§5.6,
    keeping older pages as in §5.8; with the same `threadId` when filtered,
    then compare `threads` to tell mail on another thread and how much,
    preferring a thread in `threadIds`, §5.6). List rows are not sent in
    the event because a row depends on the client's scope, filter and
    search.
- Event `message-sent`, sent after a send (§5.8 / §5.9, or the website's
  compose boxes — the same `ChatSendService`) has recorded the outbound
  message, to **every** open stream of the user, including the sender's
  own:
  ```
  event: message-sent
  data: {"conversationKeys":["154e1e0a1872533ddf397a16e5a65dcf"],"threadIds":[41]}
  ```
  - `conversationKeys` (string[], one key): the conversation the message
    was filed in (the `conversationKey` of the send's `201` answer).
  - `threadIds` (integer[], one id, always present; added 2026-12-21):
    the email thread the message was filed in (the `threadId` of the
    send's `201` answer, a §5.6 `threads[].id`). Both lists are empty in
    the rare case the thread has no conversation key.
  - Client rule: as for `new-mail` (refetch the list; refetch the open
    conversation's newest page when its key is listed; while filtered,
    prefer a thread in `threadIds` when offering another one, §5.6). The sending
    client may already hold the message; the refetch reconciles it.
    An idempotent replay (§5.8.1) sends nothing.
- Event `conversation-read`, sent after a mark-read (§5.7, or opening the
  conversation on the website) commits that turned at least one unread
  thread read; a mark-read that changed nothing sends nothing:
  ```
  event: conversation-read
  data: {"conversationKeys":["154e1e0a1872533ddf397a16e5a65dcf"],"threadIds":[41]}
  ```
  - `conversationKeys` (string[], one key): the conversation marked read,
    whole or only one of its threads (§5.7 `threadId`), so its list row
    may still be unread.
  - `threadIds` (integer[], ascending, no duplicates, ≥ 1 entry; added
    2026-12-22): the email threads this turned from unread to read (§5.6
    `threads[].id`). Threads that were already read are not listed.
  - Client rule: refetch the conversation list (unread counts and dots);
    the open conversation's messages did not change, so do not refetch
    it. When its key is listed, set `unreadCount` of the `threads` named
    in `threadIds` to `0` and withdraw a "new in #" offer for one of them
    (§5.6).
- Event `message-status`, sent after a mailbox poll commits, once for each
  of your messages it marked `"failed"` (a bounce arrived, §5.6
  `delivery`):
  ```
  event: message-status
  data: {"conversationKeys":["154e1e0a1872533ddf397a16e5a65dcf"]}
  ```
  - `conversationKeys` (string[], one key): the conversation of the
    message whose state changed. May be empty when its thread has no key
    yet.
  - Client rule: when the open conversation's key is listed, refetch its
    newest page (§5.6, keeping older pages as in §5.8); a failed message on
    an older page held by the client shows its new state on the next full
    reload. The list is unaffected; do not refetch it.
- Event `mailboxes-changed`, sent after a change to the user's mailboxes
  commits, from the website or the API (`MailAccountService`): connect
  (IMAP password, §5.12, or Gmail OAuth), Gmail reconnect, remove (§5.14),
  signature (§5.23), sync frequency or default sending mailbox (§5.22). A
  refused change sends nothing. Also sent after a mailbox poll (scheduled,
  IMAP IDLE, sync now §5.13, the list's on-open refresh) commits that
  changed a mailbox's **sync status**: `lastSyncError` went from `null` to
  an error or back, or `pollingSuspended` flipped. A poll that only moves
  `lastSyncedAt`, or fails again with a different error text, sends
  nothing (those change on every poll).
  ```
  event: mailboxes-changed
  data: {}
  ```
  - Client rule: refetch the mailbox list (§5.10) if it is shown, and the
    conversation list (§5.5): a connect imports mail and a removal changes
    the mailbox scope.
- Event `account-changed`, sent after a change to what §5.4 / §5.15 return
  commits: display name (§5.19), email change (§5.21), email verified,
  plan or subscription (checkout start, Stripe webhooks). A password change
  (§5.20) sends nothing here; signed-in device changes send
  `devices-changed`.
  ```
  event: account-changed
  data: {}
  ```
  - Client rule: refetch `GET /api/v1/me` (§5.4), and the account summary
    (§5.15) if it is shown.
- Event `devices-changed`, sent after the user's set of signed-in devices
  (§5.16) changes and commits: a sign-in (§5.2), a sign-out (§5.3), a
  device signed out (§5.17, or the website's "Sign out"), sign out others
  (§5.18, or the website's "Sign out all apps"), or a password change
  (§5.20, website or API) or reset that signed devices out. A request that
  revoked nothing (`404`, `revoked: 0`) sends nothing. Tokens expiring
  send nothing.
  ```
  event: devices-changed
  data: {}
  ```
  - Client rule: refetch the device list (§5.16) if it is shown. Nothing
    else changed. A client whose own token was revoked does not see this
    event on that stream (its stream is completed, above).
- Event `conversations-rekeyed` (added 2026-12-22), sent after the user's
  own addresses changed (§4 Conversation key: mailbox connected or removed,
  account email changed) and that gave at least one thread another key. It
  is sent before the `mailboxes-changed` / `account-changed` of the same
  change:
  ```
  event: conversations-rekeyed
  data: {"moved":[{"from":"487b97fee6493a379888b62e3969cb14","to":"154e1e0a1872533ddf397a16e5a65dcf"}],"conversationKeys":["154e1e0a1872533ddf397a16e5a65dcf"]}
  ```
  - `moved` (object[], sorted by `from`, each `from` once; may be empty):
    keys that no thread has any more. `to` is where the conversation went;
    when it was split, the part with the most recently active thread. A
    `to` is never also a `from`.
  - `conversationKeys` (string[], sorted, no duplicates, ≥ 1 entry): the
    conversations that exist now and gained or lost threads, every `to`
    included.
  - Client rule: refetch the conversation list. Replace a `from` key held
    anywhere (the open conversation, stored thread picks) by its `to`.
    Then, if the open conversation's key is in `conversationKeys`, load it
    again as on opening: replace every held page by the newest one (merged
    threads can sit between held messages), and offer other threads by
    `unreadCount`, not by growth (§5.6), since merged threads are not new
    mail. A picked thread that is not in the new conversation is `404`;
    show all threads then.
- Event `contacts-changed` (added 2026-12-23), sent after the user renamed
  a contact or removed the name they had typed (§5.27, or the website's
  "Rename") and it commits. A request that changed nothing sends nothing.
  A name read from new mail sends nothing of its own (`new-mail` does).
  ```
  event: contacts-changed
  data: {}
  ```
  - Client rule: refetch the conversation list (titles, initials) and the
    open conversation's newest page (§5.6, keeping older pages as in
    §5.8). On older pages a client keeps, take each run's `sender` name and
    initials from the `members` entry with the same `email`.
- The four settings events (`mailboxes-changed`, `account-changed`,
  `devices-changed`, `contacts-changed`) carry an empty object today; clients must not depend
  on its fields.
  Each is sent to every open stream of the user, including the one whose
  request made the change (it reconciles by refetching).
- The website's `GET /chats/events` (§3) carries the same ten events.
- Event `conversation-filed` (added 2026-12-30), sent after the user
  archived, muted or brought back a conversation (§5.28) and it commits.
  Mail that brings an archived conversation back sends only `new-mail` or
  `message-sent`.
  ```
  event: conversation-filed
  data: {"conversationKeys":["154e1e0a1872533ddf397a16e5a65dcf"],"threadIds":[]}
  ```
  - Client rule: refetch the conversation list and, if it is open, the
    conversation's `archived` and `muted`.
- Unknown event names must be ignored (future events).

### 5.25 GET /api/v1/attachments/{id}
Bearer. Downloads one attachment's bytes (`id` from §5.6 `attachments[]`
with `downloadable: true`). Website twin: `GET /attachments/{id}` (session
cookie), the link on each bubble's 📎 chip. Both go through
`AttachmentContentService.download`.

Stored at import (IMAP poll, Sent-folder import) and when the user sends a
file from the website or the API (§5.8.2); a file over 10 MB (`attachments.max-stored-bytes`)
keeps its metadata only. Not plan-capped yet.

`200` with the raw bytes (not JSON):
- `Content-Type`: the attachment's `mimeType`, or
  `application/octet-stream` when it is missing or not a concrete type.
- `Content-Disposition: attachment; filename="…"; filename*=UTF-8''…`
  (RFC 6266/5987; non-ASCII names are percent-encoded in `filename*`).
  Always `attachment`, never `inline`.
- `X-Content-Type-Options: nosniff`, `Cache-Control: no-cache, private`,
  `Content-Length`.

Errors (JSON envelope, §5.1): `404 not_found` (unknown id, another user's
attachment, or not `downloadable`); `400 validation_failed` (non-integer
`id`); `401 unauthorized`.

### 5.26 GET /api/v1/conversations/{key}/shared
Bearer token required. Everything shared in one conversation: its files
(attachments) and the web links in its messages, newest first, across the
**whole** conversation in scope (not a page). Website twin: the "Files" and
"Links" sections of the `/chats/{key}` side rail. Both go through
`ConversationShared`, built from the same `ChatService` timeline as §5.6.

Query parameter: `mailboxId` (optional), same meaning and scope rule as
§5.5. Request body: none. Reading does not mark the conversation read.

`200`:
```json
{
  "key": "154e1e0a1872533ddf397a16e5a65dcf",
  "files": [
    {
      "id": 55, "filename": "menu.pdf", "mimeType": "application/pdf", "sizeBytes": 20480,
      "downloadable": true, "messageId": 101, "sentAt": "2026-11-16T09:30:00Z", "outbound": false,
      "sender": { "email": "ada@acme.com", "displayName": "Ada Lovelace", "initials": "AL" }
    }
  ],
  "links": [
    {
      "url": "https://example.com/menu", "text": "Today's menu", "host": "example.com",
      "messageId": 101, "sentAt": "2026-11-16T09:30:00Z", "outbound": false,
      "sender": { "email": "ada@acme.com", "displayName": "Ada Lovelace", "initials": "AL" }
    }
  ]
}
```
- `key`: the conversation key, as requested.
- `files` (array, newest message first, then the email's order; at most
  200): one row per attachment. `id`, `filename`, `mimeType`, `sizeBytes`,
  `downloadable` exactly as §5.6 `attachments[]` (download with §5.25 when
  `downloadable`). `messageId` (integer): the message carrying it (a §5.6
  `messages[].id`). `sentAt` (instant or `null`), `outbound` (boolean: you
  sent it) and `sender` (as §5.6 `runs[].sender`) come from that message.
- `links` (array, newest first; at most 200): the `http`/`https` links of
  the messages' `bodyHtml` (§5.6: quoted replies and signatures are already
  removed, and plain-text URLs are already links), de-duplicated by `url`
  keeping the newest message that has it. `url` (string, as written in the
  link, at most 2048 characters; longer ones are skipped), `text` (string or
  `null`: the link's visible text when it is not blank and is not the URL
  itself, at most 200 characters), `host` (string: the URL's host,
  lowercased, without a leading `www.`), and `messageId`, `sentAt`,
  `outbound`, `sender` as for `files`. `mailto:` and other schemes are not
  links here, nor is a link without a host.
- Both arrays may be empty. Beyond 200, older items are left out; there is
  no paging yet.

Not live: no event announces a new file or link. Clients fetch when the
screen opens (and may refetch on `new-mail` / `message-sent` naming this
key, §5.24).

Errors: `404 not_found` (unknown key, or `mailboxId` not the user's); `400
validation_failed` (non-integer `mailboxId`); `401 unauthorized`.

### 5.27 PUT /api/v1/contacts/name
Bearer token required. Names a contact for the signed-in user, above every
name read from mail, or takes that name back. Contacts belong to one user:
nobody else sees the name, and it is never written into mail that is sent.
It applies everywhere the contact appears: titles, `label`, `initials`,
`sender` (§5.5, §5.6, §5.26) and search, which finds them by the typed name
and by the name from their mail.

Request:
```json
{ "email": "ada@acme.com", "displayName": "Mum" }
```
- `email` (string, required): the contact's address, any case (a §5.6
  `members[].email`).
- `displayName` (string or `null`): runs of whitespace and control
  characters become one space, then it is trimmed. Blank, `null` or a
  missing field removes the typed name. At most 100 characters after that.
  A typed name stays until it is changed or removed, also when it equals
  the name in their mail and that later changes.

`200`: the contact as it is named now:
```json
{ "email": "ada@acme.com", "displayName": "Mum", "nameFromSignature": false,
  "renamed": true, "nameFromMail": "Ada Lovelace", "initials": "M", "label": "Mum" }
```
Fields as in §5.6 `members[]` (without `signature` and `pastDetails`).

The name read from mail keeps following their newest mail (§5.6) while a
typed one hides it. What their signature says (title, company, phones) and
its history are read with the name from their mail, so renaming does not
change them. A change is announced as `contacts-changed` (§5.24).

Errors: `404 not_found` (nobody with that address on the user's mail, or
one of the user's own addresses, §4); `400 validation_failed` (no/malformed
body, `email` missing or blank, or name over 100 characters);
`401 unauthorized`. Nothing changes on any error.

### 5.28 PUT /api/v1/conversations/{key}/filing
Bearer. Added 2026-12-30. Archives a conversation (out of the list, §5.5
`filter`), mutes it (no notifications), or undoes either. Always the whole
conversation, whatever mailbox it is looked at in.

Request: `{ "archived": true, "muted": false }`. Either may be left out and
then stays as it is; at least one is required.

`204`. Rules (server-owned, `ConversationFiling`):
- A new message, received or sent, brings an archived conversation back,
  unless it is muted: then it stays archived.
- A new email thread with the same people joins the conversation as it is
  filed.
- Archiving does not mark anything read, and does not change mail on the
  user's mail server.

Errors: `404 not_found` (no such conversation); `400 validation_failed`
(neither field, or no / a malformed body); `401 unauthorized`.

## 6. Planned (not implemented)

Intended resources, in build order (see the mobile repo's
`docs/DESIGN.md` §ROADMAP):
1. Push notifications for the mobile app while it is closed (the
   website has them since 2026-12-30, §3 `/push/*`).
2. A way for a Google-only account (`passwordSet: false`, §5.4, landed
   2026-11-24) to set a first password, and Google sign-in on mobile.
