# SchemaSync Security & Cryptography Guide

**Version:** 2.4.11  
**Author:** NSENGIYUMVA Christophe  
*Copyright © 2026 NSENGIYUMVA Christophe. All rights reserved.*

---

## 1. Enterprise Credential Vault Architecture (Vault V2)

SchemaSync v2.4.11 provides a dual-layer zero-knowledge credential vault designed to safeguard sensitive database connection strings, usernames, and passwords:

1. **OS Keyring Integration (`SecretStore.java`):**
   - **Windows:** Native DPAPI (Data Protection API) hardware/user-bound encryption via JNA (`CryptProtectData` / `CryptUnprotectData`).
   - **macOS:** Native Keychain Services integration via `/usr/bin/security`.
   - **Linux:** Freedesktop Secret Service API via `secret-tool`.
2. **AES-256-GCM Authenticated Encryption (`CryptoUtil.java`):**
   - High-iteration PBKDF2-HMAC-SHA256 key derivation (100,000 rounds).
   - 96-bit unique IV generated per encryption event.
   - 128-bit GCM authentication tag guaranteeing tamper evidence.
   - **Fail-Closed Decryption:** Corrupted or tampered ciphertexts immediately throw explicit exceptions without leaking plaintext or falling back to unencrypted text.

```mermaid
sequenceDiagram
    participant User as Developer / DBA
    participant OS as OS Keyring (DPAPI / Keychain / Secret-Tool)
    participant KDF as PBKDF2-HMAC-SHA256
    participant Cipher as AES-256-GCM
    participant Disk as Encrypted File (.vault / profiles.v2.json)

    alt OS Keyring Available
        OS->>Disk: Hardware/User-Bound Cryptographic Read
        Disk-->>User: Profiles Loaded Seamlessly
    else Master Password Fallback
        User->>KDF: Master Password + Salt (100k rounds)
        KDF->>Cipher: 256-bit Derived Symmetric Key
        Cipher->>Disk: Authenticated Decryption (128-bit Tag Check)
        Disk-->>User: Profiles Loaded into Memory
    end
    Note over User: char[] password buffers wiped immediately with 0x00
```

### Cryptographic Specifications

* **Cipher Algorithm:** `AES/GCM/NoPadding` (256-bit key length).
* **Mode of Operation:** Galois/Counter Mode (GCM), providing both confidentiality and built-in cryptographic authentication (AEAD).
* **Key Derivation Function (KDF):** `PBKDF2WithHmacSHA256`.
* **KDF Iteration Count:** `100,000` rounds to protect against high-performance GPU/ASIC brute-force dictionary attacks.
* **Salt Generation:** 16-byte (128-bit) cryptographically strong pseudo-random salt generated via `java.security.SecureRandom`.
* **Initialization Vector (IV):** 12-byte (96-bit) unique IV generated per encryption event. The IV is prepended to the ciphertext and never reused with the same key.
* **Authentication Tag:** 128-bit GCM authentication tag. Any byte alteration or disk tampering causes immediate decryption failure.

---

## 2. In-Memory Security & Zero-Knowledge Practices

* **Heap String Avoidance:** Master passwords and database passwords are collected using `JPasswordField` and held strictly as character arrays (`char[]`).
* **Memory Wiping:** Once the cryptographic key is derived or the connection is established, arrays are immediately overwritten with zeros:
  ```java
  java.util.Arrays.fill(passwordCharArray, '\0');
  ```
  This prevents plain-text credentials from lingering in Java garbage collection memory or heap dump inspections.
* **Auto-Lock Timeout:** The vault automatically locks after a configurable inactivity threshold, discarding derived keys from memory and requiring re-entry of the Master Password.

---

## 3. Windows 11 Smart App Control (SAC) Compliance

