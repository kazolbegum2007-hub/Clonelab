# Patch177 (includes Patch166-176)
WebView startup SIGSEGV fix (diagnostics __14: login reached
main, WebView loadUrl, then fault 0x128 twice):
- readlink /proc/self/exe and own-pid exe answer
  /system/bin/app_process64 (real-phone value; Chromium
  base_paths requires it).
- One narrow exec exception: /system/bin/linker64 only when
  argv names crashpad and carries no sensitive arg. All other
  guest exec stays blocked (Patch163).
Watch next log: quota database open failure may be the next
WebView blocker.
Compile/device test: UNVERIFIED in authoring environment.
