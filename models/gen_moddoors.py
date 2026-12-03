"""Landing doors of the Elevator Base Compartment shaft (shown while the cabin is on another floor)."""
import sys; sys.path.insert(0,'.')
from meshlib import *
DARKS=(6,15)
reset()
SO=1.42; SD=0.66; SDH=2.30; FT=0.02
for sx in (-1,1):
    p,q=sorted((sx*0.005,sx*SD))
    box(p,q,FT,SDH,SO+0.005,SO+0.035,{'+z':('vpanel5',PANEL),'-z':('vpanel5',PANEL),'+x':('strip',DARKS),'-x':('strip',DARKS),'+y':('strip',DARKS)})
    p,q=sorted((sx*0.08,sx*0.56))
    box(p,q,1.45,1.55,SO+0.035,SO+0.045,{'+z':('strip',ACCENT)})
box(-0.005,0.005,FT,SDH,SO+0.005,SO+0.04,{'+z':('strip',DARKS)})
if __name__=='__main__':
    out=sys.argv[1] if len(sys.argv)>1 else 'EdenElevatorModuleDoors.model'
    mn,mx=write(out); print(out,len(verts),'v',len(tris),'t',mn.round(3),mx.round(3))
