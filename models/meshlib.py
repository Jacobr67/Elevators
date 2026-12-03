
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


def reset():
    verts.clear(); tris.clear()
# region additions (compartment interior / terminal look)
R.update({
 'intwall':(1,24,944,1312,1616), 'intband':(1,24,736,1312,912), 'intlow':(1,24,1632,1312,2024),
 'intcorner':(1,1336,1640,2024,2024), 'l3pipes':(3,32,784,1016,1112), 'dial':(1,1352,1272,1704,1616),
 'termside':(1,704,1056,984,1488), 'plain1':(1,720,456,1040,632), 'hexfloor':(0,720,40,952,344),
 'l0panel':(0,760,1728,1184,2008),
})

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

