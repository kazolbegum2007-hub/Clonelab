# Patch252 — webview_flutter channel root-cause markers (log-only)

Cumulative overlay on Patch251. No workaround intended:
markers are log-only and fail-open (a marker failure is
caught and the original call proceeds). The markers are
designed to avoid logging secret values — validated
class/method/channel names, categories, lengths/buckets,
booleans, known-position instance ids and exception
classes. That is a design aim, not a proof: generic
console text passes a heuristic redactor (limits below),
caps can drop lines, and absence of a marker proves
little on its own.

Markers (via HookAudit, dedup allowlist Patch252.*,
decisive events mostly on separate cap budgets):
- Patch252.HookInstall: per target class hooked methods /
  absent / present-abstract-unhookable / err class.
  Targets: webview_flutter pigeon HostApiImpl classes
  (WebView/JavaScriptChannel/WebSettings/WebViewClient/
  WebChromeClient/CookieManager/InstanceManager),
  JavaScriptChannel, old FlutterWebView, WebViewFlutterPlugin,
  GeneratedAndroidWebView host-api interfaces (abstract,
  unhookable by design), MethodChannel/BasicMessageChannel/
  EventChannel, DartMessenger, GeneratedPluginRegistrant,
  FlutterEngine, PluginRegistry, android.util.Log e/w/i.
  Guest classloader is passed from handleBindApplication;
  retry at WebView construction (cap 10 attempts).
  Pigeon/Log hooks install in the main guest process;
  renderer stubs are skipped with a Patch252.Build
  stage=non-main-skip line. Status hooked=n/wanted=m
  full=0/1 counts wanted methods found by the wanted
  filter, not all methods on the class; failed method
  names are listed (name list itself is length-capped),
  partial installs retry. Status rank does not go from
  hooked/present back to absent/err; an equal-rank status
  can still replace the previous text. Log hooks report
  hooked=n/6.
- Patch252.ChannelAdd: phase=attempt before execution +
  phase=after (ok/exception class) for
  addJavaScriptChannel / addJavascriptChannels /
  JavaScriptChannel create / register / postMessage;
  per-view census mutates on after-success for
  add/removeJavascriptInterface and
  addWebMessageListener. Cap budgets are separate for
  adds, removes and postMessage (attempt and after-call
  lines), so a remove or message flood does not spend
  the add budget; each budget can still fill and drop
  later lines of its own kind.
- Patch252.PigeonCall: pigeon/old-plugin method name,
  argument categories (instanceId numbers at known
  allowlisted positions, channel name at its known
  position, URL category, script category, collection
  size / map known-key booleans), result category,
  ok/ex. Numbers outside the allowlist are bucketed,
  including unknown or future host-api methods.
- Patch252.ChannelName: MethodChannel/Basic/EventChannel
  constructor names, DartMessenger setMessageHandler
  registrations (handler class / null-unregister),
  webview-related send/invokeMethod calls.
- Patch252.PluginList: GeneratedPluginRegistrant /
  onAttachedToEngine / getPlugins registry reflection.
  found=0/1, entriesTotal/entriesShown/trunc and entry
  class names when reflection finds map/collection
  fields. Entries are counted across reflected fields,
  so one plugin held in two fields counts twice; this
  is not a plugin total. A via is marked listed when
  entries were found and the line passed its cap, so
  an empty or failed listing stays retryable.
- Patch252.DartErr: FlutterError / MissingPlugin /
  PlatformException / registering-plugin / registrant /
  unhandled / zone / late-init / null-check / type /
  assertion / jsChannel / webview / flutterLogError
  categories from android.util.Log (tag flutter) and
  from the JS console. Decisive kinds use priority
  budgets, missingPlugin has a separate reserve on
  both channels, and the generic kind=webview uses the
  ordinary budget. Message text is not logged: kind,
  length, thrown class, flags, and explicitly extracted
  validated method/channel names. Extraction matches
  explicit method/channel phrasing; other phrasing is
  missed.
- Patch252.JsErr: window error / unhandledrejection
  kind, seq, validated error name, message length +
  keyword booleans; armed lines have a separate cap,
  inject result recorded via ValueCallback. The script
  is designed to send category/length/keyword data
  rather than message text. If installing the second
  listener throws, the first is removed again and the
  armed flag is cleared, so a retry does not
  double-register.
- Patch252.Route: stage, viewId, activity class, URL
  scheme/host/purpose/segment count/query key names.
- Patch252.Eval: app evaluateJavascript timeline
  (extends Patch251.Eval with viewId + channel keywords;
  own injects excluded).
- Patch252.Settings: at nav/pageStarted — js, dom/db
  (marked cl-forced: CloneLab forced them at ctor),
  uaLen, uaSafari/uaWv, mixed, cache, blockNet/Img,
  loadsImg, mediaGesture, file/content access, jsWindows,
  multiWin, zoom, textZoom, safeBrowsing, offscreen.
  First snapshot per view uses the priority budget and
  is marked seen after a successful emit, with ordinary
  fallback when the priority budget is full; a throwing
  snapshot stays unmarked and retries as first.
