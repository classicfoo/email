# Mail

Native Android Gmail client for personal use. Android 10+. No ads, tracking, external mail relay, or server-side storage. All Gmail requests use the official Gmail API directly from the phone. The app requests only gmail.modify (not permanent-delete access). Google Play Services manages consent; access tokens are held in memory. No passwords, mail content or user tokens are included in this repository. App backup is disabled.

## Version 0.1.16

- Returning to Mail after switching to another app refreshes the Inbox asynchronously, keeping existing rows visible. If reading, composing, or saving changes, the refresh waits until the Inbox is visible and safe to refresh. Cold start and manual refresh remain unchanged.

- Existing sessions start directly on the Inbox loading shell; account setup appears only for new accounts or failed authorization. Cached content is still shown only after verification.

- Full-screen monochrome compose and reply with a persistent Send header, clean fields, expandable Cc/Bcc and discard confirmation. Icon-led folder drawer and anchored reader menu.

- Compact monochrome inbox header with folder menu and rounded search field; account and manual refresh remain accessible in the menu. Pull to refresh, with a centred inbox-empty state only after successful retrieval (separate loading, failure and search states).

- Inbox, Starred, Sent, All mail, Trash; Gmail search and paginated conversation list.
- Thread reading, marking read/unread, star, archive, recoverable trash/restore.
- Inbox Archive and recoverable Trash advance immediately to the next known message preview and queue the exact tapped conversation in the background. Failed actions restore the row and notify the user. The next message body is prefetched without loading external images; unknown page boundaries still fetch normally. Other folders retain confirmed navigation.
- A stable conversation reader keeps the outgoing email in place until the next WebView is ready to draw, then crossfades once over 180 ms. The top bar does not move and there is no blank intermediate reader; disabled when system animations are off. Cached sender, subject and snippet appear during loading, with a slim progress indicator; network requests never wait for animations.
- Reply, Archive and Trash/Restore are monochrome, accessible top-bar icons immediately before the three-dot menu.
- All icon taps use native ripple feedback that ends independently of network latency. The same toolbar views remain in place during auto-advance; action-specific progress is separate and repeated operations are guarded while loading.
- Remote images retry once on transient failures, share repeated downloads within the opened conversation, and can be reloaded from the menu.
- Fixed-width newsletters and invoices scale the original layout to the reading pane; flexible emails reflow at normal text size. Automatic table-column sizing preserves product prices. Browser regression checks booking, retail invoice and flexible fixtures at 320, 360 and 412 CSS-pixel widths.
- Compose and reply with To/Cc/Bcc, UTF-8 MIME, explicit Send.
- Formatted HTML mail with responsive tables, styled text and links, automatic embedded and HTTPS remote images (size limits and raster formats; HTTP upgraded to HTTPS), and plain-text fallback. HTML is sanitized and rendered in a script-free, isolated WebView; external images use a separate HTTPS loader without Gmail credentials, and links open only on user taps. Remote image loading can notify senders that an email was opened. Attachment save via Android system document picker.
- Inbox returns immediately without a Gmail request and preserves scroll position. Recycled list rows and progressive page loading reduce rendering work. Bounded, account-scoped memory caches reuse thread metadata when Gmail history IDs match; recently read conversations reuse decoded content. Refresh on request or returning to the Inbox, and list retrieval runs separately from conversation loading. A bounded, AES-GCM encrypted first-page inbox preview is saved in app-private, no-backup storage for up to 24 hours and shown only after verifying the Google account; full message bodies remain in memory only. No external mail storage.
- Expired access tokens automatically renew through Google Play Services after an explicit HTTP 401, with one retry of the rejected request and single-flight renewal for parallel calls. If Google requires fresh consent, retry or reconnect from the conversation. No retry of ambiguous send failures.
- Not yet supported: push notification/background sync, full offline message cache/drafts, rich-text compose or outgoing attachments. No permanent deletion.
- Google Play Services and the owner's Android OAuth registration are required. First release needs real-device authorization and functionality testing; don't use as the only mail client until verified.

## Google Cloud setup (owner only)

1. Create or select a personal Google Cloud project and enable Gmail API.
2. Configure Google Auth Platform branding and external audience. Keep testing restricted to the owner's Google account; add it as a test user. Set data access to `https://www.googleapis.com/auth/gmail.modify`. Google's testing/unverified app restrictions apply; the app is for personal use only.
3. Create an **Android** OAuth client for package `com.classicfoo.email` and the SHA-1 of the release signing certificate reported by the CI build. No web OAuth secret or manual token entry is needed.
4. Install the signed APK via Obtainium, tap Connect Gmail, select the test account and permit Gmail access. Never share the Google password or tokens.
5. Test with a disposable message, including reply, archive, star and recoverable trash/restore. If authorization is denied, check package, signing SHA-1, API enablement and test user.

GitHub Actions compiles and signs release APKs; no Android SDK required on the VPS.
