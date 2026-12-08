# LINK Android Development Status — v0.8.0

## Implemented in source
- Existing v0.7 authentication, feed, profile editing/media, circles, direct/group chats, typing/read-state, notifications and media uploads retained.
- Reels: vertical swipe pager, like/unlike, comment posting and engagement counts.
- Profile activity: open a public profile from Explore, record a visit, list profile visitors, show visit frequency, and configure profile-view/stalker-alert settings.
- Stalker alert: database trigger creates an in-app notification when the same visitor reaches 5 recorded visits in 24 hours; duplicate visit events are suppressed within 30 minutes.
- Chat: sender can edit or delete their own messages.
- Activity notifications: database triggers create in-app notifications for follows, post likes/comments, messages and Reel likes/comments.
- FCM foundation: device token table, token upsert API and Edge Function source for Firebase HTTP v1 delivery.

## Supabase status
- Feature migrations applied to project `bhpadcnhafutosaiwyuv`.
- RLS enabled on new public tables with owner/actor-specific policies.
- Security Advisor: no findings at last check.
- Performance Advisor still reports pre-existing foreign-key index and RLS-initplan warnings plus some multiple-permissive-policy warnings; these are not silently marked fixed.

## Remaining before production
- Firebase project setup, `google-services.json`, Android Firebase Messaging service/permission/token registration, Edge Function deployment, secrets and notifications Database Webhook are still required for actual push delivery.
- Android Gradle build, APK generation, emulator/device tests, video playback QA, chat multi-device QA and release signing are not performed here.
- The current source uses Explore profile opening as the profile-visit entry point; additional navigation surfaces should call the same visit-tracking method.
- Supabase `send-push` Edge Function source has been deployed (ACTIVE). It is not yet delivering pushes: Firebase service-account and webhook secrets are not configured, the notifications Database Webhook is not created, and Android Firebase token acquisition/notification permission integration still needs the Firebase app configuration file.
