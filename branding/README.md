# Brand sources

- `bisu-logo.ico`: original BISU seal supplied with this task, preserved here because Android drawable resources do not support hyphenated ICO filenames.
- `../app/src/main/res/drawable/bisu_logo.png`: lossless conversion of that seal, 256 × 256.
- `../app/src/main/res/drawable/univia_logo.png`: existing Univia App application artwork.
- `../app/src/main/res/drawable/univia_launcher_foreground.png` and `mipmap-*/ic_launcher*.webp`: launcher variants derived from the existing Univia App artwork, with Android safe-zone padding.
- `login-design-reference.png`: the user's supplied login design, preserved unchanged.
- `login-glass-detail-reference.png`: the user's follow-up crop emphasizing the campus seal in the backdrop and the frosted card.
- `login-bg.jpg`: original campus entrance photo supplied in the project; `drawable/login_bg.jpg` is the byte-identical Android resource used by the login background and its frosted glass layer. Android resource names require underscores instead of hyphens. Decoding disables density scaling to keep blur work on the original small bitmap.
- `fonts/`: attribution and the SIL Open Font License for the bundled Poppins files from the official Google Fonts repository.

Artwork comes from the project, the user, or the official provider assets credited below; no AI-generated assets were introduced.

- `../app/src/main/res/drawable-nodpi/google_signin_logo.png`: unchanged official multicolor Google G downloaded from `https://developers.google.com/static/identity/images/g-logo.png`. Displayed without tint and with its aspect ratio preserved. Source: [Google sign-in branding assets](https://developers.google.com/identity/branding-guidelines).

Profile and Settings sources (2026-11-05):

- `profile-design-reference.png` and `settings-design-reference.png` are the original user-supplied composition references. They are not generated comps or shipping artwork, and their sample identity content is not production data.
- `../app/src/main/res/drawable-nodpi/profile_campus.png` is the separate user-supplied campus photograph, originally `C:/Users/caybi/AppData/Local/Temp/pasted-image-.png`. Embedded PNG origin metadata records its provenance; encoded image data remains unchanged. The app renders a 90% cover-scale zoom-out with soft edge fill for Profile and Settings, without editing the source pixels.
- [Profile asset manifest](profile-assets.json) records source/asset SHA-256 hashes and use. Verification is retained in `../build/profile-redesign/asset-provenance-check.json`. No AI-generated Profile or Settings asset was introduced.
# Notifications reference

`notifications-design-reference.png` is the user-supplied “Univia Notifications Without Settings Gear” screenshot. It is a layout/style reference only and is not packaged as screen artwork. The notification UI reuses existing native vectors, student materials and the application's logo. Notification thumbnails display the saved HTTPS image URL when present; no reference sample posts, events or thumbnails are added to production.
