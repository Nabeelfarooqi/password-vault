# Password Vault

A password manager with a Java desktop app and a Chrome extension. Logins are encrypted on your computer before they are saved, so the storage, whether AWS DynamoDB or a local file, never holds a readable site, username or password.

[![Checks](https://github.com/Nabeelfarooqi/password-vault/actions/workflows/checks.yml/badge.svg)](https://github.com/Nabeelfarooqi/password-vault/actions/workflows/checks.yml)

![The unlocked vault with three saved logins](docs/vault.png)

## The bug that shaped version 3

The extension talks to the desktop app through a small web server on `127.0.0.1`. Version 2 answered every request and sent `Access-Control-Allow-Origin: *`. Any website could send requests to that address too, so while the vault was unlocked, a page could ask for `/passwords?site=com` and read the replies.

Version 3 closes that hole in layers:

| Layer | What it stops |
| --- | --- |
| A 256-bit pairing code on every request | Anything that isn't your extension |
| Requests from web pages are refused, and no CORS headers are sent | A page reading a reply |
| The `Host` header must be exactly `127.0.0.1:17431` | DNS rebinding |
| Listing logins returns usernames only | Handing out passwords nobody asked for |
| A password is released for one login, and only to its own domain over HTTPS | Lookalikes such as `github.com.evil.example` |
| Buttons live in a closed shadow root and ignore scripted clicks | A page pressing "fill" for you |

[The browser test](browser-test/extension.test.mjs) loads the extension in Chromium and runs the attack against it on every push.

## How it works

```mermaid
flowchart LR
    page[Web page] -. no access .-x api
    content[Extension on the page] -->|usernames, one chosen password| worker[Extension background]
    worker -->|pairing code| api[Local API 127.0.0.1]
    api --> app[Desktop app: encrypts and decrypts]
    app -->|ciphertext only| store[(DynamoDB or local file)]
```

- **Encryption.** A random 256-bit key encrypts each login with AES-256-GCM. Your master password never leaves the app. PBKDF2 (600,000 rounds of HMAC-SHA256) turns it into a second key that protects the first one, so unlocking stays quick with many logins.
- **Tamper detection.** Each record's ID is authenticated with its ciphertext. If someone with access to the storage edits a record, or swaps two of them, the vault refuses to open.
- **Lockouts.** After five wrong master passwords, each further miss doubles the wait. The vault locks after five idle minutes, and copied passwords leave the clipboard after 30 seconds.
- **AWS permissions.** The app needs `GetItem`, `PutItem`, `DeleteItem` and `Scan` on one table, and nothing else.

## Run it

You need JDK 21 and Maven. AWS is optional.

```bash
git clone https://github.com/Nabeelfarooqi/password-vault.git
cd password-vault
mvn javafx:run
```

Without AWS credentials on the computer, the vault is saved in `~/.password-vault`.

**Add the Chrome extension.** Open `chrome://extensions`, turn on Developer mode, choose **Load unpacked** and pick the `browser-extension` folder. In the desktop app choose **Connect Browser**, then paste the code into the extension.

**Use DynamoDB.** Create a table named `PasswordVault` with a string partition key named `id`, and put credentials limited to the four actions above in `~/.aws/credentials`. The app then uses AWS by default.

| Setting (environment variable) | Default |
| --- | --- |
| `VAULT_STORE` | `aws` if AWS credentials exist, otherwise `local` |
| `VAULT_AWS_REGION`, `VAULT_AWS_TABLE` | `us-east-2`, `PasswordVault` |
| `VAULT_HOME` | `~/.password-vault` |

**Upgrading from version 2.** Unlock with your usual master password. The app saves an encrypted backup in `~/.password-vault`, then rewrites each login in the new format. An interrupted upgrade picks up where it stopped. Reload the extension and connect it once.

## Tests

```bash
mvn verify                                          # encryption, storage, upgrade and API attack tests
npm --prefix browser-test ci && npm --prefix browser-test test   # the extension in Chromium
```

GitHub also starts the real desktop app, creates a vault, saves logins and checks that the file on disk is unreadable.

## Known limits

- Malware running under your account can read an unlocked vault's memory. No password manager on the same computer fully prevents that.
- Java strings can't be wiped on demand, so decrypted passwords can stay in memory for a while after locking.
- A forgotten master password can't be recovered.
- This is a personal project and has had no independent security audit.

## History

Version 1 was a Java Swing app with a plain SQLite file. Version 2 added encryption, DynamoDB, JavaFX and the extension. Version 3 fixed the local API, encrypted site names and usernames, and added the tests.
