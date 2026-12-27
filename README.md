# Elena Caller

Caller ID for Android 10+. When a number that is not in your contacts rings, a card shows who it may be.

A caller is looked up in this order:

1. Names you saved in the app, then your phone contacts
2. `app/src/main/assets/directory.json` - listed Malaysian organisations, plus a `spam` list. Edit this file on GitHub and phones pick it up; no new build needed
3. Google Places business lookup (off until you add your own API key in Settings; the calling number is sent to Google)
4. If nothing matches: area or country, line type, and how often the number called before

Names, notes and spam marks stay on the phone. The app never uploads contacts. Use Export / Import in Settings to share saved names with another phone.

Caller numbers can be faked, so a matching bank name is not proof that the bank is calling.

Direct APK: https://github.com/shadowakira88-lgtm/elenacaller/releases/latest/download/ElenaCaller.apk
