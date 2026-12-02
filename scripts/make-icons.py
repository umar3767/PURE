from pathlib import Path
from PIL import Image, ImageDraw
root=Path(__file__).resolve().parents[1]/'app/src/main/res'
# Legacy raster uses exact supplied geometry, normalized with a safe inset.
for density,size in [('mdpi',48),('hdpi',72),('xhdpi',96),('xxhdpi',144),('xxxhdpi',192)]:
    im=Image.new('RGB',(size,size),'black');d=ImageDraw.Draw(im)
    def p(points): return [(round(x*size/100),round(y*size/100)) for x,y in points]
    d.polygon(p([(25,81),(25,19),(66,19),(66,24),(74,24),(74,49),(66,49),(66,55),(35,55),(35,81)]),fill='white')
    d.rectangle(p([(35,29),(62,44)]),fill='black');d.rectangle(p([(54,73),(77,80)]),fill='white')
    directory=root/f'mipmap-{density}';directory.mkdir(exist_ok=True);im.save(directory/'ic_launcher.png')
