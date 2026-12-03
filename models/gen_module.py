"""Eden Mods - Elevator Base Compartment: 7x7x4 module (Base Compartment size class) with a central lift shaft.
Origin = centre of the floor surface. Shaft door + built-in call panel on +Z. Doorways on all four outer walls."""
import sys; sys.path.insert(0,'.')
from meshlib import *
import numpy as np
DARKS=(6,15); LIGHT=(5,14)
CUT='--cut' in sys.argv
reset()
HW=3.42; WT=0.12; LH=4.0; FT=0.02; FB=-0.12; C0=3.82; C1=3.88
SI=1.30; SO=1.42           # shaft inner / outer half size
DW=0.80; DH=2.40           # outer doorway half width / height
SD=0.66; SDH=2.30          # shaft door half width / height
def ring_slab(y0,y1,faces_top,faces_bot,edge):
    """square slab +-HW with a +-SO hole in the middle (4 boxes)."""
    for (x0,x1,z0,z1) in ((-HW,HW,SO,HW),(-HW,HW,-HW,-SO),(-HW,-SO,-SO,SO),(SO,HW,-SO,SO)):
        f={'+y':faces_top,'-y':faces_bot}
        if x0==-HW: f['-x']=edge
        if x1==HW: f['+x']=edge
        if z0==-HW: f['-z']=edge
        if z1==HW: f['+z']=edge
        if x1==-SO: f['+x']=edge
        if x0==SO: f['-x']=edge
        if z1==-SO: f['+z']=edge
        if z0==SO and x0==-HW: f['-z']=edge
        box(x0,x1,y0,y1,z0,z1,f)
# floor (hex floor plates like the cabin, dark rim) and ceiling with lights
ring_slab(FB,FT,('hexfloor',METAL),('l0panel',LIGHT),('strip',DARKS))
if not CUT: ring_slab(C0,C1,('vent5',METAL),('l0panel',LIGHT),('strip',DARKS))
for (cx,cz,rot) in ((0,2.45,0),(0,-2.45,0),(2.45,0,1),(-2.45,0,1)):
    hx,hz=(0.6,0.12) if rot==0 else (0.12,0.6)
    box(cx-hx,cx+hx,C0-0.04,C0,cz-hz,cz+hz,{'-y':('lightsV',DECAL),'+x':('strip',METAL),'-x':('strip',METAL),'+z':('strip',METAL),'-z':('strip',METAL)})

def wall_x(sign):
    """outer wall on the x=sign*HW side (doorway |z|<DW)."""
    xo=sign*HW; xi=sign*(HW-WT); a,b=sorted((xi,xo))
    outf='+x' if sign>0 else '-x'; inf='-x' if sign>0 else '+x'
    for (z0,z1) in ((-HW+0.25,-DW),(DW,HW-0.25)):
        box(a,b,FT,0.55,z0,z1,{outf:('wall5',PANEL),inf:('intlow',PANEL)})
        box(a,b,0.55,2.75,z0,z1,{outf:('wall5',PANEL),inf:('intwall',LIGHT)})
        box(a,b,2.75,3.05,z0,z1,{outf:('strip',ACCENT),inf:('intband',PANEL)})
        box(a,b,3.05,C0,z0,z1,{outf:('wall5',PANEL),inf:('intwall',LIGHT)})
        # door jamb faces
        if z1==-DW: box(a,b,FT,DH,z1-0.001,z1,{'+z':('strip',DARKS)})
        else: box(a,b,FT,DH,z0,z0+0.001,{'-z':('strip',DARKS)})
    box(a,b,DH,2.75,-DW,DW,{outf:('wall5',PANEL),inf:('intband',PANEL),'-y':('strip',DARKS)})
    box(a,b,2.75,3.05,-DW,DW,{outf:('strip',ACCENT),inf:('intband',PANEL)})
    box(a,b,3.05,C0,-DW,DW,{outf:('wall5',PANEL),inf:('intwall',LIGHT)})
    # dark door frame both sides
    for s in (a-0.04 if sign<0 else b, a if sign>0 else b):
        pass
    for side in (1,-1):
        x0=xo if side==1 else xi; x1=x0+sign*0.04*side
        p,q=sorted((x0,x1))
        for zz in (-DW,DW):
            z0,z1=sorted((zz,zz+(0.10 if zz>0 else -0.10)))
            box(p,q,FT,DH+0.10,z0,z1,allf('strip',DARKS,skip=('-y',)))
        box(p,q,DH,DH+0.10,-DW-0.10,DW+0.10,allf('strip',DARKS,skip=('-y',)))
