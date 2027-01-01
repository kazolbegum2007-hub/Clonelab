# Patch241 — log __23 রায় ও diagnostic স্তর

Log __23 (Patch240 build) যা প্রমাণ করেছে:

- V6Route/V6Probe/V6FailFast কাজ করেছে (`addr present, no route`,
  fail-fast চালু), তবু 00:51:03-এ নতুন run-এই
  `timeout of 30000ms exceeded` এসেছে। IPv6 একমাত্র কারণ নয়।
- DNS ঠিক আছে: `api.matchu.app` getaddrinfo বারবার IPv4 দিয়েছে,
  DoH off, DnsUdp marker নেই মানে direct UDP/53 পথ ব্যবহার হয়নি।
- Cookie: `/new` page token cookie সেট করে না (design);
  `/customer` page URL token থেকে cookie সেট করেছে
  (`Token saved to cookie from URL`), তারপর token cookie দেখা গেছে।
- Confirmed diagnostic bug: native trace cap (5000/process)
  fopen flood-এ ~57 সেকেন্ডে শেষ; 00:50:20-র পর machat-এর
  সব native marker (connect/DnsUdp/V6) নীরবে suppressed।
  Timeout-এর মুহূর্তের network প্রমাণ তাই হারিয়েছে।
- `errno=115` connect লাইন ok=FAIL দেখাত; ওটা EINPROGRESS,
  non-blocking connect-এর স্বাভাবিক শুরু, fail নয়।

Patch241 (সব log-only, fail-open, আচরণ বদলায় না):

1. `Patch241.CapBypass` — network/diagnostic marker
   (Patch236/237/238/240/241, NativeIO.connect/getaddrinfo)
   main cap-এর বাইরে আলাদা 1000 budget-এ চলবে; cap পূর্ণ হলে
   export-এ এক লাইন প্রমাণ উঠবে।
2. `Patch241.NetSend` / `Patch241.NetRecv` — :443 flow-তে
   প্রথম সফল send/recv বা প্রথম error (byte count শুধু,
   payload কখনো পড়া হয় না), connect থেকে কত ms পরে।
3. `Patch241.NetClose` — flow বন্ধের সময় sent/recv মোট।
   sent>0 recv=0 = server/TLS উত্তর দেয়নি;
   sent=0 = connect শেষ হয়নি/কিছু যায়নি;
   recv>0 = network+TLS ঠিক, hang তার ওপরে।
4. Connected-UDP DNS (peer :53, msg_name নেই) এখন
   Patch240 DnsUdpSend/DnsUdpReply marker-এ ধরা পড়বে।
5. EINPROGRESS connect লাইন এখন ok=OK, value-তে errno=115 থাকবে।

Compile/device UNVERIFIED (host-এ flow logic compile+run যাচাই
করা; Android build হয়নি)।

Test: build করে Mako clone-এ task page খুলে অন্তত ৪০ সেকেন্ড
অপেক্ষা করে export নাও। NetSend/NetRecv/NetClose লাইনগুলোই
বলবে API call TCP, TLS, নাকি তার ওপরে আটকাচ্ছে।
