# Close mobile design decisions

Both supplied references were read in full, including the evidence limits in DESIGN.md and the named values in design-tokens.json. The homepage supplies the semantic values. The Indus login shell supplies a compact type hierarchy. Its completed forms and navigation were unverified, so the Android controls below are adaptations.

## Audit before implementation

| Area | Finding | Correction |
|---|---|---|
| Launch and system bars | Dark Android theme and separately hard-coded navy system bars | Light launch surface and dark system icons |
| Typography | Figtree at 600–700, oversized headings, uppercase tags and repeated slogans. Telugu depended on system fallback. | Two Latin families at 400/500 and explicit Telugu for language choices and warnings |
| Layout | A single bordered panel with 20 dp padding served every purpose. Nested panels, 108–140 dp tiles, mismatched gaps and dot glyphs crowded the screen. | Flat content, aligned row labels and occasional dividers |
| Home | Breadcrumb, promotional title, nested assistant panel and duplicate status text | One switch, waveform Speak button, Listen and direct actions |
| Mosam | Long intro, input first, hidden voice action, capitalized result label, large warning and stacked equal-weight controls | Microphone first, explicit paste, caution in Telugu, primary family call, secondary helpline |
| Voice Jar | Full-width play actions per panel, inline management links and no duration | Compact playback row with metadata, detail sheet with rename, share and confirmed removal |
| Settings | Multiple bordered cards, exposed forms and platform switch styling | Grouped rows, compact switches and sheets for edits |
| Setup | Static step count, duplicate app labels, no on-screen Back, permission request lacked feedback | Six segments, Back, interactive sample, microphone status and optional contact |
| Recording | Static placeholder dots and bars, duplicate buttons during capture | Compact cancel, level history and finish controls with labels |
| Navigation | Font symbols, orange indicator, fixed single-line labels and undersized browser labels | Shared vector paths, gray selection and wrapping labels |
| Preview | Hard-coded dark palette, separately sized controls, desktop scrollbar, CSP-blocked inline bar heights | Shared local fonts and icon file, one scrollable screen, SVG and stylesheet motion, external simulation controls |

## Implementation

Compose uses app/ui/Design.kt. The browser uses preview/style.css. Both load the same 24-unit outline paths from res/raw/icons.json and fonts from res/font. Primary controls are #2A2C33 on #FCFCFC with white content. Secondary and raised surfaces are #F5F5F5 and #FFFFFF. Text levels are #1F1F1F, #3D3D3D and #666666. Borders are #E6E6E6 and #F0F0F0. #3333CC marks links, selection and focus. #C4733D marks live audio and the caution icon. The reference leaves errors unverified. Warning and destructive text use its red 600 (#A21913) for legibility.

No redistribution rights for Matter, Season Mix or Sarvam Indic were supplied. The following unmodified Google Fonts files include their own SIL OFL 1.1 notices in app/src/main/assets/licenses.

- [DM Sans](https://github.com/google/fonts/tree/main/ofl/dmsans) replaces Matter. Body 16/24, controls 15/22, supporting text 14/20 and navigation 12/18.
- [Lora](https://github.com/google/fonts/tree/main/ofl/lora) replaces Season Mix. Screen titles 28/36, dialogs 24/32 and section titles 20/28.
- [Noto Sans Telugu](https://github.com/google/fonts/tree/main/ofl/notosanstelugu) supplies the Telugu warning at 22/36 and reading text at 18/32. System fallback also supports mixed input.

Android uses scaled sp for type and dp for layout. The browser uses rem for type. Layout follows a 4-unit rhythm with 20 side margins, 24 setup margins, and 8–20 spacing. Buttons grow from the reference’s 40 to a 48 minimum touch target. Rows start at 60, navigation at 72, icons at 20 or 24 with 1.75 strokes. The microphone is 72. Sheets and dialogs use 20 corners and fields use 12. Rounded ends are reserved for controls. Disabled states use muted text and a light surface. Loading combines a spinner with status text. Empty libraries keep creation actions visible.

Recording samples MediaRecorder peak levels every 65 ms. Idle and memory detail waveforms are illustrative and do not represent a decoded audio timeline. Browser device actions, clipboard samples and audio are simulated. All Phase 1 service limits remain in place.