def wall_z(sign):
    zo=sign*HW; zi=sign*(HW-WT); a,b=sorted((zi,zo))
    outf='+z' if sign>0 else '-z'; inf='-z' if sign>0 else '+z'
    for (x0,x1) in ((-HW+0.25,-DW),(DW,HW-0.25)):
        box(x0,x1,FT,0.55,a,b,{outf:('wall5',PANEL),inf:('intlow',PANEL)})
        box(x0,x1,0.55,2.75,a,b,{outf:('wall5',PANEL),inf:('intwall',LIGHT)})
        box(x0,x1,2.75,3.05,a,b,{outf:('strip',ACCENT),inf:('intband',PANEL)})
        box(x0,x1,3.05,C0,a,b,{outf:('wall5',PANEL),inf:('intwall',LIGHT)})
        if x1==-DW: box(x1-0.001,x1,FT,DH,a,b,{'+x':('strip',DARKS)})
        else: box(x0,x0+0.001,FT,DH,a,b,{'-x':('strip',DARKS)})
    box(-DW,DW,DH,2.75,a,b,{outf:('wall5',PANEL),inf:('intband',PANEL),'-y':('strip',DARKS)})
    box(-DW,DW,2.75,3.05,a,b,{outf:('strip',ACCENT),inf:('intband',PANEL)})
    box(-DW,DW,3.05,C0,a,b,{outf:('wall5',PANEL),inf:('intwall',LIGHT)})
    for side in (1,-1):
        z0=zo if side==1 else zi; z1=z0+sign*0.04*side
        p,q=sorted((z0,z1))
        for xx in (-DW,DW):
            x0,x1=sorted((xx,xx+(0.10 if xx>0 else -0.10)))
            box(x0,x1,FT,DH+0.10,p,q,allf('strip',DARKS,skip=('-y',)))
        box(-DW-0.10,DW+0.10,DH,DH+0.10,p,q,allf('strip',DARKS,skip=('-y',)))
for s in (1,-1):
    if not (CUT and s>0): wall_x(s)
    if not (CUT and s>0): wall_z(s)
# dark corner columns (compartment frame look) with a building-colour cap
for sx in (-1,1):
    for sz in (-1,1):
        cx=sx*(HW-0.125); cz=sz*(HW-0.125)
        box(cx-0.125,cx+0.125,FB,C1,cz-0.125,cz+0.125,allf('strip',DARKS,skip=('-y',)))
        box(cx-0.13,cx+0.13,2.75,3.05,cz-0.13,cz+0.13,allf('strip',ACCENT,skip=('+y','-y')))
# ---- lift shaft (through floor and ceiling so stacked modules form one continuous shaft)
S0=FB; S1=C1
# back wall
box(-SO,SO,S0,S1,-SO,-SI,{'-z':('wall5',PANEL),'+z':('truss3',DARKS)})
# side walls
box(-SO,-SI,S0,S1,-SI,SO,{'-x':('wall5',PANEL),'+x':('truss3',DARKS)})
box(SI,SO,S0,S1,-SI,SO,{'+x':('wall5',PANEL),'-x':('truss3',DARKS)})
# front wall with the landing door opening
for sx in (-1,1):
    p,q=sorted((sx*SD,sx*SI))
    box(p,q,S0,S1,SI,SO,{'+z':('vpanel5',PANEL),'-z':('truss3',DARKS)})