### What is Smart App Control?
Starting with Windows 11 version 22H2, Microsoft introduced **Smart App Control (SAC)**, a kernel-level Code Integrity enforcement feature. When SAC is in Evaluation or Enforced mode:
* Any unsigned executable `.exe` generated locally or downloaded without a costly commercial Extended Validation (EV) code-signing certificate is blocked from executing with:
  ```text
  CreateProcess failed; code 4551.
  An Application Control policy has blocked this file.
  ```

### How SchemaSync Solves Smart App Control 100%
SchemaSync incorporates a dual-mode, trusted runtime architecture:
1. **Digitally Signed Java Runtime:** The Eclipse Adoptium Temurin JRE (and Oracle Java) are **digitally signed by Microsoft-trusted Certificate Authorities** (Eclipse Foundation / Oracle Corporation).
2. **Signed Launcher Execution:** The Windows installer ([`installer.iss`](file:///d:/projects/DBTOOL/installer.iss)) automatically detects the signed `javaw.exe` and configures Start Menu and Desktop shortcuts to launch via:
   ```cmd
   "C:\Program Files\Eclipse Adoptium\jre-21...\bin\javaw.exe" -Duser.timezone=UTC -jar "{app}\SchemaSync.jar"
   ```
3. **AppUserModelID & Taskbar Identity:** Shortcuts register the Windows Application User Model ID (`SchemaSync.DatabaseTool`) and native icon (`app.ico`). To the operating system and user, SchemaSync launches with its distinct window icon, taskbar grouping, and native responsiveness without triggering Smart App Control blocks.

---

## 4. Sensitive Data Masking & Privacy Compliance (GDPR / HIPAA)

When analyzing production databases, dumping data for testing, or sharing query results, SchemaSync prevents data leaks through its **Sensitive Data Masking Studio**:

* **Automated PII Scanning:** Scans schemas for regex and naming patterns matching:
  * Emails (`[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}`)
  * Phone Numbers (International and US formatted phone strings)
  * Credit Card Numbers (13 to 19-digit Luhn-compliant numbers)
  * Real Personal Names and Social Security Numbers
* **Masking Strategies:**
  * **Partial Masking:** Retains domain or trailing digits (`j***e@domain.com`, `****-****-****-1234`).
  * **Full Anonymization:** Replaces real names with randomized pseudonym lists.
  * **Zero Redaction:** Replaces values with static token placeholders (`[REDACTED]`).
* **Compliance:** Fully aligns with **EU GDPR (Article 32 - Security of Processing)** and **US HIPAA Privacy & Security Rules** for data sanitization in staging environments.

---

## 5. SQL Execution Safety & Injection Mitigation

* **Parameterized Queries:** All user-supplied filters and primary key updates in the Browse and Data Operations panels use `PreparedStatement` with typed parameter binding (`setInt`, `setString`, `setTimestamp`), completely eliminating SQL injection risks.
* **Identifier Sanitization:** Table and column names are programmatically escaped according to engine-specific quoting rules (double quotes `"` for PostgreSQL/SQLite/H2, backticks `` ` `` for MySQL, square brackets `[]` for MS Access).
* **Accidental Data Loss Protection:** Destructive actions (`DROP TABLE`, `TRUNCATE`, `DELETE` without `WHERE`) require explicit secondary confirmation dialogs detailing the target table and affected row estimates.

---

## 6. Cryptographically Verified Updates (`ReleaseVerifier.java`)

To prevent supply-chain attacks and man-in-the-middle tampering during in-app auto-updates, SchemaSync v2.4.11 enforces dual-tier verification:

1. **SHA-256 Checksum Validation:** Every downloaded asset is matched against the authoritative SHA-256 hash manifest published with the GitHub release.
2. **ECDSA Digital Signatures:** Update packages are cryptographically signed with an Elliptic Curve Digital Signature Algorithm (ECDSA P-256) private key. `ReleaseVerifier` validates signatures using an embedded public key before initiating execution or restarting the application. Any signature mismatch or hash discrepancy halts the update and warns the user.
