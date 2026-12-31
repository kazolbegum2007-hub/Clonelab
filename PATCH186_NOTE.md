# Patch186 (includes Patch166-185)
Instrumentation only: sampled native marker (first 3 per
process) when an exempted /proc path is opened, so the
next log proves which Patch179-182 exemptions are actually
exercised before closing unneeded ones.
Checklist verified: new name defined once, edit anchor
unique, brace/paren balance.
