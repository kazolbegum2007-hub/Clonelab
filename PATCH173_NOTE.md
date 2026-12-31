# Patch173 (includes Patch166-172)
- Lifecycle delegates: reportAssistContextExtras,
  autofill updateSession (diagnostics __12 remaining blocked).
Remaining blocked are device-appropriate: Vivo methods and
/proc/fas/monitor on a non-Vivo profile, isInstantApp false,
getSdkSandboxPackageName / getApplicationRestrictionsForUser
empty, checkOperationRawForDevice empty int = MODE_ALLOWED,
host-path isolation ENOENT.
Compile/device test: UNVERIFIED in authoring environment.