box(-SD,SD,SDH,S1,SI,SO,{'+z':('wall5',PANEL),'-z':('truss3',DARKS),'-y':('strip',DARKS)})
# shaft corner posts and building-colour bands (outside)
for sx in (-1,1):
    for sz in (-1,1):
        cx=sx*SO; cz=sz*SO
        box(cx-0.07,cx+0.07,S0,S1,cz-0.07,cz+0.07,allf('strip',DARKS,skip=('-y','+y')))
for y0 in (2.75,):
    box(-SO-0.02,SO+0.02,y0,y0+0.12,-SO-0.02,-SO,{'-z':('strip',ACCENT)})
    for sx in (-1,1):
        p,q=sorted((sx*SO,sx*(SO+0.02))); box(p,q,y0,y0+0.12,-SO,SO,{('+x' if sx>0 else '-x'):('strip',ACCENT)})
# landing door frame: hazard stripes + dark frame
for sx in (-1,1):
    x=sx*SD; p,q=sorted((x,x+sx*0.12))
    box(p,q,FT,SDH+0.12,SO,SO+0.05,{'+z':('caution2',YELLOW),'+x':('strip',DARKS),'-x':('strip',DARKS),'+y':('strip',DARKS)})
box(-SD-0.12,SD+0.12,SDH,SDH+0.12,SO,SO+0.05,{'+z':('caution2',YELLOW),'-y':('strip',DARKS),'+y':('strip',DARKS)})
box(-SD,SD,FT,FT+0.015,SO-0.12,SO+0.10,{'+y':('tread3',METAL),'+z':('strip',DARKS)})   # door sill
# floor indicator above the shaft door
box(-0.16,0.16,SDH+0.20,SDH+0.36,SO,SO+0.04,{'+z':('lightsSmall',DECAL),'+x':('strip',METAL),'-x':('strip',METAL),'+y':('strip',METAL),'-y':('strip',METAL)})
# built-in call panel right of the shaft door
box(SD+0.22,SD+0.52,0.95,1.55,SO,SO+0.05,{'+z':('termside',PANEL),'+x':('strip',METAL),'-x':('strip',METAL),'+y':('strip',METAL),'-y':('strip',METAL)})
box(SD+0.27,SD+0.47,1.12,1.22,SO+0.05,SO+0.08,{'+z':('btnRG',DECAL),'+x':('strip',METAL),'-x':('strip',METAL),'+y':('strip',METAL),'-y':('strip',METAL)})
box(SD+0.30,SD+0.44,1.30,1.46,SO+0.05,SO+0.07,{'+z':('lightsSmall',DECAL),'+x':('strip',METAL),'-x':('strip',METAL),'+y':('strip',METAL),'-y':('strip',METAL)})
# guide rails inside the shaft (back wall) + side rails
for x in (-0.55,0.55):
    box(x-0.05,x+0.05,S0,S1,-SI,-SI+0.08,{'+z':('truss3',METAL),'+x':('strip',METAL),'-x':('strip',METAL)})
for sx in (-1,1):
    p,q=sorted((sx*SI,sx*(SI-0.06)))
    box(p,q,S0,S1,-0.05,0.05,{('-x' if sx>0 else '+x'):('truss3',METAL),'+z':('strip',METAL),'-z':('strip',METAL)})
# technical details in the corridor: pipe panels on the shaft sides, low vents
for sx in (-1,1):
    p,q=sorted((sx*SO,sx*(SO+0.04)))
    box(p,q,0.35,1.95,-0.9,0.9,{('+x' if sx>0 else '-x'):('l3pipes',PANEL),'+y':('strip',METAL),'-y':('strip',METAL),'+z':('strip',METAL),'-z':('strip',METAL)})
box(-0.9,0.9,0.35,1.95,-SO-0.04,-SO,{'-z':('l3pipes',PANEL),'+y':('strip',METAL),'-y':('strip',METAL),'+x':('strip',METAL),'-x':('strip',METAL)})
if __name__=='__main__':
    args=[a for a in sys.argv[1:] if not a.startswith('--')]
    out=args[0] if args else 'EdenElevatorModule.model'
    mn,mx=write(out); print(out,len(verts),'v',len(tris),'t',mn.round(3),mx.round(3))
