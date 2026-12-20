# Patch 121 — বড় Manual Clean + বড় Stop বোতাম (tile)

User-approved demo 2026-12-20: clone app tile-এর বাম-উপরে বড় নীল
Manual Clean বোতাম (সবসময় দেখা যাবে), ডান-উপরে বড় লাল Stop
বোতাম (শুধু চলমান app-এ, Patch 114-এরটাই বড় করা)। দুটোই
40dp touch target (আগে Stop ছিল 24dp; 44dp দিলে 360dp
চওড়া ফোনের 4-column tile-এ দুটো বোতাম overlap করে Clean-এর
চাপ Stop-এ পড়তে পারতো — audit-এ ধরা পড়ায় 40dp, tile-এর
padding/margin কমিয়ে জায়গা করা হয়েছে, overlap নেই)।

- Clean চাপলে confirm dialog আসবে (আগে clone Stop করার সতর্কতা),
  তারপর ওই profile/app-এর manual clean (Patch 120-এর পথ):
  শেষ-হওয়া download record + পুরনো cache মোছে, login/chat কখনো না।
- Tile-এর বাকি জায়গায় চাপ দিলে আগের মতোই app খুলবে।
- XP corner label নিচে-বামে সরেছে যাতে Clean বোতামের সঙ্গে না লাগে।
- Running state আগের one-shot snapshot-ই, polling নেই।

কম্পাইল এখানে প্রমাণ হয়নি — GitHub Actions green-ই প্রমাণ।
Phone test: 120-এর উপর uninstall ছাড়া install -> tile-এ দুটো বড়
বোতাম -> বন্ধ app-এ Clean চেপে confirm -> toast -> app খুলে
login/chat ঠিক আছে কিনা -> চলমান app-এ লাল Stop আগের মতো কাজ
করে কিনা।

## Auto-clean বাদ (user নির্দেশ 2026-12-20)
Auto-clean-এর দরকার নেই, ওটা skip হচ্ছিল — তাই এই patch-এ
launch-এর আগের auto rename/clean আর Settings-এর auto-clean
switch দুটোই সরিয়ে দেওয়া হয়েছে। App খোলার সময় এখন কিছুই
clean/rename হবে না। শুধু manual: tile-এর নীল Clean বোতাম আর
Settings-এর manual quarantine/clean/restore বোতাম।
