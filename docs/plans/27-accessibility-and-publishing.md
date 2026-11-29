# Accessibility and publishing

[Action catalog](14-pdf-actions-catalog.md) · [Architecture](01-architecture-and-libraries.md) · [Release QA](12-qa-and-release.md)

**Delivery stage** · Partial. Document language and title are implemented through the existing metadata editor.

## Implementation

Separate document edits from real standards conformance. Require independent validators and a fixture corpus. Keep compatibility reports explicit about unverified or unsupported checks.

- **UI** · Add a grouped Home entry or an action inside the existing tool when the user can finish the job without switching screens. Show file name, supported inputs, configuration, staged preview, and export. Include keyboard and touch paths, empty state, progress, cancellation, and retry.
- **Logic** · Validate in a shared use case before calling the injected platform adapter. Use local fixtures to confirm any engine-specific capability, and produce a typed unsupported result where parity is missing.
- **Validation and release** · Apply the [shared acceptance checks](14-pdf-actions-catalog.md#shared-engineering-acceptance) and each action’s checks below. Spikes must record the tested formats, limits, dependencies, and Android/web decisions before the action is marked ready. Actions with limited or external support must explain those limits in the UI.

## Action specifications

| Action | Feasibility | UI | Implementation and logic | Validation and acceptance |
|---|---|---|---|---|
| Set document language/title | Existing engines | Basic document properties controls | Update catalog language, title and matching display metadata | Verify valid language tags and re-opened values |
| Add structure tags and fix reading order | Limited | Show a structure tree and edit logical sequence | Build or update tagged PDF structure, MCIDs and parent tree | Test common assistive technologies; avoid claiming automated accessibility compliance |
| Add image alternative text | Local engine spike | List tagged images and edit their descriptions | Bind text to the correct tagged figure structure | Check duplicate figures, Unicode and artifact handling |
| Validate accessibility | External prerequisite | Show machine checks and manual review items | Integrate a compatible validator and record supported profile | Distinguish automated PDF/UA findings from human checks |
| Convert to PDF/A | Local engine spike | Choose a supported archival profile and show failures | Normalize fonts, metadata, color profiles and prohibited features, then validate independently | Check signed/encrypted inputs and guarantee only tested profiles |
| Check PDF/X for print | External prerequisite | Choose output intent/profile and view preflight report | Evaluate fonts, output intent, boxes and other profile rules with a dedicated validator | Test known compliant/failing fixtures and leave printer-specific approval separate |

## Delivered

Open **Stamps & annotations → Content editor → Document metadata** to edit the title and language. The editor validates common language tags such as `en-IN`, `ml`, and `zh-Hant`, updates PDF catalog language and supported XMP, and requests display of the document title. Existing complex XMP packets are protected by the metadata editor’s existing limits.

Structure tagging, reading-order editing, and figure alternative-text editing remain open. PDF/UA validation, PDF/A conversion, and PDF/X preflight require dedicated engines or independent validation before the app can report conformance.
