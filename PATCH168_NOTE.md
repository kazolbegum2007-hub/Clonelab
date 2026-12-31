# Patch168 (includes Patch166 + Patch167)

Brand-feature gate: the phone is part of the profile, so answers
follow the PROFILE phone, read at call time, never cached.
- A brand-specific framework method (name carries vivo, samsung/
  knox, xiaomi/miui, oppo/coloros, oneplus/oxygenos, realme,
  huawei/emui, honor, motorola, pixel, nothing, infinix, tecno,
  itel, redmi, poco) delegates ONLY when
  VirtualUserSettings.effectiveBrand() is that brand. On any other
  profile phone it stays fail-closed empty/false -- the answer a
  real phone of the profile brand gives, where the method does
  not exist. Example: isInVivoMultiWindow answers on a Vivo
  profile, empty on a Samsung profile; changing the profile phone
  changes the gate on the next call.
- The method only exists on the proxy interface when the host
  framework defines it, so a matching-brand delegate is the real
  brand-framework answer, not a fabricated value.

Kept from Patch167: dynamic profile display sizes
(getInitialDisplaySize/getBaseDisplaySize/getStableDisplaySize
from effective screen getters), rotation delegates, diagnostics
preview 48 -> 160 (full blocked method names).
Kept from Patch166: hasNavigationBar/getNotificationDelegate/
getVibratorIds/getProfileType delegates, profile-RAM
getMemoryInfo, filtered getAllPendingJobs/getPendingJob,
refContentProvider/addPackageDependency/informActivityCreated
lifecycle delegates.

Known limits: hasNavigationBar/getVibratorIds still answer the
host's functional state (no per-model profile table for them yet);
accessibility lists stay empty on every profile (correct default);
getWindowInsets and other truncated-name methods wait for the
next log's full names.

Compile/device test: UNVERIFIED in authoring environment.
