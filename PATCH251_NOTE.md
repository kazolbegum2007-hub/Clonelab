# Patch251 — bridge-absent root-cause markers (log-only)

Cumulative overlay on Patch250. No workaround, no behavior
change: every marker is log-only / fail-open, values are
never logged (class names, bridge names, categories,
lengths, booleans only).

Markers:
- Patch251.Seq: ctor / setWebViewClient /
  setWebChromeClient / add+removeJavascriptInterface /
  addWebMessageListener / nav:* / pageStarted /
  pageFinished in order with tMs, view class, activity
  class, caller class.
- Patch251.Eval: app evaluateJavascript category
  (length + keyword booleans; our own injects excluded
  from the cap). Script text never logged.
- Patch251.Prompt: onJsPrompt census (dsbridge/gap
  booleans, identifier-shaped method name, lengths).
  Fires only if the app set a WebChromeClient; Seq
  shows whether it ever did.
- Patch251.Override: shouldOverrideUrlLoading scheme
  census (bridgeScheme boolean). URL/query never logged.
- Patch251.Globals: known bridge globals with typeof,
  own window keys matching bridge patterns (names
  only), webkit.messageHandlers names, ready events;
  stages t0-started/t0-finished/+2s/+5s/+10s/reinject
  (timers re-armed on reinject if the started inject
  landed on the previous document).
- Patch251.PluginErr: MissingPluginException / Error
  registering plugin / PlatformException console lines,
  redacted. Absence proves nothing.
- Patch251.Gate: installer category, meta-data key
  names + channel-key boolean, split count, data-dir
  shape, process, activity class.
- Patch251.UaSuffix: shape of UA tokens differing from
  the profile UA (length, char-class pattern, deny
  category, dsbridge/html5plus/uni-app/immersed/
  cordova/channel booleans). Token never logged.
- Patch251.Wml: AndroidX addWebMessageListener hook
  installed / class absent / method absent.
- Patch251.Build: build proof.

Test: build, do not clear clone data, login, open
Task/Income page 30s, reload the page once (or leave
and re-enter), wait 15s, export diagnostics. Reload
evidence: nav:reload or a second pageStarted + fresh
Globals t0.

Third audit round fixes: decisive events (bridge
registration, bridge-scheme overrides, dsbridge/gap
prompts, MissingPlugin lines, keyword evals) have
priority caps so ordinary flood cannot crowd them out;
bridge prompt arguments never reach the generic dialog
marker; schemes are validated tokens only; Gate retries
up to 3 WebViews and Wml class-absent retries up to 8
(all addWebMessageListener overloads hooked); UaSuffix
diffToks is the total count; Globals hits are
relevance-sorted and length-capped.
