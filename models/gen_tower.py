"""Exterior Elevator support tower: one 1.5 high lattice segment (stacked by the loader up to the highest stop).
Four corner posts, X-bracing on the back and both sides (front stays open for the door), guide rails at the back."""
import sys; sys.path.insert(0,'.')
from meshlib import *
import numpy as np
DARKS=(6,15)
reset()
SEG=1.5; P=1.36; PS=0.06
# front posts flush with the cabin's front face (door frame at z=1.13), back posts behind the guide rails
ZF=1.13-PS; ZB=-1.36
def bar(a,b,w,region,style):
    a=np.array(a,float); b=np.array(b,float); d=b-a; d/=np.linalg.norm(d)
    up=np.array([0,0,1.0]) if abs(d[2])<0.9 else np.array([1.0,0,0])
    if abs(d[0])<0.1 and abs(d[1])<0.9: up=np.array([1.0,0,0])
    u=np.cross(d,up); u/=np.linalg.norm(u); v=np.cross(d,u)
    c=[u*w+v*w,-u*w+v*w,-u*w-v*w,u*w-v*w]
    for i in range(4):
        p0=a+c[i]; p1=a+c[(i+1)%4]; p2=b+c[(i+1)%4]; p3=b+c[i]
        quad(p1,p0,p3,p2,region,style)
# corner posts (square tubes)
for sx in (-1,1):
    for zc in (ZF,ZB):
        box(sx*P-PS,sx*P+PS,0,SEG,zc-PS,zc+PS,allf('strip',DARKS,skip=('+y','-y')))
# horizontal ring at the bottom of the segment: back + sides (not across the doorway)
H=0.04
box(-P,P,0.0,0.08,ZB-H,ZB+H,allf('strip',ACCENT))
for sx in (-1,1):
    box(sx*P-H,sx*P+H,0.0,0.08,ZB,ZF,allf('strip',ACCENT))
# front: only short brackets on the posts
# X-bracing (back face, side faces)
w=0.025
for (a,b) in (((-P,0.08,ZB),(P,SEG,ZB)),((P,0.08,ZB),(-P,SEG,ZB))):
    bar((a[0],a[1],a[2]-0.02),(b[0],b[1],b[2]-0.02),w,'strip',METAL)
for sx in (-1,1):
    x=sx*P+sx*0.02
    bar((x,0.08,ZB),(x,SEG,ZF),w,'strip',METAL)
    bar((x,0.08,ZF),(x,SEG,ZB),w,'strip',METAL)
# guide rails (T profile) the cabin's guide shoes run along, bolted to the back bracing
for x in (-0.55,0.55):
    box(x-0.015,x+0.015,0,SEG,-1.33,-1.20,{'+x':('strip',METAL),'-x':('strip',METAL),'+z':('truss3',METAL)})
    box(x-0.07,x+0.07,0,SEG,-1.36,-1.33,{'+z':('strip',METAL),'+x':('strip',METAL),'-x':('strip',METAL),'-z':('strip',METAL)})
    box(x-0.09,x+0.09,0.70,0.80,ZB-0.03,-1.36,allf('strip',DARKS,skip=('-z',)))   # rail bracket
if __name__=='__main__':
    out=sys.argv[1] if len(sys.argv)>1 else 'EdenElevatorTower.model'
    mn,mx=write(out); print(out,len(verts),'v',len(tris),'t',mn.round(3),mx.round(3))
