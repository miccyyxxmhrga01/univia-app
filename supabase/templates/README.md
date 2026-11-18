# UNIVIA authentication emails

All six Supabase authentication templates use the supplied navy/blue UNIVIA
design, with inline styles and solid-color fallbacks for email clients.

| Supabase template | HTML file | Subject | Action |
| --- | --- | --- | --- |
| Confirm signup | [confirmation-code.html](confirmation-code.html) | Your UNIVIA verification code | Enter `{{ .Token }}` in Univia |
| Invite user | [invite-user.html](invite-user.html) | You're invited to UNIVIA | Accept `{{ .ConfirmationURL }}` |
| Magic link or OTP | [magic-link.html](magic-link.html) | Your UNIVIA sign-in link | Sign in with `{{ .ConfirmationURL }}` |
| Change email address | [email-change.html](email-change.html) | Confirm your UNIVIA email change | Confirm `{{ .ConfirmationURL }}`; display `{{ .NewEmail }}` |
| Reset password | [reset-password.html](reset-password.html) | Reset your UNIVIA password | Open `{{ .ConfirmationURL }}` on the requesting phone |
| Reauthentication | [reauthentication.html](reauthentication.html) | Confirm your UNIVIA identity | Enter `{{ .Token }}` on the requesting screen |

## Save in the hosted project

For project `cwruxuwcoxldpyseavbb`, open Authentication > Email Templates.
Paste each file's entire HTML into the corresponding template, set its subject
from the table, and save each one. Supabase's shared "Magic link or OTP" template
is configured here to send a magic link. Signup has its own numeric-code template.

The six templates are configured in `supabase/config.toml` for local development.
Editing this file does not update the hosted project. The hosted templates have
not been read back or updated by this work: the Supabase connector's OAuth
refresh failed and browser access could not initialize on 2026-11-05. An earlier
signup-template save was user-reported on 2026-11-04; the HTML later supplied in
chat still used a confirmation link. Use the numeric-code file above for signup.

Prepare a copyable bundle and a Management API payload locally with:

```powershell
python supabase/scripts/prepare-email-templates.py
```

This checks the six mappings, HTML and placeholders, then writes previews,
`auth-email-templates.json`, and `univia-auth-email-templates.zip` under
`build/supabase-email-templates/`. It makes no network requests, sends no email,
and changes no hosted settings. The JSON contains only the twelve subject/content
fields for the six templates; it contains no credentials or SMTP settings.

## Apply all six through the Management API

The authenticated uploader is `supabase/scripts/apply-email-templates.py`.
It is pinned to project `cwruxuwcoxldpyseavbb`, backs up the current template
fields, writes only the twelve subject/content fields, and reads them back to
verify the saved result. It sends no mail and does not change SMTP credentials,
redirects, confirmation policy or expiration settings. If available, it reports
the hosted Email OTP expiration after verification.

Use a scoped Management API personal access token for this project with
Auth Config and Project Settings read-write permissions, as required by the
[Supabase permission reference](https://supabase.com/docs/guides/platform/personal-access-tokens#permission-scopes).
Keep the token out of chat and source files. The script reads
`SUPABASE_ACCESS_TOKEN`, or prompts for the token without echoing it when run
interactively in your local terminal.

```powershell
# Validate locally without credentials or network access.
python supabase/scripts/apply-email-templates.py --local-check
# Read hosted settings and report differences, without changing them.
python supabase/scripts/apply-email-templates.py
# Save all six, then verify the saved subjects and HTML bodies.
python supabase/scripts/apply-email-templates.py --apply
```

Template-only backups and verification receipts are saved under
`build/supabase-email-templates/hosted/`; full Auth settings and credentials are
never written there. A failed write or verification is not retried automatically:
inspect the hosted result before repeating the command.

## Codes, links and expiration

Keep email confirmation enabled and custom SMTP configured. Supabase owns code
generation, expiry, rate limits and one-time use. The templates explain expiration
without promising a duration that could differ from the project's Email OTP
expiration setting. Editing HTML does not set or change that duration.

Signup codes use `{{ .Token }}` as visible text, never as a link. The Android
field accepts the configured 6- to 10-digit code and preserves leading zeros.
Do not use `{{ .TokenHash }}` as the visible code.

Password reset retains `{{ .ConfirmationURL }}` for the existing same-phone
PKCE flow. Keep `univia://auth/callback**` in the hosted redirect allowlist.
Do not replace recovery with a numeric-code email without implementing the
corresponding recovery-code flow in the app.

Email change uses the Supabase-generated URL unchanged and displays the requested
`{{ .NewEmail }}`. Its wording works whether confirmation is required from one
inbox or both; it does not weaken secure email change. Reauthentication shows a
code, without assuming a fixed digit count.

These email templates do not add app screens or enable additional login methods.
The current Android app supports password signup with email-code verification and
password recovery with a PKCE link. Invitations, passwordless sign-in, email change
and reauthentication need their corresponding client/admin flows before being
offered in the app. In particular, changing an email template does not bypass the
Student signup requirement for a matching BISU address and Student ID.

## Verification

Local preparation validates template structure, placeholders and config mapping.
Browser renders use fixture codes, email addresses and links; these are previews,
not sent messages. Actual inbox delivery, link redemption, successful code entry
and one-time/expiry behavior still need controlled live tests after saving the
hosted templates. An already confirmed account should sign in with its existing
email and password rather than reuse an old signup confirmation.

References: [Supabase email templates](https://supabase.com/docs/guides/auth/auth-email-templates),
[local template configuration](https://supabase.com/docs/guides/local-development/customizing-email-templates),
[email OTP expiration](https://supabase.com/docs/guides/auth/auth-email-passwordless).
