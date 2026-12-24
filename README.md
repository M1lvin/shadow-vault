# Shadow Vault

Shadow Vault is a desktop password manager for one Windows user. It stores logins and private notes locally. Shadow Map shows which accounts depend on another account for sign-in or recovery.

**Egembergenov Dastan, SE**

Java Programming Language, Fall 2026

[Download for Windows x64](https://github.com/M1lvin/shadow-vault/releases/tag/v1.6.0) · [Watch the narrated demo (6 min 46 s)](https://drive.google.com/file/d/1zJJMmhB2APzLqL9qiEh7nimhDcFE4mkL/view?usp=drivesdk) · [Illustrated user guide](docs/capstone/Shadow-Vault-User-Guide.pdf)

[Chapter timings and script](docs/capstone/Screencast.md) · [Project overview](docs/capstone/Project-Overview.pdf) · [AI use log](AI_LOG.md) · [Russian reference](README.ru.md)

![Shadow Map shows accounts affected by losing access to a fictional mailbox](docs/screenshots/shadow-impact.png)

## Which version should I run?

- **[Capstone 1.6.0](https://github.com/M1lvin/shadow-vault/releases/tag/v1.6.0)** is the Windows build shown in the video. It includes the updated Shadow Map, dashboard and Black Glass interface. Only the master password can unlock this edition. Run the commands below with `-Pcapstone` to reproduce it.
- **Personal 1.6.0** is the default development build. It also supports optional device links with a PIN. Enrollment saves an encrypted key envelope outside SQLite. Capstone disables the enrollment and unlock paths, including for existing links. Keep the master password available.
- **[GitHub Release v1.0.0](https://github.com/M1lvin/shadow-vault/releases/tag/v1.0.0)** is the earlier public Windows installer with its checksum. It predates Shadow Map and the current interface. It cannot open a database upgraded by saving a map link. Keep an independent backup before upgrading. Do not use the old installer to demonstrate the new features.

## Install and try the app

Download the [Capstone installer](https://github.com/M1lvin/shadow-vault/releases/download/v1.6.0/SHADOW-VAULT-1.6.0.exe) and its [SHA-256 file](https://github.com/M1lvin/shadow-vault/releases/download/v1.6.0/SHADOW-VAULT-1.6.0.exe.sha256). Run the command below in the download folder and compare the hash with the checksum before installation.

```powershell
Get-FileHash -Algorithm SHA256 -LiteralPath '.\SHADOW-VAULT-1.6.0.exe'
```

The installer is unsigned. It includes Java and creates Start menu and desktop shortcuts. Back up your vault and close older versions before upgrading.

1. Launch the app and create an owner with a username and a unique master password of at least eight characters. Sign in, choose a theme and follow the tour.
2. Open **All items** to create, inspect, edit or delete a login. Search by title or website. Create secure notes and organize both kinds of record with favorites and categories.
3. **Generator** creates a password draft. **Security center** identifies weak or reused passwords locally. **Dashboard** summarizes the vault. Add, move or hide blocks in **Settings**.
4. In **Shadow Map**, choose **Try demo** and select **Simulate loss**. To map your own logins, add a link from the provider to a dependent account. The first link upgrades the database to schema version 2.
5. Use **Backup & restore** to create a separate file. Confirm the filename and date before replacing the vault. After a restore, sign in with the credentials from the backup. The app saves a local `before-restore-*.db` copy first. A backup cannot recover a forgotten master password.
6. Press **Ctrl+L** to lock the vault. The app discards unsaved drafts. To uninstall, use Windows Settings under Apps. Uninstalling leaves the database in the Windows profile.

![Dashboard and local password summary](docs/screenshots/glass-dashboard.png)

## Build and run

Use a full JDK 25, a graphical desktop and the committed Maven Wrapper. Maven downloads JavaFX 25 and the SQLite JDBC driver on the first build. The tests use disposable profiles and real password derivation settings. On Windows, run these commands from the repository root.

```powershell
.\mvnw.cmd -Pcapstone clean verify
.\mvnw.cmd -Pcapstone javafx:run
```

On Unix use `./mvnw -Pcapstone clean verify` and `./mvnw -Pcapstone javafx:run`. Omit `-Pcapstone` to test or run Personal. Use a clean build when changing editions. Never use your real vault for a demonstration or restore test.

## Build the Windows installer

Use PowerShell 7, a redistributable OpenJDK 25 x64 with jpackage and WiX. The tested tools are Temurin 25.0.5.1+2 and WiX 3.14.1. Replace the paths with your local installations. Choose a fresh output folder each time.

```powershell
$env:JAVA_HOME = 'C:\Tools\jdk-25.0.5.1+2'
.\mvnw.cmd -Pcapstone clean verify
.\scripts\package-windows.ps1 -Capstone -WixHome 'C:\Tools\wix314' -OutputDirectory 'dist/capstone-1.6.0'
Get-FileHash -Algorithm SHA256 -LiteralPath '.\dist\capstone-1.6.0\SHADOW VAULT-1.6.0.exe'
```

The packaging script checks the edition in the JAR before bundling Java. A separate Windows user account with no previous Shadow Vault installation or shortcuts is suitable for the following automated installation test. It installs and removes the test app twice. The database lives under a temporary home folder.

```powershell
.\scripts\test-windows-installer.ps1 -Installer '.\dist\capstone-1.6.0\SHADOW VAULT-1.6.0.exe' -ExpectedEdition capstone
```

For the separate clean-machine check, install the EXE on Windows without a JDK or JRE, create a fictional account, close and reopen the app, verify the record and uninstall.

## Storage and security

The Windows database lives at `%USERPROFILE%\.shadowvault\vault.db`. FXML controllers delegate work to services. Database access objects use JDBC parameters and encrypt private fields. SQLite enables foreign keys on each connection. The item list uses a LEFT JOIN so items remain visible after a category disappears.

| Table | Purpose and key columns |
|---|---|
| users | One owner. Username, salted PBKDF2 verifier, separate key salt, iteration counts, failure counter and lock deadline. |
| categories | Unique name and optional description for each numeric category ID. |
| vault_entries | UUID, login or note type, title, website, dates, encrypted login, password and note, format version. Deleting a category sets category_id to NULL. |
| activity_log | An owner ID references users. The app records account creation with a timestamp. |
| account_links | The first link creates this table. Each row contains a UUID, encrypted link and format version. The link contains the provider, dependent account and access type. |

The Capstone session derives its AES key from the password and a separate random salt. Logout clears the application’s key buffer. AES-GCM uses a fresh IV for each protected value. Titles, website addresses, category metadata and dates remain readable. Clipboard clearing is conditional and cannot remove Windows clipboard history. The backup contains the encrypted fields and readable metadata. Store copies carefully.

[Implementation](src/main/java/kg/ecla/shadowvault) · [FXML views](src/main/resources/kg/ecla/shadowvault/fxml) · [Tests](src/test/java/kg/ecla/shadowvault) · [Test record](TESTING.md) · [Security notes](SECURITY.md) · [License](LICENSE)
