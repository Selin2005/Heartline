# Heartline design system

Heartline follows the visual language of One UI. The implementation lives in:
- **Shared colour tokens:** `shared/.../design/Palette.kt`
- **Phone:** `phone/.../ui/theme/` (Theme, Type = Inter, Dimens) and `ui/components/`
  (ReachabilityScaffold, RoundedCard, CardRow, Chip, PillButton, IconBadge, MetricValue, EcgStrip,
  MiniWave, DayRangeChart, WeekBars)
- **Watch:** `wear/.../ui/theme/WearTheme.kt` and `ui/components/` (ActionScreen, live waveforms,
  edge effects) plus the measuring screens

## Rules

| Topic | Phone | Watch |
|---|---|---|
| Background | `#FAFAFA` (light) / black (dark) | Always OLED black |
| Header | Reachability: large title in the top 30 % of the screen, collapsing to a 56 dp bar | Curved list header |
| Cards | 24 dp corner radius, soft shadow or dark hairline, 20 dp padding | Full-width tonal buttons |
| Primary button | 52 dp pill | EdgeButton (Small; ExtraSmall below 210 dp) |
| Semantic colours | ECG red, blood pressure purple, heart rate pink, SpO₂ teal, temperature orange, body composition green, stress yellow | Same, dark variants |
| Measuring | — | Progress ring on the edge, counter in the middle, waveform or icon, and a hint |
| Round screens | — | Text at least 8–9 % of the width away from the edge; shorter text and smaller icons on small watches |
| Accessibility | `contentDescription` for charts and waveforms; touch targets ≥ 48 dp | Touch targets ≥ 52 dp |

## Phone appearance and actions

New installations follow the system theme. Updated installations keep Dark until the owner
chooses another mode in Settings. Light and Dark share the same spacing and metric colours
with different contrast values. A switch uses thumb position and a green active track. Secondary
actions have an outline. Reduce motion limits the measurement animation, chart selection,
daily progress and report page transitions.

## Reports and sharing

- A normal visit to Reports starts with all metrics over the last seven local days. A calendar
  date selects one day. Time windows include the start and exclude the end. On a day when
  clocks go back, the two instances of a repeated hour have different UTC offsets.
- A report starts with all results in scope. Report settings control inclusion and granularity.
  Automatic detail groups a single day by hour and longer periods by day. ECG recordings keep
  their individual findings. A portrait ECG page contains up to five six-second strips at
  25 mm/s and 10 mm/mV. Longer traces and analysis notes continue onto further pages.
- The cover opens as a compact sheet. Drag or tap the handle to expand it. Short displays and
  large fonts start expanded. Settings use a draft until Apply. Back leaves one step at a time.
- Create prepares one private file for preview, saving and sharing. Assistant icons send
  numerical readings as text. ECG and multi-reading exports use the selected PDF. Only
  installed, compatible destinations appear. PDF access and assistant shortcuts have
  separate switches. Manual language selection overrides the conversation language hint.
- Historical body composition uses the selected measurement and older records only.
  Age is computed at the measurement date. Fat, muscle and remaining mass form the ring.
  Water and lean mass overlap those compartments and have separate cards.
- The report uses A4 portrait pages with a measured overview, metric sections and an
  ECG appendix. Draw graphs only from included reliable readings. Label estimates and
  preserve notifications, confidence notes and opted-in symptoms in the detail view.
- ECG details stay open. About combines the watch classification, available phone result and
  interpretation. Show the AF model score only for usable recordings with a valid score.
  Inline guidance and safety warnings precede assistant shortcuts.
- In device reviews, check returning from the system chooser, changing orientation, zooming
  and paging through a mixed report, and returning from each stage with system Back. Check
  that excluded results and symptoms are absent from both summary and ECG appendix.

## Visual review

For every UI change: run `./gradlew recordPaparazziDebug`, review the PNGs (round clipping,
contrast, layout), run `python3 tools/screenshots/sync.py`, and commit `docs/screenshots/` together
with the change.

Screenshot matrix: phone (Pixel 6) in light and dark; watch small round (192 dp) and large round
(454 px, Watch8 Classic class); the ECG PDF page at 2×. The results are browsable in
[docs/screenshots](screenshots/README.md).
