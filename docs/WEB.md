# ConexusMail website (Thymeleaf)

Server-rendered pages under `src/main/resources/templates`. No layout
dialect: pages compose shared pieces with `th:replace`. One stylesheet,
`static/css/main.css` (every color is a `light-dark()` token there);
icons are symbols in `static/images/ui.svg`; page scripts are inline in
templates.

"Auth" below: **public**, **user** (signed in; otherwise 302 → `/login`), or
**admin** (email in `admin.emails`; everyone else gets 404).

## Page inventory

### Marketing, legal, SEO (public)
| Route | Template | Controller → services |
|---|---|---|
| `GET /` | `landing` | `PricingController` → `LandingProperties`. Signed-in users are redirected to `/chats`. `?demo=` redirects to `/demo`. |
| `GET /pricing` | `pricing` | `PricingController` |
| `GET /demo` | `conversation` | `DemoController` → `DemoConversationService.buildDemo` |
| `GET /privacy`, `/terms`, `/refund` | `legal` | `LegalController` → `LegalProperties` (content from `resources/legal/`, overridable) |
| `GET /robots.txt`, `/sitemap.xml`, `/images/og-card.png` | generated | `SeoController` |
| `GET /manifest.webmanifest`, `/sw.js`, `/push-sw.js` (static), `/offline`, `/icons/*.png`, `/apple-touch-icon.png` | generated | `PwaController` |

### Sign-in and account
| Route | Auth | Template | Controller → services |
|---|---|---|---|
| `GET /login`, `POST /login` | public | `login` | `AuthController`; POST is Spring Security form login (`DbUserDetailsService`, `LoginThrottleFilter`, `PlanCheckoutSuccessHandler`, `LoginFailureHandler`) |
| `POST /logout` | — | redirect `/login?logout` | Spring Security |
| `GET /register`, `POST /register` | public | `register` | `AuthController` → `UserService.register`, `EmailVerificationService.sendVerification`, optional `BillingService.startCheckout` |
| `GET /auth/google/start` | public | redirect | `OAuthStartController` → `OAuthIntentStore`; then Spring OIDC (`GoogleOidcUserService` → `OAuth2ProvisioningService`) |
| `GET/POST /password/forgot`, `GET/POST /password/reset` | public (token) | `password/forgot`, `password/reset` | `PasswordResetController` → `PasswordResetService` |
| `GET /verify-email` | public (token) | `verify-email` | `EmailVerificationController` → `EmailVerificationService.verify` |
| `POST /verify-email/resend` | user | redirect | `EmailVerificationService.sendVerification` |
| `GET /account` | user | `account` | `AccountController` → `AccountService.billingSummary`, `SignedInDeviceService.list`, `AuthEventService.recentFor` |
| `POST /account/devices/{id}/revoke`, `POST /account/devices/revoke-all` | user | redirect `/account#devices` | `SignedInDeviceService.revoke` / `revokeAllExcept(user, null)`; flash `devicesOutcome` |
| `POST /account/display-name` | user | redirect `/account` | `AccountService.changeDisplayName` (shared with `PUT /api/v1/account/profile`); flash `displayNameOutcome` |
| `POST /account/password`, `POST /account/email` | user | redirect | `AccountService.changePassword` (signs out every app; shared with `POST /api/v1/account/password`) / `changeEmail` (shared with `POST /api/v1/account/email`). Both answer `PASSWORD_NOT_SET` for a Google-only account, and `/account` hides both forms when `passwordSet` is false |
| `GET/POST /account/appearance` | user | `account-appearance` | `AppearanceSettings` (theme + accent cookies); message spacing and time format are per-device (`localStorage`, applied by `app-nav`) |
| `GET /account/notifications` | user | `account-notifications` | `AccountController`; per-device switch for new-mail notifications (`fragments/push-client` + `push-sw.js`, else while a chats tab is open) and a test |
| `GET /account/privacy` | user | `account-privacy` | `AccountDataController`; pictures setting, export, deletion |
| `POST /account/pictures` | user | redirect to `/account/privacy` | `loadPictures`: load pictures in all mail |
| `GET /account/export` | user | ZIP download | `AccountExportService` (API.md §3) |
| `POST /account/delete` | user | redirect to `/login?account-deleted` or back | `AccountDeletionService` (API.md §3) |

