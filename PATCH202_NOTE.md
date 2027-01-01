# Patch202 (includes Patch166-201) - fixes 1-7, distinct markers
Fix1 Patch202Fix1.PropDeny: Java SystemProperties get via
fakeSystemProperty, deny-list unknown keys empty.
Fix2 Patch202Fix2.MediaBlocked: unrecorded media pass
removed; recorded picker_get_content passes (log __31).
Fix3 Patch202Fix3.HostThread: IOCore host-thread registry
by identity, name spoof closed, LiveTrace registered.
Fix4 Patch202Fix4.BrandMethod: brand token must be whole
camelCase segment.
Fix5 Patch202Fix5.Feature/FeatureList: direct AIDL
hasSystemFeature/getSystemAvailableFeatures profile filter.
Fix6 Patch202Fix6.GatePassed: CRITICAL_IF_PRESENT expanded
(activity/appops/notification/permission/window/autofill,
evidenced OK log __31).
Fix7 Patch202Fix7.ClientHints + CRITICAL fake.WebView.uaGuard:
metadata failure records FAILED, gate blocks.
Checklist per fix: anchor unique, new names once, brace
balance 0. Compile/device UNVERIFIED.
