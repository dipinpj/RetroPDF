# Security, redaction and signing

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Later. Existing shipped rows are regression coverage and may be reused.

## Implementation

Treat encryption, permanent content removal and certificate trust as different domain commands. Redaction and signatures need independent review and adversarial fixtures before release. Keep secrets session-only.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Password-protect PDF | Shipped | Enter and confirm password; preview before encryption | Reuse encrypted output stage and verified reopen | Test wrong passwords and never persist the password |
| Remove PDF password | Existing engines | Enter known password and confirm unencrypted export | Authenticate, decrypt and write a new copy | Reject incorrect or absent passwords; confirm no encryption and preserve original |
| Set printing/copying permissions | Local engine spike | Permission toggles with explanation | Write supported encryption permission flags | Validate in independent viewers; permissions depend on viewer enforcement |
| Permanently redact text or images | Limited | Mark areas, review affected pages, then confirm | Remove underlying objects and hidden copies; offer an explicitly rasterized safe mode only after validation | Search, extract, inspect objects and try to recover marked data before release |
| Sanitize hidden data | Local engine spike | Show targets such as metadata, attachments, actions and hidden layers | Remove selected structures, rewrite without incremental history, and audit output | Verify agreed targets are gone; disclose vendor-specific content outside scope |
| Visible signature | Existing engines | Draw or import a signature and position it | Add visible ink or image with consent and local preview | Verify geometry and clearly label it as a visible signature |
| Certificate digital signing | External prerequisite | Choose certificate and review signing policy | Use platform-backed keys or supplied credentials; produce a compatible signature format | Verify intact signatures and key errors. Browser may need integration beyond local engine. |
| Verify digital signatures | External prerequisite | Show integrity, trust and timestamp separately | Verify byte ranges locally; optionally resolve revocation and timestamps | Show unknown trust when evidence is missing; test altered, revoked and expired cases |
