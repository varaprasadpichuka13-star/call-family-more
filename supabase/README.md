# Sideby — Supabase integration

Prepared December 26, 2026 (IST) for the dedicated SARVAM HACK project.
The two migrations in this package have **already been applied** to the remote project. Add them to the latest local Android repository's migration history; do not rerun them on the remote database.

## Target

- Project: SARVAM HACK
- Project ref: cdvbjbgbmyrwdoasfcuz
- URL: https://cdvbjbgbmyrwdoasfcuz.supabase.co
- Android client configuration: `sideby-public.properties.example`. Copy the template to the ignored sideby-public.properties and supply the project publishable key. Never add a service-role key, database password, or Sarvam secret to the APK or repository.
- Official Android reference: https://supabase.com/docs/guides/getting-started/quickstarts/kotlin
- Use current Supabase Kotlin SDK and compatible Ktor versions if adding the SDK. Pin dependency versions. If the existing app has a suitable HTTP stack, authenticated PostgREST calls also work. Preserve the current Sarvam gateway architecture.

## Deployed migrations

| Remote version | Migration |
| --- | --- |
| 20261226082300 | sideby_family_linking_v1 |
| 20261226082552 | sideby_availability_v1 |

The package includes matching timestamped SQL files, and two transactional integration test SQL scripts. The Android client is integrated in this repository.

## Start with optional accounts

Keep voice typing, local calling, call confirmations, reminders, conversation starters and Voice Jar available immediately in guest mode. Add optional sign-in from Account and Family. A simple email/password account with normal Supabase email confirmation is a proposed MVP; use the app's chosen auth flow if one already exists. Support sign-in, sign-up, verification pending, retry, logout and session restoration. Do not disable verification or expose administrative auth capabilities. Protect refresh tokens using Android Keystore-backed storage, and never log tokens or invitation codes. Use permanent authenticated accounts for linking; server rejects anonymous Auth accounts.

Create a profile after a successful authenticated session. Use only the signed-in user's ID from the session. Display name is required (1–80 trimmed characters), language defaults to te-IN. Phone is optional and must be explicitly shared, as E.164 e.g. +91...; local contact stays private unless the user opts into sharing their number with connected family members. Null clears shared phone.

## Client API

All operations require the publishable key and a signed-in user's access token. On direct REST calls send the key as `apikey` and access token as `Authorization: Bearer <access_token>`. Base path is `/rest/v1`. Do not construct an access token manually. Bind authenticated requests to the current session, retry token refresh once when appropriate, and map errors to accessible Telugu/English messages.

### Tables — public schema

| Table | Client reads | Client writes |
| --- | --- | --- |
| sideby_profiles | Own profile and linked members | Insert own profile; update own display_name, preferred_language, shared_phone |
| sideby_family_links | Links involving the current user | RPC only |
| sideby_availability | Availability for linked pairs | RPC only |
| sideby_call_requests | Requests for linked pairs | RPC only |

Profile fields: user_id (uuid), display_name, preferred_language, shared_phone (nullable), created_at. Read own profile by user_id, create with POST only when missing, PATCH own profile for subsequent edits. Do not upsert user_id because identity is intentionally immutable. On concurrent create conflict, read the existing profile and proceed.

Link fields: id, member_a, member_b, created_at. Member UUIDs sorted by server; either can be parent/child. Determine the other user by comparing the member IDs with signed-in user ID, then fetch only that profile. Multiple independent pair links are supported. Do not expose unrelated users or a user directory.

Availability fields: link_id, user_id, available_until, updated_at. Only render “Available now” while a peer's server-supplied available_until is in the future. Missing, expired or stale/no-network data means availability unknown, not “Busy”. Explicit expiry uses UTC instants; format local time for display. The user voluntarily shares availability with a selected family member, and can stop sharing immediately. Do not infer availability from phone activity.

Call request fields: id, link_id, sender_id, recipient_id, status, created_at, expires_at, responded_at. Status is pending, accepted, declined, cancelled or expired. Treat pending as expired after expires_at even before a subsequent write materializes the status on the server. Acceptance is a response to a request and never proves a phone call happened; keep existing explicit call confirmation flow for real call history and streaks.

### RPC — use POST /rest/v1/rpc/{function} or Kotlin PostgREST rpc

