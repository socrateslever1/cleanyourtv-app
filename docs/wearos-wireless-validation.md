# Wear OS wireless debugging — validation gate

> **Status (dev branch): disabled.** The Kadb dependency was removed. Kadb 2.1.5 pulls in
> `com.github.Flyfish233:spake2-java:1.1.1`, which is GPL-3.0 (this project is MIT) and is served only
> by JitPack, not Maven Central, so CI could not even resolve it. `WearOsWireless` now reports the
> feature as unavailable. The package policy and the read-only inventory are unaffected. Pairing has to
> be reimplemented on the project's own `:adb` modules (SPAKE2 included) before the gates below apply.

The existing TV TCP/5555 implementation remains unchanged. The watch screen uses the independent Kadb Android 2.1.5 client, with a separately encrypted host identity, for the modern pairing and connection ports. Pairing is explicit; only a successful pairing triggers connection discovery. Diagnostics are read-only.

**Before merge:** resolve and independently verify new dependency checksums in gradle/verification-metadata.xml (including transitive dependencies); do not disable verification or add broad trust exclusions. Review upstream Kadb 2.1.5 pairing's blocking socket setup (no explicit connect/read timeout), shell packet bounds, TLS trust semantics, and Android hidden-API exporter use. Test real Galaxy Watch 7 pairing and re-connection, expired/wrong codes, stale mDNS announcements, hostile endpoints, network loss, cancellation and no TV regression. Do not ship until these gates pass. The dependency is pinned to the Android variant from Maven Central.

Device test: enable developer options and Wireless debugging on the watch, open Pair new device, select the discovered host in CleanYourTV, enter the six-digit code, then verify the actual connection port differs from the pairing port. Close and reopen the app and connect again without re-pairing. Confirm only watch diagnostics are executed and TV setup still works.
