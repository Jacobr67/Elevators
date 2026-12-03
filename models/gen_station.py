"""Eden Mods - Elevator Call Station (floor-standing terminal, inspired by the game's Ship Recall Station terminal)."""
import sys; sys.path.insert(0,'.')
from meshlib import *
R['callbtn']=(1,1700,1640,2024,1960)
DARKS=(6,15)
reset()
# base plate + yellow edge
f=allf('strip',YELLOW,skip=('-y',)); f['+y']=('tread3',METAL); box(-0.30,0.30,0,0.05,-0.24,0.24,f)
box(-0.22,0.22,0.05,0.10,-0.17,0.17,allf('strip',DARKS,skip=('-y',)))
# post (dark, like the terminal arm) with a building-colour band
box(-0.065,0.065,0.10,0.93,-0.065,0.065,{'+z':('vpanel5',DARKS),'-z':('vpanel5',DARKS),'+x':('strip',DARKS),'-x':('strip',DARKS)})
box(-0.072,0.072,0.62,0.70,-0.072,0.072,allf('strip',ACCENT,skip=('+y','-y')))
# neck
box(-0.12,0.12,0.90,0.96,-0.09,0.09,allf('strip',DARKS))
# head: rounded-ish terminal box, call buttons on both faces so it works from either side
HX=0.25; Y0=0.96; Y1=1.38; HZ=0.11
box(-HX,HX,Y0,Y1,-HZ,HZ,{'+z':('callbtn',PANEL),'-z':('callbtn',PANEL),'+x':('slots',DARKS),'-x':('slots',DARKS),'+y':('strip',DARKS),'-y':('strip',DARKS)})
# bevel / bezel strips
for z,side in ((HZ,'+z'),(-HZ,'-z')):
    a,b=sorted((z,z+(0.02 if z>0 else -0.02)))
    box(-HX-0.02,HX+0.02,Y1-0.035,Y1,a,b,allf('strip',DARKS,skip=(('-z' if z>0 else '+z'),)))
    box(-HX-0.02,HX+0.02,Y0,Y0+0.035,a,b,allf('strip',DARKS,skip=(('-z' if z>0 else '+z'),)))
    for x in (-HX-0.02,HX-0.015):
        box(x,x+0.035,Y0,Y1,a,b,allf('strip',DARKS,skip=(('-z' if z>0 else '+z'),)))
# rounded top cap
box(-HX+0.03,HX-0.03,Y1,Y1+0.04,-HZ+0.02,HZ-0.02,allf('strip',DARKS,skip=('-y',)))
# up/down indicator lamp on top
box(-0.08,0.08,Y1+0.04,Y1+0.13,-0.04,0.04,{'+z':('lightsSmall',DECAL),'-z':('lightsSmall',DECAL),'+x':('strip',METAL),'-x':('strip',METAL),'+y':('strip',ACCENT)})
if __name__=='__main__':
    out=sys.argv[1] if len(sys.argv)>1 else 'EdenElevatorCallStation.model'
    mn,mx=write(out); print(out,len(verts),'v',len(tris),'t',mn.round(3),mx.round(3))
