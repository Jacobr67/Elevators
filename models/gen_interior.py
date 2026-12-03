"""Eden Mods - Interior Elevator: a lift cabin in the style of the Living/Base Compartment interior panels."""
import sys; sys.path.insert(0,'.')
from meshlib import *
DARKS=(6,15); LIGHT=(5,14)
reset()
W=1.20; H=2.85; T=0.07; FL=0.08; DOOR=0.64; DOORH=2.18; ROOF0=H-0.14
# floor: hex-pattern plate, dark rim
f=allf('strip',DARKS); f['+y']=('hexfloor',METAL); f['-y']=('tread3',DARKS); box(-W,W,-0.06,FL,-W,W,f)
# roof slab
f=allf('intband',PANEL); f['+y']=('vent5',METAL); f['-y']=('l0panel',LIGHT); box(-W-0.03,W+0.03,ROOF0,H,-W-0.03,W+0.03,f)
# ceiling light panel
box(-0.5,0.5,ROOF0-0.04,ROOF0,-0.14,0.14,{'-y':('lightsV',DECAL),'+z':('strip',METAL),'-z':('strip',METAL),'+x':('strip',METAL),'-x':('strip',METAL)})
# dark corner columns (compartment frame look)
for sx in (-1,1):
    for sz in (-1,1):
        cx=sx*(W-0.08); cz=sz*(W-0.08)
        box(cx-0.09,cx+0.09,FL,ROOF0,cz-0.09,cz+0.09,allf('strip',DARKS,skip=('+y','-y')))
# back wall (inside: compartment panel, outside: technical panel with pipes)
box(-W+0.17,W-0.17,FL,ROOF0,-W,-W+T,{'+z':('intwall',LIGHT),'-z':('l3pipes',PANEL)})
# side walls
box(-W,-W+T,FL,ROOF0,-W+0.17,W-0.17,{'+x':('intwall',LIGHT),'-x':('intwall',PANEL)})
box(W-T,W,FL,ROOF0,-W+0.17,W-0.17,{'-x':('intwall',LIGHT),'+x':('intwall',PANEL)})
# front: jambs + header, thick dark door frame like the compartment doors
for sx in (-1,1):
    a,b=sorted((sx*DOOR,sx*(W-0.17)))
    box(a,b,FL,ROOF0,W-T,W,{'+z':('termside',PANEL),'-z':('intwall',LIGHT),('+x' if sx<0 else '-x'):('strip',DARKS)})
box(-DOOR,DOOR,DOORH,ROOF0,W-T,W,{'+z':('intband',PANEL),'-z':('intband',LIGHT),'-y':('strip',DARKS)})
for sx in (-1,1):
    x=sx*DOOR; a,b=sorted((x,x+sx*0.10))
    box(a,b,FL,DOORH+0.10,W,W+0.05,allf('strip',DARKS,skip=('-z','-y')))
box(-DOOR-0.10,DOOR+0.10,DOORH,DOORH+0.10,W,W+0.05,allf('strip',DARKS,skip=('-z','-y')))
# building-colour band over the door and around the top
box(-DOOR-0.10,DOOR+0.10,DOORH+0.10,DOORH+0.18,W,W+0.05,allf('strip',ACCENT,skip=('-z','-y')))
for sx in (-1,1):
    x=sx*W; a,b=sorted((x,x+sx*0.02))
    box(a,b,ROOF0-0.22,ROOF0-0.12,-W+0.17,W-0.17,{('+x' if sx>0 else '-x'):('strip',ACCENT)})
box(-W+0.17,W-0.17,ROOF0-0.22,ROOF0-0.12,-W-0.02,-W,{'-z':('strip',ACCENT)})
# floor indicator above the door (outside)
box(-0.14,0.14,DOORH+0.22,DOORH+0.36,W,W+0.04,{'+z':('lightsSmall',DECAL),'+x':('strip',METAL),'-x':('strip',METAL),'+y':('strip',METAL),'-y':('strip',METAL)})
# inside keypad (right wall) and a grab rail on the back wall
box(W-T-0.03,W-T,1.12,1.30,-0.35,0.55,{'-x':('intlow',PANEL),'+y':('strip',METAL),'-y':('strip',METAL),'+z':('strip',METAL),'-z':('strip',METAL)})
box(-0.85,0.85,0.95,1.00,-W+T+0.06,-W+T+0.11,allf('strip',METAL))
for x in (-0.75,0.75): box(x-0.02,x+0.02,0.955,0.995,-W+T,-W+T+0.06,allf('strip',METAL,skip=('-z',)))
# low skirting inside
box(-W+T,W-T,FL,FL+0.12,-W+T,-W+T+0.02,{'+z':('strip',DARKS),'+y':('strip',DARKS)})
if __name__=='__main__':
    out=sys.argv[1] if len(sys.argv)>1 else 'EdenInteriorElevator.model'
    mn,mx=write(out); print(out,len(verts),'v',len(tris),'t',mn.round(3),mx.round(3))
