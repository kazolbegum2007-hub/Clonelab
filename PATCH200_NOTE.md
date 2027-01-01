# Patch200 (includes Patch166-199)
Confirmed inconsistency: Patch197-199 open pass allows system-grant +
picker/old-picker shape, but query and getType/getStreamTypes only
checked isPickerGranted. Recording never happens in get-content flow,
so query returned empty and getType blocked (log __30 getTypeAsync)
even though open would pass. Patch200 applies the identical read-only
condition to query and getType/getStreamTypes. Write paths unchanged,
guessed/ungranted Uri still blocked. Compile/device unverified.
Checklist: anchors unique, brace balance 0.
