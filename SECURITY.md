# Security & Privacy Policy (Summary)

## Privacy Guarantees
- **No SMS upload:** SMS content never leaves the device.
- **No raw SMS storage:** Parsed promo fields are encrypted at rest via Android Keystore AES-256-GCM. Only a SHA-256 hash of the normalized message is retained for deduplication.
- **No network in parser:** `:core-parser` is a pure Kotlin JVM module with zero network permissions.
- **Reproducible trust:** Official `tory.ir` APK releases publish the commit hash, SHA-256 checksum, and CI workflow. Only ad SDK credentials and release signing keys are injected at release build time.

## Vulnerability Reporting
Please open a private security advisory on GitHub or contact the Tory security team instead of filing a public issue with exploit details.

## Non-Negotiables
- Never commit keystores, passwords, API keys, or real ad zone IDs.
- Never add `READ_SMS`, `RECEIVE_SMS`, or `REQUEST_INSTALL_PACKAGES` to `globalStore`.
- Never add hidden VPN tunneling or ad-fraud/geo-spoofing code.
