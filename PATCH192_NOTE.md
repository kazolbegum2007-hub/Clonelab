# Patch192 (includes Patch166-191)
Log __23 markers: PickerUri.rejected no-flag-no-provenance
and bad-shape authority=media -- launch never noted
(explicit gallery component / ActivityResultLauncher).
Fix: system-delivered RESULT_OK in dispatchActivityResult
is itself provenance. Shape + system-grant checks remain.
Checklist: anchor unique, brace balance 0.
