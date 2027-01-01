# Patch213 (includes Patch166-212)
Log: FirebaseMessaging a():String b():Task<Void> f():String;
212 hooked b() (deleteToken shape, wrong).
Fix: hook ALL no-arg String declared methods (except toString)
on Firebase token/analytics classes with profile value,
marker Patch213.FirebaseStringGetter per method. Task<Void>
never a candidate. Analytics getFirebaseInstanceId + String/
Task<String> candidates hooked. Class present + any candidate
unhooked/failed = FAILED, gate blocks. No SKIPPED if present.
