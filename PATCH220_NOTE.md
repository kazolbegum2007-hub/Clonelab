# Patch220 (includes Patch166-219)
Login expire: token in log valid 24h, cookie saved line present;
storage was failing (quota DB reset fail, indexeddb prevented,
AwOrigin prefs ENOENT). Fix1: AwOrigin prefs allow Java+native,
pre-create app_webview Default/, cookie+dom storage on before load.
Marker Patch220Fix1.
Fix2 syscall56 log sampling only, block unchanged.
Fix3 performHapticFeedback lifecycle delegate.
Fix4 getCacheQuotaBytes profile quota (was 0).
Fix5 overlay AppOps op24 delegate (user grant still needed).
Fix6 writeFakeFile skip equal content (startup micro-opt).
Skip unsafe/intentional: GPUAUX vendor noise, GMS fonts/chimera/
safebrowsing/safetynet/analytics isolation, DNS/IPv6 real network,
startup stall no single proven cause.