| Function | JSON parameters | Result |
| --- | --- | --- |
| sideby_create_invite | {} | One-row array with invite_code (32 hex characters) and expires_at |
| sideby_accept_invite | {"p_invite_code":"<code>"} | Linked pair UUID |
| sideby_revoke_invite | {} | Boolean |
| sideby_unlink | {"p_link_id":"<uuid>"} | Boolean |
| sideby_set_availability | {"p_link_id":"<uuid>","p_minutes":30} | UTC timestamp or null |
| sideby_request_call | {"p_link_id":"<uuid>"} | Request UUID |
| sideby_respond_call | {"p_request_id":"<uuid>","p_action":"accepted"} | Actual resulting status |

Availability durations allowed: 0 (clear), 15, 30, 60, 120 minutes.
Call response actions: accepted or declined by the recipient; cancelled by the sender. Repeated pending requests return the existing ID. After responding/cancelling there is a 5-minute cooldown before the same sender may submit another request for that pair. Requests expire after 24 hours.

Invitation details: 24-hour expiry, single-use, issuing a fresh code replaces the previous one. Server stores only a SHA-256 hash. Use a copy/share action and paste-to-join instead of requiring users to type 32 characters. Issuing an invitation must be explicit; do not reveal codes in logs or analytics. On invalid/revoked/expired/self-invite return clear feedback, remain unlinked. On acceptance, refresh links and linked profiles. No public directory or phone-number search. Disconnect requires a deliberate user action and removes that pair's cloud availability and call requests. Keep local history intact. Invite functions use server-authenticated identity, never a supplied user ID.

## Android implementation order

1. Remove Mosam Check from visible app navigation and Home as previously agreed, preserving its code for possible future reuse. Replace the center bottom tab with Family.
2. Add account flow and guest mode continuity. Add local-to-cloud profile screen with clear opt-in for the optional phone number.
3. Family tab: empty state with invite/join actions; linked member list with name and availability; per-member controls for sharing current availability, requesting a quick call, opening the dialer to the explicitly shared number or selected existing local contact, and unlinking.
4. Show incoming requests in Family and optionally a compact Home entry. Show sender and accept/decline actions. After accepting, offer Call (open Android dialer only after the user's explicit tap); retain local call confirmation and streak logic. No automated phone calls. Do not count requests as completed calls.
5. Refresh when opening/resuming the Family screen and on explicit refresh. Modest foreground polling when needed can be used for MVP; stop when the screen is not active. Realtime publications, push notifications and background synchronization are not yet configured. Make offline and stale state explicit.
6. Follow the existing Sideby monochrome UI, compact spacing, gestures and animations. Keep current app package ID, app data, floating mic, voice history and favorites intact.
7. Build and install on USB-connected Android phone. Verify guest use, sign-up/sign-in, session restore, two separate verified accounts linking with a real invite, peer availability expiry and clearing, request accept/decline/cancel, unauthorized third account isolation, disconnect, offline/error states, and regression tests. Do not send real calls/messages without user action. Do not use live Sarvam credits or push to GitHub until separately authorized.

Pending: actual Auth sign-up/confirmation and two-device verification, system-wide Listen, private voice Moments upload/playback, push notifications, personalized smart reminders, live Sarvam provider tests. Do not automatically upload any historical device recordings.

## Verified database results

- Family linking SQL suite: 14 scenarios passed (own profiles, linked reads, unlinked isolation, invite creation/rotation/expiry/revocation, self-join refusal, single-use, outsider denied, unlinks, guest restrictions).
- Availability/call-request SQL suite: 15 scenarios passed (manual expiry, separate member status, duplicate requests, ownership, response authorization, cooldown, expiry, unlink cascades, guest restrictions).
- Both suites used synthetic UUID fixtures and JWT role simulation inside rolled-back transactions. This is database-level verification, not native Android or actual email/auth network testing.
- All five tables have RLS enabled. The two API roles have only required grants. Internal invite table deliberately has RLS enabled with no client policies or grants. One security INFO notice reflects that deny-by-default design. Two performance INFO notices identify unused sender/recipient indexes on the new request table; indexes support foreign key maintenance and are retained. No advisory warnings/errors were reported.
- Final data check: 0 auth users, 0 profiles, 0 links, 0 invites, 0 availability rows, 0 call requests. No changes to other projects. No Sarvam API calls, no GitHub writes.