### Chats (the product)
| Route | Auth | Template | Controller → services |
|---|---|---|---|
| `GET /chats` | user | `chat` (empty pane) | `ConversationController#list` → `ConversationListService.list` / `counts`, `MailAccountService.list`, `MailboxPollingService.refreshDueForUserAsync`, `BillingBannerService`. Params: `page`, `q`, `mailbox`, `filter`. Page size 30. Filter parsing and the mailbox scope rule live in `ConversationListService` (`ChatFilter.parse`, `scopeAddress`), shared with `GET /api/v1/conversations`. |
| `GET /chats/{key}` | user | `chat` | `#chat` → `buildFor`, then `ChatService.markRead` (only the `?thread=` pick when there is one, else every thread; built first so the thread chips still carry `unreadCount`) (the same calls back `GET /api/v1/conversations/{key}` and `POST …/read`). Unknown key → `/chats`. Optional `?thread=` pre-picks that thread chip (see the thread filter row below; `/pane` too). |
| `GET /attachments/{id}` | user | raw bytes, `Content-Disposition: attachment` (404 page if not the user's or not stored) | `AttachmentContentService.download` (shared with `GET /api/v1/attachments/{id}`, API.md §5.25); linked from each stored 📎 chip in `chat-pane` |
| `GET /chats/{key}/pane` | user | fragment `chat-pane :: pane` / `:: missing` | `#chatPane` (same services) |
| `POST /chats/{key}/read` | user | 204 / 404, no body | `#markRead` → `ChatService.markRead` (shared with API.md §5.7), called by the page script after a thread chip is picked; optional `mailbox`, `thread` (API.md §3) |
| `POST /contacts/name` | user | 204 / 404 / 400, no body | `ContactController` → `ParticipantService.rename` (shared with API.md §5.27), called by the page script from the member rail's "Rename" form (API.md §3) |
| `GET /contacts/suggest` | user | JSON | `ContactController` → `ParticipantService.suggest` for the To field of `compose` (API.md §3) |
| `POST /contacts/pictures` | user | 204 / 404 | `ContactController` → `ParticipantService.allowPictures` (API.md §3) |
| `POST /chats/{key}/filing` | user | 204 / 404 | `ConversationController` → `ChatService.file`: archive / mute (API.md §3) |
| `GET /push/key`, `POST /push/subscribe`, `/push/unsubscribe`, `/push/test` | user | JSON / 204 | `push.PushController` (API.md §3) |
| `POST /chats/{key}/send` | user | redirect | `#send` → `ChatSendService.sendToConversation` (shared with `POST /api/v1/conversations/{key}/messages`); an empty body re-renders `chat` with a field error, and a refusing mail server re-renders it with 502, `sendError` and the text kept. The page script sends it with `fetch` and shows the message at once. Multipart: `body`, `subject`, `asReply`, `replyTo` (a message id: each bubble's "↩ Reply" button sets it and shows a "Replying to …" chip; it wins over `asReply`; one not in this conversation flashes `sendError`), `thread` (the picked thread chip's id, API.md §5.8 `threadId`: continues that thread; `replyTo` wins over it, it wins over `asReply`; one not in this conversation flashes `sendError`; after a send the redirect keeps `?thread=`), `attachments` (converted by `UploadedAttachments`, shared with the API's multipart sends, API.md §5.8.2; over 10 MB a file / 25 MB a request → 413 error page from `RoutingErrorHandler`), `mailbox`. |
| `POST /chats/{key}/messages/{id}/resend` | user | redirect | `#resend` → `ChatSendService.resend` (shared with `POST /api/v1/conversations/{key}/messages/{id}/resend`, API.md §5.8.3): the "↻ Send again" button next to a bubble's "⚠ Not delivered" label (only while `BubbleMessage.resendable()`; afterwards the label is followed by a "Sent again" link to the copy). Success flashes `successMessage` "Sent again."; a refusal flashes `sendError`; an unknown conversation redirects to `/chats`. `mailbox` as for send. |
| `GET /chats/new`, `POST /chats/new` | user | `compose` | `#compose`, `#createMessage` → `ChatSendService.startConversation` (shared with `POST /api/v1/conversations`); a rejection, or a refusing mail server (502), re-renders `compose` with `composeError`; `?to=` prefills the recipient; `attachments` as for `/chats/{key}/send` |
| `POST /chats/refresh`, `GET /chats/events` | user | JSON / SSE | see `docs/API.md` §3 |
| `GET /threads`, `/threads/**`, `/senders` | user | redirect `/chats` | `ChatRedirectController` (legacy URLs) |
| `POST /searches`, `POST /searches/{id}/delete` | user | redirect `/chats` | `SavedSearchController` → `SavedSearchService` (no page currently posts here) |

### Mailboxes
| Route | Auth | Template | Controller → services |
|---|---|---|---|
| `GET /mailboxes` | user | `mailboxes/index` | `MailboxController` → `MailAccountService.list`, `MailPreferencesRules` (choices, plan floor) |
| `GET /mailboxes/new` | user | `mailboxes/new` | `MailboxProvider.fromSlug` |
| `POST /mailboxes` | user | redirect / re-render | `MailAccountService.connect` |
| `POST /mailboxes/{id}/sync` | owner | redirect | `MailboxSyncService.syncNow` (owner-scoped; shared with `POST /api/v1/mailboxes/{id}/sync`) |
| `POST /mailboxes/preferences` | user | redirect | `MailAccountService.updateMailPreferences` (rules in `MailPreferencesRules`; a `MailSettingsException` becomes the `syncError` flash; shared with `PUT /api/v1/mailboxes/preferences`) |
| `POST /mailboxes/{id}/signature` | owner | redirect | `MailAccountService.updateSignature` (2000-char cap in `MailPreferencesRules`; shared with `PUT /api/v1/mailboxes/{id}/signature`) |
| `POST /mailboxes/{id}/delete` | owner | redirect | `MailAccountService.delete` |
| `GET /mailboxes/gmail/connect`, `/reconnect/{id}`, `/callback` | user | redirects | `GmailConnectController` → `GmailOAuthClient`, `MailAccountService.connectGmailOAuth` / `reconnectGmailOAuth` |

### Billing, team, digest, admin
| Route | Auth | Template | Controller → services |
|---|---|---|---|
| `POST /billing/checkout`, `POST /billing/portal` | user | redirect to Stripe | `BillingService.startCheckout` / `startPortal` |
| `GET /billing/success` | user | `billing/success` | — |
| `GET /billing/cancel` | public | redirect `/pricing?canceled=1` | — |
| `GET/POST /billing/cancel-subscription` | user | `billing/cancel-subscription` | `BillingService.hasManagedBilling`, `recordCancellationReason`, `startPortal` |
| `POST /billing/webhook` | Stripe signature | text | see `docs/API.md` §3 |
| `GET/POST /team/invite` | user | `team/invite` | `TeamService.findOrCreateOwnedTeam`, `TeamInviteService.invite` |
| `GET/POST /team/invite/accept` | user + token | `team/accept` | `TeamInviteService.findInviteForValidToken` / `acceptInvite` |
| `GET /digest/opt-out` | public (token) | `digest/opt-out` | `DigestController` → `DigestEmailPreferenceRepository` directly |
| `GET /admin/revenue` | admin | `admin/revenue` | `AdminRevenueController` → the eight `*MetricsService.snapshot()` services |
| `POST /admin/revenue/reconcile-billing-period`, `POST /admin/retention/win-back` | admin | redirect | `BillingPeriodBackfillService.reconcile`, `WinBackOutreachService.sendWinBackFor` |

Errors render `error.html` via `GlobalExceptionHandler` (statuses listed in
`docs/API.md` §3); unknown paths (404) and wrong methods (405) via
`RoutingErrorHandler`, which answers `/api/**` with JSON instead. `PlanLimitExceededException` instead flashes an
`upgradeModal` and redirects to `/chats`, which shows it as a dialog.
`/chats` also shows the `verifyFlash` and `teamFlash` flashes as toasts.

## Shared fragments (`templates/fragments/`)
| Fragment | Used by |
|---|---|
| `app-nav :: nav` (sidebar, a drawer on phones; also `window.ConexusTime`, which shows every `data-ts` in local time, and `data-busy` submit buttons) | every signed-in page |
| `chat-empty :: hint` / `:: welcome` / `:: shortcuts` (nothing open, no mailbox yet, keyboard shortcuts) | `chat` |
| `upgrade-modal :: modal` (a plan limit was hit) | `chat` |
| `settings-nav :: nav(active)` | `account*`, `mailboxes/index` |
| `chat-pane :: pane` / `:: missing` (conversation + send form; signature rail) | `chat`; returned directly by `GET /chats/{key}/pane` |
| thread filter in `chat-pane :: pane` (`#threadFilter`: "All threads" + one chip per email thread, newest activity first, with its message count; only when the conversation merges more than one thread, and then each run's `#thread` badge is a button too) | `ChatConversation.threads()` (`service.ConversationThread.of`, the same list as API.md §5.6 `threads`). The script in `chat.html` dims every `.bubble-run` whose `data-thread-id` is not the picked thread (clicking the picked badge again shows all); it survives `live-refresh` morphs (the chip row is morphed too) and resets on switching conversation. The pick also fills the reply form's hidden `thread` field (a send continues that thread; the subject box and "Reply to latest thread" toggle are disabled) and is kept in the URL as `?thread=` (`history.replaceState`); `GET /chats/{key}` and `/pane` read it back (`ConversationController.threadPick`: ignored unless it is one of the conversation's threads in scope). While a thread is picked, a `live-refresh` morph compares the chip counts before and after (API.md §5.6 client rule): another thread that is new or grew (preferring one the SSE event named in `threadIds`, which `live-refresh` passes to `ConexusLive.refresh`) gets a dot on its chip and a "2 new in # subject" row under the chips (`#threadNews`, created by the script; the number is the chip count's growth, added up over later morphs while the same thread is offered; clicking it picks that thread, × dismisses it), kept across later morphs until picked, dismissed, or the conversation is switched. On opening (`initPane`, a full load or a `/pane` swap) with a thread picked, the first other chip whose `data-thread-unread` (API.md §5.6 `unreadCount`, rendered before the open marks it read) is above 0 is offered the same way, "3 new in # subject": mail that arrived while the conversation was closed, or was offered before and left unread. With a pick only that thread is marked read (open and `live-refresh` alike), so the others keep the rail row unread; picking another chip or "All threads" posts `POST /chats/{key}/read` when `data-thread-unread` says something now shown is unread. While a thread is picked, every other chip with unread mail shows it as a "3 new" pill (`.thread-chip-unread`, filled by `renderThreadNews`; the plain dot remains for an offered thread without unread mail); a `conversation-read` event's `threadIds` clear those pills and the offer at once (`ConexusLive.threadsRead`, API.md §5.24) |
| signature change note in `chat-pane :: pane` | an inbound bubble whose signature replaced a detail the sender's earlier signatures showed (`BubbleMessage.signatureChanges`, `SignatureHistory`, API.md §5.6) gets one `.signature-change` line above it per change: "Ada Lovelace’s phone number changed: old → new" |
| bubble meta in `chat-pane :: pane` | an outbound bubble the server marked failed (a bounce, API.md §5.6 `delivery`) shows "⚠ Not delivered" (`.bubble-failed`), the bounce reason as its tooltip; `live-refresh` also refreshes on `message-status` |
| `chat-pane :: pane` → rail `shared-card` ("Files (n)" / "Links (n)": every attachment, download link when stored, and every http(s) link of the conversation, newest first, each with sender and a `#msg-{id}` jump; hidden when both are empty) | `ConversationShared.of(chat)` as model attribute `shared` (`ConversationController`), same builder as `GET /api/v1/conversations/{key}/shared` (API.md §5.26) |
| `chat-pane :: contact(card)` (signature rail contact shortcuts: title · company, `tel:` phone links, site links from `SignatureParser`; nothing when the card has no details) | `chat-pane :: pane` (1:1 rail and each group member's dropdown) |
| "Name from their signature" line in `chat-pane :: pane`, under the member's email (1:1 rail) or first in their dropdown (group) | `ChatMember.nameFromSignature`, API.md §5.6 |
| `chat-pane :: rename(member)` ("Rename" form; "Name you gave them · “Ada Lovelace” in their mail" and a "Use “Ada Lovelace”" button when renamed — `ChatMember.renamed` / `nameFromMail`, API.md §5.6) | `chat-pane :: pane` (1:1 rail and each group member's dropdown, which every member has). Saved by the script in `chat.html`, which then refreshes the rail, header, list and timeline in place; so does a `contacts-changed` event, except that it leaves the member rail alone while a rename form is open |
| `chat-pane :: source(member)` ("From their email of 3 Jan 2026" when the member's card came from the owner's other mail with them — `ChatMember.signatureElsewhere` / `signatureSentAt`, API.md §5.6 `signature.fromOtherConversation`; group dropdowns also open for a member with only "Previously" details) | `chat-pane :: pane`, under `contact(card)` |
| `chat-pane :: past(details)` ("Previously": contact details the member's signatures replaced, newest first, with "until" dates, from all the owner's mail with them — `ChatMember.pastDetails`, API.md §5.6 `pastDetails`; nothing when empty) | `chat-pane :: pane`, under `contact(card)` |
| `chat-pane :: signature(member)` (their whole signature, folded away when the contact card shows its details) | `chat-pane :: pane` |
| `live-refresh :: script` (SSE `new-mail` / `message-sent` / `conversation-read` / `conversations-rekeyed` (the open page follows its new key, draft kept) / `mailboxes-changed` + a check on opening, on returning to the tab and every 60 s) | `chat` |
| `seo :: meta(...)` (includes `sw-register`) | all public pages, `conversation` |
| `sw-register :: register` | `chat`, `seo` |
| `cookie-banner :: banner` | all public pages |
| `install-banner :: banner` | `landing` |

Global model attributes: `NavModelAdvice` (`navActive`, `htmlTheme`,
`htmlAccent`, `navProfileName`, `navMailboxes`, `navHasBilling`) and
`SiteModelAdvice` (`siteBaseUrl`, `oauthGoogleEnabled`).

## Relationship to the REST API
`/api/v1` (`docs/API.md` §5) calls the same services these pages call:
the conversation list goes through `ConversationListService`, one
conversation and mark-read through `ChatService`, sending through
`ChatSendService`. Some rules still live in web controllers rather than
services (mailbox settings, Gmail OAuth, digests); the list is in
`INTERNAL_TODO.md`.
