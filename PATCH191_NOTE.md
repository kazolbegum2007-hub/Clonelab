# Patch191 (includes Patch166-190)
Image picker crash (log __22): gallery result without
grant flag was dropped in recordPickerIntent, shared
storage guard returned null stream, plugin NPE.
Fix: verified provenance (pending picker launch +
RESULT_OK) implies read grant; shape + system-grant
checks unchanged. Rejection markers per step.
Checklist: anchors unique, brace balance 0.
