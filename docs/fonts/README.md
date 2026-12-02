# Original Terminus glyphs
Source: https://downloads.sourceforge.net/project/terminus-font/terminus-font-4.49/terminus-font-4.49.1.tar.gz
Official project: https://terminus-font.sourceforge.net/
Version 4.49.1, ter-u16n.bdf, SIL OFL 1.1 (OFL.TXT), copyright Dimitar Toshkov Zhekov.
`python3 scripts/convert-terminus.py` with FontTools 4.61.1 converts every lit bitmap pixel to an exact square outline; 8x16 cell, 1024 units/em. No substituted glyphs. Output family renamed PURE Terminal to respect OFL reserved name. Source and output SHA256 in SHA256SUMS. UI uses the local font at 16/32 sp where practical; Android font scaling remains enabled. Runtime render validation is recorded separately in PURE_2_QA.md.
