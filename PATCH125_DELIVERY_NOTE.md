# Patch 125 — নিরাপদ subset: query, telephony getter, battery/RAM, GNSS, audit label

সতর্কতা মেনে শুধু নিরাপদ অংশ করা হয়েছে। Mako/Task/call/login ভাঙার ঝুঁকি আছে এমন item বাদ (নিচে NOT_DONE)।

## যা হয়েছে
- A Query: queryIntentActivities/Services/ContentProviders hook। Explicit clone = virtual, explicit allowlist (system/open/WebView/GMS-ish/host pass-through) = host, বাকি empty (host package-ও লুকানো)। Implicit MAIN/LAUNCHER = virtual-only; অন্য implicit = virtual + host SYSTEM handler (browser/dialer/documents/share থাকবে, user app লুকানো, GMS merge বাদ)। Pre-bind pass-through, কখনো null না। Service implicit activities bug fix, AIDL-এ queryIntentContentProviders সবার শেষে, client wrapper never-null। Raw transact (শুধু IPackageManagerProxy): reflection transaction code, post-bind empty slice, অজানা/fail হলে super fail-open + marker।
- B Telephony: registry listenWithEventList package replace। Getter scrub: ServiceState operator/roaming + toString fake summary, CellIdentity MCC/MNC/alpha, TelephonyDisplayInfo type sync fake-এর সঙ্গে, ApnSetting generic APN/operator/empty credential, PreciseDataConnectionState getApnSetting reflection থাকলে। প্রতি hook আলাদা install marker, absent/final skip, fail-closed empty/profile, guest-এ throw না।
- Android ID: settings dump/multi-name/uri single copy-filter MatrixCursor (android_id/device_name replace, বাকি row preserved, copy fail = empty + marker); telephony carriers/siminfo numeric/mcc/mnc/name/apn/user/password/mmsc/iccid/number (+imsi) profile/generic। Single ordinary settings untouched।
- Attestation: ro.product.*_for_attestation base + partition variant profile mapping, plain suffix-এর আগে resolve। ro.build.product যোগ।
- C Battery/RAM: level mid-band 40–70 (seed+clock), plugged real, status derived, voltage/temp/Li-ion/health plausible; intent scrub RegisterReceiver return + InnerReceiverDelegate copy-তে। BatteryManager capacity/status একই, charge/current/energy MIN, isCharging real plugged থেকে, charge time -1। Profile load-এর আগে real pass। RAM total meminfo formula হুবহু, avail ratio scaled, lowMemory real, unknown model skip।
- LinkProperties: domains/httpProxy/tcpBufferSizes/privateDns/nat64/captivePortal null (প্রতি field আলাদা try), MTU real-এর উপরে না (1500 শুধু real >1500/0 হলে), synthetic mirror, Patch111 getter-এ domains/proxy/privateDns/nat64/mtu (+tcp/captive)। DNS order untouched।
- GNSS: fake OFF = real delegate (আগের swallow bug fix), fake ON = measurements/nav/NMEA/status register+unregister swallow সঠিক return type-এ, year/capabilities fake-on 0/empty-null।
- D Audit label শুধু: DNS early REAL, loaded BY_DESIGN dns=real+gw, routes BY_DESIGN, getLinkProperties/DhcpInfo classifier BY_DESIGN (mixed) / leak REAL, no-redirect REAL, GAID/FID served PROFILE + install UNVERIFIED, sensor fallback REAL, persona summary derived-only count + DNS line, dedup key-তে profileLoaded। Served value বদলায়নি label অংশে।

## NOT_DONE / বাদ
- asBinder change বাদ (parcel risk)।
- Call state, signal strength, cell subclass id (LAC/CID/PCI/TAC), sync cell gate ছোঁয়া হয়নি।
- SKU property বাদ (profile source নেই); ro.build.product করা হয়েছে।
- Heap/memoryClass ছোঁয়া হয়নি।

## Marker
Diagnostics/LiveTrace-এ `Patch125.*.c<count>` line (প্রথমবার, তারপর 10/50/100/500/1000...), source PROFILE/FAKE/REAL/BY_DESIGN/EMPTY। Query/GNSS/battery/RAM/link/telephony/provider সব পথে marker আছে।

## Audit blocker fix (একই Patch 125)
- B1 Provider projection parse: query args Uri-এর পর থেকে parse (projection / selection / selectionArgs / sortOrder, Bundle variant সহ) — projection আর selection name-এ মেশে না। Sensitive single/multi/dump (projection name,value সহ)/uri single সব filtered; value-only cursor-এ selection-এ sensitive নাম থাকলে value replace, নাম ম্যাপ করা না গেলে (value-only dump/multi) empty cursor + `Provider.settingsCopyFailClosed` marker, real cursor কখনো না। Siminfo `icc_id`/`mcc_string`/`mnc_string` যোগ, string column-এ mnc-র leading zero থাকে (type keep)।
- B2 Raw transact reply: slice-এর আগে AIDL presence `writeInt(1)`।
- Marker count key bounded (detail cap + overflow counter)।
- B1 বাকি duplicate/alias/masquerade/OR: projection entry হুবহু `_id`/`name`/`value` (case-insensitive, duplicate ছাড়া) হলেই trusted — sensitive row-তে সব value-bearing column replace, `_id`/`name` থাকে। Duplicate/alias/expression/`*` untrusted: exact `name` entry দিয়ে sensitive row চেনা গেলে সব column scrub, forced single sensitive হলে সব column-এ fake, exact `name` entry না থাকলে (dump/multi `value AS name`, `value AS _id`, `*`) fail-closed empty cursor + marker, real cursor কখনো না; cursor column projection-এর সঙ্গে না মিললেও একই নিয়ম। Selection proven positive name-only (`name = ?`/`name = 'literal'`/`name IN (...)`, OR/NOT/LIKE/range ছাড়া) না হলে default copy-filter — `name=? OR 1=1` ordinary arg দিয়েও আর passthrough না। Proven ordinary selection আর ordinary uri-single (`content://settings/global/wifi_on`, `[value]` সহ) untouched passthrough। Stub harness-এ আগের case সহ duplicate/alias/masquerade/OR/ordinary-uri মিলিয়ে 74/74 pass; পুরো Android compile এখানে প্রমাণ হয়নি, GitHub Actions green-ই প্রমাণ।

## Phone test
1. GitHub Actions green কিনা আগে দেখো (এখানে compile প্রমাণ হয়নি)।
2. Install over আগের version (uninstall না) → Mako খোলা, login টিকে আছে কিনা।
3. Task (H5 load) → Claude WebView/login page।
4. একটা call (video আসে কিনা, immediate re-call)।
5. Share/browser খোলে কিনা (implicit system handler), launcher list-এ শুধু clone কিনা।
6. Diagnostics export: Patch125 marker, Query.explicitDeny/implicitMerge, Battery, Gnss, GAID/FID served PROFILE কিনা দেখো।

Compile এখানে প্রমাণ হয়নি; GitHub Actions green-ই প্রমাণ।
