#!/usr/bin/env python3
"""Generate the Eden Mod 'Elevator' cabin as a compiled FBXPart record (game's own .model format).

Format (big-endian, java DataOutputStream), one record, VERTICE_SIZE = 8 floats:
  byte 2; int nbVertex, nbTriangles, nbTrianglesGl, nbTrianglesG; float min xyz, max xyz;
  int nbVertexTotal, nbTrianglesTotal, nbTrianglesTotalGr, nbTrianglesTotalGl  (patched by the loader at runtime);
  float pose[16]; float vertices[nbV*8]; short indices[nbT*3] (+ G + Gl, none here)
Vertex: pos xyz, normal packed (x|y<<8|z<<16 signed bytes), uv (half u | half v<<16),
        color (tile=ttid+ctid*8 | 255<<8 | layer<<16 | 255<<24), tangent packed, binormal packed.
Textures: data/pics/fbx/<layer>.dds atlas (same atlas the game's own pieces use).
"""
import struct, sys, json
import numpy as np
from pathlib import Path

ATLAS = 2048.0
# region name -> (layer, x0, y0, x1, y1) in atlas pixels
R = {
 'panelA':(1,40,440,1304,1092), 'panelB':(1,1352,440,1704,772), 'strip':(1,32,1140,1304,1304),
 'keypad':(1,24,1612,1300,1676), 'lightsV':(1,1964,812,2024,1396), 'lightsSmall':(1,1820,836,1868,1148),
 'btnRG':(1,1836,1700,2000,1768), 'slots':(1,1812,1436,2028,1672),
 'wall5':(5,24,964,1048,1336), 'wall5screen':(5,24,712,1048,952), 'vent5':(5,1580,1084,1876,2000),
 'vpanel5':(5,1532,28,1648,1048), 'tread3':(3,16,1484,376,1856), 'truss3':(3,16,1884,1296,2016),
 'caution2':(2,36,1396,708,1696),
}
# shading styles: (ttid, ctid). ctid 7 = the game's recolourable "building colour" slot (blue by default)
PANEL=(5,13); METAL=(6,14); ACCENT=(7,7); YELLOW=(5,10); DECAL=(0,0); DARK=(6,15)

verts=[]; tris=[]
def pack_dir(v):
    v=np.asarray(v,float); v=v/np.linalg.norm(v); b=[int(np.trunc(c*127.0)) & 0xFF for c in v]
    return b[0] | b[1]<<8 | b[2]<<16
def half_bits(f): return int(np.array([f],dtype=np.float16).view(np.uint16)[0])

def quad(p0,p1,p2,p3,region,style,flip_u=False):
    """p0..p3 CCW seen from outside: p0 bottom-left, p1 bottom-right, p2 top-right, p3 top-left."""
    layer,x0,y0,x1,y1=R[region]; ttid,ctid=style
    p=[np.array(q,float) for q in (p0,p1,p2,p3)]
    n=np.cross(p[1]-p[0],p[3]-p[0]); n/=np.linalg.norm(n)
    t=p[1]-p[0]; t/=np.linalg.norm(t); b=p[3]-p[0]; b/=np.linalg.norm(b)
    st=[(0,0),(1,0),(1,1),(0,1)]
    base=len(verts)
    for q,(s,tt) in zip(p,st):
        if flip_u: s=1-s
        u=(x0+s*(x1-x0))/ATLAS; v=1.0-(y1-tt*(y1-y0))/ATLAS
        verts.append(dict(pos=q,n=n,uv=(u,v),tile=ttid+ctid*8,layer=layer,t=t if not flip_u else -t,b=b))
    tris.extend([(base,base+1,base+2),(base,base+2,base+3)])

