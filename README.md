# LINK Android — v0.7.0 development build

Native Android social app using Kotlin, Jetpack Compose, Supabase REST, Supabase Storage, and Supabase Realtime.

## Media features added in v0.7.0
- Profile photo picker and upload to the public `public-media` bucket; profile `avatar_url` is updated after upload. Profile images are limited to 10 MB.
- Feed post image/video attachment picker. Uploaded media paths are saved in `posts.media_urls` and rendered in feed cards. Supported formats: JPG, PNG, WEBP, GIF, MP4, WebM; 100 MB per file.
- Reels upload, caption, feed retrieval, and in-app video playback using a new `public.reels` table. Reels accept MP4/WebM videos up to 100 MB.
- Public media uploads are streamed from Android content URIs rather than loading the entire file into memory.
- Storage bucket `public-media` is public for downloads, while upload/update/delete operations are restricted by Storage RLS to the authenticated user's own first-level folder.
- Reels table has RLS enabled: authenticated users can read, and users can insert/update/delete only their own reels.

## Chat features already present
- Private `chat-media` Storage bucket with conversation-member read and sender-folder upload/delete policies.
- Image and MP4/WebM video chat attachments (20 MB limit), signed private URLs, image preview and video playback.
- Typing indicators, realtime message updates, conversation read timestamps and sender-side Seen labels.
- Group and direct chats.

## Existing app features
- Email/password signup and login.
- Home feed, publishing, likes, comments, and pagination.
- Profile editing (username, display name, bio, website).
- Public/private circles, join requests and owner approval/decline.
- Explore people search and in-app notifications.
- Android Keystore token encryption and automatic Supabase access-token refresh.

## Supabase security
- Android client uses only the Supabase publishable key. Never add a service-role or secret key to the app.
- RLS is enabled on public application tables, including the new `reels` table.
- The Security Advisor returned no findings after the latest media migration.
- `public-media` downloads are public by design (profile photos, public posts and Reels). Upload/update/delete are authenticated and scoped to the uploader's UUID folder.
- `chat-media` remains private and is controlled by conversation membership policies.

## Verification status
- Live Supabase media bucket, reels table, RLS and Storage policies were created and queried successfully.
- Supabase Security Advisor returned no findings after these changes.
- Kotlin source changes were made, but APK compilation and Android device testing have not been performed: this environment has no Android SDK or Gradle installation and the supplied project has no Gradle wrapper.
- Upload/playback still requires real-device verification with two signed-in accounts. Reels currently use the standard Android video player controls; a full-screen swipe feed, transcoding, thumbnails, and adaptive streaming are not included.

## Build requirements
Open this folder in Android Studio with JDK 17 and Android SDK 35 installed, sync Gradle, then Build > Build Bundle(s) / APK(s) > Build APK(s).

## v0.8.0 feature work
- Vertical swipe Reels feed with Reel likes and comments.
- Profile visit tracking from Explore profile cards, visitors list, visit deduplication (30-minute window), and repeated-visit alerts (5 visits in 24 hours).
- Profile view tracking and stalker-alert privacy toggles.
- Chat message edit/delete actions using existing sender-only RLS policies.
- Database notification events for follows, post likes/comments, messages, and Reel likes/comments.
- FCM token storage and a Supabase Edge Function (`supabase/functions/send-push`) for sending push notifications through Firebase HTTP v1.

### Push notification setup still required
Push delivery is not live until a Firebase Android app is created and its `google-services.json` is added, Firebase Messaging is wired into the Android app to request notification permission and register refreshed device tokens, the `send-push` Edge Function is deployed, and a Database Webhook is configured for `public.notifications` INSERT events with the `x-webhook-secret` header. Set `FIREBASE_SERVICE_ACCOUNT_JSON` and `PUSH_WEBHOOK_SECRET` as Edge Function secrets. Never put Firebase service-account credentials or Supabase service-role keys in the Android app or source control.

### Validation status
Supabase migrations were applied and the Security Advisor returned no findings. Android compilation and device testing have not been run in this environment; this project archive does not include a Gradle wrapper or Android SDK. Reels video playback/swipe behavior and chat UI therefore still need device verification.

The `send-push` Edge Function has been deployed to the linked Supabase project. It intentionally rejects requests unless the `x-webhook-secret` matches `PUSH_WEBHOOK_SECRET`. The function still requires the Firebase service-account secret and a Database Webhook on `public.notifications` INSERT before any push can be delivered.


## CI verification
A pull-request build was requested to verify the Android debug APK, unit tests, and lint checks.
