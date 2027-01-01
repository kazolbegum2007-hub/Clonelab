# Patch193 (includes Patch166-192)
Log __24/__25: picker result delivered via onCreate/
onNewIntent (proxy forwarding), not dispatchActivityResult;
provenance stayed false. Fix: intent bearing media/
downloads Uri delivered to guest counts as provenance in
onCreate/onNewIntent callers. Shape + system-grant remain.
Checklist: anchors unique, new names once, balance 0.
