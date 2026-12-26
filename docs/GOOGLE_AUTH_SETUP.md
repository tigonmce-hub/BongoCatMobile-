# Google authentication setup — Bombi Cat Mobile 4.2

The Android client now uses Supabase Auth OAuth with PKCE and returns to:

`bombi://auth/callback`

The beta remains private. A Google identity must first be linked from an already-authorized Bombi account; Google sign-in does not create public beta accounts.

## Supabase Auth

1. Open the Bombi project in Supabase Dashboard.
2. Go to **Authentication → Providers → Google** and enable Google.
3. Enter the Google OAuth Client ID and Client Secret directly in Supabase. Do not put the Client Secret in the Android app or source repository.
4. In the Supabase Auth URL configuration, add this redirect URL:

   `bombi://auth/callback`

## Google Cloud OAuth client

Add this authorized redirect URI to the Google OAuth client:

`https://bezpwrwxbfooujnzpnhc.supabase.co/auth/v1/callback`

## Account linking flow

1. The tester signs in using their existing authorized Bombi username and password.
2. In **Perfil**, they select **Vincular conta Google**.
3. The app completes the PKCE flow and links the Google identity to that existing beta account.
4. On later launches, **Continuar com Google** authenticates only if that identity is already linked to an active beta account.

The database mapping table is `public.bombi_beta_google_links`. RLS is enabled and access is restricted to the Edge Function's service role. The app never stores the Google access token after the link/login request.
