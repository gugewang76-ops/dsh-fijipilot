package lens;

import ij.gui.PointRoi;
import ij.gui.Roi;

/** One uncommitted image-local interaction. Never stored in a recipe. */
abstract class PointDraft {
    final Analysis owner;
    final Result before;
    final int x,y;
    final boolean uncertain;
    final PointRoi points;
    final Roi roi;
    PointDraft(Analysis a,PointRoi p,Roi r,int x,int y,boolean caution){
        owner=a;before=a.result;points=p;roi=r;this.x=x;this.y=y;uncertain=caution;
    }
    abstract void commit(Analysis a,Roi selection);
    abstract boolean original(int u,int v);
    abstract String describe();
}
