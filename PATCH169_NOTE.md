# Patch169 (includes Patch166 + Patch167 + Patch168)

Brand-gate family fix, found by re-checking Patch168 against the
profile table before build:
- The table's Redmi Note 12 row reports brand "Xiaomi", so
  Patch168's redmi->redmi / poco->poco token mapping could never
  match that profile: a redmi/poco-named method would have stayed
  empty on the very phone it belongs to. Tokens now map to the
  framework family (redmi/poco -> xiaomi, iqoo -> vivo,
  pixel -> google), and the profile brand is normalized the same
  way, so a custom "Redmi"/"Pixel"/"iQOO" brand also matches its
  family's methods. Gate still reads the current profile phone at
  call time; other-brand methods stay empty, as on a real phone
  of the profile brand.

Everything else is Patch168 unchanged: brand-feature gate,
dynamic profile display sizes, diagnostics preview 160,
Patch166 functional delegates and profile-RAM getMemoryInfo,
filtered pending jobs, lifecycle delegates.

Compile/device test: UNVERIFIED in authoring environment (no
JDK/Android SDK). Next proof: build, run the Samsung-profile
clone, and check the new log's full blocked method names and
that Vivo methods stay empty on the Samsung profile.
