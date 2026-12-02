"""Reproducible pixel-outline conversion of original Terminus 4.49.1 (OFL).
FontTools 4.61.1. Renamed PURE Terminal to respect the reserved font name.
"""
from pathlib import Path
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen
root=Path(__file__).resolve().parents[1]
import sys
bold='--bold' in sys.argv[1:]
source=root/('docs/fonts/ter-u16b.bdf' if bold else 'docs/fonts/ter-u16n.bdf')
glyphs={}; cmap={}; metrics={}
pen=TTGlyphPen(None); glyphs['.notdef']=pen.glyph(); metrics['.notdef']=(512,0)
for block in source.read_text().split('STARTCHAR ')[1:]:
    lines=block.splitlines(); code=int(next(x for x in lines if x.startswith('ENCODING ')).split()[1])
    if code<0: continue
    w,h,xoff,yoff=map(int,next(x for x in lines if x.startswith('BBX ')).split()[1:])
    name=f'uni{code:04X}'; pen=TTGlyphPen(None)
    bitmap=lines[lines.index('BITMAP')+1:lines.index('ENDCHAR')]
    for row,hexrow in enumerate(bitmap):
        bits=bin(int(hexrow,16))[2:].zfill(len(hexrow)*4)
        for col in range(w):
            if bits[col]=='1':
                x=(xoff+col)*64; y=(yoff+h-1-row)*64
                pen.moveTo((x,y));pen.lineTo((x,y+64));pen.lineTo((x+64,y+64));pen.lineTo((x+64,y));pen.closePath()
    glyphs[name]=pen.glyph(); cmap[code]=name; metrics[name]=(512,0)
f=FontBuilder(1024,isTTF=True);f.setupGlyphOrder(list(glyphs));f.setupCharacterMap(cmap)
f.setupGlyf(glyphs);f.setupHorizontalMetrics(metrics);f.setupHorizontalHeader(ascent=768,descent=-256)
f.setupNameTable({'familyName':'PURE Terminal','styleName':'Bold' if bold else 'Regular','uniqueFontIdentifier':'PURE-Terminal-4.49.1-16-Bold' if bold else 'PURE-Terminal-4.49.1-16','fullName':'PURE Terminal Bold' if bold else 'PURE Terminal Regular','psName':'PURETerminal-Bold' if bold else 'PURETerminal-Regular','version':'Version 4.49.1','copyright':'Copyright (C) 2020 Dimitar Toshkov Zhekov. Derived from Terminus Font under SIL OFL 1.1.','licenseDescription':'SIL Open Font License 1.1; see docs/fonts/OFL.TXT'})
f.setupOS2(sTypoAscender=768,sTypoDescender=-256,usWinAscent=768,usWinDescent=256,**({'usWeightClass':700,'fsSelection':32} if bold else {}));f.setupPost(isFixedPitch=1);f.setupMaxp()
if bold: f.font['head'].macStyle=1
f.font['head'].created=f.font['head'].modified=2082844800
f.save(root/('app/src/main/res/font/terminus_bold.ttf' if bold else 'app/src/main/res/font/terminus.ttf'))
assert all(ord(c) in cmap for c in 'ЁёЙйАяPURE_0123456789[]?/')
print('Converted',len(cmap),'original glyphs; Cyrillic verified')
