# LINK Play Store release checklist

This branch contains the first release-preparation pass. It is not yet ready to submit until every item below is completed and verified.

## Code changes in this branch
- Android 16 API 36 compile/target SDK; versionCode 9 and versionName 0.9.0.
- Release signing reads credentials from environment variables only. The keystore must never be committed.
- CI can produce a signed AAB when the signing secrets and repository variable are configured.
- Launcher icon, runtime notification permission request, and FCM token registration.
- Report controls for posts, Reels and user profiles; block controls and feed/search filtering.
- In-app and external account deletion flows.
- Draft privacy policy and Terms of Use pages.

## Required owner actions before publishing
1. Create and safely back up an upload keystore. Add GitHub Actions secrets:
   - LINK_UPLOAD_KEYSTORE_BASE64
   - LINK_UPLOAD_STORE_PASSWORD
   - LINK_UPLOAD_KEY_ALIAS
   - LINK_UPLOAD_KEY_PASSWORD
   Use the manual “Play Store Release AAB” workflow after adding all four secrets. Never commit the keystore or passwords.
2. Apply Supabase migration `20261209090000_play_store_moderation.sql`.
3. Deploy `supabase/functions/delete-account` and configure Edge Function secrets SUPABASE_URL, SUPABASE_ANON_KEY and SUPABASE_SERVICE_ROLE_KEY. Verify deletion against a test account before release.
4. Configure Firebase Android app and add the matching `google-services.json`; configure the existing send-push function and notification webhook before claiming push delivery works.
5. Enable GitHub Pages for this repository and manually run the “Publish LINK policy pages” workflow. Then verify the published privacy policy and account deletion pages work from an external browser.
6. Replace the support-contact placeholders in `docs/privacy-policy.html` and `docs/terms.html` with a real monitored contact address.
7. Review the privacy policy against actual backend behavior and complete Play Console Data safety, account-deletion, content-rating, ads, target-audience and app-access declarations accurately.
8. Test signup, login, post/reel upload, comments, chat, report, block, account deletion, push notifications and all screens on real Android devices. Verify the deletion function also removes all user data and storage objects; review any remaining database foreign keys/backups.
9. Prepare store listing icon, feature graphic, phone screenshots, short/full descriptions and a support website/contact.

## Release signing environment
Local/CI environment variable names:
- LINK_UPLOAD_STORE_FILE
- LINK_UPLOAD_STORE_PASSWORD
- LINK_UPLOAD_KEY_ALIAS
- LINK_UPLOAD_KEY_PASSWORD

The GitHub workflow expects the keystore bytes base64-encoded in LINK_UPLOAD_KEYSTORE_BASE64 and the four credential secrets above. Keep a secure offline backup of the upload key.

## Important limitations
- A signed AAB is not produced until the owner supplies the signing key through repository secrets.
- Supabase migration and Edge Function deployment are not performed by GitHub source commits.
- GitHub Pages may remain unavailable until enabled in repository settings.
- Policy page contact placeholders must be replaced before submission.
- A successful CI build is not a substitute for device testing or Play Console review.
