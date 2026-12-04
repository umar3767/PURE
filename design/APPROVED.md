# PURE — Approved design B + PATHS
Owner approved on 2026-12-02 and separately authorized Android implementation. This supersedes previous visual requirements only. No changes to existing functional/security rules.

- Black #000; white #FFF; muted #AAA; divider #4B4B4B; fields #6E6E6E; outline #9B9B9B; disabled #141414/#3E3E3E/#878787. No color, rounding or decorative shadows.
- Portrait content width min(W-2m,360dp), m=24 below 360dp, otherwise 32; 4dp rhythm. Real safe areas and IME. Wide layout has 24dp columns gap.
- Original Terminus Regular and true Bold; logo 64sp, 48 landscape; headings 32 bold; result 80 bold (48 at large font scale); counters 48/40/32/24 shared fit; labels/actions 24sp, secondary 20sp. Native font scaling. Buttons and fields minimum 56dp, touch >=48dp, gap 8. Focus/error white outline with actual error message. MONOGRAM retained.
- HOME B: PURE_, sphere, identical outline full/quick actions. Diameter min(184,.49*contentWidth,available); center composition -6dp; gaps 36 and 48, smaller at compact scale. Quick remains disabled until actual prior successful FULL.
- SCAN and DELETE: separate header/time, independent graphic (no text), stats, bounded real logs and Stop. PATHS = four crossing Lissajous curves, 240 segments, four markers, period 7.2s. Graphic D=min(184,.56*contentWidth,graphH-8), center 60% of tall graph zone, else 50%. HOME PARTICLES 720 Fibonacci points, 9s, breathing ±1.2%, depth shading. Native Canvas 30 FPS cap; static with reduced motion; stop and detach halt scheduling. No synthetic progress.
- AUTH center heading, short explanation, existing fields and button. Compact IME API ID then hash; native keyboard and secure input unchanged. No added mandatory field. Error and focus states. 
- RESULT/DELETE_RESULT center primary metric, labelled rows and status, bottom actions; no independent cleanup section. Preserve partial/stop/error, uncertainty and existing disabled rules.
- Explicit deletion confirmation uses the protected snapshot, real count, for everyone, irreversible, filter can be wrong; white Cancel and outline Delete. No automatic consent. Keep FLAG_SECURE, Telegram API, queue, storage, identity, signing, and existing test gates.
- Implementation branch design/precision-paths. Native build, extreme adaptive states and visual acceptance are still pending; no APK release authorized as ready until actual QA.

2026-12-04 functional correction supersedes only the disabled-Quick UI rule: both HOME controls enabled after verified state loading; Quick offers a compact explicit FULL recovery/start dialog if no checkpoint. Actual QUICK still requires successful FULL. No changes to layout tokens or deletion safety.
