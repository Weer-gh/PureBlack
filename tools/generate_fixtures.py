"""Original synthesised tones and procedural sleeves. Requires numpy, Pillow, soundfile, mutagen."""
from pathlib import Path
from io import BytesIO
import math
import numpy as np
from PIL import Image, ImageDraw
import soundfile as sf
from mutagen.flac import FLAC, Picture

dest = Path(__file__).resolve().parents[1] / "fixtures"
dest.mkdir(exist_ok=True)
size = 720
y, x = np.mgrid[-1:1:complex(size), -1:1:complex(size)]
rng = np.random.default_rng(17)

def sleeve(style):
    if style == 0:
        # Long exposure of intersecting orbital paths on charcoal.
        image = np.zeros((size,size,3)) + [6, 9, 13]
        for n in range(52):
            angle = .48 + n * .006
            a, b = x*np.cos(angle)+y*np.sin(angle), y*np.cos(angle)-x*np.sin(angle)
            distance = np.sqrt(((a+.03)/(.78-n*.002))**2 + ((b-.02)/(.26+n*.006))**2)
            light = np.exp(-np.abs(distance-1)*235) * (.35+.65*(1-a)/2)
            image += light[:,:,None] * np.array([50+n*1.5,130+n*.9,198])
    elif style == 1:
        ridge = np.sin(x*3.2+y*2)*.20 + np.sin(y*1.3-x)*.13
        wave = .5+.5*np.cos((y+ridge)*45)
        image = np.array([18,32,25]) + wave[:,:,None]*[47,87,55] + (x[:,:,None]+1)*[12,17,5]
    elif style == 2:
        r = np.sqrt((x-.23)**2+(y+.22)**2)
        shadow = np.clip((1-r)*3,0,1)
        image = np.zeros((size,size,3)) + [222,106,67]
        image += shadow[:,:,None]*np.array([-100,-74,-36])
        image += ((np.sin(r*120)>0)*8)[:,:,None]
    else:
        field = np.sin(x*3.4-y*2.7)*.23 + y + .2*np.cos(x*6)
        image = np.array([209,202,185])+np.clip(-field,0,1)[:,:,None]*[-142,-129,-89]
        image += np.cos(field*120)[:,:,None]*[13,13,12]
    pixels = np.uint8(np.clip(image+rng.normal(0,2.3,(size,size,1)),0,255))
    cover = Image.fromarray(pixels)
    buf = BytesIO()
    cover.save(buf,format="JPEG",quality=90)
    return buf.getvalue()

albums = [("Afterlight", "Mira Vale", "Ambient"), ("Folded Gardens", "Reed Atlas", "Electronic"),
          ("Low Sun", "Atelier Anda", "Ambient"), ("Paper Coast", "North Room", "Minimal")]
def write(name, title, album, disc, track, rate, bits, seconds, note, tagged=True):
    clock = np.arange(int(seconds*rate))/rate
    envelope = np.minimum(np.minimum(clock, seconds-clock)*6,1)
    # Softly pulsed, low-amplitude, original two-note study.
    a = (np.sin(2*np.pi*note*clock) + .25*np.sin(2*np.pi*note*1.5*clock))*.045
    audio = a*envelope*(.7+.3*np.cos(clock*1.5))
    path = dest / (name+".flac")
    sf.write(path,np.column_stack((audio,audio)),rate,subtype=f"PCM_{bits}",format="FLAC")
    f = FLAC(path)
    f.clear()
    if tagged:
        record, artist, genre = albums[album]
        for key,value in dict(TITLE=title, ALBUM=record, ARTIST=artist, ALBUMARTIST=artist, GENRE=genre,
                              DATE="2026", DISCNUMBER=str(disc), TRACKNUMBER=f"{track:02d}/12").items():
            f[key]=value
        picture=Picture()
        picture.type=3
        picture.mime="image/jpeg"
        picture.data=sleeve(album)
        f.add_picture(picture)
    f.save()
write("01-orbit","Orbit",0,1,1,96000,24,24,196)
write("02-blue-hour","Blue Hour",0,1,2,96000,24,18,220)
write("03-reprise","Реприза",0,2,1,96000,24,12,261.6)
write("04-gardens","Slow Geometry",1,1,1,44100,16,8,174.6)
write("05-low-sun","Low Sun",2,1,1,44100,16,8,246.9)
write("06-coast","Shelf Line",3,1,1,44100,16,8,164.8)
write("07-untagged","",0,1,1,44100,16,4,146.8,False)
(dest/"08-damaged.flac").write_bytes(b"fLaC\x80\x00\x00\x22\x01")
