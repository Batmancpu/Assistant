from PIL import Image, ImageDraw, ImageFont
import numpy as np, pathlib, shutil, hashlib, json, xml.etree.ElementTree as ET
import cairosvg
root=pathlib.Path(__file__).resolve().parent; art=root/'branding/friday'; res=root/'app/src/main/res'; art.mkdir(parents=True,exist_ok=True)
original=art/'original_approved_launcher.png'; iso=art/'original_extracted_sphere.png'
# Archived inputs are already in branding/friday.
base=Image.open(iso).convert('RGBA'); b=base.getchannel('A').getbbox(); base=base.crop(b)
assert base.size==(754,754),base.size
R=Image.Resampling.LANCZOS

def write(im,path,fmt=None):
 path.parent.mkdir(parents=True,exist_ok=True)
 if path.suffix=='.webp': im.save(path,lossless=True,method=6,exact=True)
 else: im.save(path,format=fmt,optimize=True)

def alpha(n,diam):
 im=Image.new('RGBA',(n,n)); s=base.resize((diam,diam),R); im.alpha_composite(s,((n-diam)//2,(n-diam)//2));return im

def bg(n,dark=False):
 y,x=np.mgrid[0:n,0:n].astype(np.float32)/(n-1); r=np.sqrt(((x-.37)*.9)**2+((y-.20)*.8)**2); t=np.clip(r,0,1)[...,None]; top=np.array([250,250,253] if not dark else [49,53,65]); bottom=np.array([204,209,221] if not dark else [13,16,24]); arr=np.rint(top*(1-t)+bottom*t).clip(0,255).astype('uint8');return Image.fromarray(arr,'RGB')

def launcher(n,dark=False):
 im=bg(n,dark).convert('RGBA'); im.alpha_composite(alpha(n,round(n*.80)));return im.convert('RGB')

write(launcher(1254),art/'friday_master_fullcolor.png');write(alpha(1024,960),art/'friday_master_sphere_alpha.png');write(launcher(1024),art/'friday_launcher_light.png');write(launcher(1024,True),art/'friday_launcher_dark.png');write(alpha(432,256),art/'friday_adaptive_foreground.png');write(bg(432),art/'friday_adaptive_background_light.png');write(bg(432,True),art/'friday_adaptive_background_dark.png');write(alpha(512,480),art/'friday_about.webp');write(alpha(768,480),art/'friday_splash.png');write(alpha(384,360),art/'friday_readme.png')
# Single-color silhouette with a transparent, flowing wave cutout. Two-lobe shape with intact narrow optical rim.
path='M12,2 A10,10 0 1,1 12,22 A10,10 0 1,1 12,2 Z M3.7,11.0 C7.1,8.2 10.1,11.1 13.4,12.5 C16.2,13.7 18.3,13.6 20.4,11.9 L20.4,14.0 C17.7,16.0 15.2,15.8 12.5,14.6 C9.2,13.1 6.8,10.9 3.7,13.1 Z'
svg=f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><path fill="currentColor" fill-rule="evenodd" d="{path}"/></svg>\n'
for n in ['friday_monochrome.svg','friday_system_glyph.svg','friday_favicon.svg']:(art/n).write_text(svg)
for n in [16,32,48,64]:
 # same geometric favicon, black pigment on transparent surface; actual full-color 64 optional
 cairosvg.svg2png(bytestring=svg.encode(),write_to=str(art/f'friday_favicon_{n}.png'),output_width=n,output_height=n)
write(launcher(64),art/'friday_favicon_fullcolor_64.png')
# density resources; no baked outer mask and no redundant full resolution masters in app.
for density,n in [('mdpi',108),('hdpi',162),('xhdpi',216),('xxhdpi',324),('xxxhdpi',432)]:
 d=res/f'mipmap-{density}'; dn=res/f'mipmap-night-{density}'
 write(alpha(n,round(n*64/108)),d/'ic_friday_foreground.webp')
 write(bg(n),d/'ic_friday_background.webp'); write(bg(n,True),dn/'ic_friday_background.webp')
write(alpha(512,480),res/'drawable-nodpi/ic_friday_sphere.webp');write(alpha(768,480),res/'drawable-nodpi/ic_friday_splash.webp')
def txt(p,s):p.parent.mkdir(parents=True,exist_ok=True);p.write_text(s)
xml='<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n    <background android:drawable="@mipmap/ic_friday_background"/>\n    <foreground android:drawable="@mipmap/ic_friday_foreground"/>\n    <monochrome android:drawable="@drawable/ic_friday_mono"/>\n</adaptive-icon>\n'
txt(res/'mipmap-anydpi-v26/ic_friday.xml',xml)
for name,size,transform in [('ic_friday_mono',108,True),('ic_friday_tile',24,False),('ic_friday_notification',24,False)]:
 p=f'    <path android:fillType="evenOdd" android:fillColor="#FFFFFFFF" android:pathData="{path}"/>\n'
 if transform:p='    <group android:scaleX="3" android:scaleY="3" android:translateX="18" android:translateY="18">\n'+p+'    </group>\n'
 txt(res/f'drawable/{name}.xml',f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{size}dp" android:height="{size}dp" android:viewportWidth="{size}" android:viewportHeight="{size}">\n'+p+'</vector>\n')
for night,color in [(False,'#F1F2F6'),(True,'#151923')]:
 txt(res/('values-night' if night else 'values')/'friday_splash_theme.xml',f'<resources>\n    <style name="FridayLaunchTheme" parent="android:style/Theme.Material.Light.NoActionBar">\n        <item name="android:windowSplashScreenBackground">{color}</item>\n        <item name="android:windowSplashScreenAnimatedIcon">@drawable/ic_friday_splash</item>\n    </style>\n</resources>\n')
# create a high-resolution visual inspection sheet; not a runtime resource
preview=Image.new('RGB',(1200,850),'#e9edf3'); draw=ImageDraw.Draw(preview); font='/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf'; bold='/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf'
f=lambda s,b=False: ImageFont.truetype(bold if b else font,s)
draw.text((40,28),'FRIDAY  /  Production asset verification',font=f(32,True),fill='#18202f');draw.text((42,75),'Simulated masks and tinting • original approved glass pixels',font=f(18),fill='#485467')
for x,dark in [(42,False),(332,True)]:
 for idx,shape in enumerate(['circle','rounded']):
  y=125+idx*270;n=220; tile=bg(n,dark).convert('RGBA');tile.alpha_composite(alpha(n,round(n*64/72))); mask=Image.new('L',(n,n));md=ImageDraw.Draw(mask); (md.ellipse if shape=='circle' else md.rounded_rectangle)((0,0,n-1,n-1),**({'radius':53} if shape=='rounded' else {}),fill=255);preview.paste(tile,(x,y),mask);draw.text((x,y+225),('Dark' if dark else 'Light')+' · '+shape,font=f(17),fill='#283446')
# transparent master composited on backgrounds; monochrome actual small sizes
for x,bgcol,ink in [(640,'#ffffff','#24364b'),(900,'#172131','#dceaff')]:
 draw.rounded_rectangle((x,125,x+235,377),radius=22,fill=bgcol)
 im=alpha(200,182);preview.paste(im,(x+17,141),im);draw.text((x+15,343),'Isolated sphere',font=f(17),fill=ink)
 draw.rounded_rectangle((x,406,x+235,645),radius=22,fill=bgcol)
 for j,s in enumerate([64,48,24,16]):
  raw=cairosvg.svg2png(bytestring=svg.replace('currentColor',ink).encode(),output_width=s,output_height=s);import io
  im=Image.open(io.BytesIO(raw)).convert('RGBA');xx=x+20+(j%2)*105;yy=428+(j//2)*98;preview.paste(im,(xx,yy),im);draw.text((xx,yy+68),f'{s} px',font=f(15),fill=ink)
 draw.text((x,655),'Single-color system mark',font=f(16),fill='#283446')
draw.text((42,746),'Adaptive layers: 108 dp canvas, 64 dp sphere; 5 density buckets.',font=f(20),fill='#283446');draw.text((42,780),'Native splash and UI placement require Android / ColorOS validation.',font=f(18),fill='#485467')
write(preview,root/'visual_verification.png')
# exact hashes/metadata for all art and runtime assets
records=[]
for p in sorted(list(art.glob('*'))+list(res.rglob('*'))):
 if not p.is_file():continue
 d={'path':str(p.relative_to(root)),'bytes':p.stat().st_size,'sha256':hashlib.sha256(p.read_bytes()).hexdigest()}
 if p.suffix in ['.png','.webp']:
  im=Image.open(p);d.update(format=im.format,dimensions=list(im.size),mode=im.mode,alpha_extrema=list(im.getchannel('A').getextrema()) if 'A' in im.getbands() else None,alpha_bbox=list(im.getchannel('A').getbbox()) if 'A' in im.getbands() else None)
 if p.suffix in ['.svg','.xml']:ET.parse(p)
 records.append(d)
manifest={'source':'luminous_wave_glass_orb.png (direct approved mango-free original, not a presentation-board crop); isolated sphere is prior 800px transparent extraction, 754px nonzero bounds; larger canvases are interpolated, not new optical detail. Light/dark backgrounds reconstructed procedurally.','native_sphere_bbox_px':list(base.size),'runtime_resource_bytes':sum(x['bytes'] for x in records if x['path'].startswith('app/')),'assets':records}
(root/'production_asset_manifest.json').write_text(json.dumps(manifest,indent=2)+'\n');print('Runtime total bytes:',manifest['runtime_resource_bytes']);print('Files:',len(records))
