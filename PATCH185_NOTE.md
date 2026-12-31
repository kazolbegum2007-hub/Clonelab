# Patch185 (includes Patch166-184)
Fixes Patch184 compile error: sed rename also changed the
later threadName definition in isHostCodeCaller(), leaving
duplicate ownThreadName and undefined threadName. Restored
later definition; verified each name defined once in the
method and brace balance 0.