def box(x0,x1,y0,y1,z0,z1,faces):
    """faces: dict side->(region,style); sides: +x -x +y -y +z -z; missing side = not generated."""
    X=[x0,x1];Y=[y0,y1];Z=[z0,z1]
    def P(i,j,k): return (X[i],Y[j],Z[k])
    F={
     '+z':(P(0,0,1),P(1,0,1),P(1,1,1),P(0,1,1)),
     '-z':(P(1,0,0),P(0,0,0),P(0,1,0),P(1,1,0)),
     '+x':(P(1,0,1),P(1,0,0),P(1,1,0),P(1,1,1)),
     '-x':(P(0,0,0),P(0,0,1),P(0,1,1),P(0,1,0)),
     '+y':(P(0,1,1),P(1,1,1),P(1,1,0),P(0,1,0)),
     '-y':(P(0,0,0),P(1,0,0),P(1,0,1),P(0,0,1)),
    }
    for side,(reg,sty) in faces.items(): quad(*F[side],reg,sty)
def allf(reg,sty,skip=()):
    return {s:(reg,sty) for s in ('+x','-x','+y','-y','+z','-z') if s not in skip}

# ---------------- design: door faces +Z, origin = centre of the floor, metres ----------------
W=1.1; H=2.40; T=0.06; FL=0.05
DOOR=0.62; DOORH=2.02; ROOF0=H-0.10
# floor plate (tread plate on top)
f=allf('strip',METAL); f['+y']=('tread3',METAL); f['-y']=('tread3',DARK); box(-W,W,-0.08,FL,-W,W,f)
# (0.6.2) threshold plate out of the door, bridging the gap to the floor around the tower
f=allf('strip',METAL); f['+y']=('tread3',METAL); f['-y']=('tread3',DARK); box(-DOOR,DOOR,-0.08,FL,W,1.45,f)
# roof slab
f=allf('strip',ACCENT); f['+y']=('panelA',PANEL); f['-y']=('panelB',PANEL); box(-W-0.04,W+0.04,ROOF0,H,-W-0.04,W+0.04,f)
# ceiling light
box(-0.45,0.45,ROOF0-0.04,ROOF0,-0.12,0.12,{'-y':('lightsV',(0,0)),'+z':('strip',METAL),'-z':('strip',METAL),'+x':('strip',METAL),'-x':('strip',METAL)})
# corner posts (building colour)
for sx in (-1,1):
    for sz in (-1,1):
        cx=sx*(W-0.06); cz=sz*(W-0.06)
        box(cx-0.07,cx+0.07,FL,ROOF0,cz-0.07,cz+0.07,allf('strip',ACCENT,skip=('+y','-y')))
# back wall: vent panel inside, plain panel outside
box(-W+0.13,W-0.13,FL,ROOF0,-W,-W+T,{'+z':('wall5',PANEL),'-z':('panelA',PANEL)})
# side walls
box(-W,-W+T,FL,ROOF0,-W+0.13,W-0.13,{'+x':('wall5screen',PANEL),'-x':('panelA',PANEL)})
box(W-T,W,FL,ROOF0,-W+0.13,W-0.13,{'-x':('wall5',PANEL),'+x':('panelA',PANEL)})
# front jambs and header
for sx in (-1,1):
    a,b=sorted((sx*DOOR,sx*(W-0.13)))
    box(a,b,FL,ROOF0,W-T,W,{'+z':('panelB',PANEL),'-z':('wall5',PANEL),('+x' if sx<0 else '-x'):('strip',METAL)})
box(-DOOR,DOOR,DOORH,ROOF0,W-T,W,{'+z':('panelB',PANEL),'-z':('wall5',PANEL),'-y':('strip',METAL)})
# yellow door frame trim (outside)
for sx in (-1,1):
    x=sx*DOOR; a,b=sorted((x,x+sx*0.07))
    box(a,b,FL,DOORH+0.07,W,W+0.03,allf('strip',YELLOW,skip=('-z','-y')))