- Patch252.StoreStage: stage (ctor/load/channelAdd/probe/
  hydration), tMs, base.gs exists/size/age/parse
  + parsePartial, token/user/login-bool (2=conflict)/
  channel/appVersion/device presence (blank/null/FCM/
  push/CSRF excluded), trunc flag, meta channel key
  (last segment validated) + bucket, versionName
  length, installer category, entries last (small cap).
  Virtual tree; host prefs isolation unchanged.
  channelAdd and load stages have reserved budgets;
  postMessage store stages keep the first 2; suppressed
  lines are themselves capped at 10.
- Patch252.ViewChannels: per viewId adds/removes/loads/
  client/chrome counts, namesShown/namesOverflow/
  namesTrunc + channel names, plus viewsTotal/
  viewsShown/trunc on each line (at most 12 views
  shown). First summary per view uses the priority
  budget and is marked seen after a successful emit,
  with ordinary fallback.
- Patch252.BlockedSummary: hook classes hooked/absent/
  abstract/no-wanted/err as separate buckets, hooked
  method count, viewsTotal/viewsShown/trunc, install
  failures, data-dir suffix swallowed count, client-
  hints nav blocked count.
- Patch252.Build: stage=java-install/probe/summary20.

Test: build, do not clear clone data, login, open
Task/Income page, wait 30s, reload once (or leave and
re-enter), wait 15s, export diagnostics. Decisive reads:
HookInstall (were pigeon hooks live before Dart ran?),
ChannelAdd attempt vs PigeonCall create/load order,
ChannelName handler registrations, DartErr kind,
StoreStage tokenPresent at load vs channelAdd stage,
ViewChannels adds per viewId.

Audit rounds: (1) escape/brace/import/duplicate/API scan
of all Java, JS extracted and run under node, redactor
samples, cap-priority simulation; a short token in a
URL query leaked and was hardened. (2) Logic review:
getPlugins recursion guard, field-reflection caching,
Log scan cap, settings re-snapshot, tokenType keys not
counted as token presence. (3) Re-audit + zip round-trip
+ diff vs Patch251. (4) Audit-fix round, log-only/
fail-open, no new imports. (5) Re-audit fix round:
summary252 first252 was undeclared (compile error) and
is now declared; redactor hardened for no-separator
key-space-value, suffix keys (tokenValue, passwordHash,
secretKey, privateKey, credential, jwt), whitelist
suffix tails (a flag/digit/str: value followed by a
tail redacts whole), OTP-shaped keys
(verificationCode/authCode/otp digits redact; digit
whitelist is code= 1-6 digits and token= flag/str:
shapes such as code=100005 and the token str:0 marker
shape), value tails after , ; } ] consumed whole,
quoted escaped quotes, Bearer/Basic quoted and 3-char
values, protocol-relative IP/localhost hosts, and
data/file/blob/content/javascript URL collapse; cookie
redaction bounded to the first segment plus 8 further
segments. Caps: remove and postMessage (attempt and
after) on separate budgets, kind=webview ordinary with
a missingPlugin reserve, StoreStage suppressed lines
capped and postMessage store stages limited to the
first 2, first-seen marking moved after successful
emit (Settings/ViewChannels/PluginList) with ordinary
fallback, summary viewsTotal/viewsShown/trunc and
names overflow. Behaviour: pluginList marks a via
listed when entries were found and emitted, with
entriesTotal/entriesShown/trunc; raw instanceId only
at allowlisted known positions; JS listener rollback
on second-listener failure; HookAudit rotation returns
false when deleting the old file or renaming fails, so
dedup state is not committed and rotation retries.
Verified by script in round 5: escape parser 0 bad in
all overlay Java, brace/paren/bracket balance 0, no
duplicate Patch252 method signatures, imports unchanged
vs the pre-round tree, redactor sample suite (87 cases:
no-separator, suffix keys, whitelist tails, OTP digits,
terminator tails, quoted escapes, Bearer quoted/3-char,
protocol-relative IP/localhost, data/file URLs, cookie
segment limit, preserved code=100005 and token str:0
shape) passes against a Python replica extracted from
the Java regex passes, extracted JsErr script runs
under node (armed once, seq, validated errName, no
secret text in its lines, second-listener throw rolls
back the first and a retry arms once), cap-bucket
simulation (remove/postMessage/webview floods do not
spend add/decisive/missingPlugin budgets), zip
round-trip. Remaining limits: compile/device
UNVERIFIED (no JDK/Android SDK in the audit
environment; compileSdk 28 / minSdk 21 checked by hand
and scripts, and no new imports were added); the
redactor is heuristic — an unquoted secret under an
unknown key name, a spaced unquoted phrase value,
cookie segments past the segment limit, or a secret
shape outside the suffix list can still survive generic
console lines, and prose after a secret key can be
over-redacted (DartErr/JsErr/StoreStage lines are built
from categories/lengths/flags rather than message or
value text); caps can drop decisive lines once their
own budget fills; plugin entries can double-count
across reflected fields; instanceId allowlist can miss
a future method (bucketed instead); absence of a
marker still proves little on its own.
