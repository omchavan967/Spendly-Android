[README.md](https://github.com/user-attachments/files/36311042/README.md)
# Spendly for Android

A private expense tracker for Indian bank accounts. It reads your bank and UPI SMS, sorts them into categories, tracks budgets and shows where your money goes. **All data stays on your phone.**

## Install the APK

1. Copy **`Spendly.apk`** (in this folder) to your Android phone. You can use a USB cable, or upload it to your own Google Drive and download it on the phone.
2. Open the file on the phone. Android will ask you to allow installs from that app (Files, Chrome or Drive). Allow it for this install only.
3. Tap **Install**. If Google Play Protect says the app is unknown, choose **More details ▸ Install anyway**. It's flagged only because the app isn't from the Play Store.
4. Open Spendly and follow the 3 welcome screens. Allow SMS access if you want it to import your bank messages automatically.

You need Android 8.0 or newer.

**If the SMS permission switch is greyed out:** some newer Android versions restrict SMS access for apps installed from a file. Go to **Settings ▸ Apps ▸ Spendly**, tap the **⋮** menu in the top-right corner, choose **Allow restricted settings**, and try again.

## How your data is protected

| Protection | What it means |
|---|---|
| **No internet permission** | The app manifest doesn't request `android.permission.INTERNET`, so Android blocks every network connection. Nothing can be uploaded, and there are no ads, trackers or analytics. |
| **Encrypted storage** | Everything is saved in one file in the app's private storage, encrypted with AES-256-GCM. The key is created inside the Android Keystore and can't be extracted, so a copy of the file is unreadable. |
| **No cloud backup** | Android backup and device-to-device transfer are turned off, so your data never goes to Google Drive. |
| **App lock** | Optional. Unlock with fingerprint, face, or your phone's PIN/pattern. The app re-locks after 30 seconds in the background. |
| **Screen protection** | Screenshots, screen recording and the recent-apps preview are blocked by default (Settings ▸ Hide app content). |
| **Only bank SMS are read** | Only messages from business sender IDs (like `VM-HDFCBK`) are processed. Messages from phone numbers, meaning your personal chats, are skipped. OTPs, offers and reminders are never stored. |
| **Nothing sensitive is kept** | No passwords, UPI PINs, CVVs or card numbers. Only the last 4 account digits that appear in bank messages are stored. |
| **Private notifications** | The lock screen shows only "New transaction logged" or "Budget update", never amounts or merchants. |

**Exports are your responsibility:** CSV and JSON backups you choose to save are plain files. Keep them private and delete them when you're done.

**Uninstalling or "Delete all data" erases everything permanently.** Make a backup first (Settings ▸ Back up) if you want to keep your history.

## Features

- **Real-time SMS sync (on by default):** new bank SMS are logged the moment they arrive. As a safety net, Spendly also catches up on anything it missed whenever you open it and about every 15 minutes in the background. You can also scan the last 1, 3, 6 or 12 months of your inbox.
  - If new payments don't appear, your phone's battery saver is probably stopping Spendly. Open Spendly's app info, set Battery to **Unrestricted** (or "No restrictions"), and turn on **Autostart** if your phone has it (Xiaomi, Redmi, POCO, Oppo, Vivo and Realme usually do).
- **15 banks and 5 UPI apps:** HDFC, ICICI, SBI, Axis, Kotak, IndusInd, Yes, IDFC FIRST, Bank of Baroda, PNB, Canara, Union, Federal, RBL and AU, plus Google Pay, PhonePe, Paytm, Amazon Pay and BHIM.
- **Understands each message:**
  - Spending, income, refunds, ATM withdrawals, credit-card bill payments and transfers.
  - Failed, pending and reversed payments are kept out of totals.
  - A refund is linked to its original purchase.
  - Money moved between two of your own accounts counts as a transfer, not as spending.
- **Merchant names cleaned up:** for example, "AMZN Mktp" becomes "Amazon".
- **Automatic categories with your own keyword rules:** 23 categories. When you change a transaction's category, Spendly turns it into a rule. Every past and future payment whose merchant or SMS contains that keyword goes to the same category, whether it's a shop name like "swiggy" or a person's UPI ID like "rahulsharma". Your rules always beat the automatic categories. Manage them in **Settings ▸ Category rules**.
- **Duplicate detection:** catches the same payment arriving by SMS and in a CSV. Uncertain ones go to the **Review** queue.
- **Recurring payments:** subscriptions, rent and EMIs are detected, with an estimated monthly total.
- **Budgets:** set an overall monthly budget or per-category budgets, with notifications at 50, 75, 80, 90 or 100%.
- **Insights:**
  - Charts: daily, weekly and 6-month spending, plus a category breakdown.
  - Top merchants for the month.
  - A comparison with the same point last month.
- **Other ways to add transactions:** paste a message, import a bank-statement CSV (you choose which column is which), or enter one by hand.
- **Export:** CSV for spreadsheets, and a JSON backup you can restore later.

## Build it yourself

### Option A: Android Studio (easiest)
1. Install [Android Studio](https://developer.android.com/studio).
2. Open the `Spendly-Android` folder.
3. Connect your phone with USB debugging on, then press **Run**.

### Option B: Docker (how the included APK was built)
```powershell
docker build -t spendly-android-build tools
docker run --rm -v "${PWD}:/project" -w /project spendly-android-build gradle assembleRelease
```
The APK is written to `app/build/outputs/apk/release/app-release.apk`.

Run the unit tests (67 logic tests plus 16 screen renders):
```powershell
docker run --rm -v "${PWD}:/project" -w /project spendly-android-build gradle testDebugUnitTest
```

### Signing key: keep it safe
The release APK is signed with `keystore/spendly-release.jks`. Its password is in `keystore.properties`.

- **Back up both files.** Android only installs an update over an existing install if the update is signed with the same key. Without them, you'd have to uninstall, losing your data, before installing a new version.
- Never share them or commit them to Git. They are already listed in `.gitignore`.
- If `keystore.properties` is missing, the build signs with the Android debug key instead.

Debug builds install as a separate app (`com.spendly.app.debug`) with a **Load sample data** option under Settings ▸ Developer. Release builds never include sample data.

## Screen previews

`app/src/test/snapshots/images/` holds rendered screenshots of every main screen (light, dark and a narrow 360dp phone), made with Paparazzi, a test-only library that is not part of the app. Re-render them after UI changes:
```powershell
docker run --rm -v "${PWD}:/project" -w /project spendly-android-build gradle recordPaparazziDebug
```

## Project layout

```
app/src/main/java/com/spendly/
  core/            Parser: amounts, dates, banks, merchants, categories,
                   duplicate, recurring and transfer detection, CSV import (pure Kotlin)
  app/data/        Ledger rules, analytics, budget alerts, encrypted store, JSON
  app/sms/         Inbox reader and new-SMS receiver
  app/ui/          Jetpack Compose screens
app/src/test/      Unit tests for the parser and ledger rules
```

**Adding a bank:** add an `InstitutionTemplate` to `BankRegistry.DEFAULT_TEMPLATES` with its name, the names used in message text, and its SMS sender IDs.

**Adding a merchant:** add a `MerchantRule` to `MerchantNormalizer.DEFAULT_RULES`.

## Limitations

- Parsing is rule-based. Unusual message formats may be missed or land in Review. Paste such a message to see how Spendly reads it.
- SMS access works only for messages stored on this phone. Messages you've deleted, or ones on another phone, can't be imported. Use a CSV statement for older history.
- Spendly isn't on the Play Store. Google only allows SMS-reading apps there in narrow cases, so it's meant to be installed from the APK.
- PDF statements and screenshots aren't supported on Android, because OCR would need an extra library. Download a CSV statement from net banking instead.