box(-DOOR-0.07,DOOR+0.07,DOORH,DOORH+0.07,W,W+0.03,allf('strip',YELLOW,skip=('-z','-y')))
# "CAUTION - WATCH YOUR STEP" sign above the door (decal from the game's sign atlas)
quad((-0.36,DOORH+0.09,W+0.005),(0.36,DOORH+0.09,W+0.005),(0.36,DOORH+0.09+0.22,W+0.005),(-0.36,DOORH+0.09+0.22,W+0.005),'caution2',DECAL)
# outside call panel (right of the door)
box(DOOR+0.14,DOOR+0.30,1.05,1.45,W,W+0.04,{'+z':('btnRG',(5,13)),'+x':('strip',METAL),'-x':('strip',METAL),'+y':('strip',METAL),'-y':('strip',METAL)})
# floor indicator lights above the call panel
box(DOOR+0.17,DOOR+0.27,1.55,1.85,W,W+0.03,{'+z':('lightsSmall',(0,0)),'+x':('strip',METAL),'-x':('strip',METAL),'+y':('strip',METAL),'-y':('strip',METAL)})
# inside keypad on the right wall
box(W-T-0.03,W-T,1.15,1.27,-0.10,0.65,{'-x':('keypad',(5,13)),'+y':('strip',METAL),'-y':('strip',METAL),'+z':('strip',METAL),'-z':('strip',METAL)})
box(W-T-0.03,W-T,1.32,1.62,0.25,0.37,{'-x':('lightsV',(0,0)),'+y':('strip',METAL),'-y':('strip',METAL),'+z':('strip',METAL),'-z':('strip',METAL)})
# handrail on the back wall + brackets
box(-0.8,0.8,0.95,1.00,-W+T+0.06,-W+T+0.11,allf('strip',METAL))
for x in (-0.7,0.7): box(x-0.02,x+0.02,0.955,0.995,-W+T,-W+T+0.06,allf('strip',METAL,skip=('-z',)))
# guide rails on the outside of the back wall (elevator-shaft look)
for x in (-0.55,0.55):
    box(x-0.06,x+0.06,0.0,H,-W-0.10,-W,{'-z':('truss3',METAL),'+x':('strip',METAL),'-x':('strip',METAL),'+y':('strip',METAL)})

# building-colour band around the outside (sides + back) and lower vent panels
for sx in (-1,1):
    x=sx*W; a,b=sorted((x,x+sx*0.02))
    box(a,b,1.90,2.00,-W+0.13,W-0.13,{('+x' if sx>0 else '-x'):('strip',ACCENT)})
    box(a,b,0.25,0.75,-0.55,0.55,{('+x' if sx>0 else '-x'):('slots',METAL)})
box(-W+0.13,W-0.13,1.90,2.00,-W-0.02,-W,{'-z':('strip',ACCENT)})
# ---------------- write ----------------
def write(path):
    pos=np.array([v['pos'] for v in verts]); mn=pos.min(0); mx=pos.max(0)
    out=bytearray()
    out+=struct.pack('>b',2)
    out+=struct.pack('>4i',len(verts),len(tris),0,0)
    out+=struct.pack('>3f',*mn)+struct.pack('>3f',*mx)
    out+=struct.pack('>4i',0,0,0,0)
    ident=[1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1]
    out+=struct.pack('>16f',*ident)
    for v in verts:
        out+=struct.pack('>3f',*v['pos'])
        out+=struct.pack('>I',pack_dir(v['n']))
        out+=struct.pack('>I',half_bits(v['uv'][0]) | half_bits(v['uv'][1])<<16)
        out+=struct.pack('>I',(v['tile']&0xFF) | 255<<8 | (v['layer']&0xFF)<<16 | 255<<24)
        out+=struct.pack('>I',pack_dir(v['t']))
        out+=struct.pack('>I',pack_dir(v['b']))
    for a,b,c in tris: out+=struct.pack('>3h',a,b,c)
    Path(path).write_bytes(out)
    return mn,mx

if __name__=='__main__':
    out=sys.argv[1] if len(sys.argv)>1 else 'EdenElevatorCabin.model'
    mn,mx=write(out)
    print(f'{out}: {len(verts)} vertices, {len(tris)} triangles, bounds {mn.round(3)} .. {mx.round(3)}')
