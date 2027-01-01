# Patch225 (includes Patch166-224)
Split WebView login fix: legacy merge+sweep only when no
clone process running; whole app_webview/cache suffix tree
merged (Cookies+journal/wal set, Network, Local/Session/
IndexedDB LevelDB units), empty-schema virtual replaced,
conflicts keep legacy (Patch225.LegacyKept names/sizes);
clear/uninstall deletes legacy without merging back.
/data/data/<host> own-suffix app_webview alias rewritten
Java+native. Cookie flush on activity pause/stop.
Markers Patch225.* export-visible, names/sizes only.
